package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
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
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * Ce qui relie l'index de l'espace aux vraies choses du jeu : où elles sont, de quoi elles sont faites, et ce qui a
 * changé. Fil du serveur seulement.
 *
 * <p>Les registres disent chaque écriture, lot abandonné compris ; l'index redemande alors la chose avant la recherche
 * suivante. Un engin en vol passe par là à chaque mouvement. Un corps qui n'est pas celui du moteur, lui, peut bouger
 * sans que rien ne l'écrive : il est redemandé avant chaque recherche.
 */
final class IndexFeeder implements LiveIndex.Source {
    /** Un tick, en secondes réelles. */
    private static final double TICK = 0.05;

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final MotionCache laws;
    private final Map<Ref, Known> known = new HashMap<>();
    /** Les astres dont on sait déjà s'ils tournent sur eux-mêmes. */
    private final Map<Id, Boolean> steady = new HashMap<>();
    /** Ce qui suit la loi d'un mod : elle peut regarder l'univers comme elle veut. */
    private final Set<Ref> foreign = new HashSet<>();
    /** Les profils en cours de lecture ; {@code true} : la chose a changé pendant ce temps. */
    private final Map<Ref, Boolean> reading = new HashMap<>();
    /** Les formes déjà signalées. */
    private final Set<Ref> refused = new HashSet<>();
    private LiveIndex index;
    /** Le moteur demande où sont les choses et de quoi elles sont faites : personne ne cherche pendant ce temps. */
    private int asking;

    IndexFeeder(SpaceServer space, MotionCache laws) {
        this.space = space;
        this.laws = laws;
        this.index = new LiveIndex(chosen(), this);
    }

    /** Ce qu'on garde d'une chose tant qu'elle ne change pas. */
    static final class Known {
        /** Son type, {@code null} pour un astre. */
        @Nullable
        final Id type;
        final PhysicalProfile profile;
        /** Sa forme, jamais nulle : à défaut une boule, au pire un point. */
        SpaceShape shape;
        /** Le rayon de cette forme quand elle est une boule centrée, indéfini sinon. */
        double ball;
        /** Le rayon que donne le type, forme ou pas : les recherches d'objets et de zones partent de lui. */
        final double typeRadius;
        /** Le rayon que l'index doit tenir : celui de la forme et celui du type. */
        private final double reach;
        /** Le véhicule pour lequel tout cela a été lu : un pas de vol ne le fait pas relire. */
        @Nullable
        private FleetVessel vessel;
        /** Sa place quand le moteur la calcule lui-même : celle d'un astre, d'un arrêt en orbite. */
        @Nullable
        private Anchor anchor;

        private Known(@Nullable Id type, PhysicalProfile profile, SpaceShape shape, double ball, double typeRadius) {
            this.type = type;
            this.profile = profile;
            this.shape = shape;
            this.ball = ball;
            this.typeRadius = typeRadius;
            this.reach = Math.max(typeRadius, Double.isNaN(ball) ? shape.radius() : ball);
        }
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
        reading.computeIfPresent(ref, (same, changed) -> true);
        if (gone) {
            known.remove(ref);
            laws.forget(ref);
            refused.remove(ref);
            foreign.remove(ref);
        } else if (!ref.kind().equals(Ref.VESSEL)) {
            known.remove(ref);
        }
        index.changed(ref);
    }

    /** Le profil de cette chose est à redemander, sans qu'elle ait changé. */
    void refresh(Ref ref) {
        if (exists(ref)) {
            known.remove(ref);
            refused.remove(ref);
            changed(ref, false);
        }
    }

