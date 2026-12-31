package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.orbits.OrbitElements;

/** Finds the motion a thing follows when nothing but the pull of one body acts on it. */
public final class OrbitFit {
    /**
     * Plus près que cela de la vitesse de libération, en écart relatif d'énergie, le demi-grand axe devient si long que
     * les lois perdent la place au périastre : la vitesse est poussée jusque-là, ce qui la change d'un demi-millionième
     * au plus.
     */
    private static final double PARABOLA = 1e-6;

    /**
     * Loin de l'astre, c'est le demi-grand axe le plus long d'une orbite fermée qui décide jusqu'où pousser ; jamais au
     * delà de cet écart, qui change la vitesse d'un vingtième.
     */
    private static final double FARTHEST_PUSH = 0.1;

    /** Sous ce carré, relatif à celui d'un cercle, la trajectoire est une droite aux yeux d'un double. */
    private static final double FLAT = 1e-12;

    private OrbitFit() {
    }

    /**
     * {@return the motion of a thing from its state at one moment}
     *
     * <ul>
     * <li>{@link Motion#KEPLER} when it stays around the body;</li>
     * <li>{@link Motion#HYPERBOLIC} when it goes fast enough to leave it, escape speed included;</li>
     * <li>{@link Motion#LINEAR} when there is nothing to turn around ({@code mu} is zero or less), and when it falls
     * straight to the body or rises straight from it: less than a thousandth of a radian from the vertical near escape
     * speed, a millionth far from it. The thing then keeps its velocity: whoever wants it to be pulled computes that
     * itself, and fits again.</li>
     * </ul>
     *
     * <p>At {@code time}, the motion gives the position and the velocity back to about one part in a million, and
     * usually far better. It is coarser next to the body on a closed orbit stretched more than ten thousand times,
     * where the {@link Motion#KEPLER} law itself is.
     *
     * <p>Near escape speed the velocity is made slightly greater, its direction kept. No law can write a parabola, nor
     * a closed orbit whose half axis is beyond {@link OrbitElements#MAX}, so the thing gets the open path next to it.
     * At {@code r} metres from the body, the velocity changes by at most:
     * <ul>
     * <li>half a millionth of itself, up to 1e9 metres;</li>
     * <li>about {@code r / 2e15} of itself from there on: 75 millionths at 1.5e11 metres, the distance from the Earth
     * to the Sun;</li>
     * <li>about a twentieth of itself, from 1e14 metres on.</li>
     * </ul>
     * Exactly at escape speed it is half of that.
     *
     * <p>Two kinds of closed orbits cannot be written and are too far from escape speed for that. They are
     * {@link Motion#LINEAR} too: a turn shorter than one second or longer than {@link OrbitElements#MAX} seconds, and,
     * farther than 1e14 metres from the body only, a half axis beyond {@link OrbitElements#MAX}.
     *
     * @param position from the centre of the body to the thing, in metres, in the axes of the system
     * @param velocity next to the body, in metres per second of universe time, in the same axes
     * @param mu       the pull of the body: its surface gravity times the square of its radius, in cubic metres per
     *                 square second
     * @param time     the universe time of this state, in seconds
     * @throws IllegalArgumentException if a value is not finite
     */
    public static Motion of(Vec3d position, Vec3d velocity, double mu, double time) {
        if (!position.isFinite() || !velocity.isFinite() || !Double.isFinite(mu) || !Double.isFinite(time)) {
            throw new IllegalArgumentException(
                    "the state must be finite: " + position + ", " + velocity + ", mu " + mu + ", time " + time);
        }
        Motion orbit = null;
        if (mu > 0) {
            try {
                orbit = orbit(position, velocity, mu, time);
            } catch (IllegalArgumentException e) {
                // Une orbite fermée que ses propres bornes refusent, ou un nombre qui a débordé.
                orbit = null;
            }
        }
        return orbit == null ? Motion.linear(position, velocity, time) : orbit;
    }

