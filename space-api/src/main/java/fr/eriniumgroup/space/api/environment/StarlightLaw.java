package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import java.util.List;
import java.util.Objects;

/**
 * Quelles étoiles éclairent un lieu, et pour combien : un système double, une éclipse, un bouclier. Déclarée par
 * {@code RegisterSpaceEvent.starlightLaw} et choisie par {@code environment.laws.starlight}. Celle du moteur,
 * {@code eriniumspace:nearest}, ne prend que la plus proche.
 *
 * <p>Ce qu'elle rend fait la température moyenne (quand l'astre n'en déclare pas), le rayonnement et l'activité
 * solaire du lieu. Appelée souvent, sur le fil du serveur : rapide, sans effet de bord.
 */
public interface StarlightLaw {

    /**
     * Une étoile vue d'un lieu.
     *
     * @param star     l'astre qui brille
     * @param distance sa distance au lieu, en mètres
     * @param share    la part de sa lumière et de son rayonnement qui compte : 1 en entier, 0 rien, plus que 1 renforcé
     */
    record StarLight(Body star, double distance, double share) {
        /**
         * Vérifie les valeurs.
         *
         * @param star     l'astre
         * @param distance la distance
         * @param share    la part
         * @throws IllegalArgumentException si la part est négative ou n'est pas un nombre fini
         */
        public StarLight {
            Objects.requireNonNull(star, "star");
            if (!(share >= 0) || share == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("a share of light is a finite number from 0, not " + share);
            }
        }

        /**
         * {@return la même avec cette part}
         *
         * @param part la part
         */
        public StarLight withShare(double part) {
            return new StarLight(star, distance, part);
        }
    }

    /**
     * {@return les étoiles qui éclairent ce lieu, chacune avec sa part} Une loi qui lève est remplacée par celle du
     * moteur.
     *
     * @param query le lieu
     * @param stars toutes les étoiles de son système, la plus proche d'abord, chacune avec une part de 1 ; jamais vide
     */
    List<StarLight> light(EnvironmentQuery query, List<StarLight> stars);
}
