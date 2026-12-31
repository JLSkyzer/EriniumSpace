package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.ObjectRemoveEvent;
import fr.eriniumgroup.space.api.event.ObjectRemovedEvent;
import fr.eriniumgroup.space.api.event.ObjectSpawnEvent;
import fr.eriniumgroup.space.api.objects.ObjectService;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.objects.ObjectRegistry;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.core.storage.CachedStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.MinecraftForge;

/**
 * Les objets libres : ce que les mods demandent et les durées qui s'écoulent. Le rangement et la recherche sont ceux de
 * {@link ObjectRegistry}. Fil du serveur seulement.
 *
 * <p>Un objet dont le type est absent est gardé, y compris au-delà de sa durée : il expirera, rappel compris, quand son
 * mod reviendra.
 */
final class ObjectServiceImpl implements ObjectService {
    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final ObjectRegistry registry;

    ObjectServiceImpl(SpaceServer space) {
        this.space = space;
        this.registry = new ObjectRegistry(space.simulation().store(),
                law -> types.motions().type(law).map(MotionType::version).orElse(-1));
        registry.onChange(id -> space.feeder().changed(Ref.object(id), registry.get(id).isEmpty()));
        registry.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        registry.all().forEach(this::upgrade);
    }

    /** Le rayon que donne le type de cet objet, dont le code peut lever ; un point si son mod est absent. */
    double radius(UUID id) {
        FreeObject object = registry.get(id).orElse(null);
        SpaceObjectType type = object == null ? null : types.objectTypes.get(object.type()).orElse(null);
        return type == null ? 0 : type.radius(view(object));
    }

    Optional<FreeObject> record(UUID id) {
        return registry.get(id);
    }

    Collection<FreeObject> records() {
        return registry.all();
    }

    /** Ce qu'un remplisseur a mis dans ce secteur et qui existe encore, où que ce soit maintenant. */
    List<FreeObject> madeIn(SectorKey sector) {
        return registry.madeIn(sector);
    }

    /** Combien d'objets ne se lisent pas : on ne sait ni où ils sont, ni à quoi ils tiennent, ni d'où ils viennent. */
    int unreadable() {
        return registry.unreadable();
    }

    /** Les objets accrochés à cet objet. */
    Set<UUID> carriedBy(Ref object) {
        return registry.carriedBy(object);
    }

    /** Retire ce que son secteur reprend : les mods ont déjà donné leur accord. */
    void takeBack(UUID id) {
        registry.get(id).ifPresent(object -> gone(object, ObjectRemovedEvent.Cause.RECLAIMED));
    }

    /** Tout objet qui s'en va s'en va ici. Il est dit parti une seule fois, et quand son retrait est acquis. */
    private void gone(FreeObject object, ObjectRemovedEvent.Cause cause) {
        registry.remove(object.id());
        space.simulation().store().afterCommit(() -> ModCalls.askOften("a listener of ObjectRemovedEvent", false,
                () -> MinecraftForge.EVENT_BUS.post(new ObjectRemovedEvent(view(object), cause))));
    }

    /** Écrit cet objet changé par un mod et, avec lui, que son secteur n'est plus tel qu'on l'a rempli. */
    private SpaceObject change(FreeObject object) {
        // Là où cette marque ne peut pas s'écrire, c'est l'objet qui cesse d'être de son secteur.
        FreeObject kept = object.origin() != null && space.sectors().unreadable(object.origin().sector())
                ? object.withoutOrigin() : object;
        return view(touching(kept, () -> registry.update(kept)));
    }

    private <T> T touching(FreeObject object, Supplier<T> change) {
        if (object.origin() == null || !space.sectors().touches(object)) {
            return change.get();
        }
        Supplier<T> both = () -> {
            T done = change.get();
            space.sectors().touched(object.origin().sector());
            return done;
        };
        // Un lot dans un lot recopie tout ce que le premier a déjà écrit : changer n objets en coûterait n fois n.
        CachedStore store = space.simulation().store();
        return store.inBatch() ? both.get() : store.batch(false, both);
    }

