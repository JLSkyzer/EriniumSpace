package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.damage.ComponentBrokenEvent;
import fr.eriniumgroup.space.api.damage.DamageContext;
import fr.eriniumgroup.space.api.damage.DamageReport;
import fr.eriniumgroup.space.api.damage.DamageReport.Status;
import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.api.damage.DamageRule;
import fr.eriniumgroup.space.api.damage.Debris;
import fr.eriniumgroup.space.api.damage.Destruction;
import fr.eriniumgroup.space.api.damage.Destruction.Fate;
import fr.eriniumgroup.space.api.damage.DestructionContext;
import fr.eriniumgroup.space.api.damage.DestructionRule;
import fr.eriniumgroup.space.api.damage.Integrity;
import fr.eriniumgroup.space.api.damage.IntegrityLayout;
import fr.eriniumgroup.space.api.damage.IntegrityService;
import fr.eriniumgroup.space.api.damage.SpaceDamageEvent;
import fr.eriniumgroup.space.api.damage.SpaceDestroyedEvent;
import fr.eriniumgroup.space.api.damage.SpaceDestructionEvent;
import fr.eriniumgroup.space.api.vessels.BodyImpact;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.config.PartLink;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.integrity.IntegrityMath;
import fr.eriniumgroup.space.core.integrity.IntegrityMath.Role;
import fr.eriniumgroup.space.core.integrity.IntegrityRecord;
import fr.eriniumgroup.space.core.integrity.IntegrityRecord.Part;
import fr.eriniumgroup.space.core.integrity.IntegrityRegistry;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.view.ViewData;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

/**
 * Les points des choses : ce que dit leur profil, ce qui en est écrit, et ce qu'une frappe en fait. Fil du serveur
 * seulement.
 *
 * <p>Une règle ou un écouteur peut tout faire, sur cette chose aussi : après chacun, l'état est relu, et rien n'est gardé
 * de ce qu'on savait avant.
 */
final class IntegrityServiceImpl implements IntegrityService {
    /** Des plans relus par tick, et en combien de ticks les relire tous s'ils sont plus nombreux. */
    private static final int AT_ONCE = 256;
    private static final int SPREAD = 20;
    private final SpaceServer space;
    private final Registrations types;
    private final CachedStore store;
    private final IntegrityRegistry registry;
    /** Vrai si un mod peut donner des points à quelque chose : sinon, aucune chose n'est regardée. */
    private final boolean declared;
    private final List<Ranked<DamageRule>> rules;
    private final List<Ranked<DestructionRule>> endings;
    /** Celles dont on demande si elles sont détruites : une frappe de plus ne repose pas la question. */
    private final Set<Ref> judged = new HashSet<>();
    /** Celles qu'on est en train de détruire : plus rien ne les frappe. */
    private final Set<Ref> ending = new HashSet<>();
    /** Les choses abîmées dont le plan a pu changer depuis qu'on l'a écrit, dans l'ordre où on l'a su. */
    private final Set<Ref> outdated = new LinkedHashSet<>();
    /** La frappe dont tout ce qui se passe est la suite, {@code null} s'il n'y en a pas. */
    @Nullable
    private Chain chain;
    /** Combien de frappes sont en cours l'une au milieu de l'autre : c'est elles qui emplissent la pile. */
    private int depth;
    /** Ce qui est fait et que les mods n'ont pas encore appris, dans l'ordre des faits. */
    private final Deque<Runnable> untold = new ArrayDeque<>();
    /** Vrai pendant qu'ils apprennent l'un de ces faits. */
    private boolean telling;
    private long work;
    /** Ce que font les composants qui sont des pièces d'un corps. */
    private final PartHealth parts;
    /** Ce que des corps ont perdu d'eux-mêmes et que les mods n'ont pas encore appris. */
    private final Deque<Hurt> hurts = new ArrayDeque<>();

    /** Un corps a perdu de ses pièces : ce qui le lui a fait, et ceux de ses composants qui n'ont plus rien. */
    private record Hurt(DamageRequest request, List<String> broken, double time) {
    }

    /** Combien d'autres une frappe a entraînées. */
    private static final class Chain {
        private int hits;
    }

    /** @param types ce que les mods ont déclaré */
    IntegrityServiceImpl(SpaceServer space, Registrations types) {
        this.space = space;
        this.types = types;
        this.declared = Seekers.declared(types);
        this.rules = Ranked.ordered("damage rule", types.damageRules.all(), DamageRule::id, DamageRule::priority, false);
        this.endings = Ranked.ordered("destruction rule", types.destructionRules.all(), DestructionRule::id,
                DestructionRule::priority, true);
        this.store = space.simulation().store();
        this.registry = new IntegrityRegistry(store, now());
        this.parts = new PartHealth(space, this, store);
        registry.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        // Un mod a pu être mis à jour pendant l'arrêt.
        profilesChanged();
    }

