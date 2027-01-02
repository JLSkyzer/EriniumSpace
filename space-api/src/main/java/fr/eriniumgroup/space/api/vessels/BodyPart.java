package fr.eriniumgroup.space.api.vessels;

/**
 * Une pièce d'un corps, et ce qui lui reste : voir {@link PilotableBody#parts}.
 *
 * @param name   son nom ; celui de la definition pour un corps d'AxionEngine
 * @param health sa santé, de {@code 0} (détruite) à {@code 1} (intacte)
 */
public record BodyPart(String name, double health) {

    /**
     * Vérifie les valeurs.
     *
     * @param name   son nom
     * @param health sa santé
     * @throws IllegalArgumentException si le nom est vide ou si la santé n'est pas entre 0 et 1
     */
    public BodyPart {
        if (name.isBlank() || !(health >= 0 && health <= 1)) {
            throw new IllegalArgumentException("a part needs a name and a health from 0 to 1: '" + name + "', " + health);
        }
    }
}
