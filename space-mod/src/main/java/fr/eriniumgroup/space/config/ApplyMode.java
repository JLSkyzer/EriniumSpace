package fr.eriniumgroup.space.config;

/** Quand le moteur applique un effet de l'environnement aux êtres et aux objets. */
public enum ApplyMode {
    /** Jamais. */
    OFF,
    /**
     * Seulement ce que quelqu'un a déclaré : ce que dit une zone, une région ou un fournisseur d'un mod, et ce que dit
     * l'astre dès qu'un astre porte {@code eriniumspace:environment}.
     */
    AUTO,
    /** Tout ce que la chaîne dit, gravité des astres comprise. */
    ON
}
