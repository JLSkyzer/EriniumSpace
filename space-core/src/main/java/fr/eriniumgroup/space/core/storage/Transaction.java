package fr.eriniumgroup.space.core.storage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Écritures à appliquer toutes ou aucune. Se remplit d'un seul fil, puis se remet au support. */
public final class Transaction {

    /**
     * Une écriture.
     *
     * @param key   l'enregistrement
     * @param value son nouveau contenu, {@code null} pour une suppression
     */
    public record Op(Key key, byte[] value) {
        /** {@return une copie du contenu, {@code null} pour une suppression} */
        @Override
        public byte[] value() {
            return value == null ? null : value.clone();
        }
    }

    final List<Op> ops = new ArrayList<>();

    /** Une transaction vide. */
    public Transaction() {
    }

    /**
     * {@return cette transaction, qui écrira ce contenu}
     *
     * @param key   l'enregistrement
     * @param value son contenu, copié
     * @throws IllegalArgumentException si les fichiers ne peuvent pas porter cette clé : voir {@link #remove}
     */
    public Transaction put(Key key, byte[] value) {
        check(key);
        ops.add(new Op(key, value.clone()));
        return this;
    }

    /**
     * {@return cette transaction, qui supprimera cet enregistrement}
     *
     * @param key l'enregistrement
     * @throws IllegalArgumentException si la clé dépasse 65 535 octets (en UTF modifié), ou si le nom de la table ou
     *                                  du fragment dépasse 200 caractères une fois écrit en nom de fichier : acceptée,
     *                                  elle ferait échouer chaque vidage, et avec lui toutes les écritures suivantes
     */
    public Transaction remove(Key key) {
        check(key);
        ops.add(new Op(key, null));
        return this;
    }

    /** La longueur qu'un nom de fichier laisse, ses suffixes mis de côté compris. */
    private static final int MAX_NAME = 200;
    /** Ce que {@code writeUTF} sait écrire. */
    private static final int MAX_ID = 65_535;

    private static void check(Key key) {
        if (fileNameLength(key.table()) > MAX_NAME || fileNameLength(key.shard()) > MAX_NAME) {
            throw new IllegalArgumentException("table or shard name too long for a file: " + shortened(key.table())
                    + " / " + shortened(key.shard()));
        }
        String id = key.id();
        long bytes = 0;
        for (int i = 0; i < id.length() && bytes <= MAX_ID; i++) {
            char c = id.charAt(i);
            bytes += c >= 1 && c <= 0x7F ? 1 : c <= 0x7FF ? 2 : 3;
        }
        if (bytes > MAX_ID) {
            throw new IllegalArgumentException("record key over " + MAX_ID + " bytes: " + shortened(id));
        }
    }

    /** Vrai si ce caractère s'écrit tel quel dans un nom de fichier ; les autres en prennent cinq. */
    static boolean plain(char c) {
        return c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-';
    }

    private static long fileNameLength(String name) {
        long length = 0;
        for (int i = 0; i < name.length() && length <= MAX_NAME; i++) {
            length += plain(name.charAt(i)) ? 1 : 5;
        }
        return length;
    }

    private static String shortened(String text) {
        return text.length() <= 40 ? text : text.substring(0, 40) + "...";
    }

    /** {@return les écritures, dans l'ordre à appliquer} */
    public List<Op> operations() {
        return Collections.unmodifiableList(ops);
    }

    /** {@return {@code true} s'il n'y a rien à écrire} */
    public boolean isEmpty() {
        return ops.isEmpty();
    }
}
