package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.internal.Throttle;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * De quoi les choses sont faites : ce que dit leur type, changé par les règles des mods, et gardé tant que la chose ne
 * change pas. Fil du serveur seulement.
 *
 * <p>Le même code de mod répond ici pour des milliers de choses : s'il lève, le journal le dit une fois par minute, et
 * la chose garde ce qu'on savait d'elle sans lui.
 */
final class Profiles {
    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final List<Rule> rules = ordered(types.physicalProfiles.all());
    private final Map<Ref, Known> known = new HashMap<>();
    /** Les profils en cours de lecture ; {@code true} : la chose a changé pendant ce temps. */
    private final Map<Ref, Boolean> reading = new HashMap<>();
    /** Par question posée à un mod, quand sa panne a été dite. */
    private final Map<String, Throttle> failures = new HashMap<>();

    Profiles(SpaceServer space) {
        this.space = space;
    }

    /** Une règle, avec la place et le nom qu'elle a donnés une fois pour toutes. */
    private record Rule(int priority, Id id, PhysicalProfileRule rule) {
    }

    /** Les règles dans leur ordre ; celle qui ne sait pas dire sa place ou son nom est laissée de côté. */
    private static List<Rule> ordered(Collection<PhysicalProfileRule> declared) {
        List<Rule> rules = new ArrayList<>();
        for (PhysicalProfileRule rule : declared) {
            try {
                rules.add(new Rule(rule.priority(), Objects.requireNonNull(rule.id(), "id"), rule));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("The physical profile rule {} cannot say its place: it is left aside",
                        rule.getClass().getName(), e);
            }
        }
        rules.sort(Comparator.comparingInt(Rule::priority).thenComparing(Rule::id));
        return List.copyOf(rules);
    }

    /** Ce qu'on garde d'une chose tant qu'elle ne change pas. */
    static final class Known {
        /** Son type, {@code null} pour un astre. */
        @Nullable
        final Id type;
        final PhysicalProfile profile;
        /** Le rayon que donne le type, forme ou pas : les recherches d'objets et de zones partent de lui. */
        final double typeRadius;
        /** Sa forme, jamais nulle : à défaut la boule de son type, au pire un point. */
        SpaceShape shape;
        /** Le rayon de cette forme, demandé une seule fois. */
        double radius;
        /** Ce même rayon quand la forme est une boule centrée, indéfini sinon. */
        double ball;
        /** Le véhicule pour lequel tout cela a été lu : un pas de vol ne le fait pas relire. */
        @Nullable
        private FleetVessel vessel;

        private Known(@Nullable Id type, PhysicalProfile profile, double typeRadius) {
            this.type = type;
            this.profile = profile;
            this.typeRadius = typeRadius;
            undress();
        }

        /** Le rayon que l'index doit tenir : celui de la forme et celui du type. */
        double reach() {
            return Math.max(typeRadius, radius);
        }

        private void undress() {
            shape = SpaceShapes.sphere(typeRadius);
            radius = typeRadius;
            ball = typeRadius;
        }

        /** @throws RuntimeException si cette forme ne peut pas servir ; rien n'est alors changé */
        private void dress(SpaceShape worn, boolean ballOnly) {
            double reach = worn.radius();
            List<SpaceShape.Part> parts = worn.parts();
            if (!(reach >= 0) || parts.isEmpty()) {
                throw new IllegalArgumentException("a shape needs a radius from zero and at least one part");
            }
            double centred = parts.size() == 1 ? centred(parts.get(0)) : Double.NaN;
            if (ballOnly && Double.isNaN(centred)) {
                throw new IllegalArgumentException("a body is always a ball around its centre");
            }
            shape = worn;
            radius = Double.isNaN(centred) ? reach : centred;
            ball = centred;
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
    }

    // Ce qui change

    /** Cette chose a été créée, changée ou retirée. */
    void changed(Ref ref, boolean gone) {
        reading.computeIfPresent(ref, (same, changed) -> true);
        // Un véhicule qui n'a fait que voler garde le sien : voir known.
        if (gone || !ref.kind().equals(Ref.VESSEL)) {
            known.remove(ref);
        }
    }

    /** Le profil de cette chose est à redemander, sans qu'elle ait changé. */
    void refresh(Ref ref) {
        known.remove(ref);
    }

    /** L'univers a changé : ce qu'on est en train de lire ne vaut que pour cette fois. */
    void universeChanged() {
        reading.replaceAll((ref, changed) -> true);
    }

    void forget() {
        universeChanged();
        known.clear();
    }

    // Ce qu'on en sait

