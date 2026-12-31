package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Les lois de mouvement déjà lues, une par chose : lire des paramètres coûte plusieurs fois le calcul d'une place. Tant
 * qu'une chose garde le même objet {@link Anchor}, sa loi est la même ; un autre objet, même égal, est relu. Utilisable
 * de plusieurs fils.
 */
public final class MotionCache {
    private static final SpacePos ORIGIN = SpacePos.origin(new Id("eriniumspace", "nowhere"));
    private static final Function<MotionContext, Pose> NONE = context -> null;

    private final Motions motions;
    private final Map<Ref, Law> laws = new ConcurrentHashMap<>();

    public MotionCache(Motions motions) {
        this.motions = Objects.requireNonNull(motions, "motions");
    }

    /** Une loi lue ; {@code speed} n'est demandée à son type que si quelqu'un veut la connaître. */
    private static final class Law {
        final Anchor anchor;
        final Function<MotionContext, Pose> pose;
        volatile double speed = Double.NaN;

        Law(Anchor anchor, Function<MotionContext, Pose> pose) {
            this.anchor = anchor;
            this.pose = pose;
        }
    }

    /**
     * Ce qu'on sait de la place d'une chose par rapport à son repère.
     *
     * @param local du repère au centre d'une boule où la chose se trouve maintenant, dans les axes du système ;
     *              {@code null} si elle n'a pas de place maintenant
     * @param reach le rayon de cette boule, nul si la place est exacte
     * @param speed la plus grande vitesse à laquelle elle peut en sortir ; infinie si on ne la connaît pas
     */
    public record Span(Vec3d local, double reach, double speed) {
        static final Span NOWHERE = new Span(null, 0, Double.POSITIVE_INFINITY);
    }

    /**
     * La loi de cette chose, qui rend {@code null} quand elle n'a pas de place : type inconnu, paramètres illisibles
     * (signalés à la lecture), repère disparu. Ce que la loi d'un mod lève remonte.
     */
    public Function<MotionContext, Pose> of(Ref ref, Anchor anchor) {
        return law(ref, anchor).pose;
    }

    private Law law(Ref ref, Anchor anchor) {
        Law known = laws.get(ref);
        if (known == null || known.anchor != anchor) {
            known = new Law(anchor, read(anchor));
            laws.put(ref, known);
        }
        return known;
    }

    private Function<MotionContext, Pose> read(Anchor anchor) {
        try {
            Function<MotionContext, Pose> law = motions.compile(anchor);
            return law == null ? NONE : law;
        } catch (RuntimeException e) {
            motions.report(anchor.motion().type(), e);
            return NONE;
        }
    }

    /** La pose de cette chose, ou {@code null} si elle n'a pas de place ; ce qu'un mod lève est signalé, pas propagé. */
    public Pose at(Ref ref, Anchor anchor, MotionContext context) {
        return at(law(ref, anchor), context);
    }

    private Pose at(Law law, MotionContext context) {
        try {
            return law.pose.apply(context);
        } catch (RuntimeException e) {
            motions.report(law.anchor.motion().type(), e);
            return null;
        }
    }

    /**
     * Où ranger cette chose par rapport à son repère ; vide si sa loi ne peut pas servir, et ne servira pas tant que
     * l'ancrage reste le même.
     *
     * @param upright vrai si ce repère ne tourne jamais : sinon, ce qui est accroché à lui peut être n'importe où sur la
     *                boule de son décalage, puisqu'il tourne sans que rien ne le dise
     * @param context l'univers maintenant
     */
    public Optional<Span> span(Ref ref, Anchor anchor, boolean upright, MotionContext context) {
        Law law = law(ref, anchor);
        if (law.pose == NONE) {
            return Optional.empty();
        }
        Id type = anchor.motion().type();
        boolean carried = motions.carried(type);
        if (carried || motions.upright(type)) {
            // Les lois du moteur ajoutent leur place à celle du repère : elle se lit sans demander où il est.
            Pose alone = at(law, new Alone(context.time()));
            if (alone == null) {
                return Optional.of(Span.NOWHERE);
            }
            Vec3d local = alone.position().relativeTo(ORIGIN);
            return Optional.of(carried && !upright ? new Span(Vec3d.ZERO, local.length(), 0)
                    : new Span(local, 0, carried ? 0 : speed(law)));
        }
        Pose here = at(law, context);
        Pose around = context.poseOf(anchor.around()).orElse(null);
        if (here == null || around == null || !here.position().system().equals(around.position().system())) {
            return Optional.of(Span.NOWHERE);
        }
        try {
            return Optional.of(new Span(here.position().relativeTo(around.position()), 0, speed(law)));
        } catch (ArithmeticException e) {
            return Optional.of(Span.NOWHERE);
        }
    }

    private double speed(Law law) {
        double speed = law.speed;
        if (Double.isNaN(speed)) {
            speed = motions.speed(law.anchor.motion());
            law.speed = speed;
        }
        return speed;
    }

    /** Oublie cette chose, qui n'existe plus. */
    public void forget(Ref ref) {
        laws.remove(ref);
    }

    public void clear() {
        laws.clear();
    }

    /** Un univers réduit à un repère posé à l'origine. */
    private record Alone(double time) implements MotionContext {
        private static final Optional<Pose> HERE = Optional.of(Pose.at(ORIGIN));

        @Override
        public MotionContext at(double other) {
            return new Alone(other);
        }

        @Override
        public Optional<Pose> poseOf(Ref ref) {
            return HERE;
        }

        @Override
        public Optional<Pose> poseOf(Destination destination) {
            return Optional.empty();
        }
    }
}
