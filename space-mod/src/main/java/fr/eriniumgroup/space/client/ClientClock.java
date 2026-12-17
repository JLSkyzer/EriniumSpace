package fr.eriniumgroup.space.client;

/**
 * L'heure d'univers telle que le client l'estime. N'emploie aucune classe réservée au client : le canal réseau, commun
 * aux deux côtés, y fait référence.
 */
public final class ClientClock {
    /** Au-delà, sans nouvelle du serveur, l'horloge locale s'arrête au lieu de dériver. */
    private static final double MAX_EXTRAPOLATION = 3;

    private static long sequence = -1;
    private static double time;
    private static double rate;
    private static long receivedAt;

    private ClientClock() {
    }

    public static void receive(long newSequence, double newTime, double newRate) {
        if (newSequence > sequence) {
            sequence = newSequence;
            time = newTime;
            rate = newRate;
            receivedAt = System.nanoTime();
        }
    }

    /** À la déconnexion : le prochain serveur repart de zéro. */
    public static void reset() {
        sequence = -1;
        time = 0;
        rate = 0;
    }

    public static double rate() {
        return rate;
    }

    /** Heure universelle estimée à cet instant. */
    public static double time() {
        return time + Math.min(MAX_EXTRAPOLATION, (System.nanoTime() - receivedAt) / 1e9) * rate;
    }
}
