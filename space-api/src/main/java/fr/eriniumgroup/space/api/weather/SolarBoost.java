package fr.eriniumgroup.space.api.weather;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;

/**
 * Un orage ajouté à une étoile et encore en cours.
 *
 * @param source le nom que son mod lui a donné, vide pour un orage sans nom
 * @param amount ce qu'il ajoute à l'activité
 * @param until  l'heure d'univers de sa fin, en secondes
 */
public record SolarBoost(Optional<Id> source, double amount, long until) {
    /**
     * Vérifie les valeurs.
     *
     * @param source le nom
     * @param amount ce qu'il ajoute
     * @param until  sa fin
     */
    public SolarBoost {
        Objects.requireNonNull(source, "source");
    }
}
