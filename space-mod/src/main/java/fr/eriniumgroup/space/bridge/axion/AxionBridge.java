package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.RuntimeState;

/** Le seul paquet du moteur qui touche à AxionEngine. */
public final class AxionBridge {
    private AxionBridge() {
    }

    /**
     * {@code true} si AxionEngine tourne, même en réduit. Installé mais désactivé (bibliothèque native absente,
     * réglage de l'administrateur), il rend {@code false} : les données de l'espace restent, rien n'est incarné.
     * Fil du serveur, ou fil principal du client.
     */
    public static boolean ready() {
        return AxionApi.getIfReady().map(api -> api.state() != RuntimeState.DISABLED).orElse(false);
    }
}
