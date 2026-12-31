package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * When and where two moving shapes meet, and how far apart they are. A fast thing never jumps over a thin one: the
 * whole way is searched, not only its two ends.
 *
 * <p>Everything is computed on differences of positions, so the answer is as fine at the far end of a system as at its
 * origin. It is never finer than what a {@code double} can hold:
 * <ul>
 * <li>a gap is known to about one part in 1e14 of the greatest length in play, a distance or the size of a shape,
 * however thin that shape is and wherever along it the other one stands: ten micrometres for a million kilometres, a
 * centimetre for 1e12 metres, a metre for 1e14 metres. A smaller gap is no gap, and a thing smaller than that is
 * not seen well next to such a length;</li>
 * <li>a moment is a fraction of the way, known to about one part in 1e16: over a way of 1e16 metres it advances by one
 * metre at a time, and a thing smaller than that may be jumped. Shorter steps have no such limit.</li>
 * </ul>
 *
 * <p>A search that cannot be finished, because a shape of a mod contradicts itself or, very rarely, because of that
 * rounding, counts as a contact where it stopped, never as nothing.
 *
 * <p>These methods keep nothing and may be called from any thread. They always end, whatever the lengths, infinite ones
 * included, and whatever the shape of a mod answers.
 */
public final class Sweep {
    /** How many times {@link #first(SpaceShape, Pose, Pose, SpaceShape, Pose, Pose, double)} moves forward at most. */
    public static final int STEPS = 32;

    /**
     * La part de la tolérance dans laquelle un contact est annoncé : assez petite pour ne pas se voir, assez grande
     * pour qu'un effleurement ne demande que quelques avancées de plus.
     */
    private static final double FINE = 1e-3;

    /** Une droite plus longue que celle-ci, en mètres sur un axe, est raccourcie avant que ses carrés ne débordent. */
    private static final double LONGEST = 1e100;

    private Sweep() {
    }

    /**
     * A meeting of two shapes, {@code a} and {@code b}.
     *
     * @param fraction  when, from 0 (the start of the step) to 1 (its end)
     * @param point     where: the point of {@code b} nearest to {@code a} at that moment
     * @param normal    of length one, from {@code b} to {@code a}, in the axes of the system. When the shapes are deep
     *                  inside each other it is no longer that of a surface, but goes from the inside of {@code b} to
     *                  that of {@code a}
     * @param converged true when the gap at {@code fraction} is within the tolerance. False when the search ended
     *                  before that, by the number of steps or because it cannot be finished (see {@link Sweep}):
     *                  nothing comes within the tolerance before {@code fraction}, the real contact is there or later,
     *                  and it may even not be. Moving the things up to {@code fraction} is safe in both cases
     */
    public record Contact(double fraction, SpacePos point, Vec3d normal, boolean converged) {

        /**
         * Refuses null values.
         *
         * @param fraction  when, from 0 to 1
         * @param point     where
         * @param normal    of length one, from {@code b} to {@code a}
         * @param converged true when the gap at {@code fraction} is within the tolerance
         */
        public Contact {
            Objects.requireNonNull(point, "point");
            Objects.requireNonNull(normal, "normal");
        }
    }

    /**
     * {@return the first contact of two shapes during a step, empty if they do not meet} The same as the method with a
     * number of steps, with {@link #STEPS}.
     *
     * @param a         the first shape
     * @param a0        its pose at the start of the step
     * @param a1        its pose at the end of the step
     * @param b         the second shape
     * @param b0        its pose at the start of the step
     * @param b1        its pose at the end of the step
     * @param tolerance the gap, in metres, under which they are said to touch
     * @throws IllegalArgumentException if the tolerance is negative or not a number, or if a shape breaks its contract
     */
    public static Optional<Contact> first(SpaceShape a, Pose a0, Pose a1, SpaceShape b, Pose b0, Pose b1,
            double tolerance) {
        return first(a, a0, a1, b, b0, b1, tolerance, STEPS);
    }

