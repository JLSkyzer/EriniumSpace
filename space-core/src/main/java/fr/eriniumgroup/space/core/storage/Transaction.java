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
     */
    public Transaction put(Key key, byte[] value) {
        ops.add(new Op(key, value.clone()));
        return this;
    }

    /**
     * {@return cette transaction, qui supprimera cet enregistrement}
     *
     * @param key l'enregistrement
     */
    public Transaction remove(Key key) {
        ops.add(new Op(key, null));
        return this;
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