    /** Cette chose et son profil, {@code null} si elle n'existe pas. */
    @Nullable
    Known known(Ref ref) {
        Known before = known.get(ref);
        FleetVessel vessel = null;
        if (ref.kind().equals(Ref.VESSEL)) {
            vessel = Places.uuid(ref).flatMap(id -> space.vessels().record(id)).orElse(null);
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
            return new Known(null, PhysicalProfile.NONE, 0);
        }
        reading.put(ref, false);
        try {
            Known read = read(ref);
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

    @Nullable
    private Known read(Ref ref) {
        PhysicalProfile profile = own(ref);
        if (profile == null) {
            return null;
        }
        for (Rule rule : rules) {
            PhysicalProfile current = profile;
            profile = ask("the physical profile rule " + rule.id(), ref, current, () -> rule.rule().profile(ref, current));
        }
        return thing(ref, profile);
    }

    /** Ce que dit le type de cette chose, {@code null} si elle n'existe pas ; son mod absent, elle ne dit rien. */
    @Nullable
    private PhysicalProfile own(Ref ref) {
        if (ref.kind().equals(Ref.BODY)) {
            return Places.id(ref).flatMap(space.universe().universe()::body).isPresent() ? PhysicalProfile.NONE : null;
        }
        UUID id = Places.uuid(ref).orElse(null);
        if (id == null) {
            return null;
        }
        if (ref.kind().equals(Ref.VESSEL)) {
            return space.vessels().get(id).map(vessel -> physics(ref, vessel.type(),
                    types.vesselTypes.get(vessel.type()), type -> type.physics(vessel))).orElse(null);
        }
        if (ref.kind().equals(Ref.OBJECT)) {
            return space.objects().get(id).map(object -> physics(ref, object.type(),
                    types.objectTypes.get(object.type()), type -> type.physics(object))).orElse(null);
        }
        if (ref.kind().equals(Ref.REGION)) {
            return space.regions().get(id).map(region -> physics(ref, region.type(),
                    types.regionTypes.get(region.type()), type -> type.physics(region))).orElse(null);
        }
        if (ref.kind().equals(Ref.ZONE)) {
            return space.zones().get(id).map(zone -> physics(ref, zone.type(),
                    types.zoneTypes.get(zone.type()), type -> type.physics(zone))).orElse(null);
        }
        return null;
    }

    private <T> PhysicalProfile physics(Ref ref, Id name, Optional<T> type, Function<T, PhysicalProfile> question) {
        return type.map(found -> ask("the physics of " + name, ref, PhysicalProfile.NONE, () -> question.apply(found)))
                .orElse(PhysicalProfile.NONE);
    }

    /** Une chose avec ce profil, sa forme vérifiée. */
    @Nullable
    private Known thing(Ref ref, PhysicalProfile profile) {
        Id type = null;
        double radius = 0;
        boolean body = ref.kind().equals(Ref.BODY);
        if (body) {
            Body found = Places.id(ref).flatMap(space.universe().universe()::body).orElse(null);
            if (found == null) {
                return null;
            }
            radius = found.radius();
        } else {
            UUID id = Places.uuid(ref).orElse(null);
            if (id == null) {
                return null;
            }
            if (ref.kind().equals(Ref.VESSEL)) {
                type = space.vessels().record(id).map(FleetVessel::type).orElse(null);
            } else if (ref.kind().equals(Ref.OBJECT)) {
                type = space.objects().record(id).map(object -> object.type()).orElse(null);
                radius = ask("the radius of " + type, ref, 0.0, () -> space.objects().radius(id));
            } else if (ref.kind().equals(Ref.REGION)) {
                type = space.regions().record(id).map(region -> region.type()).orElse(null);
            } else if (ref.kind().equals(Ref.ZONE)) {
                type = space.zones().record(id).map(zone -> zone.type()).orElse(null);
                radius = ask("the size of a zone of " + type, ref, 0.0, () -> space.zones().radius(id));
            }
            if (type == null) {
                return null;
            }
        }
        Known thing = new Known(type, profile, radius >= 0 ? radius : 0);
        profile.shape().ifPresent(shape -> {
            try {
                thing.dress(shape, body);
            } catch (RuntimeException e) {
                distrust(ref, thing, e);
            }
        });
        return thing;
    }

    /** Une forme qui a levé, à sa lecture ou pendant une mesure, ne sert plus jusqu'à ce que la chose change. */
    void distrust(Ref ref, Known thing, RuntimeException cause) {
        thing.undress();
        failed("the shape of " + (thing.type == null ? "a body" : thing.type), ref, cause);
    }

    /** Une question au code d'un mod, posée pour chaque chose. */
    private <T> T ask(String what, Ref ref, T otherwise, Supplier<T> question) {
        try {
            T answer = question.get();
            return answer == null ? otherwise : answer;
        } catch (RuntimeException e) {
            failed(what, ref, e);
            return otherwise;
        }
    }

    private void failed(String what, Ref ref, RuntimeException cause) {
        if (failures.computeIfAbsent(what, same -> new Throttle(60_000)).pass(System.currentTimeMillis())) {
            EriniumSpace.LOGGER.error("Space: {} failed for {}, which does without (said once a minute, whatever the "
                    + "number of things)", what, ref, cause);
        }
    }
}
