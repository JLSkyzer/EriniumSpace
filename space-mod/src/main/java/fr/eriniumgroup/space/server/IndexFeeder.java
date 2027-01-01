package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.core.spatialindex.LinearIndex;
import fr.eriniumgroup.space.core.spatialindex.LiveIndex;
import fr.eriniumgroup.space.core.universe.MotionCache;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * Ce qui relie l'index de l'espace aux vraies choses du jeu : où elles sont, de quoi elles sont faites, et ce qui a
 * changé. Fil du serveur seulement.
 *
 * <p>Les registres disent chaque écriture, lot abandonné compris ; l'index redemande alors la chose avant la recherche
 * suivante. Un engin en vol passe par là à chaque mouvement. Un corps qui n'est pas celui du moteur, lui, peut bouger
 * sans que rien ne l'écrive : il est redemandé avant chaque recherche. Une loi ne dit qu'une place par instant, sauf si
 * elle suit un tel corps : celle dont on ignore la vitesse est redemandée à chaque tick où l'on cherche, même quand le
 * temps de l'univers est arrêté.
 */
final class IndexFeeder implements LiveIndex.Source {
    /** Un tick, en secondes réelles. */
    private static final double TICK = 0.05;

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final MotionCache laws;
    private final Profiles profiles;
    /** La place de ce que le moteur calcule lui-même : celle d'un astre, d'un arrêt en orbite. */
    private final Map<Ref, Anchor> own = new HashMap<>();
    /** Les astres dont on sait déjà s'ils tournent sur eux-mêmes. */
    private final Map<Id, Boolean> steady = new HashMap<>();
    /** Ce qui suit la loi d'un mod : elle peut regarder l'univers comme elle veut. */
    private final Set<Ref> foreign = new HashSet<>();
    private LiveIndex index;
    /** Le moteur demande où sont les choses et de quoi elles sont faites : personne ne cherche pendant ce temps. */
    private int asking;
    private long work;

    /** @param millis une heure réelle qui ne recule pas, en millisecondes */
    IndexFeeder(SpaceServer space, MotionCache laws, LongSupplier millis) {
        this.space = space;
        this.laws = laws;
        types.failures.restart(millis);
        this.profiles = new Profiles(space, millis);
        this.index = new LiveIndex(chosen(), this);
    }

    private SpatialIndex chosen() {
        String wanted = SpaceConfig.SPATIAL_INDEX.get();
        SpatialIndexFactory factory = null;
        try {
            factory = types.spatialIndexes.get(Id.parse(wanted)).orElse(null);
        } catch (IllegalArgumentException e) {
            EriniumSpace.LOGGER.debug("spatial.index is not an identifier", e);
        }
        if (factory == null) {
            EriniumSpace.LOGGER.error("Space: no spatial index is named \"{}\" (spatial.index), {} is used", wanted,
                    SpatialIndexFactory.LINEAR);
            return new LinearIndex();
        }
        SpatialIndexFactory found = factory;
        return ModCalls.ask("spatial index " + wanted, new LinearIndex(), found::create);
    }

    // Ce qui change

    /** Cette chose a été créée, changée ou retirée. */
    void changed(Ref ref, boolean gone) {
        profiles.changed(ref, gone);
        own.remove(ref);
        if (gone) {
            laws.forget(ref);
            foreign.remove(ref);
        }
        index.changed(ref);
        Collisions collisions = space.collisions();
        if (collisions != null) {
            collisions.changed(ref, gone);
        }
        IntegrityServiceImpl integrity = space.integrity();
        if (integrity != null && !gone && integrity.damaged(ref) && profiles.toRead(ref)) {
            integrity.profileChanged(ref);
        }
    }

    /** Un mod a placé lui-même cette chose, sans rien en dire. */
    void moved(Ref ref) {
        if (index.filled()) {
            index.mayHaveMoved(ref);
        }
    }

    /** Le profil de cette chose est à redemander, sans qu'elle ait changé. */
    void refresh(Ref ref) {
        if (exists(ref)) {
            profiles.refresh(ref);
            changed(ref, false);
        }
    }

