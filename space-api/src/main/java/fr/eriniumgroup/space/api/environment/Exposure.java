package fr.eriniumgroup.space.api.environment;

import java.util.Objects;

/**
 * Une exposition relevée.
 *
 * @param hazard  ce qui menace
 * @param value   son intensité, protections déduites, toujours positive : Sv/h pour {@link Hazard#RADIATION}, kelvins
 *                au-delà du seuil pour {@link Hazard#COLD} et {@link Hazard#HEAT}, kilopascals qui manquent pour
 *                {@link Hazard#VACUUM}
 * @param dose    les sieverts que le sujet aura accumulés avec ce relevé ; zéro hors {@link Hazard#RADIATION}
 * @param seconds le temps que ce relevé couvre depuis le précédent ; zéro au premier. Une règle qui blesse l'emploie :
 *                les relevés ne tombent pas à une cadence fixe
 */
public record Exposure(Hazard hazard, double value, double dose, double seconds) {

    /**
     * Refuse un danger nul.
     *
     * @param hazard  ce qui menace
     * @param value   son intensité
     * @param dose    la dose accumulée
     * @param seconds le temps couvert
     */
    public Exposure {
        Objects.requireNonNull(hazard, "hazard");
    }
}