    /**
     * {@return ce travail, fait comme la suite de la frappe en cours} Ce qu'un lot ne fait qu'à sa sortie est encore ce
     * qu'une frappe a entraîné : {@code damage.maxChain} compte tout.
     */
    Runnable carried(Runnable work) {
        Chain from = chain;
        return from == null ? work : () -> {
            Chain before = chain;
            chain = from;
            try {
                work.run();
            } finally {
                chain = before;
            }
        };
    }

    /**
     * Dit un fait aux mods, une fois qu'ils ont tous appris les précédents : ce qu'un écouteur entraîne se dit après ce qu'il
     * est en train d'apprendre, et non au milieu. Aucune suite de faits n'emplit donc la pile, aussi longue soit-elle. Celui
     * d'une frappe donnée au milieu d'une autre attend la fin de la première, pour la même raison.
     */
    private void tell(Event fact) {
        untold.add(carried(() -> ModCalls.postOften(fact)));
        if (depth <= 1) {
            tellAll();
        }
    }

    private void tellAll() {
        if (telling) {
            return;
        }
        telling = true;
        // Ce qu'un mod frappe en l'apprenant n'est au milieu d'aucune autre frappe.
        int inside = depth;
        depth = 0;
        try {
            for (Runnable next = untold.poll(); next != null; next = untold.poll()) {
                next.run();
            }
        } finally {
            depth = inside;
            telling = false;
        }
    }

    /** {@return combien de fois on a demandé à une chose si elle a des points} Zéro si aucun mod ne peut en donner. */
    long work() {
        return work;
    }

    /** {@return ce qui n'a pas pu être lu} */
    List<Notice> problems() {
        return registry.problems();
    }

