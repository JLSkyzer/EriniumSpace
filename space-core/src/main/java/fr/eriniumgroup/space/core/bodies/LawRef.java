package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * La référence à une loi nommée (une horloge ou une météo de monde, une loi d'altitude), avec ses paramètres tels que
 * la définition les écrit. Immuable. Le moteur résout une horloge ou une météo quand il crée le monde de la surface :
 * une loi que personne ne déclare est gardée telle quelle, et le monde suit l'heure et la météo de Minecraft en
 * attendant le mod.
 *
 * @param id         la loi, par exemple {@code eriniumspace:body_rotation}
 * @param paramsJson ses paramètres, un objet JSON ({@code {}} si la définition n'en donne pas)
 */
public record LawRef(Id id, String paramsJson) {

    /**
     * Refuse une loi sans identifiant ; des paramètres absents ou vides valent {@code {}}.
     *
     * @param id         la loi
     * @param paramsJson ses paramètres
     * @throws NullPointerException si {@code id} manque
     */
    public LawRef {
        Objects.requireNonNull(id, "id");
        if (paramsJson == null || paramsJson.isBlank()) {
            paramsJson = "{}";
        }
    }

    /**
     * {@return la loi sans paramètres}
     *
     * @param id la loi
     */
    public static LawRef of(Id id) {
        return new LawRef(id, "{}");
    }
}
