package fr.eriniumgroup.space.api;

import fr.eriniumgroup.space.core.Notice;
import java.util.Objects;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Le texte de Minecraft d'un {@link Notice} : une clé que le pack de langue d'un mod traduit chez le joueur, avec
 * l'anglais de secours. Utilisable des deux côtés.
 */
public final class Notices {
    private Notices() {
    }

    /**
     * {@return le texte à montrer}
     *
     * @param notice ce qu'il y a à dire
     */
    public static MutableComponent component(Notice notice) {
        Objects.requireNonNull(notice, "notice");
        if (notice.key().equals(Notice.LITERAL)) {
            return Component.literal(notice.text());
        }
        Object[] args = notice.args().stream()
                .map(value -> value instanceof Notice nested ? component(nested) : value).toArray();
        return Component.translatableWithFallback(notice.key(), notice.english(), args);
    }
}
