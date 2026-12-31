package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * L'écart entre deux noyaux convexes, par l'algorithme de Gilbert, Johnson et Keerthi : le point le plus proche de
 * l'origine dans la différence {@code a - b}, cherché de sommet en sommet.
 *
 * <p>Il est rendu encadré, et les deux bornes tiennent quoi qu'il arrive à la recherche : un plan sépare les noyaux
 * d'au moins {@link Gap#near}, et deux de leurs points sont à {@link Gap#far}. Une fonction d'appui fausse écarte les
 * bornes sans empêcher la recherche de finir.
 */
final class Gjk {
    /** Un noyau lisse demande une vingtaine de tours ; au-delà de ceux-ci, on ne gagne plus rien. */
    private static final int ROUNDS = 128;

    private final Core a;
    private final Core b;
    private final Vec3d at;
    /** Les sommets qui portent le point le plus proche, un à quatre, et leur poids ; le premier a ce qui reste. */
    private final Vertex[] kept = new Vertex[4];
    private final double[] weights = new double[4];
    private int count;
    /** La plus grande coordonnée vue, qui donne le grain des nombres. */
    private double largest;

    private Gjk(Core a, Core b, Vec3d at) {
        this.a = a;
        this.b = b;
        this.at = at;
        largest = Vectors.largest(at);
    }

    /** Une partie de forme, tournée comme la chose, placée par rapport à la position de celle-ci. */
    record Core(SpaceShape.Convex convex, Vec3d centre, Quat turn, Quat back, double margin) {
        static Core of(SpaceShape.Part part, Quat orientation) {
            Quat turn = orientation.multiply(part.turn());
            return new Core(part.convex(), orientation.rotate(part.offset()), turn, turn.conjugate(),
                    SpaceShapes.requireMargin(part.convex().margin()));
        }

        Vec3d support(Vec3d direction) {
            return turn.rotate(Vectors.require(convex.support(back.rotate(direction)), "a support point")).plus(centre);
        }
    }

    /**
     * L'écart de deux noyaux, marges non comptées.
     *
     * @param near     minorant ; négatif quand aucun plan ne les sépare
     * @param far      majorant, zéro quand ils se touchent
     * @param normal   unitaire, de {@code b} vers {@code a} : celle du plan qui donne {@code near} s'il y en a un
     * @param onSecond le point de {@code b} le plus proche, par rapport à la position de sa chose
     * @param grain    ce que l'arrondi peut cacher, en mètres
     */
    record Gap(double near, double far, Vec3d normal, Vec3d onSecond, double grain) {
    }

    /** Un sommet de la différence, et le point de {@code b} d'où il vient. */
    private record Vertex(Vec3d point, Vec3d onSecond) {
    }

    /**
     * @param at       de la position de la chose de {@code b} à celle de la chose de {@code a}
     * @param accuracy l'écart permis entre les deux bornes, en mètres
     * @param guess    une direction unitaire de {@code b} vers {@code a}, pour commencer ; rendue comme normale quand
     *                 les noyaux se traversent
     */
    static Gap gap(Core a, Core b, Vec3d at, double accuracy, Vec3d guess) {
        return new Gjk(a, b, at).search(accuracy, guess);
    }

    private Gap search(double accuracy, Vec3d guess) {
        Vec3d normal = guess;
        Vertex fresh = furthest(guess);
        kept[0] = fresh;
        count = 1;
        Vec3d nearest = fresh.point();
        double near = Vectors.dot(nearest, guess);
        double far = nearest.length();
        for (int round = 1; round < ROUNDS && !settled(near, far, accuracy); round++) {
            Vec3d way = Vectors.direction(nearest);
            fresh = furthest(way);
            double plane = Vectors.dot(fresh.point(), way);
            if (plane > near) {
                near = plane;
                normal = way;
            }
            if (settled(near, far, accuracy)) {
                break;
            }
            nearest = add(fresh, far);
            if (nearest == null) {
                break;
            }
            far = nearest.length();
        }
        double grain = grain();
        if (near < -grain) {
            // Aucun plan ne sépare : la recherche s'est arrêtée trop tôt, ou les noyaux se traversent.
            Vec3d way = far > grain ? Vectors.direction(combine(false)) : null;
            normal = way == null ? guess : way;
        }
        return new Gap(near, far, normal, combine(true), grain);
    }

    private boolean settled(double near, double far, double accuracy) {
        return far <= grain() || far - near <= Math.max(accuracy, grain());
    }

    private double grain() {
        return 16 * Math.ulp(largest);
    }

