package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * De quoi les choses sont faites : ce que dit leur type, changé par les règles des mods, et gardé tant que la chose ne
 * change pas. Fil du serveur seulement.
 *
 * <p>Le même code de mod répond ici pour des milliers de choses : s'il lève, le journal le dit une fois par minute. La
 * chose garde alors ce que son type disait d'elle, sa taille ou sa forme d'avant, si elle en avait ; une règle qui lève
 * ne change rien. La question est reposée une minute plus tard, sans attendre que la chose change.
 */
final class Profiles {
    /** Ce qu'attend une question restée sans réponse avant d'être reposée, en millisecondes. */
    private static final long PACE = RepeatedFailures.PACE;
    /** En combien de ticks les reposer toutes : un mod qui lève pour dix mille choses n'en fige pas un. */
    private static final int SPREAD = 200;

    private final SpaceServer space;
    private final LongSupplier millis;
    private final Registrations types = EriniumSpace.registrations();
    private final List<Rule> rules = ordered(types.physicalProfiles.all());
    private final Map<Ref, Known> known = new HashMap<>();
    /** Les profils en cours de lecture ; {@code true} : la chose a changé pendant ce temps. */
    private final Map<Ref, Boolean> reading = new HashMap<>();
    /** Ce dont une question est restée sans réponse et l'heure de la reposer, de la plus proche à la plus lointaine. */
    private final Map<Ref, Long> unanswered = new LinkedHashMap<>();
    /** Combien en reposer par tick tant que dure la vague en cours ; zéro : aucune ne dure. */
    private int share;

