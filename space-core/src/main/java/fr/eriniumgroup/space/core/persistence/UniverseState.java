package fr.eriniumgroup.space.core.persistence;

import java.nio.ByteBuffer;

/** Ce qu'il faut pour reprendre l'horloge après un arrêt. */
public record UniverseState(double time, double rate, long savedAtEpochMillis) {
    private static final byte VERSION = 1;
    private static final int LENGTH = 1 + 8 + 8 + 8;

    public byte[] encode() {
        return ByteBuffer.allocate(LENGTH).put(VERSION).putDouble(time).putDouble(rate).putLong(savedAtEpochMillis)
                .array();
    }

    public static UniverseState decode(byte[] data) {
        if (data.length != LENGTH || data[0] != VERSION) {
            throw new IllegalArgumentException("unreadable universe state");
        }
        ByteBuffer buffer = ByteBuffer.wrap(data, 1, LENGTH - 1);
        UniverseState state = new UniverseState(buffer.getDouble(), buffer.getDouble(), buffer.getLong());
        if (!Double.isFinite(state.time) || !(state.rate >= 0)) {
            throw new IllegalArgumentException("unreadable universe state");
        }
        return state;
    }
}