    /**
     * L'univers n'est plus le même : les astres touchés sont redemandés, et ce qui dépend d'eux autrement que par leur
     * place, que l'index demande à chaque recherche.
     */
    void universeChanged(Universes.Changes changes) {
        reading.replaceAll((ref, changed) -> true);
        changes.removed().forEach(ref -> bodyChanged(ref, true));
        changes.changed().forEach(ref -> bodyChanged(ref, false));
        changes.added().forEach(ref -> bodyChanged(ref, false));
        if (turnsOtherwise()) {
            forget();
            return;
        }
        // Un arrêt en orbite suit le rayon de l'astre, la loi d'un mod ce qu'elle veut.
        known.forEach((ref, thing) -> {
            if (thing.vessel != null && thing.anchor != null) {
                thing.anchor = null;
                index.changed(ref);
            }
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
        reading.replaceAll((ref, changed) -> true);
        known.clear();
        steady.clear();
        foreign.clear();
        laws.clear();
        index.forget();
    }

    // L'index

    int size() {
        return index.size();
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

    /** Combien de secondes d'univers vaut une place rangée : un tick de plus que l'entretien n'en met à y revenir. */
    private double window() {
        int ticks = SpaceConfig.SPATIAL_REFRESH_TICKS.get();
        return ticks == 0 ? 0 : (ticks + 1.0) * TICK * space.simulation().clock().rate();
    }

    /** L'entretien d'un tick. */
    void tick() {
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

    private SpatialIndex.Frames frames() {
        if (busy()) {
            throw new IllegalStateException("space cannot be searched from here: the engine is asking where things are "
                    + "and what they are made of");
        }
        if (space.vessels().anySelfPlaced()) {
            index.stir();
        }
        MotionContext context = space.places().context(now());
        return context::poseOf;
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
        try {
            Known thing = known(ref);
            return thing == null ? Optional.empty() : place(ref, thing);
        } catch (RuntimeException e) {
            problem(ref + " cannot be sorted and will not be found", e);
            return Optional.empty();
        }
    }

    private Optional<LiveIndex.Place> place(Ref ref, Known thing) {
        double radius = thing.reach;
        if (!ref.kind().equals(Ref.VESSEL)) {
            Anchor anchor = thing.anchor != null ? thing.anchor : anchorOf(ref);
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
            if (thing.anchor == null && type instanceof EngineTypes.Lasting lasting) {
                thing.anchor = lasting.anchor(parked.at().key()).orElse(null);
            }
            if (thing.anchor != null) {
                return hung(ref, thing.anchor, radius);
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

    @Nullable
    private Anchor anchorOf(Ref ref) {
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
        Optional<Id> next = parse(frame.key());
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

    private static Optional<Id> parse(String key) {
        try {
            return Optional.of(Id.parse(key));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    // De quoi elles sont faites

    /** Cette chose et son profil, {@code null} si elle n'existe pas. */
    @Nullable
    Known known(Ref ref) {
        Known before = known.get(ref);
        FleetVessel vessel = null;
        if (ref.kind().equals(Ref.VESSEL)) {
            vessel = uuid(ref).flatMap(id -> space.vessels().record(id)).orElse(null);
            if (vessel == null) {
                return null;
            }
            if (before != null && before.vessel != vessel) {
                if (!onlyFlew(before.vessel, vessel)) {
                    before = null;
                } else {
                    before.vessel = vessel;
                }
            }
        }
        if (before != null) {
            return before;
        }
        // Quelqu'un demande, en répondant, ce qu'il est en train de dire.
        if (reading.containsKey(ref)) {
            return new Known(null, PhysicalProfile.NONE, SpaceShapes.sphere(0), 0, 0);
        }
        reading.put(ref, false);
        try {
            Known read = asking(() -> read(ref));
            if (read != null) {
                read.vessel = vessel;
                if (!reading.get(ref)) {
                    known.put(ref, read);
                }
            }
            return read;
        } finally {
            reading.remove(ref);
        }
    }

    /** Vrai si seul un mouvement de vol sépare ces deux états d'un véhicule. */
    private static boolean onlyFlew(FleetVessel before, FleetVessel now) {
        return before.state() instanceof VesselState.Flying && now.state() instanceof VesselState.Flying
                && before.type() == now.type() && before.owner() == now.owner() && before.name() == now.name()
                && before.data() == now.data() && before.embodiment() == now.embodiment()
                && before.crew().equals(now.crew()) && before.attachments().equals(now.attachments());
    }

    private static Optional<UUID> uuid(Ref ref) {
        try {
            return Optional.of(UUID.fromString(ref.key()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    @Nullable
    private Known read(Ref ref) {
        PhysicalProfile profile = own(ref);
        if (profile == null) {
            return null;
        }
        for (PhysicalProfileRule rule : rules()) {
            PhysicalProfile current = profile;
            profile = ModCalls.ask("physical profile rule " + rule.id() + " for " + ref, current,
                    () -> rule.profile(ref, current));
        }
        return thing(ref, profile);
    }

    boolean exists(Ref ref) {
        if (ref.kind().equals(Ref.BODY)) {
            return parse(ref.key()).flatMap(space.universe().universe()::body).isPresent();
        }
        UUID id = uuid(ref).orElse(null);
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

    private List<PhysicalProfileRule> rules() {
        if (types.physicalProfiles.all().isEmpty()) {
            return List.of();
        }
        List<PhysicalProfileRule> rules = new ArrayList<>(types.physicalProfiles.all());
        rules.sort(Comparator.comparingInt(PhysicalProfileRule::priority).thenComparing(PhysicalProfileRule::id));
        return rules;
    }

    /** Ce que dit le type de cette chose, {@code null} si elle n'existe pas ; son mod absent, elle ne dit rien. */
    @Nullable
    private PhysicalProfile own(Ref ref) {
        PhysicalProfile none = PhysicalProfile.NONE;
        if (ref.kind().equals(Ref.BODY)) {
            return parse(ref.key()).flatMap(space.universe().universe()::body).isPresent() ? none : null;
        }
        UUID id = uuid(ref).orElse(null);
        if (id == null) {
            return null;
        }
        if (ref.kind().equals(Ref.VESSEL)) {
            return space.vessels().get(id).map(vessel -> types.vesselTypes.get(vessel.type())
                    .map(type -> ModCalls.ask("physics of " + type.id(), none, () -> type.physics(vessel)))
                    .orElse(none)).orElse(null);
        }
        if (ref.kind().equals(Ref.OBJECT)) {
            return space.objects().get(id).map(object -> types.objectTypes.get(object.type())
                    .map(type -> ModCalls.ask("physics of " + type.id(), none, () -> type.physics(object)))
                    .orElse(none)).orElse(null);
        }
        if (ref.kind().equals(Ref.REGION)) {
            return space.regions().get(id).map(region -> types.regionTypes.get(region.type())
                    .map(type -> ModCalls.ask("physics of " + type.id(), none, () -> type.physics(region)))
                    .orElse(none)).orElse(null);
        }
        if (ref.kind().equals(Ref.ZONE)) {
            return space.zones().get(id).map(zone -> types.zoneTypes.get(zone.type())
                    .map(type -> ModCalls.ask("physics of " + type.id(), none, () -> type.physics(zone)))
                    .orElse(none)).orElse(null);
        }
        return null;
    }

    /** Une chose avec ce profil, sa forme vérifiée. */
    @Nullable
    private Known thing(Ref ref, PhysicalProfile profile) {
        Id type = null;
        double typeRadius = 0;
        Anchor anchor = null;
        boolean body = ref.kind().equals(Ref.BODY);
        if (body) {
            Body found = parse(ref.key()).flatMap(space.universe().universe()::body).orElse(null);
            if (found == null) {
                return null;
            }
            typeRadius = found.radius();
            anchor = new Anchor(found.parent().map(Ref::body).orElseGet(() -> Ref.system(found.system())),
                    found.motion());
        } else {
            UUID id = uuid(ref).orElse(null);
            if (id == null) {
                return null;
            }
            if (ref.kind().equals(Ref.VESSEL)) {
                type = space.vessels().record(id).map(FleetVessel::type).orElse(null);
            } else if (ref.kind().equals(Ref.OBJECT)) {
                type = space.objects().record(id).map(object -> object.type()).orElse(null);
                typeRadius = space.objects().radius(id);
            } else if (ref.kind().equals(Ref.REGION)) {
                type = space.regions().record(id).map(region -> region.type()).orElse(null);
            } else if (ref.kind().equals(Ref.ZONE)) {
                type = space.zones().record(id).map(zone -> zone.type()).orElse(null);
                typeRadius = space.zones().radius(id);
            }
            if (type == null) {
                return null;
            }
        }
        double plain = typeRadius >= 0 ? typeRadius : 0;
        SpaceShape shape = profile.shape().orElse(null);
        double ball = shape == null ? plain : ball(ref, shape, body);
        if (shape == null || ball < 0) {
            shape = SpaceShapes.sphere(plain);
            ball = plain;
        }
        Known thing = new Known(type, profile, shape, ball, plain);
        thing.anchor = anchor;
        return thing;
    }

    /** Le rayon d'une boule centrée, indéfini pour une autre forme, négatif si elle ne peut pas servir. */
    private double ball(Ref ref, SpaceShape shape, boolean ballOnly) {
        try {
            double radius = shape.radius();
            List<SpaceShape.Part> parts = shape.parts();
            if (!(radius >= 0) || parts.isEmpty()) {
                throw new IllegalArgumentException("a shape needs a radius from zero and at least one part");
            }
            double ball = parts.size() == 1 ? centred(parts.get(0)) : Double.NaN;
            if (ballOnly && Double.isNaN(ball)) {
                throw new IllegalArgumentException("a body is always a ball around its centre");
            }
            return ball;
        } catch (RuntimeException e) {
            refuse(ref, e);
            return -1;
        }
    }

    private static double centred(SpaceShape.Part part) {
        if (part.offset().length() != 0) {
            return Double.NaN;
        }
        for (int axis = 0; axis < 6; axis++) {
            double side = axis % 2 == 0 ? 1 : -1;
            Vec3d way = new Vec3d(axis / 2 == 0 ? side : 0, axis / 2 == 1 ? side : 0, axis / 2 == 2 ? side : 0);
            if (part.convex().support(way).length() != 0) {
                return Double.NaN;
            }
        }
        double margin = part.convex().margin();
        if (!(margin >= 0)) {
            throw new IllegalArgumentException("a margin must be zero or more: " + margin);
        }
        return margin;
    }

    /** Cette forme n'a pas pu servir : la chose garde la boule de son type, ce qui n'est dit qu'une fois. */
    void refuse(Ref ref, RuntimeException cause) {
        if (refused.add(ref)) {
            EriniumSpace.LOGGER.error("The shape of {} cannot be used: it stays a ball of the radius of its type", ref,
                    cause);
        }
    }

    /** Une forme qui a levé pendant une mesure ne sert plus, jusqu'à ce que la chose change. */
    void distrust(Ref ref, Known thing, RuntimeException cause) {
        refuse(ref, cause);
        thing.shape = SpaceShapes.sphere(thing.typeRadius);
        thing.ball = thing.typeRadius;
    }
}