    /**
     * {@return the first contact of two shapes during a step, empty if they do not meet} Both go in a straight line at
     * a constant speed from one pose to the other. Their orientation is that of the end of the step during all of it: a
     * shape that turns fast is swept in shorter steps. Shapes that already touch at the start have a contact at
     * fraction 0, even if they are moving apart.
     *
     * <p>They touch as soon as the gap between them is the tolerance or less, and that is told to one thousandth of it.
     * A contact after the start is at a moment when the gap is between 99.9 % of the tolerance and the tolerance, and
     * never was smaller before. A step during which the gap goes down to 99.9 % of the tolerance or less, be it only at
     * its very end, always has a contact. Only when the smallest gap of the whole step is between the two may it be
     * told either way. Where the numbers are coarser than that thousandth (see {@link Sweep}), what they can tell takes
     * its place.
     *
     * <p>Nothing is found when the four poses are not all in the same system.
     *
     * @param a         the first shape
     * @param a0        its pose at the start of the step
     * @param a1        its pose at the end of the step
     * @param b         the second shape
     * @param b0        its pose at the start of the step
     * @param b1        its pose at the end of the step
     * @param tolerance the gap, in metres, under which they are said to touch: zero for as fine as the numbers allow,
     *                  infinite to always have a contact at fraction 0
     * @param steps     how many times each pair of parts moves forward at most before the search ends without having
     *                  converged; zero for no limit, and it still always ends. {@link #STEPS} is enough for all the
     *                  pairs of shapes the engine is tested with; a smaller number trades the exact contact for a
     *                  bounded time
     * @throws IllegalArgumentException if the tolerance is negative or not a number, if the number of steps is
     *                                  negative, or if a shape breaks its contract
     */
    public static Optional<Contact> first(SpaceShape a, Pose a0, Pose a1, SpaceShape b, Pose b0, Pose b1,
            double tolerance, int steps) {
        if (!(tolerance >= 0)) {
            throw new IllegalArgumentException("the tolerance must be zero or more: " + tolerance);
        }
        if (steps < 0) {
            throw new IllegalArgumentException("the number of steps must be zero or more: " + steps);
        }
        Solid moving = Solid.of(a, a1.orientation());
        Solid other = Solid.of(b, b1.orientation());
        if (!sameSystem(a0, a1) || !sameSystem(b0, b1) || !sameSystem(a0, b0)) {
            return Optional.empty();
        }
        Vec3d start = between(b0.position(), a0.position());
        Vec3d motion = between(b1.position(), a1.position()).minus(start);
        Meeting met = meet(moving, other, start, motion, tolerance, steps);
        return met == null ? Optional.empty() : Optional.of(new Contact(met.fraction,
                place(b0.position(), b1.position(), met.fraction, met.onSecond), met.normal, met.converged));
    }

    /**
     * {@return the distance between the surfaces of two shapes, in metres} Zero when they touch or are inside each
     * other, infinite when they are not in the same system. It is as fine as the numbers allow (see {@link Sweep}): two
     * shapes that cross by less than that may be told a gap of that size instead of zero.
     *
     * @param a  the first shape
     * @param pa its pose
     * @param b  the second shape
     * @param pb its pose
     * @throws IllegalArgumentException if a shape breaks its contract
     */
    public static double distance(SpaceShape a, Pose pa, SpaceShape b, Pose pb) {
        Solid first = Solid.of(a, pa.orientation());
        Solid second = Solid.of(b, pb.orientation());
        if (!sameSystem(pa, pb)) {
            return Double.POSITIVE_INFINITY;
        }
        Vec3d at = between(pb.position(), pa.position());
        double least = Double.POSITIVE_INFINITY;
        for (Gjk.Core one : first.cores) {
            for (Gjk.Core other : second.cores) {
                Gjk.Gap gap = Gjk.gap(one, other, at, 0, guess(one, other, at, Vec3d.ZERO));
                double far = gap.far() - one.margin() - other.margin();
                least = Math.min(least, far <= touching(0, gap) ? 0 : far);
            }
        }
        return least;
    }

    /**
     * {@return where a ray meets a shape, as a fraction of its length; empty if it does not} Zero when it starts
     * inside. A ray that grazes the surface, closer than the numbers can tell, may be said to touch it, and a search
     * that cannot be finished counts as a hit where it stopped (see {@link Sweep}): nothing touches before.
     *
     * <p>Two places of a system are never more than 3.2e19 metres apart: a ray longer than that has no end in practice.
     *
     * @param from   where the ray starts
     * @param motion the whole ray, in metres in the axes of the system; any finite length
     * @param radius the thickness: the radius of the ball that goes along the ray, in metres, zero for a line
     * @param shape  the shape it may meet, which does not move
     * @param at     the pose of the shape; nothing is met when it is in another system
     * @throws IllegalArgumentException if the motion is not finite, since a fraction of it would mean nothing, if the
     *                                  radius is negative or not a number, or if the shape breaks its contract
     */
    public static OptionalDouble ray(SpacePos from, Vec3d motion, double radius, SpaceShape shape, Pose at) {
        if (!motion.isFinite()) {
            throw new IllegalArgumentException("a ray needs a finite length, however long: " + motion);
        }
        Solid ball = Solid.of(SpaceShapes.sphere(radius), Quat.IDENTITY);
        Solid solid = Solid.of(shape, at.orientation());
        if (!from.system().equals(at.position().system())) {
            return OptionalDouble.empty();
        }
        double largest = Vectors.largest(motion);
        double shrunk = largest > LONGEST ? LONGEST / largest : 1;
        Meeting met = meet(ball, solid, between(at.position(), from), motion.scale(shrunk), 0, 0);
        return met == null ? OptionalDouble.empty() : OptionalDouble.of(met.fraction * shrunk);
    }

