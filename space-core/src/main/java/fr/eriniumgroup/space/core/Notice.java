package fr.eriniumgroup.space.core;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Une chose à dire à un joueur ou à un opérateur : une clé qu'un mod ou un pack traduit, l'anglais de secours, et ce
 * qu'elle cite. Le moteur ne porte aucune traduction. {@link #text()} donne l'anglais, pour un journal.
 *
 * @param key     la clé de traduction, {@code eriniumspace.notice.*} pour le moteur
 * @param english l'anglais de secours, avec les emplacements {@code %1$s}, {@code %2$s}… (et {@code %%} pour « % »)
 * @param args    ce qui remplit les emplacements : des textes, ou d'autres {@code Notice}, traduites à leur tour
 */
public record Notice(String key, String english, List<Object> args) {
    /** Le préfixe des clés du moteur. */
    public static final String PREFIX = "eriniumspace.notice.";

    /** La clé d'un texte qui n'a pas de traduction : le message d'une exception, le texte d'un autre mod. */
    public static final String LITERAL = PREFIX + "literal";

    /**
     * Garde les textes tels quels et écrit les autres valeurs.
     *
     * @param key     la clé de traduction
     * @param english l'anglais de secours
     * @param args    ce qui remplit les emplacements
     */
    public Notice {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(english, "english");
        args = args.stream().map(value -> value instanceof Notice || value instanceof String ? value
                : (Object) String.valueOf(value)).toList();
    }

    /**
     * {@return une chose à dire du moteur, sous {@link #PREFIX}}
     *
     * @param name    le nom de la clé, après le préfixe
     * @param english l'anglais de secours
     * @param args    ce qui remplit les emplacements
     */
    public static Notice of(String name, String english, Object... args) {
        return new Notice(PREFIX + name, english, Arrays.asList(args));
    }

    /**
     * {@return un texte dit tel quel, sans traduction possible}
     *
     * @param text le texte
     */
    public static Notice literal(String text) {
        return new Notice(LITERAL, "%1$s", List.of(String.valueOf(text)));
    }

    /**
     * {@return plusieurs choses à la suite, séparées par « ; »}
     *
     * @param parts au moins une
     */
    public static Notice all(Collection<Notice> parts) {
        Notice said = null;
        for (Notice part : parts) {
            said = said == null ? part : of("both", "%1$s; %2$s", said, part);
        }
        return Objects.requireNonNull(said, "parts");
    }

    /** {@return l'anglais, emplacements remplis} */
    public String text() {
        Object[] written = args.stream()
                .map(value -> value instanceof Notice notice ? notice.text() : value).toArray();
        return String.format(java.util.Locale.ROOT, english, written);
    }

    @Override
    public String toString() {
        return text();
    }
}
