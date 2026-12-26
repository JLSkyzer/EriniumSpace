package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import java.util.Map;
import java.util.Objects;

/**
 * Ce que le moteur sait d'un plan sans en ouvrir le fichier.
 *
 * @param id        l'identifiant du plan, aussi son nom de fichier
 * @param sizeX     largeur, en blocs
 * @param sizeY     hauteur
 * @param sizeZ     profondeur
 * @param blocks    le nombre de blocs posés (ni vides ni air)
 * @param entities  le nombre d'entités
 * @param bytes     le poids du fichier
 * @param createdAt l'heure du système à laquelle le fichier a été écrit, en secondes depuis 1970
 * @param meta      ce que l'auteur du plan en dit (copie non modifiable)
 */
public record BlueprintInfo(Id id, int sizeX, int sizeY, int sizeZ, int blocks, int entities, long bytes, double createdAt,
        Map<String, String> meta) {
    /**
     * Copie {@code meta}.
     *
     * @param id        l'identifiant du plan
     * @param sizeX     largeur
     * @param sizeY     hauteur
     * @param sizeZ     profondeur
     * @param blocks    le nombre de blocs posés
     * @param entities  le nombre d'entités
     * @param bytes     le poids du fichier
     * @param createdAt l'heure d'écriture
     * @param meta      ce que l'auteur du plan en dit
     */
    public BlueprintInfo {
        Objects.requireNonNull(id, "id");
        meta = Map.copyOf(meta);
    }

    /** {@return le nombre de places de la boîte du plan} */
    public long volume() {
        return (long) sizeX * sizeY * sizeZ;
    }
}
