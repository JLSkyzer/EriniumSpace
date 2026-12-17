package fr.eriniumgroup.space.client;

import java.util.List;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.Registrations;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.LegacyBodies;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.universe.Universes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.legacy.vessels.Vessel;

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
    private static Universe universe = Universe.of(List.of()).universe();
    private static long sequence = -1;
    private static double time;
    private static double rate;
    private static long receivedAt;
    private static Anchor viewpoint;
    private static Vessel.Voyage voyage;
    private static List<SpaceNetwork.StationView> stations = List.of();
    private static List<SpaceNetwork.SkyObject> objects = List.of();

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
        universe = read(incoming);
        incoming.clear();
    }

    private static Universe read(Map<Id, String> bodies) {
        Registrations registrations = EriniumSpace.registrations();
        return LegacyBodies.from(Universes.of(List.of(), registrations.loader().loadBodies(bodies).items(),
                registrations.motions()).universe()).universe();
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
        universe = Universe.of(List.of()).universe();
        sequence = -1;
        viewpoint = null;
        voyage = null;
        stations = List.of();
        objects = List.of();
        time = 0;
        rate = 0;
    }

    /** Le lieu d'où le joueur regarde le ciel spatial ; nul tant que le serveur n'en a pas donné. */
    public static void viewpoint(Anchor anchor) {
        viewpoint = anchor;
        voyage = null;
    }

    public static void flying(Vessel.Voyage course) {
        voyage = course;
        viewpoint = null;
    }

    /** Le trajet de la navette où l'on est, ou {@code null} à l'arrêt. */
    public static Vessel.Voyage voyage() {
        return voyage;
    }

    /** D'où l'on regarde à l'instant {@code at} ; vide tant que le serveur n'a rien dit. */
    public static Optional<SpacePos> observer(double at) {
        if (voyage != null) {
            return Optional.of(voyage.position(at));
        }
        return viewpoint == null || universe.body(viewpoint.body()).isEmpty() ? Optional.empty()
                : Optional.of(viewpoint.position(universe, at));
    }

    public static void sky(List<SpaceNetwork.SkyObject> seen) {
        objects = seen;
    }

    /** Astéroïdes proches, comètes et épaves signalées. */
    public static List<SpaceNetwork.SkyObject> sky() {
        return objects;
    }

    public static void stations(List<SpaceNetwork.StationView> known) {
        stations = known;
    }

    public static List<SpaceNetwork.StationView> stations() {
        return stations;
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