    double now() {
        return space.simulation().clock().time();
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    /** Une panne ou un oubli de mod, qui peut revenir à chaque frappe : dit une fois par minute. */
    private void say(String what, String message, Object... args) {
        if (types.failures.toSay(what)) {
            EriniumSpace.LOGGER.warn("Space: " + message + " (said once a minute)", args);
        }
    }

    // Ce qu'on en sait

    /** Les points d'une chose à un instant : son plan, ce qui en est écrit, et ce que cela donne. */
    private record State(IntegrityLayout layout, IntegrityRecord written, Integrity now) {
    }

    /** {@return les composants de cette chose, {@code null} si elle n'existe pas ou n'a pas de points} */
    @Nullable
    IntegrityLayout layout(Ref ref) {
        if (!declared) {
            return null;
        }
        work++;
        Profiles.Known known = space.feeder().known(ref);
        return known == null ? null : known.profile.integrity().orElse(null);
    }

    /**
     * {@return les points de cette chose, {@code null} si elle n'en a pas ou s'ils ne se lisent pas} Si son plan n'est plus
     * celui qui est écrit, ce qu'elle a maintenant est écrit avec le nouveau : ce qui précède ne se recalcule plus.
     */
    @Nullable
    private State state(Ref ref) {
        IntegrityLayout layout = layout(ref);
        double time = now();
        IntegrityRecord before = registry.get(ref);
        IntegrityRecord written = followed(layout, before, time);
        if (written != before) {
            registry.put(ref, written);
            // Lot abandonné : l'ancien plan est de nouveau écrit, il faudra le remarquer.
            store.onRollback(() -> outdated.add(ref));
        }
        if (layout == null || registry.unknown(ref)) {
            return null;
        }
        return new State(layout, written, new Integrity(time, layout.components().stream().map(component -> {
            Part part = written.parts().get(component.name());
            return new Integrity.Component(component.name(), part == null ? component.max() : IntegrityMath.points(part, time),
                    component.max(), component.vital(), component.perSecond(), component.delaySeconds(),
                    part == null || Double.isInfinite(part.hitAt()) ? OptionalDouble.empty()
                            : OptionalDouble.of(part.hitAt()));
        }).toList()));
    }

    /**
     * {@return ce qui est écrit d'une chose, mis au plan d'aujourd'hui} Le même objet si rien n'a changé. Un composant que le
     * plan n'a pas, ou plus, ne reprend rien : il attend d'y revenir.
     *
     * @param layout son plan, {@code null} si aucun mod ne lui en donne
     */
    private static IntegrityRecord followed(@Nullable IntegrityLayout layout, IntegrityRecord written, double time) {
        IntegrityRecord record = written;
        for (Map.Entry<String, Part> entry : written.parts().entrySet()) {
            Part part = entry.getValue();
            IntegrityLayout.Component component = layout == null ? null : layout.component(entry.getKey()).orElse(null);
            Part next = component == null ? IntegrityMath.follow(part, part.max(), 0, part.delay(), time)
                    : IntegrityMath.follow(part, component.max(), component.perSecond(), component.delaySeconds(), time);
            if (next != part) {
                record = record.with(entry.getKey(), next);
            }
        }
        return record;
    }

    // Le plan qui change

    /** Vrai si cette chose est abîmée : d'une autre, le plan peut changer sans qu'on ait rien à y faire. */
    boolean damaged(Ref ref) {
        return registry.has(ref);
    }

    /** Le profil de cette chose est à relire : si elle est abîmée, son plan a pu changer. */
    void profileChanged(Ref ref) {
        if (damaged(ref)) {
            outdated.add(ref);
        }
    }

    /** Tous les profils sont à relire. */
    void profilesChanged() {
        outdated.addAll(registry.things());
    }

    /**
     * Un tick est passé : les plans qui ont pu changer sont relus, par parts s'ils sont très nombreux, puis les pièces des
     * corps.
     */
    void tick() {
        follow(Math.max(AT_ONCE, outdated.size() / SPREAD));
        if (declared) {
            parts.tick();
        }
        // Ceux que cela entraîne attendent le tick suivant.
        for (int left = hurts.size(); left > 0; left--) {
            settle(hurts.remove());
        }
    }

    // Les pièces d'un corps

    /** Tout va être écrit : ce que les corps ont perdu depuis leur dernière lecture en est. */
    void readParts() {
        if (declared) {
            parts.readAll();
        }
    }

    /** Ce véhicule n'a plus ce corps. */
    void bodyLost(UUID vessel, VesselBody body) {
        if (declared) {
            parts.lost(vessel, body);
        }
    }

    /** {@return vrai si ce qui est écrit de cette chose ne se lit pas} */
    boolean unreadable(Ref ref) {
        return registry.unknown(ref);
    }

    /** {@return ce qui est écrit d'une chose, mis à ce plan} */
    IntegrityRecord written(Ref ref, IntegrityLayout layout) {
        return followed(layout, registry.get(ref), now());
    }

    /** Écrit ce que les pièces d'un corps disent de cette chose. */
    void follow(Ref ref, IntegrityRecord record) {
        registry.put(ref, record);
    }

    /** Ce corps a perdu de ses pièces : dit et jugé au prochain tick, et non au milieu de qui les lisait. */
    void hurt(DamageRequest request, List<String> broken, double time) {
        hurts.add(new Hurt(request, List.copyOf(broken), time));
    }

    private void settle(Hurt hurt) {
        Ref ref = hurt.request.target();
        if (!exists(ref) || ending.contains(ref)) {
            return;
        }
        chain = new Chain();
        depth++;
        try {
            hurt.broken.forEach(component -> tell(new ComponentBrokenEvent(hurt.request, component, hurt.time)));
            if (exists(ref) && SpaceConfig.DAMAGE_ENABLED.at(place(ref))) {
                judge(hurt.request, wrecked(ref));
            }
        } finally {
            depth--;
            chain = null;
            tellAll();
        }
    }

    /**
     * {@return ce qui est écrit d'une chose, ces composants-là rendus entiers} Un entier n'est pas écrit, sauf s'il doit être
     * posé sur un corps qui n'est pas là.
     */
    private IntegrityRecord whole(Ref ref, IntegrityLayout layout, IntegrityRecord record, Predicate<String> which) {
        IntegrityRecord next = record.without((name, part) -> which.test(name));
        for (IntegrityLayout.Component component : layout.components()) {
            if (which.test(component.name()) && parts.owed(ref, layout, component.name())) {
                next = next.with(component.name(), PartHealth.whole(component, now()));
            }
        }
        return next;
    }

    /** L'heure va sauter : ce qui précède le saut se compte avec le plan d'avant, ce qui le suit avec celui d'après. */
    void catchUp() {
        follow(outdated.size());
    }

    private void follow(int most) {
        // Lire un profil appelle un mod, qui peut en faire relire d'autres.
        for (Ref ref : outdated.stream().limit(most).toList()) {
            outdated.remove(ref);
            if (registry.has(ref)) {
                state(ref);
            }
        }
    }

    private boolean exists(Ref ref) {
        return space.feeder().exists(ref);
    }

    private boolean wrecked(Ref ref) {
        return ref.kind().equals(Ref.VESSEL) && Places.uuid(ref).flatMap(id -> space.vessels().record(id))
                .flatMap(FleetVessel::bodyLink).filter(Embodiment::wrecked).isPresent();
    }

    private Launches launches() {
        return space.collisions().launches();
    }

    /** Le lieu d'une chose, pour les réglages : le monde où elle est, s'il y en a un, et l'astre qui y domine. */
    private SettingPlace place(Ref ref) {
        if (ref.kind().equals(Ref.BODY)) {
            return new SettingPlace(null, Places.id(ref).flatMap(space.universe().universe()::body).orElse(null));
        }
        UUID id = Places.uuid(ref).orElseThrow();
        EnvironmentServiceImpl environment = space.environment();
        SettingPlace world = SettingPlace.NOWHERE;
        if (ref.kind().equals(Ref.VESSEL)) {
            VesselState state = space.vessels().record(id).map(FleetVessel::state).orElse(null);
            WorldPos at = state instanceof VesselState.Landed landed ? landed.at()
                    : state instanceof VesselState.Flying flying ? flying.at() : null;
            ServerLevel level = at == null ? null : space.server().getLevel(Convert.levelKey(at.dimension()));
            if (level != null) {
                world = environment.place(level, BlockPos.containing(at.position().x(), at.position().y(),
                        at.position().z()));
            } else if (at != null) {
                world = environment.place(at.dimension());
            }
        } else if (ref.kind().equals(Ref.REGION)) {
            world = space.regions().record(id).map(region -> environment.place(region.dimension())).orElse(world);
        } else if (ref.kind().equals(Ref.ZONE)) {
            world = space.zones().record(id).map(zone -> zone.anchor().around())
                    .filter(around -> around.kind().equals(Ref.LEVEL)).flatMap(Places::id).map(environment::place)
                    .orElse(world);
        }
        if (world.body() != null) {
            return world;
        }
        Pose pose = launches().pose(ref);
        return pose == null ? world : new SettingPlace(world.dimension(), environment.place(pose).body());
    }

    @Override
    public Optional<Integrity> of(Ref thing) {
        onServerThread();
        parts.read(Objects.requireNonNull(thing, "thing"));
        return Optional.ofNullable(state(thing)).map(State::now);
    }

    /**
     * {@return ce que le client d'un joueur doit savoir des points de cette chose} Ce qui est écrit, et non ce qu'elle a
     * maintenant : la recharge ne fait rien envoyer. Montrer n'écrit rien : un plan neuf attend le tick suivant.
     */
    Optional<ViewData.IntegrityData> shown(Ref ref) {
        IntegrityLayout layout = layout(ref);
        if (layout == null || registry.unknown(ref)) {
            return Optional.empty();
        }
        IntegrityRecord before = registry.get(ref);
        IntegrityRecord written = followed(layout, before, now());
        if (written != before) {
            outdated.add(ref);
        }
        return Optional.of(new ViewData.IntegrityData(
                layout.components().stream().map(component -> {
                    Part part = written.parts().getOrDefault(component.name(), new Part(component.max(),
                            component.max(), component.perSecond(), component.delaySeconds(), 0, Double.NEGATIVE_INFINITY));
                    return new ViewData.ComponentData(component.name(), part.points(), part.max(), component.vital(),
                            part.speed(), part.delay(), part.since(), part.hitAt());
                }).toList()));
    }

    // Écrire

    /** Écrit ce qui reste d'une chose ; un objet mis là par un remplisseur de secteur n'est alors plus intact. */
    private void write(Ref ref, IntegrityRecord record) {
        if (registry.get(ref).equals(record)) {
            return;
        }
        FreeObject object = ref.kind().equals(Ref.OBJECT)
                ? Places.uuid(ref).flatMap(id -> space.objects().record(id)).orElse(null) : null;
        if (object == null) {
            registry.put(ref, record);
            parts.changed(ref);
            return;
        }
        space.objects().touching(object, () -> {
            registry.put(ref, record);
            return null;
        });
    }

    /** Retire une chose et, si elle n'est alors plus là, ce qui est écrit de ses points : les deux, ou rien. */
    void leaving(Ref ref, Runnable removal) {
        if (!registry.has(ref)) {
            removal.run();
            return;
        }
        Runnable both = () -> {
            removal.run();
            if (!exists(ref)) {
                registry.remove(ref);
            }
        };
        // Un lot dans un lot recopie tout ce que le premier a déjà écrit.
        if (store.inBatch()) {
            both.run();
        } else {
            store.batch(false, both);
        }
    }

    /** L'heure d'univers vient de reculer d'autant : ce qu'une chose a repris ne se perd pas, ni ne revient deux fois. */
    void shift(double seconds) {
        registry.shift(seconds);
    }

    /** Un véhicule est réparé : ses composants vitaux qui n'avaient plus rien sont entiers, les autres comme ils étaient. */
    void mend(Ref ref) {
        parts.read(ref);
        State state = state(ref);
        if (state != null) {
            Set<String> broken = state.now.components().stream().filter(Integrity.Component::vital)
                    .filter(Integrity.Component::broken).map(Integrity.Component::name).collect(Collectors.toSet());
            write(ref, whole(ref, state.layout, state.written, broken::contains));
        }
    }

    @Override
    public double repair(Ref thing, String component, double points) {
        onServerThread();
        if (!(points >= 0) || points == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("a repair must be finite, zero or more: " + points);
        }
        parts.read(Objects.requireNonNull(thing, "thing"));
        State state = state(thing);
        Integrity.Component part = state == null ? null
                : state.now.component(Objects.requireNonNull(component, "component")).orElse(null);
        if (part == null) {
            return 0;
        }
        double given = Math.min(points, part.max() - part.points());
        if (given > 0) {
            put(thing, state, part, part.points() + given);
        }
        return given;
    }

    @Override
    public boolean set(Ref thing, String component, double points) {
        onServerThread();
        if (!(points >= 0)) {
            throw new IllegalArgumentException("points must be zero or more: " + points);
        }
        parts.read(Objects.requireNonNull(thing, "thing"));
        State state = state(thing);
        Integrity.Component part = state == null ? null
                : state.now.component(Objects.requireNonNull(component, "component")).orElse(null);
        if (part == null) {
            return false;
        }
        put(thing, state, part, points);
        return true;
    }

    private void put(Ref ref, State state, Integrity.Component part, double points) {
        write(ref, points >= part.max() ? whole(ref, state.layout, state.written, part.name()::equals)
                : state.written.with(part.name(), new Part(points, part.max(), part.perSecond(), part.delaySeconds(),
                        state.now.time(), part.lastHit().orElse(Double.NEGATIVE_INFINITY))));
    }

    @Override
    public boolean reset(Ref thing) {
        onServerThread();
        parts.read(Objects.requireNonNull(thing, "thing"));
        IntegrityLayout layout = layout(thing);
        if (registry.unknown(thing)) {
            registry.remove(thing);
            if (layout != null) {
                write(thing, parts.intact(thing, layout));
            }
        } else if (layout != null) {
            // Ce que d'autres versions du mod y ont écrit attend leur retour.
            write(thing, whole(thing, layout, registry.get(thing), name -> layout.component(name).isPresent()));
        }
        return layout != null;
    }

    // Frapper

    @Override
    public DamageReport damage(DamageRequest request) {
        onServerThread();
        return strike(Objects.requireNonNull(request, "request"), null);
    }

    /**
     * Un choc que le corps d'un véhicule peut prendre lui-même.
     *
     * @param body   ce corps
     * @param impact le choc, avec toute son énergie
     * @param usual  les points que cette énergie vaut d'ordinaire
     */
    record Blow(PilotableBody body, BodyImpact impact, double usual) {

        /** {@return ce choc, avec cette énergie} */
        BodyImpact at(double joules) {
            return new BodyImpact(impact.point(), impact.normal(), joules, impact.areaSquareMetres(), impact.massKg(),
                    impact.kinds(), impact.author());
        }

        /** {@return l'énergie qui vaut ces points} */
        double joules(double points, double all) {
            double share = usual > 0 ? points / usual : points / all;
            return Math.min(Double.MAX_VALUE, impact.joules() * share);
        }
    }

    /**
     * Une météorite touche ce véhicule. Ses composants qui sont des pièces de son corps perdent ce que le corps perd à ce choc,
     * et rien de plus ; les autres perdent leurs points.
     *
     * @param blow   le choc, {@code null} si son corps n'en prend pas
     * @param part   la pièce touchée, {@code null} si on ne la connaît pas
     * @param points les points demandés
     * @param meteor la météorite
     */
    DamageReport meteor(Ref ref, @Nullable Blow blow, @Nullable String part, double points, UUID meteor) {
        CompoundTag data = new CompoundTag();
        data.putUUID("Meteor", meteor);
        DamageRequest.Builder request = DamageRequest.builder(ref, DamageRequest.METEOR).points(points).data(data);
        IntegrityLayout layout = part == null ? null : layout(ref);
        if (layout != null) {
            layout.components().stream().filter(component -> component.axionPart().filter(part::equals).isPresent())
                    .findFirst().ifPresent(component -> request.component(component.name()));
        }
        return strike(request.build(), blow);
    }

    private DamageReport strike(DamageRequest request, @Nullable Blow blow) {
        Chain from = chain;
        if (from == null) {
            chain = new Chain();
        }
        depth++;
        try {
            return hit(request, from, blow);
        } finally {
            depth--;
            chain = from;
            if (depth == 0) {
                tellAll();
            }
        }
    }

    /** Pourquoi rien ne peut frapper cette chose, {@code null} si elle le peut. */
    @Nullable
    private Status closed(Ref ref, @Nullable State state) {
        return ending.contains(ref) ? Status.DESTROYED : !exists(ref) ? Status.UNKNOWN_TARGET
                : state == null ? Status.NO_INTEGRITY : null;
    }

    /** {@return les points que vaut cette énergie} */
    static double points(double joules) {
        return Math.min(Double.MAX_VALUE, joules / 1e6 * SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE.get());
    }

    private static DamageReport nothing(DamageRequest request, Status status, double asked) {
        return new DamageReport(request.target(), status, asked, 0, List.of(), Optional.empty());
    }

    /** @param from la frappe dont celle-ci est la suite, {@code null} si c'est la première */
    private DamageReport hit(DamageRequest request, @Nullable Chain from, @Nullable Blow blow) {
        Ref ref = request.target();
        parts.read(ref);
        double asked = request.points().orElseGet(() -> points(request.joules().orElse(0)));
        State state = state(ref);
        Status closed = closed(ref, state);
        if (closed != null) {
            if (closed == Status.NO_INTEGRITY && blow != null) {
                bare(request, blow, asked);
            }
            return nothing(request, closed, asked);
        }
        if (from != null) {
            int deepest = SpaceConfig.DAMAGE_MAX_DEPTH.get();
            if (deepest > 0 && depth > deepest + 1) {
                say("damage.maxDepth", "{} hits are going on one inside the other, damage.maxDepth: a further one is refused, "
                        + "on {}", deepest, ref);
                return nothing(request, Status.CANCELLED, asked);
            }
            int most = SpaceConfig.DAMAGE_MAX_CHAIN.get();
            if (most > 0 && from.hits >= most) {
                say("damage.maxChain", "one hit has set off {} others, damage.maxChain: the next ones are refused, the first "
                        + "of them on {}", most, ref);
                return nothing(request, Status.CANCELLED, asked);
            }
            from.hits++;
        }
        SettingPlace place = place(ref);
        if (!SpaceConfig.DAMAGE_ENABLED.at(place)) {
            return nothing(request, Status.CANCELLED, asked);
        }
        DamageContext hit = new DamageContext(request, state.now, asked);
        for (Ranked<DamageRule> rule : rules) {
            DamageContext before = hit;
            DamageContext answer = ModCalls.askOften("the damage rule " + rule.id(), before,
                    () -> checked(rule.rule().adjust(before), request));
            state = state(ref);
            closed = closed(ref, state);
            if (closed != null) {
                return nothing(request, closed, asked);
            }
            hit = answer.on(state.now);
        }
        hit = hit.scaled(SpaceConfig.DAMAGE_MULTIPLIER.at(place));
        if (hit.points() <= 0) {
            return nothing(request, Status.APPLIED, asked);
        }
        boolean accepted = ModCalls.postOften(new SpaceDamageEvent(hit));
        state = state(ref);
        closed = closed(ref, state);
        if (closed != null || !accepted) {
            return nothing(request, closed == null ? Status.CANCELLED : closed, asked);
        }
        boolean wreck = wrecked(ref);
        List<DamageReport.Component> reached = take(hit, state, blow);
        Outcome outcome = judge(request, wreck);
        return new DamageReport(ref, outcome.status, asked, hit.points(), reached, outcome.destruction);
    }

    private static DamageContext checked(@Nullable DamageContext answer, DamageRequest request) {
        if (answer == null || answer.request() != request) {
            throw new IllegalStateException("a damage rule must return the hit it was given, or one made from it");
        }
        return answer;
    }

    /** {@return ce que chaque composant perd à cette frappe, dans l'ordre où ils sont servis} */
    private static Map<String, Double> shares(DamageContext hit, State state) {
        if (hit.split().isEmpty()) {
            List<IntegrityMath.Taker> takers = new ArrayList<>();
            for (IntegrityLayout.Component component : state.layout.components()) {
                Role role = !component.absorbs() ? Role.PLAIN
                        : hit.absorbed() && component.absorbs(hit.kind()) ? Role.FIRST : Role.ASIDE;
                takers.add(new IntegrityMath.Taker(component.name(),
                        state.now.component(component.name()).orElseThrow().points(), role));
            }
            return IntegrityMath.spread(takers, hit.points(),
                    hit.component().filter(name -> state.layout.component(name).isPresent()).orElse(null));
        }
        Map<String, Double> shares = new LinkedHashMap<>();
        hit.split().forEach((name, points) -> state.now.component(name).filter(component -> points > 0)
                .ifPresent(component -> shares.put(name, Math.min(points, component.points()))));
        return shares;
    }

    /** Un véhicule à qui aucun mod ne donne de points : son corps s'abîme quand même, s'il sait le faire. */
    private void bare(DamageRequest request, Blow blow, double points) {
        SettingPlace place = place(request.target());
        double joules = blow.joules(points, points) * SpaceConfig.DAMAGE_MULTIPLIER.at(place);
        if (points > 0 && joules > 0 && SpaceConfig.DAMAGE_ENABLED.at(place)
                && SpaceConfig.DAMAGE_AXION_LINK.get() != PartLink.OFF) {
            parts.strike(request.target(), blow, Math.min(Double.MAX_VALUE, joules), request);
        }
    }

    /**
     * Donne au corps ce qui revient à ses pièces dans ce choc : ce que les autres composants n'en prennent pas. Ceux qu'elles
     * mènent ne perdent alors rien ici ; ce qu'elles auront perdu se lira.
     */
    private void give(DamageContext hit, Blow blow, Map<String, Double> shares) {
        Set<String> led = parts.led(hit.target());
        if (shares.keySet().stream().noneMatch(led::contains)) {
            return;
        }
        double rest = hit.points();
        for (Map.Entry<String, Double> share : shares.entrySet()) {
            rest -= led.contains(share.getKey()) ? 0 : share.getValue();
        }
        if (rest > 0 && parts.strike(hit.target(), blow, blow.joules(rest, hit.points()), hit.request())) {
            shares.keySet().removeAll(led);
        }
    }

    /** Ôte ses points à chacun, d'une seule écriture. */
    private List<DamageReport.Component> take(DamageContext hit, State state, @Nullable Blow blow) {
        Map<String, Double> shares = new LinkedHashMap<>(shares(hit, state));
        if (blow != null) {
            give(hit, blow, shares);
        }
        double time = state.now.time();
        // Ce qui est revenu entier n'a plus à être écrit ; ce que le plan ne connaît pas attend son mod.
        IntegrityRecord record = state.written.without((name, part) -> !parts.owed(hit.target(), state.layout, name)
                && state.now.component(name).filter(component -> component.points() >= component.max()).isPresent());
        List<DamageReport.Component> reached = new ArrayList<>();
        for (Map.Entry<String, Double> share : shares.entrySet()) {
            Integrity.Component component = state.now.component(share.getKey()).orElseThrow();
            double left = Math.max(0, component.points() - share.getValue());
            record = record.with(component.name(), new Part(left, component.max(), component.perSecond(),
                    component.delaySeconds(), time, time));
            reached.add(new DamageReport.Component(component.name(), share.getValue(), left,
                    left <= 0 && !component.broken()));
        }
        if (!reached.isEmpty()) {
            write(hit.target(), record);
        }
        reached.stream().filter(DamageReport.Component::broken).forEach(component -> store.afterCommit(
                () -> tell(new ComponentBrokenEvent(hit.request(), component.name(), time))));
        return reached;
    }

    // Détruire

    /** Ce qu'une frappe a fait d'une chose, une fois ses points posés. */
    private record Outcome(Status status, Optional<Destruction> destruction) {
        static final Outcome STAYS = new Outcome(Status.APPLIED, Optional.empty());
        /** Quelqu'un d'autre l'a détruite ou retirée entre-temps. */
        static final Outcome GONE = new Outcome(Status.DESTROYED, Optional.empty());
    }

    /** {@return ce que fait le moteur de cette chose si aucune règle ne répond} */
    private Optional<Destruction> usual(Ref ref, Integrity now) {
        if (!now.destroyed() || wrecked(ref)) {
            return Optional.empty();
        }
        return Optional.of(ref.kind().equals(Ref.VESSEL) ? Destruction.WRECK
                : ref.kind().equals(Ref.OBJECT) ? Destruction.REMOVE : Destruction.KEEP);
    }

    /** @param wreck vrai si c'était déjà une épave avant ce coup */
    private boolean gone(Ref ref, boolean wreck) {
        return !exists(ref) || !wreck && wrecked(ref);
    }

    private Outcome judge(DamageRequest request, boolean wreck) {
        Ref ref = request.target();
        if (gone(ref, wreck)) {
            return Outcome.GONE;
        }
        if (!judged.add(ref)) {
            return Outcome.STAYS;
        }
        try {
            return decide(request, wreck);
        } finally {
            judged.remove(ref);
        }
    }

    private Outcome decide(DamageRequest request, boolean wreck) {
        Ref ref = request.target();
        State state = state(ref);
        Destruction chosen = null;
        for (Ranked<DestructionRule> rule : endings) {
            if (state == null) {
                return Outcome.STAYS;
            }
            DestructionContext question = new DestructionContext(request, state.now, usual(ref, state.now));
            Destruction answer = ModCalls.askOften("the destruction rule " + rule.id(), Optional.<Destruction>empty(),
                    () -> rule.rule().decide(question)).orElse(null);
            if (gone(ref, wreck)) {
                return Outcome.GONE;
            }
            state = state(ref);
            // Une épave ne peut pas le devenir : ce n'est pas une réponse.
            if (answer != null && !(answer.fate() == Fate.WRECK && wrecked(ref))) {
                chosen = answer;
                break;
            }
        }
        if (state == null) {
            return Outcome.STAYS;
        }
        Optional<Destruction> usual = usual(ref, state.now);
        if (chosen == null) {
            chosen = usual.orElse(null);
        }
        // Garder ce que rien ne menaçait n'est pas une destruction.
        if (chosen == null || chosen.equals(Destruction.KEEP) && usual.isEmpty()) {
            return Outcome.STAYS;
        }
        DestructionContext last = new DestructionContext(request, state.now, usual);
        ending.add(ref);
        try {
            boolean accepted = ModCalls.postOften(new SpaceDestructionEvent(last, chosen));
            return gone(ref, wreck) ? Outcome.GONE : accepted ? carryOut(last, chosen, wreck) : Outcome.STAYS;
        } finally {
            ending.remove(ref);
        }
    }

    /** La fin de la chose, celle de sa fiche et ses débris : tout, ou rien. */
    private Outcome carryOut(DestructionContext hit, Destruction chosen, boolean wreck) {
        Ref ref = hit.target();
        // Sa place ne se demande plus une fois qu'elle n'est plus là.
        Pose at = launches().pose(ref);
        try {
            store.batch(false, () -> {
                end(ref, chosen.fate());
                List<UUID> debris = leave(ref, at, chosen.debris());
                store.afterCommit(() -> tell(new SpaceDestroyedEvent(hit, chosen, at, debris)));
            });
        } catch (SpaceRefusedException e) {
            EriniumSpace.LOGGER.debug("The destruction of {} is given up: {}", ref, e.getMessage());
            return gone(ref, wreck) ? Outcome.GONE : Outcome.STAYS;
        } catch (RuntimeException e) {
            say("the destruction of a thing", "the destruction of {} failed, nothing of it is done", ref, e);
            return gone(ref, wreck) ? Outcome.GONE : Outcome.STAYS;
        }
        boolean ended = chosen.fate() == Fate.REMOVE && !ref.kind().equals(Ref.BODY)
                || chosen.fate() == Fate.WRECK && ref.kind().equals(Ref.VESSEL);
        return new Outcome(ended ? Status.DESTROYED : Status.APPLIED, Optional.of(chosen));
    }

    private void end(Ref ref, Fate fate) {
        if (fate == Fate.REMOVE) {
            launches().remove(ref);
        } else if (fate == Fate.WRECK && ref.kind().equals(Ref.VESSEL)) {
            space.vessels().wreck(Places.uuid(ref).orElseThrow());
        }
    }

    /** {@return les débris posés} Un qui ne peut pas l'être ne retient ni les autres, ni la fin de la chose. */
    private List<UUID> leave(Ref ref, @Nullable Pose at, List<Debris> debris) {
        List<UUID> left = new ArrayList<>();
        if (debris.isEmpty()) {
            return left;
        }
        if (at == null) {
            say("debris without a place", "{} leaves no debris: it has no place now", ref);
            return left;
        }
        int most = SpaceConfig.DAMAGE_MAX_DEBRIS.get();
        int count = most > 0 ? Math.min(most, debris.size()) : debris.size();
        if (count < debris.size()) {
            say("damage.maxDebris", "{} debris of {} are left out, damage.maxDebris is {}", debris.size() - count, ref, most);
        }
        for (Debris one : debris.subList(0, count)) {
            Id type = one.objectType();
            if (types.objectTypes.get(type).isEmpty()) {
                say("the debris " + type, "no mod declares the object type {}: this debris of {} is left out", type, ref);
                continue;
            }
            try {
                SpacePos place = at.position().plus(at.orientation().rotate(one.offset()));
                Vec3d velocity = at.velocity().plus(at.orientation().rotate(one.velocity()));
                left.add(space.objects().spawn(type, launches().route(new Launches.From(place, now(), now()), velocity),
                        one.data(), one.lifetime() == 0 ? Double.POSITIVE_INFINITY : one.lifetime()).id());
            } catch (SpaceRefusedException e) {
                EriniumSpace.LOGGER.debug("A debris of {} is refused: {}", ref, e.getMessage());
            } catch (RuntimeException e) {
                // Rien n'en est encore écrit : poser un objet n'écrit qu'à la fin.
                say("the debris " + type, "a debris of {} of the type {} cannot be made: it is left out", ref, type, e);
            }
        }
        return left;
    }
}
