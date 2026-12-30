package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.Id;
import java.util.Collection;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * Ce que les commandes disent : des clés {@code eriniumspace.command.*} qu'un mod ou un pack traduit, avec l'anglais de
 * secours. Le moteur ne porte aucune traduction.
 */
final class Say {
    private Say() {
    }

    static MutableComponent of(String key, String english, Object... args) {
        Object[] written = args.clone();
        for (int i = 0; i < written.length; i++) {
            if (!(written[i] instanceof Component)) {
                written[i] = String.valueOf(written[i]);
            }
        }
        return Component.translatableWithFallback("eriniumspace.command." + key, english, written);
    }

    /** Un mot d'une liste fermée (un état, une origine). */
    static MutableComponent word(String word) {
        return of("word." + word.toLowerCase(Locale.ROOT), word.toLowerCase(Locale.ROOT).replace('_', ' '));
    }

    static MutableComponent word(Enum<?> value) {
        return word(value.name());
    }

    static MutableComponent join(Collection<? extends Component> parts, String separator) {
        MutableComponent all = Component.empty();
        boolean first = true;
        for (Component part : parts) {
            if (!first) {
                all.append(separator);
            }
            all.append(part);
            first = false;
        }
        return all;
    }

    /**
     * Pourquoi une demande n'a pas abouti. Le détail technique, en anglais, est dans le texte anglais et au survol ; une
     * traduction peut ne montrer que la raison.
     */
    static MutableComponent refused(Throwable error) {
        Throwable cause = error instanceof java.util.concurrent.CompletionException && error.getCause() != null
                ? error.getCause() : error;
        String detail = cause.getMessage() == null ? cause.toString() : cause.getMessage();
        MutableComponent said;
        if (cause instanceof SpaceRefusedException refusal) {
            said = of("refused", "Refused (%1$s): %2$s", reason(refusal.reason()), detail);
        } else if (cause instanceof IllegalArgumentException) {
            said = of("invalid", "Invalid request: %1$s", detail);
        } else {
            said = of("failed", "Failed: %1$s", detail);
        }
        return said.withStyle(style -> style.withHoverEvent(
                new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(detail))));
    }

    private static MutableComponent reason(Id reason) {
        String name = reason.namespace().equals("eriniumspace") ? reason.path()
                : reason.namespace() + "." + reason.path();
        return of("reason." + name, reason.path().replace('_', ' '));
    }
}
