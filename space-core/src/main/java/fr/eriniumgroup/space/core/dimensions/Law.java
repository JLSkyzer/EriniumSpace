package fr.eriniumgroup.space.core.dimensions;

import fr.eriniumgroup.space.core.Id;
import java.util.Arrays;
import java.util.Objects;

/**
 * Une loi du jour ou de la météo donnée à un monde : son nom, la version de ses paramètres, et ces paramètres. Le cœur
 * ne les lit pas : ce sont des octets que la loi relit elle-même. Gardée telle quelle quand la loi n'est plus déclarée.
 *
 * @param id      le nom de la loi
 * @param version la version de ses paramètres
 * @param params  les paramètres, opaques, copiés
 */
public record Law(Id id, int version, byte[] params) {
    /**
     * Copie les paramètres.
     *
     * @throws IllegalArgumentException si la version est négative
     */
    public Law {
        Objects.requireNonNull(id, "id");
        if (version < 0) {
            throw new IllegalArgumentException("a version cannot be negative: " + version);
        }
        params = params.clone();
    }

    @Override
    public byte[] params() {
        return params.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Law law && id.equals(law.id) && version == law.version
                && Arrays.equals(params, law.params);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, version) * 31 + Arrays.hashCode(params);
    }

    @Override
    public String toString() {
        return "Law[" + id + " v" + version + ", " + params.length + " bytes]";
    }
}