    /**
     * L'univers n'est plus le même : les astres touchés sont redemandés, et ce qui dépend d'eux autrement que par leur
     * place, que l'index demande à chaque recherche.
     */
    void universeChanged(Universes.Changes changes) {
        profiles.universeChanged();
        changes.removed().forEach(ref -> bodyChanged(ref, true));
        changes.changed().forEach(ref -> bodyChanged(ref, false));
        changes.added().forEach(ref -> bodyChanged(ref, false));
        if (turnsOtherwise()) {
            forget();
            return;
        }
        // Un arrêt en orbite suit le rayon de l'astre, la loi d'un mod ce qu'elle veut.
        own.keySet().removeIf(ref -> {
            boolean moored = ref.kind().equals(Ref.VESSEL);
            if (moored) {
                index.changed(ref);
            }
            return moored;
        });
        foreign.forEach(index::changed);
        // Ce qui attendait un astre pour avoir une place.
        index.stir();
    }

    private void bodyChanged(Ref ref, boolean gone) {
        if (ref.kind().equals(Ref.BODY)) {
            changed(ref, gone);
        }
    }

    /**
     * Vrai si un astre s'est mis à tourner sur lui-même, ou a cessé : tout ce qu'il porte est alors rangé de travers. Un
     * astre retiré garde sa réponse, au cas où il reviendrait autrement.
     */
    private boolean turnsOtherwise() {
        Map<Id, Boolean> before = Map.copyOf(steady);
        steady.clear();
        for (Map.Entry<Id, Boolean> body : before.entrySet()) {
            if (space.universe().universe().body(body.getKey()).isEmpty()) {
                steady.put(body.getKey(), body.getValue());
            } else if (steady(Ref.body(body.getKey())) != body.getValue()) {
                return true;
            }
        }
        return false;
    }

    /** Tout est à redemander : univers rétabli, data packs relus. */
    void forget() {
        Collisions collisions = space.collisions();
        if (collisions != null) {
            collisions.catchUp();
        }
        profiles.forget(this::exists);
        IntegrityServiceImpl integrity = space.integrity();
        if (integrity != null) {
            integrity.profilesChanged();
        }
        own.clear();
        steady.clear();
        foreign.clear();
        laws.clear();
        index.forget();
        if (collisions != null) {
            collisions.forget();
        }
    }

    // L'index

    int size() {
        return index.size();
    }

    /** Vrai si cette réponse, qui vient d'être rendue, est déjà tout ce qu'il y a dans l'univers. */
    boolean whole(List<Ref> found) {
        return index.whole(found);
    }

    /** Vrai si quelqu'un a déjà cherché : faux, la prochaine recherche range tout l'univers. */
    boolean awake() {
        return index.filled();
    }

    /** Ce qui a été demandé depuis le démarrage : des places à ranger, des repères et des choses à mesurer. */
    long work() {
        return work;
    }

    /** Cette recherche mesure tant de choses. */
    void measuring(int things) {
        work += things;
    }

    /** Vrai pendant que le moteur demande où sont les choses : ce qui n'a pas besoin de l'index s'en passe alors. */
    boolean busy() {
        return asking > 0;
    }

    /** Une question à du code qui ne doit pas chercher : tant qu'elle dure, l'index n'est pas en état de répondre. */
    <T> T asking(Supplier<T> question) {
        asking++;
        try {
            return question.get();
        } finally {
            asking--;
        }
    }

    private double now() {
        return space.simulation().clock().time();
    }

    /**
     * Combien de secondes d'univers vaut une place rangée : un tick de plus que l'entretien n'en met à y revenir, ou ce
     * dont ceux qui guettent les chocs ont à regarder en arrière.
     */
    private double window() {
        int ticks = SpaceConfig.SPATIAL_REFRESH_TICKS.get();
        double kept = ticks == 0 ? 0 : (ticks + 1.0) * TICK * space.simulation().clock().rate();
        Collisions collisions = space.collisions();
        return collisions == null ? kept : Math.max(kept, collisions.window());
    }

    /** Un tick du serveur est passé : ce qui a échoué il y a une minute est repris, et l'index entretenu. */
    void tick() {
        profiles.retry(ref -> {
            index.changed(ref);
            space.collisions().changed(ref, false);
            space.integrity().profileChanged(ref);
        });
        asking(() -> {
            index.tick(now(), window(), SpaceConfig.SPATIAL_REFRESH_TICKS.get());
            return null;
        });
    }

    /** Ce qui peut toucher une boule, maintenant. */
    List<Ref> near(SpacePos centre, double radius) {
        SpatialIndex.Frames frames = frames();
        return asking(() -> index.near(centre, radius, now(), window(), frames));
    }

    /** Ce qui peut toucher une boule qui va en ligne droite, maintenant. */
    List<Ref> along(SpacePos from, Vec3d motion, double radius) {
        SpatialIndex.Frames frames = frames();
        return asking(() -> index.along(from, motion, radius, now(), window(), frames));
    }

