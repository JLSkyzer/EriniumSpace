package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * L'écart entre deux noyaux convexes, par l'algorithme de Gilbert, Johnson et Keerthi : le point le plus proche de
 * l'origine dans la différence {@code a - b}, cherché de sommet en sommet.
 *
 * <p>Il est rendu encadré, et les deux bornes tiennent au grain près, quoi qu'il arrive à la recherche : un plan
 * sépare les noyaux d'au moins {@link Gap#near}, et deux de leurs points sont à {@link Gap#far}. Une fonction d'appui
 * fausse écarte les bornes sans empêcher la recherche de finir.
 */
final class Gjk {
    /** Un noyau lisse demande une vingtaine de tours ; au-delà de ceux-ci, on ne gagne plus rien. */
    private static final int ROUNDS = 128;

    /**
     * Ce que l'arrondi peut ôter ou ajouter au poids d'un sommet. Un sommet à des millions de kilomètres n'a souvent
     * qu'un poids nul à cela près : le point le plus proche est à l'autre bout de l'arête. Il compte quand même, car la
     * direction doit être perpendiculaire à cette arête. Sur sa longueur, c'est de l'ordre du grain des nombres.
     */
    private static final double HAIR = 0x1p-50;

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
        double near = nearest.dot(guess);
        double far = nearest.length();
        double closest = far;
        for (int round = 1; round < ROUNDS && !settled(near, far, accuracy); round++) {
            Vec3d way = Vectors.direction(nearest);
            fresh = furthest(way);
            double plane = fresh.point().dot(way);
            if (plane > near) {
                near = plane;
                normal = way;
            }
            if (settled(near, far, accuracy)) {
                break;
            }
            Vec3d next = add(fresh, closest);
            if (next == null) {
                break;
            }
            nearest = next;
            far = nearest.length();
            closest = Math.min(closest, far);
        }
        double grain = grain();
        if (near < -grain) {
            // Aucun plan ne sépare : la recherche s'est arrêtée trop tôt, ou les noyaux se traversent.
            normal = far > grain ? Vectors.direction(nearest) : guess;
        }
        return new Gap(near, far, normal, onSecond(), grain);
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
     * <p>Quand le sommet ajouté est un million de fois plus loin que l'écart, celui-ci ne baisse que d'une part de
     * l'arrondi, et plusieurs faces donnent la même distance. Ce qui les départage est leur direction : la bonne est
     * celle qui laisse tous les sommets connus le plus loin devant l'origine. La distance peut donc remonter, mais
     * jamais de plus que le grain au-dessus de la plus petite trouvée.
     *
     * @param closest la plus petite distance trouvée jusqu'ici
     * @return le point le plus proche, ou {@code null} si ce sommet n'apprend plus rien
     */
    private Vec3d add(Vertex fresh, double closest) {
        for (int i = 0; i < count; i++) {
            if (kept[i].point().equals(fresh.point())) {
                return null;
            }
        }
        Vertex[] others = new Vertex[3];
        Vec3d[] edges = new Vec3d[3];
        int old = Math.min(count, 3);
        for (int i = 0; i < old; i++) {
            others[i] = kept[i];
            edges[i] = kept[i].point().minus(fresh.point());
        }
        double grain = grain();
        double[] best = null;
        int face = 0;
        Vec3d nearest = null;
        double highest = Double.NEGATIVE_INFINITY;
        // Chaque bit dit si l'ancien sommet de ce rang est pris avec le nouveau.
        for (int taken = 0; taken < 1 << old; taken++) {
            double[] shares = new double[3];
            Vec3d point = nearest(fresh.point(), edges, taken, shares);
            double length = point == null ? Double.NaN : point.length();
            if (!(length < closest + grain)) {
                continue;
            }
            double ahead = length > grain ? ahead(point, fresh, others, old) / length : Double.POSITIVE_INFINITY;
            if (nearest == null || ahead > highest) {
                highest = ahead;
                nearest = point;
                best = shares;
                face = taken;
            }
        }
        if (nearest == null) {
            return null;
        }
        kept[0] = fresh;
        count = 1;
        for (int i = 0; i < old; i++) {
            if ((face & 1 << i) != 0) {
                kept[count] = others[i];
                weights[count++] = best[i];
            }
        }
        return nearest;
    }