    /** L'orbite de cet état, ou {@code null} si c'est une chute droite. */
    private static Motion orbit(Vec3d position, Vec3d velocity, double mu, double time) {
        double r = position.length();
        double square = velocity.dot(velocity);
        // L'inverse du demi-grand axe, en rayons : positif sur une orbite fermée, zéro à la vitesse de libération.
        double inverse = 2 - r * square / mu;
        Vec3d v = velocity;
        // Un peu plus que juste ce qu'il faut : l'arrondi ne doit pas laisser une orbite fermée un cheveu trop grande.
        double push = Math.max(PARABOLA, Math.min(r / OrbitElements.MAX * (1 + 1e-9), FARTHEST_PUSH));
        if (Math.abs(inverse) < push) {
            v = velocity.scale(Math.sqrt((2 + push) * mu / r / square));
            inverse = -push;
        }
        double axis = r / Math.abs(inverse);
        // Les axes d'une orbite ont z en haut ; ceux d'un système, y. Échanger les deux ramène l'un à l'autre.
        Vec3d p = new Vec3d(position.x(), position.z(), position.y());
        Vec3d q = new Vec3d(v.x(), v.z(), v.y());
        Vec3d spin = p.cross(q);
        double flat = spin.dot(spin) / (mu * axis);
        if (!(flat > FLAT)) {
            return null;
        }
        double tilt = Math.hypot(spin.x(), spin.y());
        double node = tilt > 0 ? Math.atan2(spin.x(), -spin.y()) : 0;
        double inclination = Math.atan2(tilt, spin.z());
        // Où l'on est dans le plan, compté depuis le nœud ascendant.
        double size = spin.length();
        Vec3d toNode = new Vec3d(Math.cos(node), Math.sin(node), 0);
        Vec3d ahead = spin.scale(1 / size).cross(toNode);
        double along = Math.atan2(p.dot(ahead), p.dot(toNode));
        double climb = p.dot(q) / Math.sqrt(mu * axis);
        double motion = Math.sqrt(mu / axis) / axis;
        return inverse > 0
                ? closed(axis, 1 - inverse, climb, motion, inclination, node, along, time)
                : open(axis, flat, climb, motion, inclination, node, along, time);
    }

    /** Une ellipse : {@code level} est e cos E, {@code climb} e sin E, {@code along} l'angle depuis le nœud. */
    private static Motion closed(double axis, double level, double climb, double motion, double inclination,
            double node, double along, double time) {
        double e = Math.hypot(level, climb);
        double anomaly = Math.atan2(climb, level);
        double seen = Math.atan2(Math.sqrt(1 - e * e) * Math.sin(anomaly), Math.cos(anomaly) - e);
        double period = 2 * Math.PI / motion;
        // Le reste par la période d'abord, comme la loi : une grande date y perdrait sa précision.
        double epoch = anomaly - climb - 2 * Math.PI * ((time % period) / period);
        return Motion.kepler(new OrbitElements(axis, e, inclination, node, along - seen, epoch, period));
    }

    /** Une hyperbole : {@code flat} est e² - 1, {@code climb} e sinh H, {@code along} l'angle depuis le nœud. */
    private static Motion open(double axis, double flat, double climb, double motion, double inclination, double node,
            double along, double time) {
        double e = Math.sqrt(1 + flat);
        double anomaly = asinh(climb / e);
        double seen = Math.atan2(Math.sqrt(e * e - 1) * Math.sinh(anomaly), e - Math.cosh(anomaly));
        if (!(axis > 0 && e > 1 && motion > 0)) {
            return null;
        }
        return Motion.hyperbolic(axis, e, inclination, node, along - seen, climb - anomaly - motion * time, motion);
    }

    private static double asinh(double value) {
        double size = Math.abs(value);
        return Math.copySign(Math.log1p(size + size * (size / (1 + Math.hypot(1, size)))), value);
    }
}
