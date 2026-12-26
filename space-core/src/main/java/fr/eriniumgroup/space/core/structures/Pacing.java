package fr.eriniumgroup.space.core.structures;

/**
 * Le rythme d'un chantier : combien de places un travail peut faire à ce tick, pour qu'une pose avance de
 * {@code blocksPerSecond} places par seconde (20 ticks) au plus. Un compte en entiers, sans dérive. Ce qu'un travail ne
 * dépense pas (il attendait son disque) lui est dû, mais seulement deux ticks de retard : il ne rattrape pas des secondes
 * d'un coup.
 */
public final class Pacing {
    private static final int TICKS = 20;

    private final int rhythm;
    /** En vingtièmes de place. */
    private long credit;

    /**
     * @param blocksPerSecond le rythme, 0 pour ne suivre que le budget du tick
     * @throws IllegalArgumentException s'il est négatif
     */
    public Pacing(int blocksPerSecond) {
        if (blocksPerSecond < 0) {
            throw new IllegalArgumentException("a negative rhythm: " + blocksPerSecond);
        }
        this.rhythm = blocksPerSecond;
    }

    /**
     * Un tick de plus : à appeler une fois par tick.
     *
     * @param cap le plus que le budget du tick permet
     * @return le nombre de places à faire ce tick, au plus {@code cap}
     */
    public int grant(int cap) {
        if (rhythm == 0) {
            return cap;
        }
        credit = Math.min(credit + rhythm, Math.max(2L * rhythm, TICKS + (long) rhythm));
        return (int) Math.min(cap, credit / TICKS);
    }

    /**
     * @param count ce qui a été fait de ce qui était accordé
     */
    public void spent(int count) {
        credit -= (long) count * TICKS;
        if (credit < 0) {
            credit = 0;
        }
    }
}
