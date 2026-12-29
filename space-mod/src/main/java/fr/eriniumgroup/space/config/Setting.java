package fr.eriniumgroup.space.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import fr.eriniumgroup.space.core.bodies.Universe;
import java.util.List;
import java.util.function.Predicate;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Un réglage : sa valeur dans le fichier du serveur, sauf ce qu'un mod a posé par-dessus ({@link SettingOverrides}).
 * Un réglage « par lieu » peut aussi valoir pour un monde ou un astre seulement : il se lit alors par {@link #at}.
 *
 * @param <T> le type de sa valeur
 */
public final class Setting<T> {
    private final ForgeConfigSpec.ConfigValue<T> file;
    private final String path;
    private final boolean byPlace;

    Setting(ForgeConfigSpec.ConfigValue<T> file, boolean byPlace) {
        this.file = file;
        this.path = String.join(".", file.getPath());
        this.byPlace = byPlace;
    }

    /** {@return la clé, comme dans le fichier} */
    public String path() {
        return path;
    }

    /** {@return vrai si un monde ou un astre peut avoir sa propre valeur} */
    public boolean byPlace() {
        return byPlace;
    }

    /** {@return la valeur pour tout le serveur} */
    public T get() {
        Object said = SettingOverrides.server(path);
        return said == null ? file.get() : cast(said);
    }

    /**
     * {@return la valeur en ce lieu : celle de son monde, sinon celle de son astre, sinon celle du serveur}
     *
     * @param place le lieu
     */
    public T at(SettingPlace place) {
        if (byPlace) {
            Object said = SettingOverrides.at(path, place);
            if (said != null) {
                return cast(said);
            }
        }
        return get();
    }

    /**
     * {@return vrai si la condition tient pour le serveur, pour un monde ou pour un astre : de quoi savoir s'il faut
     * seulement regarder}
     *
     * @param universe l'univers d'aujourd'hui
     * @param expected la condition sur la valeur
     */
    public boolean anywhere(Universe universe, Predicate<T> expected) {
        if (expected.test(get())) {
            return true;
        }
        if (byPlace) {
            for (Object said : SettingOverrides.everywhere(path, universe)) {
                if (expected.test(cast(said))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@return la valeur écrite dans le fichier, sans ce que les mods posent} */
    public T stored() {
        return file.get();
    }

    /** {@return la valeur d'origine} */
    public T getDefault() {
        return file.getDefault();
    }

    /**
     * Écrit dans le fichier du serveur.
     *
     * @param value la valeur
     */
    public void set(T value) {
        file.set(value);
    }

    /**
     * {@return cette valeur au type du réglage}
     *
     * @param value un booléen, un nombre, un texte ou une liste de textes
     * @throws IllegalArgumentException si elle ne convient pas
     */
    T convert(Object value) {
        Object fallback = file.getDefault();
        Object out = null;
        if (fallback instanceof Boolean && value instanceof Boolean) {
            out = value;
        } else if (fallback instanceof Integer && value instanceof Number number
                && number.doubleValue() == number.intValue()) {
            out = number.intValue();
        } else if (fallback instanceof Double && value instanceof Number number) {
            out = number.doubleValue();
        } else if (fallback instanceof String && value instanceof String) {
            out = value;
        } else if (fallback instanceof Enum<?> usual) {
            for (Object each : usual.getDeclaringClass().getEnumConstants()) {
                if (value instanceof String name && ((Enum<?>) each).name().equalsIgnoreCase(name) || each == value) {
                    out = each;
                }
            }
        } else if (fallback instanceof List<?> && value instanceof List<?> list
                && list.stream().allMatch(String.class::isInstance)) {
            out = List.copyOf(list);
        }
        ForgeConfigSpec.ValueSpec spec = (ForgeConfigSpec.ValueSpec) ((UnmodifiableConfig) SpaceConfig.SPEC.getSpec())
                .get(file.getPath());
        if (out == null || !spec.test(out)) {
            throw new IllegalArgumentException("invalid value of " + path + ": " + value);
        }
        return cast(out);
    }

    @SuppressWarnings("unchecked")
    private T cast(Object value) {
        return (T) value;
    }
}
