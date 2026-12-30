package fr.eriniumgroup.space.core.view;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Un message trop gros pour un seul paquet, coupé en morceaux puis rassemblé. Les morceaux d'un message se suivent :
 * le premier abandonne ce qui n'était pas fini.
 */
public final class Fragments {
    private Fragments() {
    }

    /** {@return le message en morceaux d'au plus {@code size} octets, au moins un} */
    public static List<byte[]> split(byte[] whole, int size) {
        List<byte[]> parts = new ArrayList<>();
        int from = 0;
        do {
            int to = (int) Math.min(whole.length, (long) from + size);
            parts.add(Arrays.copyOfRange(whole, from, to));
            from = to;
        } while (from < whole.length);
        return parts;
    }

    /** Rassemble les morceaux d'un expéditeur, l'un après l'autre. */
    public static final class Joiner {
        private final ByteArrayOutputStream whole = new ByteArrayOutputStream();
        private int sequence;
        private int count;
        private int next;

        /**
         * @param limit la plus grande taille acceptée du message rassemblé
         * @return le message entier quand ce morceau était le dernier ; vide sinon, ou si le message est abandonné
         */
        public Optional<byte[]> add(int sequence, int index, int count, byte[] part, long limit) {
            if (index == 0) {
                forget();
                this.sequence = sequence;
                this.count = count;
            }
            if (count <= 0 || index != next || sequence != this.sequence || count != this.count
                    || (long) whole.size() + part.length > limit) {
                forget();
                return Optional.empty();
            }
            whole.writeBytes(part);
            if (++next < count) {
                return Optional.empty();
            }
            byte[] joined = whole.toByteArray();
            forget();
            return Optional.of(joined);
        }

        /** Abandonne le message commencé. */
        public void forget() {
            whole.reset();
            count = 0;
            next = 0;
        }
    }
}
