package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Anchor;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ce que le client sait de l'univers. N'emploie aucune classe réservée au client : le canal réseau, commun aux
 * deux côtés, y fait référence.
 */
public final class ClientUniverse {
    /** Au-delà, sans nouvelle du serveur, l'horloge locale s'arrête au lieu de dériver. */
    private static final double MAX_EXTRAPOLATION = 3;

    private static final Map<Id, String> incoming = new LinkedHashMap<>();
    private static boolean incomingEnabled;
    private static boolean enabled;
    private static Universe universe = DefinitionLoader.loadBodies(Map.of()).universe();
    private static long sequence = -1;
    private static double time;
    private static double rate;
    private static long receivedAt;
    private static Anchor viewpoint;

    private ClientUniverse() {
    }

    public static void begin(boolean serverEnabled) {
        incoming.clear();
        incomingEnabled = serverEnabled;
    }

    public static void body(Id id, String json) {
        incoming.put(id, json);
    }

    public static void end() {
        enabled = incomingEnabled;
        universe = DefinitionLoader.loadBodies(incoming).universe();
        incoming.clear();
    }

    public static void clock(long newSequence, double newTime, double newRate) {
        if (newSequence > sequence) {
            sequence = newSequence;
            time = newTime;
            rate = newRate;
            receivedAt = System.nanoTime();
        }
    }

    /** À la déconnexion : le prochain serveur repart de zéro. */
    public static void reset() {
        incoming.clear();
        enabled = false;
        universe = DefinitionLoader.loadBodies(Map.of()).universe();
        sequence = -1;
        viewpoint = null;
        time = 0;
        rate = 0;
    }

    /** Le lieu d'où le joueur regarde le ciel spatial ; nul tant que le serveur n'en a pas donné. */
    public static void viewpoint(Anchor anchor) {
        viewpoint = anchor;
    }

    public static Anchor viewpoint() {
        return viewpoint;
    }

    public static boolean enabled() {
        return enabled;
    }

    public static Universe universe() {
        return universe;
    }

    /** Heure universelle estimée à cet instant. */
    public static double time() {
        return time + Math.min(MAX_EXTRAPOLATION, (System.nanoTime() - receivedAt) / 1e9) * rate;
    }
}
