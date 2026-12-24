package fr.eriniumgroup.space.bridge.axion;

import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;

/** Ce que le moteur juge des attaches que pose AxionEngine lui-même : geste d'un joueur, autre mod. Fil du serveur. */
public interface LinkRules {

    /**
     * Juge le geste d'un joueur sur un engin du moteur : s'attacher, se détacher.
     *
     * @param vessel le véhicule dont l'engin porte la marque
     * @param action {@code attach} ou {@code detach}
     * @return {@code null} pour le laisser faire, sinon la clé de traduction que le joueur lira
     */
    @Nullable
    String mayInteract(UUID vessel, ServerPlayer player, String action);

    /**
     * Juge une attache entre deux engins avant qu'elle soit posée.
     *
     * @param vessel      le véhicule de l'engin d'où elle part, vide s'il n'est pas des nôtres
     * @param other       celui de l'autre, vide s'il n'est pas des nôtres
     * @param by          le joueur dont le geste la pose, {@code null} si c'est un autre mod
     */
    boolean mayAttach(Optional<UUID> vessel, Optional<UUID> other, String socket, String otherSocket,
            @Nullable ServerPlayer by);

    /**
     * Vrai pendant que le service attend d'AxionEngine le jugement de sa propre attache : {@link #mayAttach} est alors
     * demandé même pour ce que le service fait lui-même, pour que les mods soient interrogés une fois l'attache jugée possible.
     */
    default boolean awaitsOwnAttach() {
        return false;
    }
}
