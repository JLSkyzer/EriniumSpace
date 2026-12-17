package fr.eriniumgroup.space.core.storage;

import java.util.ArrayList;
import java.util.List;

/** Écritures appliquées toutes ou aucune. */
public final class Transaction {
    /** {@code value} nul : suppression. */
    record Op(Key key, byte[] value) {
    }

    final List<Op> ops = new ArrayList<>();

    public Transaction put(Key key, byte[] value) {
        ops.add(new Op(key, value.clone()));
        return this;
    }

    public Transaction remove(Key key) {
        ops.add(new Op(key, null));
        return this;
    }

    public boolean isEmpty() {
        return ops.isEmpty();
    }
}