    /**
     * {@return the vector from a place to another, in metres} Unlike {@link SpacePos#relativeTo}, it also answers for
     * the two opposite ends of a system, whose difference no longer fits in a {@code long}: a search may have to
     * compare any two places.
     *
     * @param from where the vector starts
     * @param to   where it ends
     * @throws IllegalArgumentException if they are not in the same system
     */
    public static Vec3d between(SpacePos from, SpacePos to) {
        if (!from.system().equals(to.system())) {
            throw new IllegalArgumentException(
                    "positions of different systems: " + from.system() + " and " + to.system());
        }
        return new Vec3d(metres(from.x(), to.x()) + (to.dx() - from.dx()),
                metres(from.y(), to.y()) + (to.dy() - from.dy()),
                metres(from.z(), to.z()) + (to.dz() - from.dz()));
    }

    private static double metres(long from, long to) {
        long metres = to - from;
        // Le signe trahit un débordement ; l'écart est alors si grand que l'arrondi des deux bouts n'y change rien.
        return ((to ^ from) & (to ^ metres)) < 0 ? (double) to - (double) from : metres;
    }

    private static boolean sameSystem(Pose one, Pose other) {
        return one.position().system().equals(other.position().system());
    }

    /** Une forme prête à servir : lue une seule fois, vérifiée, tournée comme la chose. */
    private record Solid(double radius, List<Gjk.Core> cores) {
        static Solid of(SpaceShape shape, Quat orientation) {
            double radius = SpaceShapes.requireMargin(shape.radius());
            List<SpaceShape.Part> parts = shape.parts();
            if (parts == null || parts.isEmpty()) {
                throw new IllegalArgumentException("a shape needs at least one part: " + shape);
            }
            List<Gjk.Core> cores = new ArrayList<>(parts.size());
            for (SpaceShape.Part part : parts) {
                if (part == null) {
                    throw new IllegalArgumentException("a part of a shape is missing: " + shape);
                }
                cores.add(Gjk.Core.of(part, orientation));
            }
            return new Solid(radius, cores);
        }
    }

    /** Une rencontre ; {@code onSecond} est le point touché, par rapport à la position de {@code b} à cet instant. */
    private record Meeting(double fraction, Vec3d normal, Vec3d onSecond, boolean converged) {
        Meeting after(double start) {
            return new Meeting(Math.min(1, start + fraction), normal, onSecond, converged);
        }
    }

    /** La première rencontre, vue depuis {@code b} ; {@code null} s'il n'y en a pas. */
    private static Meeting meet(Solid a, Solid b, Vec3d start, Vec3d motion, double tolerance, int steps) {
        double entry = entry(start, motion, a.radius + b.radius + tolerance);
        if (entry > 1) {
            return null;
        }
        // On repart de l'instant où les boules se touchent : la suite se compte en petits nombres, donc finement.
        Vec3d base = Vectors.along(start, motion, entry);
        Meeting first = null;
        double limit = 1 - entry;
        for (Gjk.Core one : a.cores) {
            for (Gjk.Core other : b.cores) {
                Meeting met = meet(one, other, base, motion, limit, tolerance, steps);
                if (met != null && (first == null || met.fraction < first.fraction)) {
                    first = met;
                    limit = met.fraction;
                }
            }
        }
        return first == null ? null : first.after(entry);
    }

    /**
     * L'instant où deux boules, dont les centres vont de {@code start} à {@code start + motion}, sont à portée l'une de
     * l'autre ; infini si cela n'arrive pas.
     */
    private static double entry(Vec3d start, Vec3d motion, double reach) {
        if (start.length() <= reach) {
            return 0;
        }
        double scale = Vectors.largest(motion);
        if (!(scale > 0)) {
            return Double.POSITIVE_INFINITY;
        }
        Vec3d way = new Vec3d(motion.x() / scale, motion.y() / scale, motion.z() / scale);
        double square = way.dot(way);
        // Le point du trajet le plus proche, puis encore une fois depuis lui : le premier calcul n'est pas assez fin.
        double closest = -start.dot(way) / square;
        closest -= Vectors.along(start, way, closest).dot(way) / square;
        double miss = Vectors.along(start, way, closest).length();
        if (!(closest > 0) || miss > reach) {
            return Double.POSITIVE_INFINITY;
        }
        double entry = (closest - Math.sqrt((reach - miss) * (reach + miss) / square)) / scale;
        return Math.max(0, entry);
    }

