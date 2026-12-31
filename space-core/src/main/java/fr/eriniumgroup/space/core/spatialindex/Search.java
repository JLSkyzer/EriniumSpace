package fr.eriniumgroup.space.core.spatialindex;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.spatial.Sweep;
import java.util.Optional;

/**
 * Ce qu'on cherche : une boule, ou le chemin d'une boule, sous la forme d'une direction et d'une longueur, qui peut
 * être infinie. Les deux index posent la même question à chaque chose, et rendent donc la même réponse.
 *
 * <p>Oublier une chose est interdit, en rendre une de trop ne l'est pas : chaque comparaison laisse la place de
 * l'arrondi, mesurée sur les nombres qui y entrent. Rien n'est élargi d'avance dans l'arbre, qui ne sait pas d'où
 * viendra la question.
 */
final class Search {
    /** Une trentaine d'unités du dernier rang, pour une dizaine d'opérations. */
    private static final double ROUNDING = 0x1p-48;
    /**
     * Pour ce qui contient d'autres choses, huit fois plus : ce qui est touché à l'arrondi près ne doit pas se perdre
     * plus haut, là où les longueurs sont comptées depuis un autre repère.
     */
    private static final double WIDE = 0x1p-45;

    private final SpacePos from;
    private final Vec3d way;
    private final double length;
    private final double radius;

    /**
     * @param motion le chemin entier ; une composante infinie n'a pas de fin, et les autres ne comptent plus
     * @throws IllegalArgumentException si le rayon est négatif, ou si un nombre est indéfini
     */
    Search(SpacePos from, Vec3d motion, double radius) {
        if (!(radius >= 0)) {
            throw new IllegalArgumentException("the radius of a search must be zero or more: " + radius);
        }
        double largest = Math.max(Math.abs(motion.x()), Math.max(Math.abs(motion.y()), Math.abs(motion.z())));
        if (Double.isNaN(largest)) {
            throw new IllegalArgumentException("the motion of a search must be made of numbers: " + motion);
        }
        this.from = from;
        this.radius = radius;
        if (largest == 0) {
            way = Vec3d.ZERO;
            length = 0;
            return;
        }
        // Ramené près de un d'abord : la longueur d'un vecteur immense ou infime ne tient pas dans un double.
        boolean endless = largest == Double.POSITIVE_INFINITY;
        Vec3d near = endless ? new Vec3d(endless(motion.x()), endless(motion.y()), endless(motion.z()))
                : new Vec3d(motion.x() / largest, motion.y() / largest, motion.z() / largest);
        way = near.scale(1 / near.length());
        length = near.length() * largest;
    }

    private static double endless(double component) {
        return Double.isInfinite(component) ? Math.signum(component) : 0;
    }

    Id system() {
        return from.system();
    }

    /** La même question posée depuis ce repère ; vide s'il n'a pas de place, ou s'il est dans un autre système. */
    Optional<Probe> from(Optional<Pose> frame) {
        return frame.map(Pose::position).filter(position -> position.system().equals(from.system()))
                .map(position -> new Probe(Sweep.between(position, from)));
    }

    /** Une recherche vue d'un repère. */
    final class Probe {
        private final Vec3d origin;
        private final double away;

        private Probe(Vec3d origin) {
            this.origin = origin;
            away = origin.length();
        }

        /** Vrai si la recherche touche cette boule. */
        boolean touches(Vec3d centre, double reach) {
            return touches(centre, reach, ROUNDING);
        }

        /** Vrai si la recherche peut toucher quelque chose dans cette boule. */
        boolean mayTouchWithin(Vec3d centre, double reach) {
            return touches(centre, reach, WIDE);
        }

        private boolean touches(Vec3d centre, double reach, double rounding) {
            Vec3d to = centre.minus(origin);
            double ahead = Math.max(0, Math.min(length,
                    to.x() * way.x() + to.y() * way.y() + to.z() * way.z()));
            double distance = to.minus(way.scale(ahead)).length();
            double slack = rounding * (1 + away + centre.length() + ahead + reach + radius);
            // Écrit à l'envers pour garder ce qu'un débordement rend infini ou indéfini, plutôt que de l'oublier.
            return !(distance > reach + radius + slack) || distance == Double.POSITIVE_INFINITY;
        }

        /** Vrai si la recherche peut toucher quelque chose dans cette boîte. */
        boolean crosses(BoxTree.Box box) {
            double pad = radius + WIDE * (1 + away + radius + box.largest());
            double first = 0;
            double last = length;
            for (int axis = 0; axis < 3; axis++) {
                double start = axis == 0 ? origin.x() : axis == 1 ? origin.y() : origin.z();
                double speed = axis == 0 ? way.x() : axis == 1 ? way.y() : way.z();
                double low = box.low[axis] - pad - start;
                double high = box.high[axis] + pad - start;
                if (speed == 0) {
                    if (low > 0 || high < 0) {
                        return false;
                    }
                } else {
                    first = Math.max(first, (speed > 0 ? low : high) / speed);
                    last = Math.min(last, (speed > 0 ? high : low) / speed);
                }
            }
            return first <= last;
        }
    }
}