    /** @param millis une heure réelle qui ne recule pas, en millisecondes */
    Profiles(SpaceServer space, LongSupplier millis) {
        this.space = space;
        this.millis = millis;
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
        /** Ce que son type dit d'elle, avant les règles. */
        private final PhysicalProfile own;
        final PhysicalProfile profile;
        /** Le rayon que donne le type, forme ou pas : les recherches d'objets et de zones partent de lui. */
        final double typeRadius;
        /** Sa forme, jamais nulle : à défaut la boule de son type, au pire un point. */
        SpaceShape shape;
        /** Le rayon de cette forme, demandé une seule fois. */
        double radius;
        /** Ce même rayon quand la forme est une boule centrée, indéfini sinon. */
        double ball;
        /** Vrai si cette forme est celle d'un profil, et non la boule de son type. */
        private boolean dressed;
        /** Le véhicule pour lequel tout cela a été lu : un pas de vol ne le fait pas relire. */
        @Nullable
        private FleetVessel vessel;
        /** À relire : ne sert plus qu'à répondre pour un mod qui n'y arrive pas. */
        private boolean stale;

        private Known(@Nullable Id type, PhysicalProfile own, PhysicalProfile profile, double typeRadius) {
            this.type = type;
            this.own = own;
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
            dressed = false;
        }

        /** Garde la forme qu'elle avait, si un profil lui en a donné une. */
        private void keep(Known last) {
            if (last.dressed) {
                shape = last.shape;
                radius = last.radius;
                ball = last.ball;
                dressed = true;
            }
        }

        /**
         * {@return si cette forme est prise} Un astre refuse pour de bon tout ce qui n'est pas une boule centrée.
         *
         * @throws RuntimeException si cette forme ne peut pas servir ; rien n'est alors changé
         */
        private boolean dress(SpaceShape worn, boolean ballOnly) {
            double reach = worn.radius();
            List<SpaceShape.Part> parts = worn.parts();
            if (!(reach >= 0) || parts.isEmpty()) {
                throw new IllegalArgumentException("a shape needs a radius from zero and at least one part");
            }
            double centred = parts.size() == 1 ? centred(parts.get(0)) : Double.NaN;
            if (ballOnly && Double.isNaN(centred)) {
                return false;
            }
            shape = worn;
            radius = Double.isNaN(centred) ? reach : centred;
            ball = centred;
            dressed = true;
            return true;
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
        if (gone) {
            known.remove(ref);
            unanswered.remove(ref);
        } else if (!ref.kind().equals(Ref.VESSEL)) {
            // Un véhicule qui n'a fait que voler garde le sien : voir known.
            refresh(ref);
        }
    }

    /** Le profil de cette chose est à redemander, sans qu'elle ait changé. */
    void refresh(Ref ref) {
        Known before = known.get(ref);
        if (before != null) {
            before.stale = true;
        }
    }

    /**
     * Un tick est passé : les questions restées sans réponse depuis assez longtemps sont à reposer.
     *
     * @param due reçoit ce dont le profil est à relire
     */
    void retry(Consumer<Ref> due) {
        if (unanswered.isEmpty()) {
            share = 0;
            return;
        }
        long now = millis.getAsLong();
        // Celle du début de la vague : recomptée sur ce qui reste, elle fondrait avec lui et la fin tarderait sans borne.
        share = Math.max(share, (int) ((unanswered.size() + (long) SPREAD - 1) / SPREAD));
        List<Ref> again = new ArrayList<>();
        for (Map.Entry<Ref, Long> next : unanswered.entrySet()) {
            if (next.getValue() > now || again.size() == share) {
                break;
            }
            again.add(next.getKey());
        }
        if (again.size() < share) {
            share = 0;
        }
        again.forEach(ref -> {
            unanswered.remove(ref);
            refresh(ref);
            due.accept(ref);
        });
    }

    /** L'univers a changé : ce qu'on est en train de lire ne vaut que pour cette fois. */
    void universeChanged() {
        reading.replaceAll((ref, changed) -> true);
    }

    /** Tous les profils sont à redemander ; ce qui n'existe plus s'oublie. */
    void forget(Predicate<Ref> exists) {
        universeChanged();
        known.keySet().removeIf(exists.negate());
        known.values().forEach(thing -> thing.stale = true);
    }

    // Ce qu'on en sait

    /** Vrai si cette chose a changé depuis qu'on a demandé ce qu'elle est. */
    boolean outdated(Ref ref) {
        Known before = known.get(ref);
        if (before == null || before.stale || !ref.kind().equals(Ref.VESSEL)) {
            return before != null && before.stale;
        }
        FleetVessel vessel = vessel(ref);
        return vessel != null && before.vessel != vessel && !onlyFlew(before.vessel, vessel);
    }

    @Nullable
    private FleetVessel vessel(Ref ref) {
        return Places.uuid(ref).flatMap(id -> space.vessels().record(id)).orElse(null);
    }

    /** Ce qu'on savait de cette chose la dernière fois qu'on l'a demandé, {@code null} si on ne l'a pas fait. */
    @Nullable
    Known last(Ref ref) {
        return known.get(ref);
    }

    /** Cette chose et son profil, {@code null} si elle n'existe pas. */
    @Nullable
    Known known(Ref ref) {
        Known before = known.get(ref);
        FleetVessel vessel = null;
        if (ref.kind().equals(Ref.VESSEL)) {
            vessel = vessel(ref);
            if (vessel == null) {
                return null;
            }
            if (before != null && before.vessel != vessel) {
                if (!onlyFlew(before.vessel, vessel)) {
                    before.stale = true;
                } else {
                    before.vessel = vessel;
                }
            }
        }
        if (before != null && !before.stale) {
            return before;
        }
        // Quelqu'un demande, en répondant, ce qu'il est en train de dire.
        if (reading.containsKey(ref)) {
            return new Known(null, PhysicalProfile.NONE, PhysicalProfile.NONE, 0);
        }
        reading.put(ref, false);
        unanswered.remove(ref);
        try {
            Known read = read(ref, before);
            if (read == null) {
                known.remove(ref);
            } else {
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

    /** @param last ce qu'on savait d'elle : la réponse d'un mod qui n'y arrive pas */
    @Nullable
    private Known read(Ref ref, @Nullable Known last) {
        PhysicalProfile own = own(ref, last == null ? PhysicalProfile.NONE : last.own);
        if (own == null) {
            return null;
        }
        PhysicalProfile profile = own;
        for (Rule rule : rules) {
            PhysicalProfile current = profile;
            profile = ask("the physical profile rule " + rule.id(), ref, current, () -> rule.rule().profile(ref, current));
        }
        return thing(ref, own, profile, last);
    }

    /** Ce que dit le type de cette chose, {@code null} si elle n'existe pas ; son mod absent, elle ne dit rien. */
    @Nullable
    private PhysicalProfile own(Ref ref, PhysicalProfile last) {
        if (ref.kind().equals(Ref.BODY)) {
            return Places.id(ref).flatMap(space.universe().universe()::body).isPresent() ? PhysicalProfile.NONE : null;
        }
        UUID id = Places.uuid(ref).orElse(null);
        if (id == null) {
            return null;
        }
        if (ref.kind().equals(Ref.VESSEL)) {
            return space.vessels().get(id).map(vessel -> physics(ref, last, vessel.type(),
                    types.vesselTypes.get(vessel.type()), type -> type.physics(vessel))).orElse(null);
        }
        if (ref.kind().equals(Ref.OBJECT)) {
            return space.objects().get(id).map(object -> physics(ref, last, object.type(),
                    types.objectTypes.get(object.type()), type -> type.physics(object))).orElse(null);
        }
        if (ref.kind().equals(Ref.REGION)) {
            return space.regions().get(id).map(region -> physics(ref, last, region.type(),
                    types.regionTypes.get(region.type()), type -> type.physics(region))).orElse(null);
        }
        if (ref.kind().equals(Ref.ZONE)) {
            return space.zones().get(id).map(zone -> physics(ref, last, zone.type(),
                    types.zoneTypes.get(zone.type()), type -> type.physics(zone))).orElse(null);
        }
        return null;
    }

    private <T> PhysicalProfile physics(Ref ref, PhysicalProfile last, Id name, Optional<T> type,
            Function<T, PhysicalProfile> question) {
        return type.map(found -> ask("the physics of " + name, ref, last,
                () -> Objects.requireNonNullElse(question.apply(found), PhysicalProfile.NONE)))
                .orElse(PhysicalProfile.NONE);
    }

    /** Une chose avec ce profil, sa forme vérifiée. */
    @Nullable
    private Known thing(Ref ref, PhysicalProfile own, PhysicalProfile profile, @Nullable Known last) {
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
                radius = ask("the radius of " + type, ref, last == null ? 0.0 : last.typeRadius,
                        () -> space.objects().radius(id));
            } else if (ref.kind().equals(Ref.REGION)) {
                type = space.regions().record(id).map(region -> region.type()).orElse(null);
            } else if (ref.kind().equals(Ref.ZONE)) {
                type = space.zones().record(id).map(zone -> zone.type()).orElse(null);
                radius = ask(ZoneServiceImpl.sizeOf(type), ref, space.zones().lastRadius(id),
                        () -> space.zones().radius(id));
            }
            if (type == null) {
                return null;
            }
        }
        Known thing = new Known(type, own, profile, radius >= 0 ? radius : 0);
        profile.shape().ifPresent(shape -> {
            try {
                if (!thing.dress(shape, body)) {
                    // Ni une panne ni une réponse à attendre : l'astre garde sa boule, et rien n'est redemandé.
                    say("the shape given to a body", ref,
                            new IllegalArgumentException("a body is always a ball around its centre"));
                }
            } catch (RuntimeException e) {
                if (last != null) {
                    thing.keep(last);
                }
                failed(shapeOf(thing), ref, e);
            }
        });
        return thing;
    }

    /** Une forme lisible qui lève pendant une mesure : la chose est la boule de son type jusqu'à ce qu'on la relise. */
    void distrust(Ref ref, Known thing, RuntimeException cause) {
        thing.undress();
        failed(shapeOf(thing), ref, cause);
    }

    private static String shapeOf(Known thing) {
        return "the shape of " + (thing.type == null ? "a body" : thing.type);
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
        say(what, ref, cause);
        unanswered.remove(ref);
        unanswered.put(ref, again());
    }

    /** Une panne qui peut se répéter pour chaque chose et à chaque question : dite une fois par minute. */
    void say(String what, Ref ref, RuntimeException cause) {
        if (types.failures.toSay(what)) {
            EriniumSpace.LOGGER.error("Space: {} failed for {}, which keeps its last answer or does without (said once "
                    + "a minute, whatever the number of things)", what, ref, cause);
        }
    }

    /** L'heure à laquelle reposer une question restée maintenant sans réponse. */
    long again() {
        return millis.getAsLong() + PACE;
    }

    /** Vrai si cette heure est venue. */
    boolean due(long time) {
        return millis.getAsLong() >= time;
    }
}
