package fr.eriniumgroup.space.core.persistence;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackupsTest {
    @TempDir
    Path dir;

    @Test
    void snapshotIsAReadableStoreAndOldOnesArePruned() throws IOException {
        Path data = dir.resolve("data");
        Path backups = dir.resolve("backups");
        Key key = new Key("t", "s", "i");
        RecordStore.open(data).commit(new Transaction().put(key, new byte[] {7}));
        Files.createDirectories(backups.resolve("my-own-folder"));

        Path first = Backups.snapshot(data, backups, 2, 1_000);
        Path second = Backups.snapshot(data, backups, 2, 2_000);
        Path third = Backups.snapshot(data, backups, 2, 3_000);

        assertTrue(Files.notExists(first));
        assertTrue(Files.exists(second) && Files.exists(third));
        assertTrue(Files.exists(backups.resolve("my-own-folder")));
        assertArrayEquals(new byte[] {7}, RecordStore.open(third).get(key).orElseThrow());
    }

    @Test
    void sameInstantDoesNotOverwrite() throws IOException {
        Path data = Files.createDirectories(dir.resolve("data"));
        Path a = Backups.snapshot(data, dir.resolve("b"), 5, 1_000);
        Path b = Backups.snapshot(data, dir.resolve("b"), 5, 1_000);
        assertTrue(!a.equals(b) && Files.exists(a) && Files.exists(b));
    }

    @Test
    void universeStateRoundTripsAndRejectsGarbage() {
        UniverseState state = new UniverseState(1234.5, 3, 99);
        assertEquals(state, UniverseState.decode(state.encode()));
        assertThrows(IllegalArgumentException.class, () -> UniverseState.decode(new byte[] {1, 2}));
    }

    @Test
    void aClockGoingBackNeverDeletesTheSnapshotJustMade() throws IOException {
        Path data = Files.createDirectories(dir.resolve("data"));
        Path backups = dir.resolve("backups");
        Backups.snapshot(data, backups, 2, 3_000_000);
        Backups.snapshot(data, backups, 2, 4_000_000);
        Path fresh = Backups.snapshot(data, backups, 2, 1_000);
        assertTrue(Files.isDirectory(fresh));
        try (var entries = Files.list(backups)) {
            assertTrue(entries.count() == 2);
        }
    }

    @Test
    void leftoversOfFailedSnapshotsAreRemoved() throws IOException {
        Path data = Files.createDirectories(dir.resolve("data"));
        Path backups = dir.resolve("backups");
        Path leftover = Files.createDirectories(backups.resolve("partial-snapshot-19990101-000000-000/t_x"));
        Files.write(leftover.resolve("big"), new byte[] {1});
        Backups.snapshot(data, backups, 2, 1_000);
        assertTrue(Files.notExists(leftover.getParent()));
    }
}
