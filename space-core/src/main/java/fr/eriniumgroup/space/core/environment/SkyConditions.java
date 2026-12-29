package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import java.util.Objects;
import java.util.Optional;

/**
 * Tout ce qu'une loi de visibilité du ciel peut savoir : de quoi la faire dépendre de l'astre, de l'altitude, de l'heure,
 * d'une éclipse ou de la place d'une autre lune. Une photographie de l'instant.
 *
 * @param body          l'astre sur lequel on est
 * @param starElevation la hauteur du soleil du jeu sur l'horizon, en radians
 * @param pressureKpa   la pression de l'air à l'altitude de l'observateur
 * @param rain          la force de la pluie, de 0 à 1
 * @param floor         ce qui reste de cette sorte d'objet en plein jour sous un air épais
 * @param altitude      l'altitude de l'observateur en mètres, {@code NaN} si elle n'est pas connue
 * @param timeOfDay     la part du jour écoulée depuis midi, comme {@code Level.getTimeOfDay}, {@code NaN} si inconnue
 * @param time          l'heure d'univers en secondes, {@code NaN} si inconnue
 * @param universe      les astres et leurs places, si on les connaît
 */
public record SkyConditions(Id body, double starElevation, double pressureKpa, double rain, double floor,
        double altitude, double timeOfDay, double time, Optional<Universe> universe) {

    /**
     * Refuse les références nulles.
     *
     * @param body          l'astre
     * @param starElevation la hauteur du soleil
     * @param pressureKpa   la pression
     * @param rain          la pluie
     * @param floor         le plancher
     * @param altitude      l'altitude
     * @param timeOfDay     la part du jour
     * @param time          l'heure d'univers
     * @param universe      l'univers
     */
    public SkyConditions {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(universe, "universe");
    }
}
