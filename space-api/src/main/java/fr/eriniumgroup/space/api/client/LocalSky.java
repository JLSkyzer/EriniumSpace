package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.environment.SkyConditions;
import fr.eriniumgroup.space.core.environment.SkyVisibility;
import java.util.Objects;
import java.util.Optional;

/**
 * Ce qu'on voit du ciel là où est le joueur, à la surface d'un astre qui porte {@code eriniumspace:environment} : de quoi
 * dessiner des planètes pâles de jour et des stations qui ne sortent que la nuit. Une photographie de l'instant.
 *
 * @param body          l'astre
 * @param starElevation la hauteur du soleil du jeu sur l'horizon, en radians : celle que suit la lumière du monde
 * @param pressureKpa   la pression de l'air de l'astre à l'altitude du joueur
 * @param rain          la force de la pluie, de 0 à 1
 * @param law           la loi de l'astre, ou {@code eriniumspace:daylight}
 * @param worldFloor    ce qui reste d'une planète ou d'une lune en plein jour sous un air épais (réglage du client
 *                      {@code environment.client.sky.worldFloor})
 * @param objectFloor   la même chose pour le reste : étoiles du fond, astéroïdes, comètes, stations (réglage
 *                      {@code environment.client.sky.objectFloor})
 * @param altitude      l'altitude du joueur en mètres, {@code NaN} si elle n'est pas connue
 * @param timeOfDay     la part du jour écoulée depuis midi, {@code NaN} si inconnue
 * @param time          l'heure d'univers en secondes, {@code NaN} si inconnue
 * @param universe      les astres et leurs places, si on les connaît
 */
public record LocalSky(Id body, double starElevation, double pressureKpa, double rain, SkyVisibility law,
        double worldFloor, double objectFloor, double altitude, double timeOfDay, double time,
        Optional<Universe> universe) {

    /**
     * Vérifie les valeurs.
     *
     * @param body          l'astre
     * @param starElevation la hauteur du soleil
     * @param pressureKpa   la pression
     * @param rain          la pluie
     * @param law           la loi
     * @param worldFloor    le plancher des planètes et des lunes
     * @param objectFloor   le plancher du reste
     * @param altitude      l'altitude
     * @param timeOfDay     la part du jour
     * @param time          l'heure d'univers
     * @param universe      l'univers
     */
    public LocalSky {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(law, "law");
        Objects.requireNonNull(universe, "universe");
    }

    /**
     * Un ciel dont on ne connaît ni l'altitude, ni l'heure, ni l'univers.
     *
     * @param body          l'astre
     * @param starElevation la hauteur du soleil
     * @param pressureKpa   la pression
     * @param rain          la pluie
     * @param law           la loi
     * @param worldFloor    le plancher des planètes et des lunes
     * @param objectFloor   le plancher du reste
     */
    public LocalSky(Id body, double starElevation, double pressureKpa, double rain, SkyVisibility law,
            double worldFloor, double objectFloor) {
        this(body, starElevation, pressureKpa, rain, law, worldFloor, objectFloor, Double.NaN, Double.NaN, Double.NaN,
                Optional.empty());
    }

    /**
     * {@return ce qu'on voit d'une sorte d'objet, de 0 à 1 ; 1 si la loi se trompe (elle lève, ou rend une valeur qui
     * n'est pas finie)} Pour une sorte d'objet qu'un mod dessine avec son propre plancher.
     *
     * @param floor ce qui reste de cette sorte d'objet en plein jour sous un air épais, de 0 à 1
     */
    public double visibility(double floor) {
        try {
            double seen = law.visibility(new SkyConditions(body, starElevation, pressureKpa, rain, floor, altitude,
                    timeOfDay, time, universe));
            return Double.isFinite(seen) ? Math.max(0, Math.min(1, seen)) : 1;
        } catch (RuntimeException | LinkageError error) {
            return 1;
        }
    }

    /** {@return ce qu'on voit d'une planète ou d'une lune} */
    public double worldVisibility() {
        return visibility(worldFloor);
    }

    /** {@return ce qu'on voit du reste : étoiles du fond, astéroïdes, comètes, stations} */
    public double objectVisibility() {
        return visibility(objectFloor);
    }
}