    /**
     * Ce qui a pu toucher une boule depuis que le plus en retard de ceux qui guettent a regardé.
     *
     * @param context où sont les repères maintenant
     * @param asked   reçoit chaque repère que l'index regarde
     */
    List<Ref> near(SpacePos centre, double radius, MotionContext context, Consumer<Ref> asked) {
        allowed();
        return asking(() -> index.near(centre, radius, now(), window(), frame -> {
            work++;
            asked.accept(frame);
            return context.poseOf(frame);
        }));
    }

    private void allowed() {
        if (busy()) {
            throw new IllegalStateException("space cannot be searched from here: the engine is asking where things are "
                    + "and what they are made of");
        }
    }

    private SpatialIndex.Frames frames() {
        allowed();
        if (index.filled()) {
            space.vessels().selfPlaced(index::mayHaveMoved);
        }
        MotionContext context = space.places().context(now());
        return frame -> {
            work++;
            return context.poseOf(frame);
        };
    }

    // Où sont les choses

    @Override
    public Collection<Ref> all() {
        List<Ref> all = new ArrayList<>();
        space.universe().universe().bodies().forEach(body -> all.add(Ref.body(body.id())));
        space.vessels().records().forEach(vessel -> all.add(Ref.vessel(vessel.id())));
        space.objects().records().forEach(object -> all.add(Ref.object(object.id())));
        space.regions().records().forEach(region -> all.add(Ref.region(region.id())));
        space.zones().anchored().forEach(zone -> all.add(Ref.zone(zone)));
        return all;
    }

    @Override
    public void problem(String what, @Nullable RuntimeException cause) {
        EriniumSpace.LOGGER.error("Space searches: {}", what, cause);
    }

    @Override
    public Optional<LiveIndex.Place> place(Ref ref) {
        work++;
        Profiles.Known thing = known(ref);
        return thing == null ? Optional.empty() : place(ref, thing.reach()).map(place -> trailing(ref, place));
    }

    /**
     * La même place, élargie du chemin que cette chose vient de faire si rien ne dit à quelle vitesse : qui guette les
     * chocs cherche ce qui était là il y a un moment.
     */
    private LiveIndex.Place trailing(Ref ref, LiveIndex.Place place) {
        Collisions collisions = space.collisions();
        if (place.frame() == null || collisions == null) {
            return place;
        }
        boolean told = place.speed() < Double.POSITIVE_INFINITY && !collisions.glided(ref) && !(ref.kind()
                .equals(Ref.VESSEL) && Places.uuid(ref).flatMap(id -> space.vessels().record(id)).map(FleetVessel::state)
                        .filter(state -> state instanceof VesselState.Flying || state instanceof VesselState.Driven)
                        .isPresent());
        if (told) {
            return place;
        }
        double trail = collisions.trail(ref, place.frame(), place.local());
        return trail == 0 ? place
                : new LiveIndex.Place(place.frame(), place.local(), place.radius() + trail, place.speed());
    }

    private Optional<LiveIndex.Place> place(Ref ref, double radius) {
        if (!ref.kind().equals(Ref.VESSEL)) {
            Anchor anchor = anchorOf(ref);
            return anchor == null ? Optional.empty() : hung(ref, anchor, radius);
        }
        UUID id = UUID.fromString(ref.key());
        FleetVessel vessel = space.vessels().record(id).orElse(null);
        if (vessel == null) {
            return Optional.empty();
        }
        VesselState state = vessel.state();
        if (state instanceof VesselState.Flying flying) {
            return Optional.of(new LiveIndex.Place(flying.around(), flying.offset(), radius, 0));
        }
        if (space.vessels().selfPlaced(id)) {
            return Optional.of(here(ref, radius));
        }
        if (state instanceof VesselState.Free free) {
            return hung(ref, free.anchor(), radius);
        }
        if (state instanceof VesselState.Custom custom) {
            return hung(ref, custom.anchor(), radius);
        }
        if (state instanceof VesselState.Landed landed) {
            return Optional.of(new LiveIndex.Place(Ref.body(landed.body()), Vec3d.ZERO, radius, 0));
        }
        if (state instanceof VesselState.Driven driven) {
            return Optional.of(fixed(driven.pose().position(), radius, 0));
        }
        if (state instanceof VesselState.Parked parked && !vessel.unreadable(parked.at())) {
            // Les lieux du moteur ne changent pas avec le temps ; ceux d'un mod peuvent répondre autre chose demain.
            DestinationType type = types.destinationTypes.get(parked.at().type()).orElse(null);
            Anchor stop = !(type instanceof EngineTypes.Lasting lasting) ? null
                    : own.computeIfAbsent(ref, same -> lasting.anchor(parked.at().key()).orElse(null));
            if (stop != null) {
                return hung(ref, stop, radius);
            }
        }
        return Optional.of(here(ref, radius));
    }

