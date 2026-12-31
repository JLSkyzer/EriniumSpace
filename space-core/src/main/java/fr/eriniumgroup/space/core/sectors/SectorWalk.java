package fr.eriniumgroup.space.core.sectors;

import fr.eriniumgroup.space.core.spatial.SectorKey;

/**
 * Les secteurs à portée d'un autre, du plus proche au plus lointain, cherchés au fur et à mesure : une boule sans
 * limite de rayon ne coûte que ce qu'on en parcourt. La distance est celle des milieux.
 */
public final class SectorWalk {
    public enum Move {
        /** Un secteur de plus : {@link #sector()}. */
        FOUND,
        /** L'effort demandé est passé sans en trouver un. */
        PAUSED,
        /** Il n'y en a plus. */
        DONE
    }

    private final SectorKey centre;
    private final double limit;
    /** Le carré de la distance en cours, puis où l'on en est parmi ceux qui sont à cette distance. */
    private long shell;
    private long x;
    private long y = -1;
    private long z;
    private boolean mirrored;

    /**
     * @param radius la portée, en mètres, finie et positive
     * @param size   l'arête d'un secteur, en mètres
     */
    public SectorWalk(SectorKey centre, double radius, int size) {
        this.centre = centre;
        this.limit = limit(radius, size);
    }

    /**
     * Avance jusqu'au secteur suivant.
     *
     * @param effort les places regardées au plus : loin du centre, trouver un secteur en demande beaucoup
     */
    public Move next(int effort) {
        if (mirrored) {
            mirrored = false;
            z = -z;
            return Move.FOUND;
        }
        for (int i = 0; i < effort; i++) {
            if (!advance()) {
                return Move.DONE;
            }
            long rest = shell - x * x - y * y;
            z = root(rest);
            if (z * z == rest) {
                mirrored = z != 0;
                return Move.FOUND;
            }
        }
        return Move.PAUSED;
    }

    /** {@return le secteur que {@link #next} vient de trouver} */
    public SectorKey sector() {
        return new SectorKey(centre.frame(), centre.x() + x, centre.y() + y, centre.z() + z);
    }

    /** {@return si ce secteur est de ceux qu'on trouverait autour de {@code centre}} */
    public static boolean covers(SectorKey centre, SectorKey other, double radius, int size) {
        if (!centre.frame().equals(other.frame())) {
            return false;
        }
        double x = other.x() - centre.x();
        double y = other.y() - centre.y();
        double z = other.z() - centre.z();
        return x * x + y * y + z * z <= limit(radius, size);
    }

    private static double limit(double radius, int size) {
        double sectors = radius / size;
        return sectors * sectors;
    }

    /** Le couple suivant dont la somme des carrés ne dépasse pas la distance en cours, ou la distance suivante. */
    private boolean advance() {
        if (shell > limit) {
            return false;
        }
        y++;
        if (y * y <= shell - x * x) {
            return true;
        }
        x++;
        if (x * x > shell) {
            shell++;
            if (shell > limit) {
                return false;
            }
            x = -root(shell);
        }
        y = -root(shell - x * x);
        return true;
    }

    private static long root(long square) {
        long root = (long) Math.sqrt(square);
        // Au-delà de 2^53 la racine d'un double peut être fausse d'une unité.
        while (root * root > square) {
            root--;
        }
        while ((root + 1) * (root + 1) <= square) {
            root++;
        }
        return root;
    }
}
