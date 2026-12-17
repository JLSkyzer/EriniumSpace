package fr.eriniumgroup.space.core;

import java.util.Objects;

/**
 * Un nom à montrer, traduisible.
 *
 * @param key      clé de traduction ; vide pour un texte à montrer tel quel, comme un nom saisi par un joueur
 * @param fallback le texte montré quand la clé est vide ou inconnue de celui qui lit
 */
public record Label(String key, String fallback) {

    /**
     * Refuse les valeurs nulles.
     *
     * @param key      clé de traduction ; vide pour un texte à montrer tel quel, comme un nom saisi par un joueur
     * @param fallback le texte montré quand la clé est vide ou inconnue de celui qui lit
     */
    public Label {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fallback, "fallback");
    }

    /**
     * {@return un nom montré tel quel}
     *
     * @param text le texte
     */
    public static Label literal(String text) {
        return new Label("", text);
    }

    /**
     * {@return un nom traduit, qui montre sa clé à qui n'a pas la traduction}
     *
     * @param key la clé de traduction
     */
    public static Label translatable(String key) {
        return new Label(key, key);
    }
}
