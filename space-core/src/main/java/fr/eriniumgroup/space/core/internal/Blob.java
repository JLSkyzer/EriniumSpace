package fr.eriniumgroup.space.core.internal;

import java.util.Arrays;
import java.util.Objects;

/** Des données de mod gardées telles quelles, avec la version sous laquelle elles ont été écrites. */
public record Blob(int version, byte[] bytes) {
    public static final Blob EMPTY = new Blob(0, new byte[0]);

    public Blob {
        Objects.requireNonNull(bytes, "bytes");
        bytes = bytes.clone();
        if (version < 0) {
            throw new IllegalArgumentException("invalid data version " + version);
        }
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    /**
     * {@return ce qu'un mod dont la version est {@code current} peut écrire à la place} Des données d'une version plus
     * récente ne sont jamais remplacées.
     */
    public Blob replacedBy(byte[] replacement, int current) {
        if (version > current) {
            throw new Refused(Refused.Reason.NEWER_DATA,
                    "data was written by version " + version + ", this one is " + current);
        }
        return new Blob(current, replacement);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Blob blob && blob.version == version && Arrays.equals(blob.bytes, bytes);
    }

    @Override
    public int hashCode() {
        return 31 * version + Arrays.hashCode(bytes);
    }
}
