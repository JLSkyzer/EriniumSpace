package fr.eriniumgroup.space.example.server;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Ce que les commandes de l'exemple disent, traduit par ses fichiers de langue, avec l'anglais de secours. */
public final class Say {
    private Say() {
    }

    public static MutableComponent of(String key, String english, Object... args) {
        Object[] written = args.clone();
        for (int i = 0; i < written.length; i++) {
            if (!(written[i] instanceof Component)) {
                written[i] = String.valueOf(written[i]);
            }
        }
        return Component.translatableWithFallback("command.eriniumspace_example." + key, english, written);
    }
}
