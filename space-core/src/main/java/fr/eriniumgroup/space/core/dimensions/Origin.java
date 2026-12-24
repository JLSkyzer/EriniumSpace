package fr.eriniumgroup.space.core.dimensions;

/** D'où vient un monde. */
public enum Origin {
    /** Déclaré par un data pack : Minecraft le charge, le moteur ne le décharge ni ne le retire jamais. */
    DATAPACK,
    /** Créé en cours de partie par le moteur. */
    CREATED
}