    /** Le sommet de la différence le moins avancé dans cette direction. */
    private Vertex furthest(Vec3d direction) {
        Vec3d first = a.support(new Vec3d(-direction.x(), -direction.y(), -direction.z()));
        Vec3d second = b.support(direction);
        Vec3d point = at.plus(first).minus(second);
        largest = Math.max(largest, Math.max(Vectors.largest(first), Math.max(Vectors.largest(second),
                Vectors.largest(point))));
        return new Vertex(point, second);
    }

    /**
     * Ajoute un sommet et garde ceux qui portent le nouveau point le plus proche, parmi toutes les faces qui passent
     * par lui. Chaque candidat est un vrai point du solide : sa distance est un majorant, si aplati que soit le
     * simplexe.
     *
     * @return le point le plus proche, ou {@code null} s'il ne l'est pas plus que {@code far}
     */
    private Vec3d add(Vertex fresh, double far) {
        Vec3d f = fresh.point();
        Vec3d toOrigin = new Vec3d(-f.x(), -f.y(), -f.z());
        Vertex[] others = new Vertex[3];
        Vec3d[] edges = new Vec3d[3];
        int old = Math.min(count, 3);
        for (int i = 0; i < old; i++) {
            others[i] = kept[i];
            edges[i] = kept[i].point().minus(f);
        }
        double[] best = null;
        Vec3d nearest = null;
        double least = far;
        // Chaque bit dit si l'ancien sommet de ce rang est pris avec le nouveau.
        for (int taken = 0; taken < 1 << old; taken++) {
            double[] shares = shares(toOrigin, edges, taken);
            if (shares == null) {
                continue;
            }
            Vec3d point = f;
            for (int i = 0; i < old; i++) {
                if (shares[i] > 0) {
                    point = Vectors.along(point, edges[i], shares[i]);
                }
            }
            double length = point.length();
            if (length < least) {
                least = length;
                nearest = point;
                best = shares;
            }
        }
        if (nearest == null) {
            return null;
        }
        kept[0] = fresh;
        count = 1;
        for (int i = 0; i < old; i++) {
            if (best[i] > 0) {
                kept[count] = others[i];
                weights[count++] = best[i];
            }
        }
        return nearest;
    }

    /**
     * Le poids de chaque ancien sommet pris, quand le point le plus proche tombe à l'intérieur de ce qu'ils forment
     * avec le nouveau ; {@code null} s'il est ailleurs, donc sur une face plus petite.
     */
    private static double[] shares(Vec3d toOrigin, Vec3d[] edges, int taken) {
        double[] shares = new double[3];
        int first = Integer.numberOfTrailingZeros(taken);
        switch (Integer.bitCount(taken)) {
            case 0:
                return shares;
            case 1: {
                Vec3d edge = edges[first];
                shares[first] = Vectors.dot(toOrigin, edge) / Vectors.dot(edge, edge);
                break;
            }
            case 2: {
                int second = 31 - Integer.numberOfLeadingZeros(taken);
                Vec3d normal = Vectors.cross(edges[first], edges[second]);
                double square = Vectors.dot(normal, normal);
                shares[first] = Vectors.dot(Vectors.cross(toOrigin, edges[second]), normal) / square;
                shares[second] = Vectors.dot(Vectors.cross(edges[first], toOrigin), normal) / square;
                break;
            }
            default: {
                Vec3d side = Vectors.cross(edges[1], edges[2]);
                double volume = Vectors.dot(edges[0], side);
                shares[0] = Vectors.dot(toOrigin, side) / volume;
                shares[1] = Vectors.dot(toOrigin, Vectors.cross(edges[2], edges[0])) / volume;
                shares[2] = Vectors.dot(toOrigin, Vectors.cross(edges[0], edges[1])) / volume;
                break;
            }
        }
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            if ((taken & 1 << i) != 0) {
                // Écrit pour refuser aussi NaN et l'infini, ce que rend un simplexe plat.
                if (!(shares[i] > 0)) {
                    return null;
                }
                sum += shares[i];
            }
        }
        return sum < 1 ? shares : null;
    }

    /** Le point le plus proche dans la différence, ou celui de {@code b} qui lui répond. */
    private Vec3d combine(boolean second) {
        Vec3d sum = second ? kept[0].onSecond() : kept[0].point();
        Vec3d origin = sum;
        for (int i = 1; i < count; i++) {
            Vec3d other = second ? kept[i].onSecond() : kept[i].point();
            sum = Vectors.along(sum, other.minus(origin), weights[i]);
        }
        return sum;
    }
}
