package fr.eriniumgroup.space.core.stations;

import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.nio.ByteBuffer;

/**
 * Distribue les parcelles aux stations et aux navettes. Une parcelle n'est jamais réattribuée. La réservation
 * s'écrit dans la même transaction que celui qui la prend.
 */
public final class ParcelAllocator {
    private static final Key NEXT = new Key("meta", "world", "next_parcel");

    private int next = 1;

    public ParcelAllocator(RecordStore store) {
        store.get(NEXT).ifPresent(bytes -> next = ByteBuffer.wrap(bytes).getInt());
    }

    /** Une parcelle déjà occupée trouvée au chargement : on ne la redonnera pas, même si le compteur est perdu. */
    public void used(int parcel) {
        next = Math.max(next, parcel + 1);
    }

    /** La prochaine parcelle libre, réservée si {@code transaction} est validée puis {@link #used} appelée. */
    public int reserve(Transaction transaction) {
        transaction.put(NEXT, ByteBuffer.allocate(4).putInt(next + 1).array());
        return next;
    }
}
