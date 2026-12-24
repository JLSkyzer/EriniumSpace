package fr.eriniumgroup.space.core.dimensions;

/**
 * La pluie et l'orage d'un monde à un instant.
 *
 * @param rain    la pluie, de 0 à 1
 * @param thunder l'orage, de 0 à 1
 */
public record WeatherState(float rain, float thunder) {
    /**
     * Vérifie les bornes.
     *
     * @throws IllegalArgumentException si une valeur n'est pas dans [0 ; 1]
     */
    public WeatherState {
        if (!(rain >= 0 && rain <= 1) || !(thunder >= 0 && thunder <= 1)) {
            throw new IllegalArgumentException("rain and thunder go from 0 to 1: " + rain + ", " + thunder);
        }
    }
}
