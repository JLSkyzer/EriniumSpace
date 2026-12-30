package fr.eriniumgroup.space.core.meteors;

import java.util.ArrayList;
import java.util.List;

/**
 * La forme d'un cratère : un bol creusé dans le sol, au bord irrégulier, et les blocs éjectés autour. La même graine
 * donne toujours le même cratère.
 *
 * <p>Le rayon croît comme la racine cubique de l'énergie, divisée par celle de la dureté du sol. Les places sont données
 * depuis le bloc touché : {@code (0, 0, 0)} est ce bloc, {@code y} monte.
 *
 * @param radius le rayon du bol, en blocs ; sous 1, rien n'est creusé
 * @param depth  sa profondeur au centre, en blocs
 * @param ejecta le nombre de blocs jetés autour
 * @param seed   la graine de son bord et de ses éjectas
 */
public record CraterShape(double radius, double depth, int ejecta, long seed) {
    /** La part du rayon dont le bord s'écarte du cercle. */
    private static final double ROUGHNESS = 0.15;
    /** En dessous, une dureté compte comme celle-ci : un sol mou ne fait pas un cratère sans fin. */
    private static final double SOFTEST = 0.5;

    /**
     * {@return le cratère d'un choc}
     *
     * @param energy    l'énergie du choc, en joules
     * @param hardness  la dureté du bloc touché
     * @param scale     les blocs de rayon par racine cubique de joule
     * @param maxRadius le plus grand rayon permis, en blocs
     * @param seed      la graine
     */
    public static CraterShape of(double energy, double hardness, double scale, double maxRadius, long seed) {
        double ground = hardness > SOFTEST ? hardness : SOFTEST;
        double radius = energy > 0 ? scale * Math.cbrt(energy / ground) : 0;
        radius = Double.isNaN(radius) ? 0 : Math.max(0, Math.min(radius, maxRadius));
        return new CraterShape(radius, radius / 2, radius < 1 ? 0 : (int) Math.round(radius * 3), seed);
    }

    /** {@return jusqu'où, en blocs, le cratère et ses éjectas s'écartent du bloc touché, sur chaque axe} */
    public int reach() {
        return (int) Math.ceil(radius * (1 + ROUGHNESS)) + 3;
    }

    /**
     * {@return vrai si le choc emporte ce bloc}
     *
     * @param dx l'écart en x au bloc touché
     * @param dy l'écart en y
     * @param dz l'écart en z
     */
    public boolean digs(int dx, int dy, int dz) {
        int reached = depthAt(dx, dz);
        return reached >= 0 && dy >= -reached && dy <= reached;
    }

    /**
     * {@return jusqu'où la colonne est creusée au-dessus et au-dessous du bloc touché, -1 si le cratère ne la touche pas}
     *
     * @param dx l'écart en x au bloc touché
     * @param dz l'écart en z
     */
    public int depthAt(int dx, int dz) {
        if (radius < 1) {
            return -1;
        }
        double edge = radius * (1 + ROUGHNESS * (2 * random(dx, dz) - 1));
        double out = Math.hypot(dx, dz) / edge;
        return out > 1 ? -1 : (int) Math.round(depth * (1 - out * out));
    }

    /**
     * {@return où tombent les éjectas, chacun {@code {dx, dz}}, au-delà du bord} Deux blocs au même endroit
     * s'empilent.
     */
    public List<int[]> rim() {
        List<int[]> at = new ArrayList<>(ejecta);
        for (int i = 0; i < ejecta; i++) {
            double angle = 2 * Math.PI * random(i, 0x5EED);
            double distance = radius * (1 + ROUGHNESS) + 1 + random(i, 0xD157);
            at.add(new int[] {(int) Math.round(distance * Math.cos(angle)), (int) Math.round(distance * Math.sin(angle))});
        }
        return at;
    }

    /** De 0 compris à 1 exclu, la même pour la même graine et la même place (SplitMix64). */
    private double random(int x, int z) {
        long mixed = seed + 0x9E3779B97F4A7C15L * (((long) x << 32) ^ (z & 0xFFFFFFFFL) ^ 1);
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return ((mixed ^ (mixed >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
