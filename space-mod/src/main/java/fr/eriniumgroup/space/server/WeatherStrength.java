package fr.eriniumgroup.space.server;

/** La force que la pluie et l'orage d'un monde doivent atteindre, posée sur chaque {@code ServerLevel} par un mixin. */
public interface WeatherStrength {

    /**
     * @param rain    de 0 à 1 ; négatif : le monde retrouve la météo de Minecraft, pleine ou nulle
     * @param thunder de 0 à 1
     */
    void eriniumspace$strength(float rain, float thunder);

    /** Si une loi dit la météo de ce monde. */
    boolean eriniumspace$driven();
}
