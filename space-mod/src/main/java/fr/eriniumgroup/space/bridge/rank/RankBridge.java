package fr.eriniumgroup.space.bridge.rank;

import net.minecraftforge.fml.ModList;

/**
 * Le seul paquet du moteur qui touche à Erinium Rank Renewed, facultatif : aucune classe de ce mod ne doit être
 * chargée quand {@link #present} rend {@code false}.
 */
public final class RankBridge {
    private static final String MOD_ID = "erinium_rank_renewed";

    private RankBridge() {
    }

    /** {@code true} si le mod de rangs est installé. */
    public static boolean present() {
        return ModList.get().isLoaded(MOD_ID);
    }
}
