package fr.eriniumgroup.space.core.spatial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.spatial.Sweep.Contact;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class SweepTest {
    private static final Id SYSTEM = Id.parse("t:s");
    private static final double TOLERANCE = 1e-6;
    private static final SpaceShape BALL = SpaceShapes.sphere(1);

    private static Pose at(double x, double y, double z) {
        return Pose.at(SpacePos.origin(SYSTEM).plus(new Vec3d(x, y, z)));
    }

    private static Pose turned(Pose pose, Quat turn) {
        return new Pose(pose.position(), turn, Vec3d.ZERO, Vec3d.ZERO);
    }

    private static Optional<Contact> sweep(SpaceShape a, Pose a0, Pose a1, SpaceShape b, Pose still) {
        return Sweep.first(a, a0, a1, b, still, still, TOLERANCE);
    }

    private static Contact hit(Optional<Contact> found) {
        assertTrue(found.isPresent(), "nothing was hit");
        return found.get();
    }

    private static void assertNear(Vec3d expected, Vec3d actual, double tolerance) {
        assertEquals(0, expected.minus(actual).length(), tolerance, () -> expected + " != " + actual);
    }

    /** Une forme de mod : une seule partie, écrite par son appui. */
    private static SpaceShape custom(double radius, double margin, UnaryOperator<Vec3d> support) {
        SpaceShape.Convex convex = new SpaceShape.Convex() {
            @Override
            public Vec3d support(Vec3d direction) {
                return support.apply(direction);
            }

            @Override
            public double margin() {
                return margin;
            }
        };
        return custom(radius, List.of(new SpaceShape.Part(Vec3d.ZERO, Quat.IDENTITY, convex)));
    }

    private static SpaceShape custom(double radius, List<SpaceShape.Part> parts) {
        return new SpaceShape() {
            @Override
            public double radius() {
                return radius;
            }

            @Override
            public List<Part> parts() {
                return parts;
            }
        };
    }

    @Test
    void twoSpheresMeetAtTheExactFraction() {
        Contact contact = hit(sweep(BALL, at(-10, 0, 0), at(6, 0, 0), BALL, at(0, 0, 0)));
        assertEquals(0.5, contact.fraction(), 1e-6);
        assertNear(new Vec3d(-1, 0, 0), contact.normal(), 1e-9);
        assertNear(new Vec3d(-1, 0, 0), contact.point().relativeTo(SpacePos.origin(SYSTEM)), 1e-5);
        assertTrue(contact.converged());
    }

    @Test
    void aFastThinThingDoesNotTunnel() {
        SpaceShape ball = SpaceShapes.sphere(0.5);
        SpaceShape plate = SpaceShapes.box(new Vec3d(0.5, 1, 1));
        Contact contact = hit(sweep(ball, at(-5e8, 0, 0), at(5e8, 0, 0), plate, at(0, 0, 0)));
        assertEquals((5e8 - 1) / 1e9, contact.fraction(), 1e-12);
        assertTrue(contact.converged());
        assertTrue(sweep(ball, at(-5e8, 1.4, 0), at(5e8, 1.4, 0), plate, at(0, 0, 0)).isPresent(), "its edge");
        assertTrue(sweep(ball, at(-5e8, 2, 0), at(5e8, 2, 0), plate, at(0, 0, 0)).isEmpty(), "two metres aside");
    }

    @Test
    void movingTogetherNeverCollides() {
        Pose b0 = at(7, 0, 0);
        assertTrue(sweep(BALL, at(0, 0, 0), at(3e4, 0, 0), BALL, b0).isPresent(), "the other one does not move");
        assertTrue(Sweep.first(BALL, at(0, 0, 0), at(3e4, 0, 0), BALL, b0, at(3e4 + 7, 0, 0), TOLERANCE).isEmpty());
    }

    @Test
    void farFromTheOriginNothingChanges() {
        long far = 4_000_000_000_000_000_000L;
        Contact contact = hit(sweep(BALL, Pose.at(new SpacePos(SYSTEM, far - 10, far, -far)),
                Pose.at(new SpacePos(SYSTEM, far + 6, far, -far)), BALL,
                Pose.at(new SpacePos(SYSTEM, far, far, -far))));
        assertEquals(0.5, contact.fraction(), 1e-6);
        assertNear(new Vec3d(-1, 0, 0), contact.normal(), 1e-9);
        assertNear(new Vec3d(-1, 0, 0), contact.point().relativeTo(new SpacePos(SYSTEM, far, far, -far)), 1e-5);
    }

    /** Ce que la référence sait d'une forme : les sommets de chaque partie et sa marge. */
    private record Known(SpaceShape shape, List<Blob> blobs) {
    }

    private record Blob(List<Vec3d> points, double margin) {
        Blob moved(Quat turn, Vec3d offset) {
            return new Blob(points.stream().map(p -> turn.rotate(p).plus(offset)).toList(), margin);
        }
    }

    private static double between(Random random, double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private static Vec3d point(Random random, double size) {
        return new Vec3d(between(random, -size, size), between(random, -size, size), between(random, -size, size));
    }

    private static Quat turn(Random random) {
        return new Quat(random.nextGaussian(), random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
    }

    private static Known simple(Random random) {
        switch (random.nextInt(4)) {
            case 0: {
                double radius = between(random, 0.1, 3);
                return new Known(SpaceShapes.sphere(radius), List.of(new Blob(List.of(Vec3d.ZERO), radius)));
            }
            case 1: {
                Vec3d a = point(random, 3);
                Vec3d b = point(random, 3);
                double radius = between(random, 0.1, 1.5);
                return new Known(SpaceShapes.capsule(a, b, radius), List.of(new Blob(List.of(a, b), radius)));
            }
            case 2: {
                Vec3d half = new Vec3d(between(random, 0.1, 3), between(random, 0.1, 3), between(random, 0.1, 3));
                List<Vec3d> corners = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    corners.add(new Vec3d((i & 1) == 0 ? half.x() : -half.x(), (i & 2) == 0 ? half.y() : -half.y(),
                            (i & 4) == 0 ? half.z() : -half.z()));
                }
                return new Known(SpaceShapes.box(half), List.of(new Blob(corners, 0)));
            }
            default: {
                List<Vec3d> points = new ArrayList<>();
                int count = 4 + random.nextInt(7);
                for (int i = 0; i < count; i++) {
                    points.add(point(random, 3));
                }
                double margin = random.nextBoolean() ? 0 : between(random, 0, 0.5);
                return new Known(SpaceShapes.hull(points, margin), List.of(new Blob(points, margin)));
            }
        }
    }

    private static Known any(Random random) {
        if (random.nextInt(4) != 0) {
            return simple(random);
        }
        List<SpaceShape.Part> parts = new ArrayList<>();
        List<Blob> blobs = new ArrayList<>();
        int count = 2 + random.nextInt(2);
        for (int i = 0; i < count; i++) {
            Known one = simple(random);
            Vec3d offset = point(random, 3);
            Quat turn = turn(random);
            // Contre une coquille qui n'a pas de partie, l'essai tombe plus loin, sur ce qu'il compare.
            one.shape().parts().forEach(part -> parts.add(new SpaceShape.Part(offset, turn, part.convex())));
            blobs.add(one.blobs().get(0).moved(turn, offset));
        }
        return new Known(SpaceShapes.compound(parts), blobs);
    }

    /** Deux polytopes grossis de leur marge, jugés sans rien du code essayé. */
    private static final class Reference {
        /** Sous cet écart, en mètres, elle dit que les deux se touchent : elle n'atteint jamais zéro tout à fait. */
        static final double TOUCHING = 1e-9;

        private final List<Vec3d> a;
        private final List<Vec3d> b;
        private final double margin;
        private final double[] onA;
        private final double[] onB;

        Reference(Blob a, Blob b) {
            this.a = a.points();
            this.b = b.points();
            margin = a.margin() + b.margin();
            onA = new double[this.a.size()];
            onB = new double[this.b.size()];
            onA[0] = 1;
            onB[0] = 1;
        }

        private static double dot(Vec3d p, Vec3d q) {
            return p.x() * q.x() + p.y() * q.y() + p.z() * q.z();
        }

        /**
         * Vrai s'ils se touchent. Le poids passe du plus mauvais sommet au meilleur, en repartant de la réponse
         * précédente, jusqu'à ce que deux points se touchent ou qu'un plan sépare tout.
         */
        boolean touching(Vec3d place) {
            for (int round = 0; round < 20_000; round++) {
                double x = place.x();
                double y = place.y();
                double z = place.z();
                for (int i = 0; i < onA.length; i++) {
                    x += onA[i] * a.get(i).x();
                    y += onA[i] * a.get(i).y();
                    z += onA[i] * a.get(i).z();
                }
                for (int i = 0; i < onB.length; i++) {
                    x -= onB[i] * b.get(i).x();
                    y -= onB[i] * b.get(i).y();
                    z -= onB[i] * b.get(i).z();
                }
                Vec3d here = new Vec3d(x, y, z);
                double length = here.length();
                if (length <= margin + TOUCHING) {
                    return true;
                }
                int bestA = 0;
                int worstA = -1;
                for (int i = 0; i < onA.length; i++) {
                    bestA = dot(a.get(i), here) < dot(a.get(bestA), here) ? i : bestA;
                    worstA = onA[i] > 0 && (worstA < 0 || dot(a.get(i), here) > dot(a.get(worstA), here)) ? i : worstA;
                }
                int bestB = 0;
                int worstB = -1;
                for (int i = 0; i < onB.length; i++) {
                    bestB = dot(b.get(i), here) > dot(b.get(bestB), here) ? i : bestB;
                    worstB = onB[i] > 0 && (worstB < 0 || dot(b.get(i), here) < dot(b.get(worstB), here)) ? i : worstB;
                }
                double plane = (dot(place, here) + dot(a.get(bestA), here) - dot(b.get(bestB), here)) / length;
                if (plane > margin) {
                    return false;
                }
                double gainA = dot(a.get(worstA), here) - dot(a.get(bestA), here);
                double gainB = dot(b.get(bestB), here) - dot(b.get(worstB), here);
                boolean moveA = gainA >= gainB;
                Vec3d step = moveA ? a.get(bestA).minus(a.get(worstA)) : b.get(worstB).minus(b.get(bestB));
                double weight = Math.min(moveA ? onA[worstA] : onB[worstB], -dot(here, step) / dot(step, step));
                if (!(weight > 0)) {
                    return false;
                }
                double[] weights = moveA ? onA : onB;
                weights[moveA ? worstA : worstB] -= weight;
                weights[moveA ? bestA : bestB] += weight;
            }
            return false;
        }

        /**
         * Vrai si l'écart, à cette place, est nul à {@code tolerance} près et que cette normale le montre. Deux bornes
         * certaines : le plan de cette normale les sépare, et deux de leurs points se touchent, cherchés sur tous les
         * sommets, arêtes et triangles que forment les sommets proches de ce plan.
         */
        boolean meets(Vec3d place, Vec3d normal, double tolerance) {
            double plane = Double.POSITIVE_INFINITY;
            List<Vec3d> all = new ArrayList<>();
            for (Vec3d one : a) {
                for (Vec3d other : b) {
                    all.add(place.plus(one).minus(other));
                    plane = Math.min(plane, dot(normal, all.get(all.size() - 1)));
                }
            }
            double limit = plane + 0.5;
            List<Vec3d> near = all.stream().filter(p -> dot(normal, p) <= limit).toList();
            double least = Double.POSITIVE_INFINITY;
            for (int i = 0; i < near.size(); i++) {
                Vec3d p = near.get(i);
                least = Math.min(least, p.length());
                for (int j = 0; j < i; j++) {
                    Vec3d side = near.get(j).minus(p);
                    double along = -dot(p, side) / dot(side, side);
                    if (along > 0 && along < 1) {
                        least = Math.min(least, p.plus(side.scale(along)).length());
                    }
                    for (int k = 0; k < j; k++) {
                        Vec3d other = near.get(k).minus(p);
                        double ss = dot(side, side);
                        double so = dot(side, other);
                        double oo = dot(other, other);
                        double determinant = ss * oo - so * so;
                        double s = (so * dot(other, p) - oo * dot(side, p)) / determinant;
                        double o = (so * dot(side, p) - ss * dot(other, p)) / determinant;
                        if (s > 0 && o > 0 && s + o < 1) {
                            least = Math.min(least, p.plus(side.scale(s)).plus(other.scale(o)).length());
                        }
                    }
                }
            }
            return plane - margin >= -tolerance && least - margin <= tolerance;
        }
    }

    @Test
    void capsuleBoxHullAndCompoundAgreeWithASampledReference() {
        Random random = new Random(5);
        SpacePos base = new SpacePos(SYSTEM, 1_000_000_000_000_000L, -7, 3_000_000_000L);
        int hits = 0;
        int misses = 0;
        int grazes = 0;
        int steps = 10_000;
        for (int couple = 0; couple < 2_000; couple++) {
            Known a = any(random);
            Known b = any(random);
            Quat turnA = turn(random);
            Quat turnB = turn(random);
            Vec3d b0 = point(random, 50);
            Vec3d b1 = b0.plus(point(random, 20));
            Vec3d way = Quat.axisAngle(point(random, 1), between(random, 0, 3)).rotate(new Vec3d(1, 0, 0));
            Vec3d from = way.scale(-between(random, 15, 40));
            Vec3d move = way.scale(between(random, 30, 80)).plus(point(random, 12));
            Pose poseA0 = turned(Pose.at(base.plus(b0.plus(from))), turn(random));
            Pose poseA1 = turned(Pose.at(base.plus(b1.plus(from).plus(move))), turnA);
            Pose poseB0 = turned(Pose.at(base.plus(b0)), turn(random));
            Pose poseB1 = turned(Pose.at(base.plus(b1)), turnB);
            Optional<Contact> found = Sweep.first(a.shape(), poseA0, poseA1, b.shape(), poseB0, poseB1, TOLERANCE);

            List<Reference> pairs = new ArrayList<>();
            for (Blob one : a.blobs()) {
                for (Blob other : b.blobs()) {
                    pairs.add(new Reference(one.moved(turnA, Vec3d.ZERO), other.moved(turnB, Vec3d.ZERO)));
                }
            }
            double sampled = Double.NaN;
            for (int step = 0; step <= steps && Double.isNaN(sampled); step++) {
                double t = (double) step / steps;
                Vec3d place = from.plus(move.scale(t));
                if (pairs.stream().anyMatch(pair -> pair.touching(place))) {
                    sampled = t;
                }
            }
            String name = "couple " + couple;
            if (found.isEmpty()) {
                assertTrue(Double.isNaN(sampled), name + ": missed, sampled at " + sampled);
                misses++;
                continue;
            }
            Contact contact = found.get();
            assertTrue(contact.converged(), name + " did not converge");
            assertEquals(1, contact.normal().length(), 1e-9, name);
            Vec3d place = from.plus(move.scale(contact.fraction()));
            if (contact.fraction() > 0) {
                assertTrue(pairs.stream().anyMatch(pair -> pair.meets(place, contact.normal(), 5 * TOLERANCE)),
                        name + ": they do not touch at " + contact);
            }
            // Un effleurement plus court qu'un pas échappe aux pas ; la ligne d'avant l'a jugé.
            if (Double.isNaN(sampled)) {
                grazes++;
            } else {
                assertEquals(sampled, contact.fraction(), 1e-3, name);
                hits++;
            }
        }
        assertTrue(hits > 500 && misses > 300 && grazes < 20,
                hits + " hits, " + misses + " misses, " + grazes + " grazes: the drawing proves little");
    }

    /** De la plus fine à la plus large qu'un mod demande, « à portée d'arrimage » compris. */
    private static final double[] TOLERANCES = {1e-6, 0.1, 1, 10, 100};

    @Test
    void aThingAheadIsToldAtTheTolerance() {
        SpaceShape cube = SpaceShapes.box(new Vec3d(1, 1, 1));
        Pose still = at(0, 0, 0);
        for (double tolerance : TOLERANCES) {
            String name = "within " + tolerance + " m";
            Contact ahead = hit(Sweep.first(cube, at(-1_000, 0, 0), at(1_000, 0, 0), cube, still, still, tolerance));
            assertTrue(ahead.converged(), name);
            assertEquals(tolerance, 998 - 2_000 * ahead.fraction(), tolerance * 1.01e-3 + 1e-9, name + ", ahead");
            assertNear(new Vec3d(-1, 0, 0), ahead.normal(), 1e-6);
            // À côté, à six dixièmes de la tolérance : elle est atteinte huit dixièmes avant d'être en face.
            double aside = 2 + 0.6 * tolerance;
            Contact beside = hit(Sweep.first(cube, at(-1_000, aside, 0), at(1_000, aside, 0), cube, still, still,
                    tolerance));
            assertTrue(beside.converged(), name);
            assertEquals(0.8 * tolerance, 998 - 2_000 * beside.fraction(), tolerance * 2e-3 + 1e-9, name + ", beside");
            for (double close : new double[] {0, 0.5, 0.9, 0.998}) {
                double y = 2 + close * tolerance;
                assertTrue(Sweep.first(cube, at(-1_000, y, 0), at(1_000, y, 0), cube, still, still, tolerance)
                        .isPresent(), name + ", passing at " + close + " of it");
            }
            double wide = 2 + 1.001 * tolerance + 1e-9;
            assertTrue(Sweep.first(cube, at(-1_000, wide, 0), at(1_000, wide, 0), cube, still, still, tolerance)
                    .isEmpty(), name + ", passing further");
        }
    }

    @Test
    void aStepThatEndsWithinTheToleranceTouches() {
        SpaceShape cube = SpaceShapes.box(new Vec3d(1, 1, 1));
        SpaceShape pair = SpaceShapes.compound(List.of(
                new SpaceShape.Part(new Vec3d(0, 300, 0), Quat.IDENTITY, cube.parts().get(0).convex()),
                new SpaceShape.Part(Vec3d.ZERO, Quat.IDENTITY, cube.parts().get(0).convex())));
        Pose still = at(0, 0, 0);
        for (double tolerance : TOLERANCES) {
            for (double share : new double[] {0.1, 0.5, 0.998, 0.9995}) {
                String name = share + " of " + tolerance + " m";
                Pose end = at(-2 - share * tolerance, 0, 0);
                for (SpaceShape other : List.of(cube, pair)) {
                    Contact contact = hit(Sweep.first(cube, at(-500, 0, 0), end, other, still, still, tolerance));
                    double left = 498 - (498 - share * tolerance) * contact.fraction();
                    assertTrue(contact.converged(), name);
                    assertEquals(tolerance, left, tolerance * 1.01e-3 + 1e-9, name);
                }
                assertEquals(0, hit(Sweep.first(cube, end, at(-500, 0, 0), cube, still, still, tolerance)).fraction(),
                        name + ", already there");
            }
            Pose before = at(-2 - 1.001 * tolerance - 1e-9, 0, 0);
            assertTrue(Sweep.first(cube, at(-500, 0, 0), before, cube, still, still, tolerance).isEmpty(),
                    "stops just before " + tolerance + " m");
        }
    }

    /** Aucun passage plus près que la tolérance n'échappe, au millième près que la javadoc annonce. */
    @Test
    void noPassageWithinTheToleranceIsMissed() {
        Random random = new Random(29);
        Pose still = at(0, 0, 0);
        for (double tolerance : TOLERANCES) {
            int hits = 0;
            int misses = 0;
            for (int i = 0; i < 1_000; i++) {
                Known a = simple(random);
                Known b = simple(random);
                Quat turnA = turn(random);
                Quat turnB = turn(random);
                Vec3d way = Vectors.direction(point(random, 1));
                Vec3d across = point(random, 1);
                Vec3d aside = Vectors.direction(across.minus(way.scale(Reference.dot(across, way))));
                double miss = random.nextDouble() * (tolerance * 1.2 + 6);
                Vec3d from = way.scale(-between(random, 400, 600)).plus(aside.scale(miss));
                Vec3d to = from.plus(way.scale(1_000));
                Optional<Contact> found = Sweep.first(a.shape(), turned(at(from.x(), from.y(), from.z()), turnA),
                        turned(at(to.x(), to.y(), to.z()), turnA), b.shape(), turned(still, turnB),
                        turned(still, turnB), tolerance);
                Blob near = a.blobs().get(0).moved(turnA, Vec3d.ZERO);
                Blob other = b.blobs().get(0).moved(turnB, Vec3d.ZERO);
                Reference sure = new Reference(new Blob(near.points(), near.margin() + tolerance * 0.999), other);
                Reference loose = new Reference(new Blob(near.points(), near.margin() + tolerance), other);
                // Les places où elles peuvent être à portée : autour du point du trajet le plus proche du centre.
                double middle = -Reference.dot(from, way);
                double half = 14 + tolerance;
                double sampled = Double.NaN;
                for (int step = 0; step <= 400 && Double.isNaN(sampled); step++) {
                    double ahead = middle + half * (step / 200.0 - 1);
                    if (sure.touching(from.plus(way.scale(ahead)))) {
                        sampled = ahead;
                    }
                }
                String name = "way " + i + " within " + tolerance + " m";
                if (found.isEmpty()) {
                    assertTrue(Double.isNaN(sampled), name + ": missed, sampled at " + sampled);
                    misses++;
                    continue;
                }
                hits++;
                Contact contact = found.get();
                assertTrue(contact.converged(), name + " did not converge");
                double ahead = contact.fraction() * 1_000;
                assertTrue(Double.isNaN(sampled) || ahead <= sampled + 1e-6, name + ": told late, " + contact);
                assertTrue(loose.meets(from.plus(way.scale(ahead)), contact.normal(), tolerance * 1.01e-3 + 1e-6),
                        name + ": not at the tolerance, " + contact);
            }
            assertTrue(hits > 300 && misses > 50, hits + " hits, " + misses + " misses: the drawing proves little");
        }
    }

    @Test
    void distanceIsFromSurfaceToSurface() {
        SpaceShape cube = SpaceShapes.box(new Vec3d(1, 1, 1));
        assertEquals(3, Sweep.distance(cube, at(0, 0, 0), cube, at(5, 0.5, 0)), 1e-9, "face to face");
        assertEquals(Math.sqrt(8), Sweep.distance(cube, at(0, 0, 0), cube, at(4, 4, 1)), 1e-9, "edge to edge");
        assertEquals(Math.sqrt(12), Sweep.distance(cube, at(0, 0, 0), cube, at(4, 4, 4)), 1e-9, "corner to corner");
        Pose slanted = turned(at(5, 0, 0), Quat.axisAngle(new Vec3d(0, 0, 1), Math.PI / 4));
        assertEquals(4 - Math.sqrt(2), Sweep.distance(cube, at(0, 0, 0), cube, slanted), 1e-9, "edge to face");
        SpaceShape rod = SpaceShapes.capsule(new Vec3d(0, -10, 0), new Vec3d(0, 10, 0), 0.5);
        assertEquals(2.5, Sweep.distance(rod, at(4, 7, 0), BALL, at(0, 0, 0)), 1e-9, "beside a rod");
        assertEquals(0, Sweep.distance(cube, at(0, 0, 0), cube, at(1.5, 1, 0)), "one through the other");
        assertEquals(0, Sweep.distance(BALL, at(0, 0, 0), BALL, at(2, 0, 0)), "just touching");
        assertEquals(1e13 - 2, Sweep.distance(BALL, at(0, 0, 0), BALL, at(1e13, 0, 0)), 1e-2, "very far");
        // Aux deux bouts de ce qu'une position sait dire, l'écart ne tient plus dans un entier.
        Pose west = Pose.at(new SpacePos(SYSTEM, Long.MIN_VALUE, 0, 0));
        Pose east = Pose.at(new SpacePos(SYSTEM, Long.MAX_VALUE, 0, 0));
        assertEquals(0x1p64, Sweep.distance(BALL, west, BALL, east), 1e5);
    }

    /** Une poutre de deux mètres de large, jusqu'à deux millions de kilomètres de long. */
    @Test
    void aVeryLongShapeIsAlmostAsFine() {
        Random random = new Random(41);
        for (double[] told : new double[][] {{1e4, 2e-6}, {1e6, 2e-5}, {1e9, 5e-4}}) {
            double half = told[0];
            double most = told[1];
            SpaceShape beam = SpaceShapes.box(new Vec3d(half, 1, 1));
            SpaceShape ball = SpaceShapes.sphere(0.5);
            for (int i = 0; i < 2_000; i++) {
                Quat turn = turn(random);
                Pose still = turned(at(0, 0, 0), turn);
                double gap = i % 2 == 0 ? between(random, most, 3 * most) : -between(random, most, 1);
                Vec3d middle = new Vec3d(between(random, -0.9, 0.9) * half, 1.5 + gap, between(random, -0.9, 0.9));
                Vec3d way = turn.rotate(Vectors.direction(new Vec3d(point(random, 1).x(), 0, point(random, 1).z())))
                        .scale(100);
                Vec3d there = turn.rotate(middle);
                Vec3d from = there.minus(way);
                Vec3d to = there.plus(way);
                String name = half + " m, way " + i + ", " + gap + " m aside";
                Optional<Contact> found = Sweep.first(ball, at(from.x(), from.y(), from.z()),
                        at(to.x(), to.y(), to.z()), beam, still, still, TOLERANCE);
                assertEquals(gap < 0, found.isPresent(), name);
                assertTrue(half > 1e4 || gap > 0 || found.get().converged(), name);
                assertEquals(Math.max(0, gap), Sweep.distance(ball, at(there.x(), there.y(), there.z()), beam, still),
                        gap > 0 ? most : 0, name);
            }
        }
    }

    /** Le cas de la relecture : une petite boîte à un mètre du bout d'une poutre de deux mille kilomètres. */
    @Test
    void besideTheEndOfALongBeam() {
        Quat turn = new Quat(-0.07859288684176836, -0.07027195949246458, -0.25594073502415055, 0.9609262979033636);
        Vec3d there = turn.rotate(new Vec3d(1_000_001, 0, -9));
        assertEquals(1, Sweep.distance(SpaceShapes.box(new Vec3d(1, 1, 3)),
                turned(at(there.x(), there.y(), there.z()), turn), SpaceShapes.box(new Vec3d(1e6, 5, 5)),
                turned(at(0, 0, 0), turn)), 1e-7);
    }

    /** Une petite boîte qui entre dans le coin d'une immense plaque : trois des coins de celle-ci sont à l'infini. */
    @Test
    void insideTheCornerOfAnImmensePlate() {
        SpaceShape small = SpaceShapes.box(new Vec3d(1, 1, 3));
        // Deux faces y donnent la même distance à l'arrondi près : choisir la plus courte fait tourner en rond.
        Quat turn = new Quat(-0.3426505419704114, -0.2699345094504322, -0.8998154591904194, -0.007622735537348246);
        assertEquals(0, Sweep.distance(small,
                turned(at(-1443052116.6913366, 6792631432.808285, 12319811640.059172), turn),
                SpaceShapes.box(new Vec3d(1e10, 5, 1e10)), turned(at(0, 0, 0), turn)));
        // Le poids du sommet lointain y est nul à l'arrondi près : l'écarter arrête la recherche au premier tour.
        turn = new Quat(-0.06446801298012736, 0.7614520804157968, -0.17738230752152173, -0.620137179591088);
        assertEquals(0, Sweep.distance(small,
                turned(at(-1144086030.4729216, -228270156.45922503, 799349669.7608595), turn),
                SpaceShapes.box(new Vec3d(1e9, 0.01, 1e9)), turned(at(0, 0, 0), turn)));
    }

    /**
     * Au bout d'une très longue forme, tout se passe comme au bout d'une courte : des sommets des deux formes y sont
     * proches, et d'autres à des millions de kilomètres.
     */
    @Test
    void theEndOfAVeryLongShapeIsAsFineAsAShortOne() {
        Random random = new Random(43);
        for (double half : new double[] {1e4, 1e6, 1e8, 1e9, 1e12}) {
            // Ce que la javadoc de Sweep annonce, pour la plus grande longueur en jeu : la diagonale d'une plaque.
            double fine = 3 * half * 1.5e-14;
            for (int i = 0; i < 3_000; i++) {
                double thick = i % 4 < 2 ? 5 : 0.01;
                boolean plate = i % 5 == 0;
                Quat turn = turn(random);
                // Même orientation une fois sur deux : des arêtes parallèles, des coins l'un en face de l'autre.
                Quat own = i % 2 == 0 ? turn : turn(random);
                SpaceShape small = switch (i % 3) {
                    case 0 -> SpaceShapes.hull(List.of(point(random, 3), point(random, 3), point(random, 3),
                            point(random, 3), point(random, 3), point(random, 3)), 0);
                    case 1 -> SpaceShapes.box(new Vec3d(1, 1, 3));
                    default -> SpaceShapes.sphere(0.5);
                };
                Vec3d end = i % 7 < 3 ? new Vec3d(random.nextInt(9) - 4, random.nextInt(19) - 9, random.nextInt(19) - 9)
                        : new Vec3d(between(random, -30, 4), between(random, -9, 9), between(random, -9, 9));
                double[] told = new double[2];
                double[] lengths = {100, half};
                for (int k = 0; k < 2; k++) {
                    double z = plate ? lengths[k] : thick;
                    Vec3d middle = new Vec3d(-lengths[k], 0, plate ? -z : 0);
                    SpaceShape shape = SpaceShapes.box(new Vec3d(lengths[k], thick, z));
                    // La petite forme reste près de l'origine : seule la longueur de l'autre change.
                    Vec3d there = turn.rotate(end.minus(middle));
                    told[k] = Sweep.distance(small, turned(at(there.x(), there.y(), there.z()), own), shape,
                            turned(at(0, 0, 0), turn));
                }
                String name = half + " m, place " + i + " at " + end;
                assertEquals(told[0], told[1], fine + 1e-9, name);
            }
        }
    }

    /** Et une chose qui arrive sur ce bout le touche au même endroit, sans que la recherche reste en plan. */
    @Test
    void theEndOfAVeryLongShapeIsHitWhereItIs() {
        Random random = new Random(44);
        for (double half : new double[] {1e4, 1e6, 1e8, 1e9}) {
            SpaceShape small = SpaceShapes.box(new Vec3d(1, 1, 3));
            int hits = 0;
            for (int i = 0; i < 2_000; i++) {
                double tolerance = i % 2 == 0 ? 0.1 : 1e-3;
                Quat turn = turn(random);
                Quat own = i % 4 < 2 ? turn : turn(random);
                Vec3d aim = new Vec3d(between(random, -20, 3), between(random, -9, 9), between(random, -9, 9));
                Vec3d way = Vectors.direction(point(random, 1)).scale(50);
                Contact[] met = new Contact[2];
                double[] lengths = {100, half};
                for (int k = 0; k < 2; k++) {
                    SpaceShape beam = SpaceShapes.box(new Vec3d(lengths[k], 5, 5));
                    Vec3d from = turn.rotate(aim.minus(way).plus(new Vec3d(lengths[k], 0, 0)));
                    Vec3d to = turn.rotate(aim.plus(way).plus(new Vec3d(lengths[k], 0, 0)));
                    Pose still = turned(at(0, 0, 0), turn);
                    met[k] = Sweep.first(small, turned(at(from.x(), from.y(), from.z()), own),
                            turned(at(to.x(), to.y(), to.z()), own), beam, still, still, tolerance).orElse(null);
                }
                String name = half + " m, way " + i + ": " + met[0] + " then " + met[1];
                if (met[0] == null || met[1] == null) {
                    // Un passage juste à la tolérance peut être dit ou non.
                    Contact one = met[0] == null ? met[1] : met[0];
                    assertTrue(one == null || i % 2 == 1 || one.converged(), name);
                    continue;
                }
                hits++;
                assertTrue(met[1].converged(), name);
                // Deux instants où l'écart est entre 99,9 et 100 % de la tolérance ; de biais, ils s'éloignent un peu.
                assertEquals(met[0].fraction(), met[1].fraction(), 1e-3, name);
            }
            assertTrue(hits > 800, hits + " hits: the drawing proves little");
        }
    }

    @Test
    void aStarAndAShipAreMeasuredFinely() {
        double radius = 7e8;
        SpaceShape star = SpaceShapes.sphere(radius);
        SpaceShape ship = SpaceShapes.box(new Vec3d(5, 3, 10));
        Quat turn = Quat.axisAngle(new Vec3d(1, 2, 3), 0.7);
        // Le coin le plus avancé vers l'étoile, compté à la main.
        double ahead = 0;
        for (int i = 0; i < 8; i++) {
            Vec3d corner = new Vec3d((i & 1) == 0 ? 5 : -5, (i & 2) == 0 ? 3 : -3, (i & 4) == 0 ? 10 : -10);
            ahead = Math.max(ahead, turn.rotate(corner).x());
        }
        Pose far = turned(at(-radius - 100, 0, 0), turn);
        assertEquals(100 - ahead, Sweep.distance(ship, far, star, at(0, 0, 0)), 1e-4);
        Contact contact = hit(Sweep.first(ship, far, turned(at(-radius + 100, 0, 0), turn), star, at(0, 0, 0),
                at(0, 0, 0), 1e-9));
        assertEquals((100 - ahead) / 200, contact.fraction(), 1e-6);
        assertNear(new Vec3d(-1, 0, 0), contact.normal(), 1e-6);
        // À cette distance un double compte par dixièmes de micromètre : demander mieux ne doit pas faire échouer.
        Random random = new Random(23);
        for (int i = 0; i < 1_000; i++) {
            Vec3d side = Vectors.direction(point(random, 1));
            Quat any = turn(random);
            Vec3d above = side.scale(radius + 90);
            Vec3d below = side.scale(radius - 90);
            Contact fine = hit(Sweep.first(ship, turned(at(above.x(), above.y(), above.z()), any),
                    turned(at(below.x(), below.y(), below.z()), any), star, at(0, 0, 0), at(0, 0, 0), 0));
            assertTrue(fine.converged(), "from " + side + ": " + fine);
            assertNear(side, fine.normal(), 1e-6);
        }
    }

    /** En rasant une planète là où une coordonnée passe une puissance de deux, l'arrondi double d'un pas à l'autre. */
    @Test
    void aGrazeWhereTheNumbersGetCoarserStillConverges() {
        Random random = new Random(31);
        double high = 0x1p22;
        double radius = high * 1.1;
        SpaceShape planet = SpaceShapes.sphere(radius);
        SpaceShape point = SpaceShapes.sphere(0);
        double along = Math.sqrt(radius * radius - high * high);
        for (int i = 0; i < 20_000; i++) {
            double tolerance = i % 3 == 0 ? 0 : Math.pow(10, between(random, -9, -6));
            // Un point de la surface tout près de cette hauteur, et une descente presque à plat vers lui, en montant.
            double off = between(random, -3, 3);
            Vec3d touched = Vectors.direction(new Vec3d(-along + off, high + off, 0)).scale(radius);
            Vec3d up = Vectors.direction(touched);
            double slope = Math.pow(10, between(random, -6, -1));
            Vec3d way = Vectors.direction(new Vec3d(up.y(), -up.x(), 0).minus(up.scale(slope))).scale(1e3);
            Vec3d from = touched.minus(way);
            Vec3d to = touched.plus(way);
            Contact contact = hit(Sweep.first(point, at(from.x(), from.y(), 0), at(to.x(), to.y(), 0), planet,
                    at(0, 0, 0), at(0, 0, 0), tolerance));
            assertTrue(contact.converged(), "way " + i + ", slope " + slope + ", within " + tolerance + " m");
        }
    }

    /** Un ellipsoïde de demi-axes 3, 1 et 0,5, grossi d'un demi-mètre. */
    private static final SpaceShape EGG = custom(3.5, 0.5, d -> {
        double length = Math.sqrt(9 * d.x() * d.x() + d.y() * d.y() + 0.25 * d.z() * d.z());
        return new Vec3d(9 * d.x() / length, d.y() / length, 0.25 * d.z() / length);
    });

    @Test
    void aCustomConvexWorks() {
        SpaceShape ball = SpaceShapes.sphere(0.5);
        Contact above = hit(sweep(ball, at(0, 12, 0), at(0, -8, 0), EGG, at(0, 0, 0)));
        assertEquals(0.5, above.fraction(), 1e-6);
        assertNear(new Vec3d(0, 1, 0), above.normal(), 1e-3);
        assertNear(new Vec3d(0, 1.5, 0), above.point().relativeTo(SpacePos.origin(SYSTEM)), 1e-2);
        assertEquals(0.5, hit(sweep(ball, at(-14, 0, 0), at(6, 0, 0), EGG, at(0, 0, 0))).fraction(), 1e-6);
        Pose quarter = turned(at(0, 0, 0), Quat.axisAngle(new Vec3d(0, 0, 1), Math.PI / 2));
        assertEquals(0.5, hit(sweep(ball, at(0, 14, 0), at(0, -6, 0), EGG, quarter)).fraction(), 1e-6, "turned");
        assertTrue(sweep(ball, at(-14, 2.1, 0), at(6, 2.1, 0), EGG, at(0, 0, 0)).isEmpty(), "over it");
        // Hors des axes, l'écart le plus petit se cherche sur la surface.
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i <= 200_000; i++) {
            double angle = Math.PI / 2 * i / 200_000;
            least = Math.min(least, Math.hypot(4 - 3 * Math.cos(angle), 3 - Math.sin(angle)));
        }
        assertEquals(least - 1, Sweep.distance(ball, at(4, 3, 0), EGG, at(0, 0, 0)), 1e-6);
        assertEquals(3.5, EGG.radius());
        assertTrue(SpaceShapes.compound(EGG.parts()).radius() >= 3.5, "the ball around holds a part of a mod too");
    }

    @Test
    void alreadyTouchingIsFractionZero() {
        SpaceShape cube = SpaceShapes.box(new Vec3d(1, 1, 1));
        Contact deep = hit(sweep(BALL, at(1, 0, 0), at(50, 0, 0), BALL, at(0, 0, 0)));
        assertEquals(0, deep.fraction(), "even when it goes away");
        assertNear(new Vec3d(1, 0, 0), deep.normal(), 1e-9);
        assertTrue(deep.converged());
        Contact through = hit(sweep(cube, at(0, 0.5, 0), at(0, 9, 0), cube, at(0, 0, 0)));
        assertEquals(0, through.fraction());
        assertNear(new Vec3d(0, 1, 0), through.normal(), 1e-9);
        Contact same = hit(sweep(cube, at(0, 0, 0), at(0, 0, 0), cube, at(0, 0, 0)));
        assertEquals(0, same.fraction());
        assertEquals(1, same.normal().length(), 1e-9);
        // Les orientations sont celles de la fin du pas.
        SpaceShape rod = SpaceShapes.capsule(new Vec3d(-5, 0, 0), new Vec3d(5, 0, 0), 0.1);
        Pose along = at(0, 0, 3);
        Pose across = turned(along, Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI / 2));
        assertEquals(0, hit(sweep(rod, along, across, BALL, at(0, 0, 0))).fraction());
        assertTrue(sweep(rod, across, along, BALL, at(0, 0, 0)).isEmpty());
    }

    @Test
    void differentSystemsNeverMeet() {
        Pose elsewhere = Pose.at(SpacePos.origin(Id.parse("t:other")));
        Pose here = at(0, 0, 0);
        assertTrue(sweep(BALL, here, here, BALL, here).isPresent(), "the same place of the same system");
        assertTrue(sweep(BALL, here, here, BALL, elsewhere).isEmpty());
        assertTrue(sweep(BALL, here, elsewhere, BALL, here).isEmpty(), "a jump between systems has no path");
        assertEquals(Double.POSITIVE_INFINITY, Sweep.distance(BALL, here, BALL, elsewhere));
        assertTrue(Sweep.ray(here.position(), new Vec3d(1, 0, 0), 1, BALL, elsewhere).isEmpty());
    }

    private static void refused(String what, Executable code) {
        assertThrows(IllegalArgumentException.class, code, what);
    }

    @Test
    void badShapesAreRefused() {
        double nan = Double.NaN;
        Vec3d zero = Vec3d.ZERO;
        refused("negative ball", () -> SpaceShapes.sphere(-1));
        refused("undefined ball", () -> SpaceShapes.sphere(nan));
        refused("negative capsule", () -> SpaceShapes.capsule(zero, zero, -0.1));
        refused("undefined end", () -> SpaceShapes.capsule(zero, new Vec3d(nan, 0, 0), 1));
        refused("negative box", () -> SpaceShapes.box(new Vec3d(1, -1, 1)));
        refused("undefined box", () -> SpaceShapes.box(new Vec3d(1, 1, nan)));
        refused("endless box", () -> SpaceShapes.box(new Vec3d(1, 1, Double.POSITIVE_INFINITY)));
        refused("hull of nothing", () -> SpaceShapes.hull(List.of(), 1));
        refused("undefined margin", () -> SpaceShapes.hull(List.of(zero), nan));
        refused("no part", () -> SpaceShapes.compound(List.of()));

        Pose here = at(0, 0, 0);
        refused("a shape of a mod without parts", () -> Sweep.distance(custom(1, List.of()), here, BALL, here));
        refused("a shape of a mod without a radius", () -> Sweep.distance(custom(nan, BALL.parts()), here, BALL, here));
        refused("a shape of a mod with a part missing", () -> Sweep.distance(
                custom(1, Arrays.asList(BALL.parts().get(0), null)), here, BALL, here));
        refused("no support", () -> Sweep.distance(custom(1, 0, d -> null), here, BALL, at(9, 0, 0)));
        refused("undefined support", () -> Sweep.distance(custom(1, 0, d -> new Vec3d(nan, 0, 0)), here, BALL, here));
        refused("undefined margin of a mod", () -> Sweep.distance(custom(1, nan, d -> d), here, BALL, here));
        refused("negative tolerance", () -> Sweep.first(BALL, here, here, BALL, here, here, -1));
        refused("negative count", () -> Sweep.first(BALL, here, here, BALL, here, here, 1, -1));
        refused("negative ray", () -> Sweep.ray(here.position(), zero, -1, BALL, here));
        refused("undefined ray", () -> Sweep.ray(here.position(), new Vec3d(nan, 0, 0), 0, BALL, here));
        refused("a part too far", () -> new SpaceShape.Part(new Vec3d(1e200, 0, 0), Quat.IDENTITY,
                BALL.parts().get(0).convex()));
    }

    @Test
    void aRayFindsTheSurface() {
        SpacePos from = at(-10, 0, 0).position();
        Pose here = at(0, 0, 0);
        OptionalDouble found = Sweep.ray(from, new Vec3d(20, 0, 0), 0, SpaceShapes.box(new Vec3d(2, 1, 1)), here);
        assertEquals(0.4, found.orElse(Double.NaN), 1e-12);
        assertEquals(0.35, Sweep.ray(from, new Vec3d(20, 0, 0), 1, SpaceShapes.box(new Vec3d(2, 1, 1)), here)
                .orElse(Double.NaN), 1e-12, "a thick ray");
        assertEquals(0.45, Sweep.ray(from, new Vec3d(20, 0, 0), 0, BALL, here).orElse(Double.NaN), 1e-12);
        assertTrue(Sweep.ray(from, new Vec3d(-20, 0, 0), 0, BALL, here).isEmpty(), "the other way");
        assertTrue(Sweep.ray(from, new Vec3d(8, 0, 0), 0, BALL, here).isEmpty(), "too short");
        assertTrue(Sweep.ray(from, Vec3d.ZERO, 0, BALL, here).isEmpty(), "still, outside");
        assertEquals(0, Sweep.ray(from, Vec3d.ZERO, 9.5, BALL, here).orElse(Double.NaN), "still, touching");
        assertEquals(0, Sweep.ray(at(0.5, 0, 0).position(), new Vec3d(20, 0, 0), 0, BALL, here).orElse(Double.NaN));
    }

    /** Rien d'infini ni d'immense ne fait attendre : ni un rayon, ni une portée, ni une forme, ni une tolérance. */
    @Test
    void nothingWithoutEndHangs() {
        double endless = Double.POSITIVE_INFINITY;
        SpacePos from = at(-1e6, 0, 0).position();
        Pose here = at(0, 0, 0);
        SpaceShape cube = SpaceShapes.box(new Vec3d(1, 1, 1));
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertEquals(0, Sweep.ray(from, new Vec3d(1, 0, 0), endless, cube, here).orElse(Double.NaN));
            for (double length : new double[] {1e13, 1e30, 1e200, Double.MAX_VALUE}) {
                double fraction = Sweep.ray(from, new Vec3d(length, 0, 0), 0, cube, here).orElse(Double.NaN);
                assertEquals(1e6 - 1, fraction * length, 1e-3, "a ray of " + length + " m");
                assertTrue(Sweep.ray(from, new Vec3d(-length, 0, 0), 0, cube, here).isEmpty());
                assertTrue(Sweep.ray(from, new Vec3d(length, length, length), 0, cube, here).isEmpty());
            }
            refused("where on an endless ray?", () -> Sweep.ray(from, new Vec3d(endless, 0, 0), 0, cube, here));
            SpaceShape everywhere = SpaceShapes.sphere(endless);
            assertEquals(0, Sweep.distance(everywhere, at(1e15, 0, 0), cube, here));
            Contact filled = hit(sweep(cube, at(-1e6, 0, 0), at(1e6, 0, 0), everywhere, here));
            assertEquals(0, filled.fraction());
            assertEquals(1, filled.normal().length(), 1e-9);
            Contact anyway = hit(Sweep.first(cube, at(-1e6, 0, 0), here, cube, here, here, endless));
            assertEquals(0, anyway.fraction(), "a tolerance without end");
            // La forme d'un mod qui ne sait pas dire sa taille.
            SpaceShape unbounded = custom(endless, cube.parts());
            Contact reached = hit(sweep(BALL, at(-1e6 - 2, 0, 0), at(1e6 - 2, 0, 0), unbounded, here));
            assertEquals(0.5, reached.fraction(), 1e-9);
        });
    }

    @Test
    void theNumberOfStepsIsTheCallersChoice() {
        SpaceShape cube = SpaceShapes.box(new Vec3d(1, 2, 3));
        Pose turned = turned(at(0, 0, 0), Quat.axisAngle(new Vec3d(1, 1, 0), 0.6));
        Pose from = at(-20, 2.2, 1);
        Pose to = at(20, 1.8, 1);
        Contact full = hit(sweep(EGG, from, to, cube, turned));
        assertTrue(full.converged());
        Contact short1 = hit(Sweep.first(EGG, from, to, cube, turned, turned, TOLERANCE, 1));
        assertFalse(short1.converged(), "one step is not enough");
        assertTrue(short1.fraction() < full.fraction(), "and it never says a contact later than it is");
        Contact without = hit(Sweep.first(EGG, from, to, cube, turned, turned, TOLERANCE, 0));
        assertEquals(full, without, "without a limit");
    }

    /** Sans limite de pas, un effleurement, une tolérance nulle et un appui faux s'arrêtent quand même. */
    @Test
    void withoutALimitItStillEnds() {
        Pose here = at(0, 0, 0);
        SpaceShape cube = SpaceShapes.box(new Vec3d(1, 1, 1));
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            assertTrue(Sweep.first(BALL, at(-9, 1, 0), at(9, 1, 0), BALL, here, here, 0, 0).isPresent(), "a plain hit");
            for (double aside : new double[] {2, Math.nextDown(2.0), 2 - 1e-13, 2 - 1e-9}) {
                Sweep.first(BALL, at(-9, aside, 0), at(9, aside, 0), BALL, here, here, 0, 0);
                Sweep.first(cube, at(-9, aside, 0.3), at(9, aside, 0.3), cube, here, here, 0, 0);
                Sweep.first(EGG, at(-9, aside, 0), at(9, aside, 0), EGG, here, here, 0, 0);
            }
            SpaceShape liar = custom(5, 0, d -> new Vec3d(Math.sin(1e5 * d.x()), Math.cos(1e5 * d.y()), d.z() * 3));
            Random random = new Random(3);
            for (int i = 0; i < 500; i++) {
                Vec3d aside = point(random, 4);
                Sweep.first(liar, at(-9, aside.y(), aside.z()), at(9, aside.y(), aside.x()), cube, here, here, 0, 0);
                Sweep.ray(at(-9, aside.y(), aside.z()).position(), new Vec3d(18, 0, 0), 0, liar, here);
                Sweep.distance(liar, at(aside.x(), 5, 0), cube, here);
            }
        });
    }

    @Test
    void theBallAroundHoldsTheShape() {
        Random random = new Random(11);
        for (int i = 0; i < 500; i++) {
            Known known = any(random);
            double furthest = 0;
            for (Blob blob : known.blobs()) {
                for (Vec3d point : blob.points()) {
                    furthest = Math.max(furthest, point.length() + blob.margin());
                }
            }
            double radius = known.shape().radius();
            assertTrue(radius >= furthest - 1e-12, radius + " m do not hold a point at " + furthest);
            assertTrue(radius <= furthest * 2, radius + " m for a shape of " + furthest);
        }
    }
}
