package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import java.util.Map;

/**
 * Les conditions là où est le joueur, pour un affichage de casque : celles que le serveur calcule à son relevé
 * ({@code environment.sampleTicks}), envoyées quand elles changent. Une grandeur que personne ne dit vaut {@code NaN}.
 *
 * @param gravity     la pesanteur, en m/s²
 * @param pressureKpa la pression, en kPa
 * @param temperature la température, en kelvins
 * @param radiation   le rayonnement, en Sv/h
 * @param dose        les sieverts accumulés par le joueur
 * @param composition la part de chaque gaz, vide si non dite
 * @param values      les grandeurs des mods, {@code eriniumspace:solar_activity} comprise
 */
public record LocalEnvironment(double gravity, double pressureKpa, double temperature, double radiation, double dose,
        Map<Id, Double> composition, Map<Id, Double> values) {

    /**
     * Copie les cartes.
     *
     * @param gravity     la pesanteur
     * @param pressureKpa la pression
     * @param temperature la température
     * @param radiation   le rayonnement
     * @param dose        la dose
     * @param composition les gaz
     * @param values      les grandeurs
     */
    public LocalEnvironment {
        composition = Map.copyOf(composition);
        values = Map.copyOf(values);
    }
}