    /** Jusqu'où, dans la direction de ce point et multiplié par sa longueur, tous les sommets connus sont devant. */
    private static double ahead(Vec3d point, Vertex fresh, Vertex[] others, int old) {
        double least = point.dot(fresh.point());
        for (int i = 0; i < old; i++) {
            least = Math.min(least, point.dot(others[i].point()));
        }
        return least;
    }

    /**
     * Le point le plus proche de l'origine sur ce que le nouveau sommet forme avec les anciens pris ; {@code null} s'il
     * tombe à côté, donc sur une face plus petite.
     *
     * <p>Il est cherché le long d'axes rendus perpendiculaires, ce qui compte étant projeté deux fois. Des produits
     * vectoriels seraient plus courts à écrire, mais leur erreur se multiplie par la longueur de la forme sur sa
     * largeur ; ici elle reste celle des sommets, et la direction rendue est bien perpendiculaire à la face.
     *
     * @param shares reçoit le poids de chaque ancien sommet
     */
    private static Vec3d nearest(Vec3d fresh, Vec3d[] edges, int taken, double[] shares) {
        int first = Integer.numberOfTrailingZeros(taken);
        switch (Integer.bitCount(taken)) {
            case 0:
                return fresh;
            case 1: {
                Vec3d x = edges[first];
                double xx = x.dot(x);
                shares[first] = -fresh.dot(x) / xx;
                return inside(shares, taken) ? off(off(fresh, x, xx), x, xx) : null;
            }
            case 2: {
                int second = 31 - Integer.numberOfLeadingZeros(taken);
                Vec3d x = edges[first];
                double xx = x.dot(x);
                Vec3d y = off(edges[second], x, xx);
                double yy = y.dot(y);
                Vec3d point = off(fresh, x, xx);
                shares[second] = -point.dot(y) / yy;
                shares[first] = -(fresh.dot(x) + shares[second] * edges[second].dot(x)) / xx;
                if (!inside(shares, taken)) {
                    return null;
                }
                y = off(y, x, xx);
                yy = y.dot(y);
                return off(off(off(point, y, yy), x, xx), y, yy);
            }
            default: {
                Vec3d x = edges[0];
                double xx = x.dot(x);
                Vec3d y = off(off(edges[1], x, xx), x, xx);
                double yy = y.dot(y);
                Vec3d z = off(off(off(off(edges[2], x, xx), y, yy), x, xx), y, yy);
                double zz = z.dot(z);
                Vec3d point = off(off(fresh, x, xx), y, yy);
                shares[2] = -point.dot(z) / zz;
                shares[1] = -(fresh.dot(y) + shares[2] * edges[2].dot(y)) / yy;
                shares[0] = -(fresh.dot(x) + shares[1] * edges[1].dot(x) + shares[2] * edges[2].dot(x)) / xx;
                // L'origine est dans le solide : le point trouvé est elle-même, à l'arrondi près.
                return inside(shares, taken) ? off(off(off(off(point, z, zz), x, xx), y, yy), z, zz) : null;
            }
        }
    }

    /** Vrai si aucun sommet pris n'a une part négative, le nouveau non plus ; faux pour NaN, d'un simplexe plat. */
    private static boolean inside(double[] shares, int taken) {
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            if ((taken & 1 << i) != 0 && !(shares[i] >= -HAIR)) {
                return false;
            }
            sum += shares[i];
        }
        return sum <= 1 + HAIR;
    }

    /** Ce vecteur sans sa part le long de cet axe, dont on donne le carré de la longueur. */
    private static Vec3d off(Vec3d v, Vec3d axis, double square) {
        return Vectors.along(v, axis, -v.dot(axis) / square);
    }

    /** Le point de {@code b} qui répond au point le plus proche. */
    private Vec3d onSecond() {
        Vec3d origin = kept[0].onSecond();
        Vec3d sum = origin;
        for (int i = 1; i < count; i++) {
            sum = Vectors.along(sum, kept[i].onSecond().minus(origin), weights[i]);
        }
        return sum;
    }
}
