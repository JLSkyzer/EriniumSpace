package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.RuntimeState;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.AssemblyService;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.EriniumSpace;
import java.util.Arrays;

/** Le seul paquet du moteur qui touche à AxionEngine. */
public final class AxionBridge {
    private static Boolean compatible;

    private AxionBridge() {
    }

    /**
     * {@code true} si AxionEngine tourne, même en réduit, et porte ce que le pont appelle. Installé mais désactivé
     * (bibliothèque native absente, réglage de l'administrateur) ou trop ancien, il rend {@code false} : les données
     * de l'espace restent, rien n'est incarné. Fil du serveur, ou fil principal du client.
     */
    public static boolean ready() {
        return compatible()
                && AxionApi.getIfReady().map(api -> api.state() != RuntimeState.DISABLED).orElse(false);
    }

    /**
     * Vrai si l'API d'AxionEngine chargée porte ce que le pont appelle. Sa version n'est publiée qu'en instantané et
     * ne change pas de nom d'une construction à l'autre : on regarde les méthodes. Le refus est dit une fois.
     */
    static synchronized boolean compatible() {
        if (compatible == null) {
            try {
                compatible = has(AssemblyService.class, "byId") && has(Assembly.class, "setLinearVelocity")
                        && has(PhysicsService.class, "setEnvironment");
            } catch (LinkageError e) {
                compatible = false;
            }
            if (!compatible) {
                EriniumSpace.LOGGER.error("The installed AxionEngine is older than the one Erinium Space needs: "
                        + "no vessel gets a physical body until it is updated. Space data is kept.");
            }
        }
        return compatible;
    }

    private static boolean has(Class<?> type, String method) {
        return Arrays.stream(type.getMethods()).anyMatch(found -> found.getName().equals(method));
    }
}