    /**
     * La rencontre de deux noyaux grossis de leur marge. À chaque pas, un plan les sépare : l'écart ne descend pas au
     * but avant que la vitesse le long de sa normale n'ait mangé ce qui dépasse. Le but est un peu sous l'écart où l'on
     * dit que cela touche, pour y arriver en un nombre fini de pas : seul un passage entre les deux peut échapper.
     *
     * <p>L'écart est une fonction convexe du temps, et c'est la méthode de Newton : le produit de ce qui reste et de la
     * vitesse d'approche est au moins divisé par quatre à chaque pas, un peu moins avec l'imprécision de l'écart. Quand
     * il ne l'est même plus par deux, l'arrondi ou une forme qui se contredit empêche d'avancer, et on s'arrête.
     *
     * @param limit l'instant au-delà duquel une rencontre n'intéresse plus
     */
    private static Meeting meet(Gjk.Core a, Gjk.Core b, Vec3d base, Vec3d motion, double limit, double tolerance,
            int steps) {
        double margins = a.margin() + b.margin();
        Vec3d normal = guess(a, b, base, motion);
        double fraction = 0;
        double last = Double.POSITIVE_INFINITY;
        for (int step = 0;; step++) {
            Gjk.Gap gap = Gjk.gap(a, b, Vectors.along(base, motion, fraction), tolerance * FINE / 8, normal);
            normal = gap.normal();
            double touching = touching(tolerance, gap);
            if (gap.far() - margins <= touching) {
                return meeting(fraction, gap, b, true);
            }
            double goal = touching - Math.max(tolerance * FINE, touching(0, gap));
            double near = gap.near() - margins;
            double closing = -motion.dot(normal);
            // Plus rien ne rapproche, ou pas assez d'ici la fin.
            if (near > goal && !(closing > 0 && fraction < limit)
                    || near - Math.max(0, closing) * (limit - fraction) > touching) {
                return null;
            }
            double left = (near - goal) * closing;
            if (!(near > goal) || !(left < last / 2) || steps > 0 && step == steps) {
                return meeting(fraction, gap, b, false);
            }
            last = left;
            // Le but peut être plus loin que la fin alors que cela y touche déjà : on regarde la fin elle-même.
            fraction = Math.min(limit, fraction + (near - goal) / closing);
        }
    }

    private static Meeting meeting(double fraction, Gjk.Gap gap, Gjk.Core b, boolean converged) {
        // Sur la surface de b, sans dépasser a quand la marge de b l'englobe.
        double out = Math.min(b.margin(), gap.far());
        return new Meeting(fraction, gap.normal(), Vectors.along(gap.onSecond(), gap.normal(), out), converged);
    }

    /** Sous quel écart on dit que deux choses se touchent : la tolérance, ou ce que les nombres savent dire. */
    private static double touching(double tolerance, Gjk.Gap gap) {
        return Math.max(tolerance, 4 * gap.grain());
    }

    /** De {@code b} vers {@code a} : la direction des origines des deux parties, sinon celle d'où vient {@code a}. */
    private static Vec3d guess(Gjk.Core a, Gjk.Core b, Vec3d at, Vec3d motion) {
        Vec3d way = Vectors.direction(at.plus(a.centre()).minus(b.centre()));
        if (way == null) {
            way = Vectors.direction(motion.scale(-1));
        }
        return way == null ? Vectors.UP : way;
    }

    /** Un point donné par rapport à une chose en chemin, sans déborder tant que le résultat est dans le système. */
    private static SpacePos place(SpacePos start, SpacePos end, double fraction, Vec3d offset) {
        // Depuis le bout le plus proche : l'écart à parcourir est plus court, donc plus finement connu.
        boolean fromStart = fraction <= 0.5;
        SpacePos from = fromStart ? start : end;
        Vec3d way = between(from, fromStart ? end : start).scale(fromStart ? fraction : 1 - fraction);
        return clamped(clamped(clamped(from, way.scale(0.5)), way.scale(0.5)), offset);
    }

    /** Déplacé, mais jamais hors de ce qu'une position sait dire : une forme peut dépasser le bord d'un système. */
    private static SpacePos clamped(SpacePos from, Vec3d offset) {
        try {
            return from.plus(offset);
        } catch (ArithmeticException e) {
            return new SpacePos(from.system(), clamped(from.x(), offset.x()), clamped(from.y(), offset.y()),
                    clamped(from.z(), offset.z()));
        }
    }

    private static long clamped(long from, double offset) {
        // La conversion d'un double en entier s'arrête d'elle-même aux deux bouts.
        return (long) (from + offset);
    }
}
