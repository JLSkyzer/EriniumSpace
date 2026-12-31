package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Vec3d;

/** Les opérations de vecteurs dont la géométrie de ce paquet a besoin. */
final class Vectors {
    static final Vec3d UP = new Vec3d(0, 1, 0);

    private Vectors() {
    }

    static double dot(Vec3d a, Vec3d b) {
        return a.x() * b.x() + a.y() * b.y() + a.z() * b.z();
    }

    static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x());
    }

    /** La plus grande coordonnée en valeur absolue ; NaN si l'une d'elles l'est. */
    static double largest(Vec3d v) {
        return Math.max(Math.abs(v.x()), Math.max(Math.abs(v.y()), Math.abs(v.z())));
    }

    /** La direction de ce vecteur, si petit ou si grand soit-il ; {@code null} s'il est nul. */
    static Vec3d direction(Vec3d v) {
        double largest = largest(v);
        if (!(largest > 0)) {
            return null;
        }
        // Ramené près de un d'abord : le carré d'un très petit ou d'un très grand nombre se perd.
        Vec3d near = new Vec3d(v.x() / largest, v.y() / largest, v.z() / largest);
        return near.scale(1 / near.length());
    }

    /** {@code start + way × fraction}, arrondi une seule fois. */
    static Vec3d along(Vec3d start, Vec3d way, double fraction) {
        return new Vec3d(Math.fma(way.x(), fraction, start.x()), Math.fma(way.y(), fraction, start.y()),
                Math.fma(way.z(), fraction, start.z()));
    }

    /** Refuse un point absent, infini, indéfini, ou trop loin pour que son carré se multiplie encore. */
    static Vec3d require(Vec3d point, String what) {
        if (point == null || !(largest(point) <= SpaceShapes.FARTHEST)) {
            throw new IllegalArgumentException(
                    what + " must be finite, and within " + SpaceShapes.FARTHEST + " m: " + point);
        }
        return point;
    }
}
