package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.world.entity.player.Player;

/**
 * Ce que les essais appellent de {@link AxionLinks}, que le moteur ne montre pas : comme AxionEngine le ferait, mais à la
 * main et sur le fil du serveur. Jamais livré.
 */
public final class LinkProbe {
    private LinkProbe() {
    }

    /** Ce qu'AxionEngine demande avant de poser une attache : vrai pour la laisser faire. */
    public static boolean allowAttach(Assembly from, String socket, Optional<Assembly> to, String toSocket) {
        return AxionLinks.INSTANCE.allow(from, socket, to, toSocket, "rope");
    }

    /** Ce qu'AxionEngine demande avant l'interaction d'un joueur : {@code null} pour la laisser faire. */
    @Nullable
    public static String allowInteraction(Assembly assembly, String node, Player player, String action) {
        return AxionLinks.INSTANCE.allow(assembly, node, player, action);
    }

    /** Ce qu'AxionEngine dit quand l'interaction a eu son effet. */
    public static void interacted(Assembly assembly, String node, Player player, String action) {
        AxionLinks.INSTANCE.interacted(assembly, node, player, action);
    }

    /** Les règles en cours, à rendre par {@link #install} après un essai. */
    @Nullable
    public static LinkRules rules() {
        return AxionLinks.INSTANCE.rules();
    }

    public static void install(@Nullable LinkRules rules) {
        AxionLinks.INSTANCE.rules(rules);
    }
}
