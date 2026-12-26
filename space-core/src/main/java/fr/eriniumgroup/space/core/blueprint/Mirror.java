package fr.eriniumgroup.space.core.blueprint;

/**
 * Un retournement d'un plan, fait avant sa rotation. Mêmes noms et même sens que celui de Minecraft
 * ({@code net.minecraft.world.level.block.Mirror}).
 */
public enum Mirror {
    /** Aucun retournement. */
    NONE,
    /** Le plan est retourné de gauche à droite : l'axe z est inversé. */
    LEFT_RIGHT,
    /** Le plan est retourné d'avant en arrière : l'axe x est inversé. */
    FRONT_BACK
}
