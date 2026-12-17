package fr.eriniumgroup.space.core.coordinates;

/**
 * Orientation, en quaternion unitaire : la rotation du repère d'une chose vers celui qui la contient (les axes sont
 * décrits sur {@link Pose}). La valeur donnée est ramenée à la longueur un.
 *
 * @param x partie vectorielle, est
 * @param y partie vectorielle, haut
 * @param z partie vectorielle, sud
 * @param w partie scalaire
 */
public record Quat(double x, double y, double z, double w) {
    /** Aucune rotation. */
    public static final Quat IDENTITY = new Quat(0, 0, 0, 1);

    /**
     * Ramène le quaternion à la longueur un.
     *
     * @param x partie vectorielle, est
     * @param y partie vectorielle, haut
     * @param z partie vectorielle, sud
     * @param w partie scalaire
     * @throws IllegalArgumentException s'il est nul, infini ou indéfini
     */
    public Quat {
        double square = x * x + y * y + z * z + w * w;
        if (!(square > 0) || !Double.isFinite(square)) {
            throw new IllegalArgumentException("not a rotation: " + x + ", " + y + ", " + z + ", " + w);
        }
        // Une valeur déjà unitaire reste telle quelle : relue d'une sauvegarde, elle doit rester égale à elle-même.
        if (Math.abs(square - 1) > 1e-12) {
            double length = Math.sqrt(square);
            x /= length;
            y /= length;
            z /= length;
            w /= length;
        }
    }

    /**
     * {@return la rotation d'un angle autour d'un axe, selon la règle de la main droite}
     *
     * @param axis    l'axe, de longueur quelconque non nulle
     * @param radians l'angle
     * @throws IllegalArgumentException si l'axe est nul
     */
    public static Quat axisAngle(Vec3d axis, double radians) {
        double length = axis.length();
        if (!(length > 0)) {
            throw new IllegalArgumentException("a rotation needs an axis");
        }
        double s = Math.sin(radians / 2) / length;
        return new Quat(axis.x() * s, axis.y() * s, axis.z() * s, Math.cos(radians / 2));
    }

    /**
     * {@return la rotation qui applique {@code first}, puis celle-ci}
     *
     * @param first la rotation appliquée d'abord
     */
    public Quat multiply(Quat first) {
        return new Quat(
                w * first.x + x * first.w + y * first.z - z * first.y,
                w * first.y - x * first.z + y * first.w + z * first.x,
                w * first.z + x * first.y - y * first.x + z * first.w,
                w * first.w - x * first.x - y * first.y - z * first.z);
    }

    /** {@return la rotation inverse} */
    public Quat conjugate() {
        return new Quat(-x, -y, -z, w);
    }

    /**
     * {@return le vecteur tourné}
     *
     * @param v le vecteur
     */
    public Vec3d rotate(Vec3d v) {
        double tx = 2 * (y * v.z() - z * v.y());
        double ty = 2 * (z * v.x() - x * v.z());
        double tz = 2 * (x * v.y() - y * v.x());
        return new Vec3d(v.x() + w * tx + y * tz - z * ty, v.y() + w * ty + z * tx - x * tz,
                v.z() + w * tz + x * ty - y * tx);
    }

    /**
     * {@return l'orientation intermédiaire, par le plus court chemin}
     *
     * @param target   l'orientation visée
     * @param fraction de 0 (celle-ci) à 1 (la visée)
     */
    public Quat slerp(Quat target, double fraction) {
        double dot = x * target.x + y * target.y + z * target.z + w * target.w;
        double sign = dot < 0 ? -1 : 1;
        dot *= sign;
        double from = 1 - fraction;
        double to = fraction;
        if (dot < 0.9995) {
            double angle = Math.acos(dot);
            double sine = Math.sin(angle);
            from = Math.sin(from * angle) / sine;
            to = Math.sin(to * angle) / sine;
        }
        to *= sign;
        return new Quat(x * from + target.x * to, y * from + target.y * to, z * from + target.z * to,
                w * from + target.w * to);
    }
}
