package fr.eriniumgroup.space.core.dimensions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Les graines dérivées de celle de l'univers : un astre, une surface, un monde créé ont chacun la leur, toujours la
 * même pour la même graine d'univers. <strong>Les formules ne changent jamais</strong> : un terrain déjà engendré
 * dépend de ces valeurs (les essais fixent des résultats).
 *
 * <p>La graine d'une clé est {@code SplitMix64(univers XOR FNV-1a64(clé écrite « espace:chemin » en UTF-8))}.
 */
public final class Seeds {
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;
    private static final Pattern DECIMAL = Pattern.compile("-?[0-9]{1,19}");

    private Seeds() {
    }

    /**
     * La graine d'un astre, d'un monde ou de toute autre chose qui a un identifiant.
     *
     * @param universe la graine de l'univers
     * @param key      l'identifiant
     * @return une graine qui dépend des deux et d'eux seuls
     */
    public static long derive(long universe, Id key) {
        return mix(universe ^ hash(Objects.requireNonNull(key, "key").toString()));
    }

    /**
     * La graine d'une surface d'un astre : celle de l'astre, puis celle de la surface. L'ordre compte.
     *
     * @param universe la graine de l'univers
     * @param body     l'astre
     * @param surface  la surface de cet astre
     * @return une graine qui dépend des trois et d'eux seuls
     */
    public static long derive(long universe, Id body, Id surface) {
        return derive(derive(universe, body), surface);
    }

    /**
     * La graine de ce qu'un remplisseur met dans un secteur.
     *
     * @param universe la graine de l'univers
     * @param sector   le secteur
     * @param filler   le remplisseur
     * @return une graine qui dépend des trois et d'eux seuls
     */
    public static long derive(long universe, SectorKey sector, Id filler) {
        long seed = derive(mix(universe ^ hash(sector.frame().kind() + " " + sector.frame().key())), filler);
        return mix(mix(mix(seed ^ sector.x()) ^ sector.y()) ^ sector.z());
    }

    /**
     * Lit une graine écrite par un humain : un entier décimal (dans un {@code long}) est pris tel quel, tout autre texte
     * est réduit par FNV-1a 64 bits sur ses octets UTF-8. Les espaces comptent, la casse aussi.
     *
     * @param text le texte, par exemple un réglage
     * @return la graine
     */
    public static long parse(String text) {
        Objects.requireNonNull(text, "text");
        if (DECIMAL.matcher(text).matches()) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException tooBig) {
                // Trop grand pour un long : un texte comme un autre.
            }
        }
        return hash(text);
    }

    /**
     * Un réel de [0 ; 1[, le même pour la même graine et le même rang.
     *
     * @param seed  la graine
     * @param index le rang du tirage
     * @return le tirage
     */
    public static double draw(long seed, long index) {
        return unit(mix(seed ^ mix(index)));
    }

    /** FNV-1a sur 64 bits. */
    static long hash(String text) {
        long h = FNV_OFFSET;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            h ^= b & 0xffL;
            h *= FNV_PRIME;
        }
        return h;
    }

    /** SplitMix64 : une bijection qui brasse bien les bits ; la sortie ne dépend que de l'entrée. */
    static long mix(long x) {
        long z = x + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Un réel de [0 ; 1[ tiré des bits de poids fort. */
    static double unit(long mixed) {
        return (mixed >>> 11) * 0x1.0p-53;
    }
}