    /** Là où elle est à cet instant, sans rien savoir de la suite. */
    private LiveIndex.Place here(Ref ref, double radius) {
        return space.places().context(now()).poseOf(ref)
                .map(pose -> fixed(pose.position(), radius, Double.POSITIVE_INFINITY)).orElse(LiveIndex.Place.NOWHERE);
    }

    private static LiveIndex.Place fixed(SpacePos at, double radius, double speed) {
        return new LiveIndex.Place(Ref.system(at.system()), Sweep.between(SpacePos.origin(at.system()), at), radius,
                speed);
    }

    /** Ce qui suit une loi autour d'un repère ; vide si cette loi n'est pas lisible. */
    private Optional<LiveIndex.Place> hung(Ref ref, Anchor anchor, double radius) {
        if (types.motions().neverTurns(anchor.motion().type())) {
            foreign.remove(ref);
        } else {
            foreign.add(ref);
        }
        return laws.span(ref, anchor, steady(anchor.around()), space.places().context(now()))
                .map(span -> span.local() == null ? LiveIndex.Place.NOWHERE
                        : new LiveIndex.Place(anchor.around(), span.local(), radius + span.reach(), span.speed()));
    }

    /** {@return l'ancrage d'un astre, d'un objet, d'une région ou d'une zone, {@code null} s'il n'en a pas} */
    @Nullable
    Anchor anchorOf(Ref ref) {
        if (ref.kind().equals(Ref.BODY)) {
            return own.computeIfAbsent(ref, same -> Places.id(ref).flatMap(space.universe().universe()::body)
                    .map(body -> new Anchor(body.parent().map(Ref::body).orElseGet(() -> Ref.system(body.system())),
                            body.motion())).orElse(null));
        }
        UUID id = UUID.fromString(ref.key());
        if (ref.kind().equals(Ref.OBJECT)) {
            return space.objects().record(id).map(object -> object.anchor()).orElse(null);
        }
        if (ref.kind().equals(Ref.REGION)) {
            return space.regions().record(id).flatMap(region -> region.anchorIfAny()).orElse(null);
        }
        return space.zones().anchor(id).orElse(null);
    }

    /** Vrai pour un repère qui ne tourne jamais : un système, ou un astre que seules les lois du moteur portent. */
    private boolean steady(Ref frame) {
        if (frame.kind().equals(Ref.SYSTEM)) {
            return true;
        }
        if (!frame.kind().equals(Ref.BODY)) {
            return false;
        }
        Universe universe = space.universe().universe();
        List<Id> chain = new ArrayList<>();
        boolean answer = true;
        Optional<Id> next = Places.id(frame);
        while (next.isPresent() && answer && !chain.contains(next.get())) {
            Boolean before = steady.get(next.get());
            if (before != null) {
                answer = before;
                break;
            }
            Body body = universe.body(next.get()).orElse(null);
            if (body == null) {
                // Pas encore là : rien n'est retenu.
                return false;
            }
            chain.add(body.id());
            answer = types.motions().neverTurns(body.motion().type());
            next = body.parent();
        }
        boolean found = answer;
        chain.forEach(id -> steady.put(id, found));
        return answer;
    }

    // De quoi elles sont faites

    Profiles profiles() {
        return profiles;
    }

    /** Cette chose et son profil, {@code null} si elle n'existe pas. */
    @Nullable
    Profiles.Known known(Ref ref) {
        return asking(() -> profiles.known(ref));
    }

    boolean exists(Ref ref) {
        if (ref.kind().equals(Ref.BODY)) {
            return Places.id(ref).flatMap(space.universe().universe()::body).isPresent();
        }
        UUID id = Places.uuid(ref).orElse(null);
        if (id == null) {
            return false;
        }
        if (ref.kind().equals(Ref.VESSEL)) {
            return space.vessels().record(id).isPresent();
        }
        if (ref.kind().equals(Ref.OBJECT)) {
            return space.objects().record(id).isPresent();
        }
        if (ref.kind().equals(Ref.REGION)) {
            return space.regions().record(id).isPresent();
        }
        return ref.kind().equals(Ref.ZONE) && space.zones().record(id).isPresent();
    }
}
