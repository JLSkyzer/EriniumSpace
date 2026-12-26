package fr.eriniumgroup.space.core.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Ce que le registre sait d'un plan sans ouvrir son fichier : sa taille, ce qu'il contient, son poids.
 *
 * @param id        l'identifiant du plan
 * @param sizeX     largeur
 * @param sizeY     hauteur
 * @param sizeZ     profondeur
 * @param blocks    le nombre de blocs posés (ni vides ni air)
 * @param entities  le nombre d'entités
 * @param bytes     le poids du fichier
 * @param createdAt l'heure du système, en secondes depuis 1970, à laquelle le fichier a été écrit
 * @param meta      ce que l'auteur dit du plan
 */
public record BlueprintEntry(Id id, int sizeX, int sizeY, int sizeZ, int blocks, int entities, long bytes, double createdAt,
        Map<String, String> meta) {
    /**
     * Vérifie les valeurs et copie {@code meta}.
     *
     * @param id        l'identifiant du plan
     * @param sizeX     largeur
     * @param sizeY     hauteur
     * @param sizeZ     profondeur
     * @param blocks    le nombre de blocs posés
     * @param entities  le nombre d'entités
     * @param bytes     le poids du fichier
     * @param createdAt l'heure d'écriture
     * @param meta      ce que l'auteur dit du plan
     * @throws IllegalArgumentException si une taille n'est pas d'au moins 1, si un compte ou le poids est négatif
     */
    public BlueprintEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(meta, "meta");
        if (sizeX < 1 || sizeY < 1 || sizeZ < 1 || blocks < 0 || entities < 0 || bytes < 0 || Double.isNaN(createdAt)) {
            throw new IllegalArgumentException("not the description of a plan: " + sizeX + " x " + sizeY + " x " + sizeZ
                    + ", " + blocks + " blocks, " + entities + " entities, " + bytes + " bytes");
        }
        meta = Map.copyOf(new TreeMap<>(meta));
    }

    /**
     * {@return la description d'un plan lu}
     *
     * @param id        son identifiant
     * @param blueprint le plan
     * @param bytes     le poids de son fichier
     * @param createdAt l'heure d'écriture, en secondes depuis 1970
     */
    public static BlueprintEntry of(Id id, Blueprint blueprint, long bytes, double createdAt) {
        return new BlueprintEntry(id, blueprint.sizeX(), blueprint.sizeY(), blueprint.sizeZ(), blueprint.blockCount(),
                blueprint.entities().size(), bytes, createdAt, blueprint.meta());
    }
}