    /** Au chargement : les données écrites par une version plus ancienne du mod sont converties. */
    private void upgrade(FreeObject object) {
        SpaceObjectType type = types.objectTypes.get(object.type()).orElse(null);
        if (type == null || object.data().version() >= type.dataVersion()) {
            return;
        }
        try {
            CompoundTag data = type.upgrade(Convert.tag(object.data().bytes()), object.data().version());
            registry.update(object.withData(new Blob(type.dataVersion(), Convert.bytes(data))));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Data of object {} could not be upgraded and is kept as it is", object.id(), e);
        }
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private double now() {
        return space.simulation().clock().time();
    }

    private static SpaceObject view(FreeObject object) {
        return new ObjectView(object);
    }

    private FreeObject require(UUID id) {
        onServerThread();
        return registry.get(Objects.requireNonNull(id, "id"))
                .orElseThrow(() -> new IllegalArgumentException("no object " + id));
    }

    private SpaceObjectType type(Id id) {
        return types.objectTypes.get(id).orElseThrow(() -> new IllegalArgumentException("unknown object type " + id));
    }

    /** Le même mouvement sous sa forme courante ; des paramètres illisibles sont refusés ici. */
    private Anchor checked(Anchor at) {
        Objects.requireNonNull(at, "at");
        return new Anchor(at.around(), types.motions().current(at.motion()));
    }

    private double expiry(double lifetime) {
        if (!(lifetime > 0)) {
            throw new IllegalArgumentException("a lifetime must be positive, got " + lifetime);
        }
        return lifetime == Double.POSITIVE_INFINITY ? lifetime : now() + lifetime;
    }

    @Override
    public SpaceObject spawn(Id type, Anchor at, CompoundTag data, double lifetime) {
        return spawn(type, at, data, lifetime, null);
    }

    /** @param origin le secteur dont il fait partie et le remplisseur qui l'y met, {@code null} s'il n'en vient pas */
    SpaceObject spawn(Id type, Anchor at, CompoundTag data, double lifetime, @Nullable FreeObject.Origin origin) {
        onServerThread();
        SpaceObjectType kind = type(type);
        FreeObject object = new FreeObject(UUID.randomUUID(), type, checked(at), null,
                new Blob(kind.dataVersion(), Convert.bytes(data)), expiry(lifetime), origin);
        ModCalls.publish(new ObjectSpawnEvent(view(object)));
        return view(registry.add(object));
    }

    @Override
    public Optional<SpaceObject> get(UUID id) {
        onServerThread();
        return registry.get(id).map(ObjectServiceImpl::view);
    }

    @Override
    public Collection<SpaceObject> all() {
        onServerThread();
        return registry.all().stream().map(ObjectServiceImpl::view).toList();
    }

    @Override
    public Collection<SpaceObject> within(SpacePos centre, double radius, Predicate<Id> types) {
        onServerThread();
        Objects.requireNonNull(centre, "centre");
        Objects.requireNonNull(types, "types");
        if (!(radius >= 0)) {
            throw new IllegalArgumentException("a radius must be zero or more: " + radius);
        }
        if (registry.isEmpty()) {
            return List.of();
        }
        IndexFeeder feeder = space.feeder();
        // Demandé par ce qui dit où sont les choses, l'index ne peut pas répondre : tout est regardé.
        List<Ref> near = feeder.busy() ? registry.all().stream().map(object -> Ref.object(object.id())).toList()
                : feeder.near(centre, radius);
        MotionContext context = space.places().context(now()).remembering();
        List<SpaceObject> found = new ArrayList<>();
        for (Ref ref : near) {
            FreeObject object = ref.kind().equals(Ref.OBJECT) ? registry.get(UUID.fromString(ref.key())).orElse(null)
                    : null;
            if (object == null || !types.test(object.type())) {
                continue;
            }
            Profiles.Known known = feeder.known(ref);
            Pose pose = known == null ? null : context.poseOf(ref).orElse(null);
            if (pose != null && pose.position().system().equals(centre.system())
                    && Sweep.between(centre, pose.position()).length() <= radius + known.typeRadius) {
                found.add(view(object));
            }
        }
        return List.copyOf(found);
    }

    @Override
    public SpaceObject move(UUID id, Anchor at) {
        return place(id, at, null);
    }

    @Override
    public SpaceObject move(UUID id, Anchor at, Displacement how) {
        return place(id, at, Objects.requireNonNull(how, "how"));
    }

    private SpaceObject place(UUID id, Anchor at, @Nullable Displacement how) {
        FreeObject moved = require(id).withAnchor(checked(at));
        return space.collisions().placing(Ref.object(id), how, () -> change(moved));
    }

    @Override
    public SpaceObject setData(UUID id, CompoundTag data) {
        FreeObject object = require(id);
        SpaceObjectType type = types.objectTypes.get(object.type()).orElse(null);
        // Sans le type, on ne sait pas sous quelle version écrire : la donnée en place est gardée.
        if (type == null) {
            throw Convert.refused(Refused.Reason.NEWER_DATA, "the mod of object type " + object.type() + " is missing");
        }
        Blob blob = Convert.refusing(() -> object.data().replacedBy(Convert.bytes(data), type.dataVersion()));
        return change(object.withData(blob));
    }

    @Override
    public SpaceObject transfer(UUID id, @Nullable Owner owner) {
        return change(require(id).withOwner(owner));
    }

    @Override
    public SpaceObject setLifetime(UUID id, double lifetime) {
        return change(require(id).expiring(expiry(lifetime)));
    }

    @Override
    public void remove(UUID id) {
        onServerThread();
        FreeObject asked = registry.get(id).orElse(null);
        if (asked == null) {
            return;
        }
        ModCalls.publish(new ObjectRemoveEvent(view(asked), false));
        // En donnant son accord, un mod a pu le changer, ou le retirer lui-même.
        registry.get(id).ifPresent(object -> touching(object, () -> {
            gone(object, ObjectRemovedEvent.Cause.REMOVED);
            return id;
        }));
    }

    /** La pose d'un objet, pour tout ce qui s'y réfère. */
    Optional<Pose> pose(UUID id, MotionContext context) {
        return registry.get(id)
                .flatMap(object -> Optional.ofNullable(space.laws().at(Ref.object(id), object.anchor(), context)));
    }

    /** Vrai si un objet est placé autour de cet astre. */
    boolean refersTo(Id body) {
        Ref ref = Ref.body(body);
        return registry.all().stream().anyMatch(object -> object.anchor().around().equals(ref));
    }

    /** Les astres autour desquels des objets sont placés. */
    void referencedBodies(java.util.function.Consumer<Id> sink) {
        registry.all().forEach(object -> Procedural.bodyOf(object.anchor().around()).ifPresent(sink));
    }

    /** Retire ce dont la durée est écoulée, son type prévenu d'abord. */
    void tick() {
        List<FreeObject> due = registry.due(now()).stream()
                .filter(object -> types.objectTypes.get(object.type()).isPresent()).toList();
        if (due.isEmpty()) {
            return;
        }
        // Ce qu'elles ont touché jusque-là se dit tant qu'elles existent.
        space.collisions().ending(due.stream().map(object -> Ref.object(object.id())).toList());
        for (FreeObject ended : due) {
            FreeObject object = registry.get(ended.id()).orElse(null);
            // Retiré ou prolongé entre-temps, par une réponse à l'un de ces chocs ou par le rappel d'un autre.
            if (object == null || object.expiresAt() > now()) {
                continue;
            }
            SpaceObjectType type = types.objectTypes.get(object.type()).orElseThrow();
            SpaceObject view = view(object);
            ModCalls.accepted(new ObjectRemoveEvent(view, true));
            ModCalls.tell("expiry of " + object.type(), () -> type.expired(space.server(), view));
            // Ces rappels ont pu le retirer eux-mêmes.
            registry.get(object.id()).ifPresent(last -> gone(last, ObjectRemovedEvent.Cause.EXPIRED));
        }
    }
}
