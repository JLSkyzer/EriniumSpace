package fr.eriniumgroup.space.core.structures;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.UndoJournal.Batch;
import fr.eriniumgroup.space.core.structures.UndoJournal.Cell;
import fr.eriniumgroup.space.core.structures.UndoJournal.Committed;
import fr.eriniumgroup.space.core.structures.UndoJournal.Contents;
import fr.eriniumgroup.space.core.structures.UndoJournal.Entry;
import fr.eriniumgroup.space.core.structures.UndoJournal.Header;
import fr.eriniumgroup.space.core.structures.UndoJournal.Kind;
import fr.eriniumgroup.space.core.structures.UndoJournal.Outcome;
import fr.eriniumgroup.space.core.structures.UndoJournal.PhaseDone;
import fr.eriniumgroup.space.core.structures.UndoJournal.Zone;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UndoJournalTest {
    private static final UUID JOB = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final Header MOVE = new Header(JOB, Kind.MOVE, 1_800_000_000.25,
            List.of(new Zone("minecraft:overworld", new Box(10, 64, -20, 25, 80, -5)),
                    new Zone("eriniumspace:moon", new Box(-30_000_000, -2032, 29_999_000, -29_999_990, 2031, 29_999_999))));

    @TempDir
    Path dir;

    private static Cell cell(int x, int y, int z, String state, byte[] data) {
        return new Cell(x, y, z, state, data);
    }

    private static Batch batch() {
        return new Batch(1, List.of(cell(11, 70, -10, "minecraft:stone", null),
                cell(12, 70, -10, "minecraft:chest[facing=north,type=single,waterlogged=false]", new byte[] {1, 2, 3, 0, -1}),
                cell(-30_000_000, -2032, 29_999_999, "minecraft:air", new byte[0]),
                cell(29_999_999, 2031, -30_000_000, "mod:strange block[a=b]", null)),
                List.of(UUID.fromString("11111111-2222-3333-4444-555555555555"), UUID.randomUUID()),
                List.of(new byte[] {9, 8, 7}, new byte[0]));
    }

    private static byte[] file(Header header, Entry... entries) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(UndoJournal.prefix(header));
        for (Entry entry : entries) {
            out.writeBytes(UndoJournal.frame(entry));
        }
        return out.toByteArray();
    }

    private static void assertSameBatch(Batch expected, Entry actual) {
        Batch found = (Batch) actual;
        assertEquals(expected.zone(), found.zone());
        assertEquals(expected.cells().size(), found.cells().size());
        for (int i = 0; i < expected.cells().size(); i++) {
            Cell a = expected.cells().get(i);
            Cell b = found.cells().get(i);
            assertEquals(a.x(), b.x(), "x of cell " + i);
            assertEquals(a.y(), b.y(), "y of cell " + i);
            assertEquals(a.z(), b.z(), "z of cell " + i);
            assertEquals(a.state(), b.state(), "state of cell " + i);
            if (a.data() == null) {
                assertNull(b.data(), "data of cell " + i + " appeared");
            } else {
                assertNotNull(b.data(), "data of cell " + i + " lost");
                assertArrayEquals(a.data(), b.data(), "data of cell " + i);
            }
        }
        assertEquals(expected.created(), found.created());
        assertEquals(expected.removed().size(), found.removed().size());
        for (int i = 0; i < expected.removed().size(); i++) {
            assertArrayEquals(expected.removed().get(i), found.removed().get(i));
        }
    }

    // L'aller-retour

    @Test
    void everyFieldComesBack() {
        Batch batch = batch();
        Contents read = UndoJournal.read(file(MOVE, batch, new PhaseDone(0), new Committed()));
        assertEquals(MOVE, read.header());
        assertFalse(read.torn());
        assertFalse(read.damaged());
        assertEquals(3, read.entries().size());
        assertSameBatch(batch, read.entries().get(0));
        assertEquals(new PhaseDone(0), read.entries().get(1));
        assertEquals(new Committed(), read.entries().get(2));
    }

    @Test
    void aBatchOfManyCellsKeepsTheirOrder() {
        List<Cell> cells = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            cells.add(cell(100 + i % 17, 64 + i / 289, -50 + i / 17 % 17, i % 3 == 0 ? "minecraft:stone" : "minecraft:dirt",
                    i % 50 == 0 ? new byte[] {(byte) i} : null));
        }
        Batch batch = new Batch(0, cells, List.of(), List.of());
        Contents read = UndoJournal.read(file(MOVE, batch));
        assertSameBatch(batch, read.entries().get(0));
    }

    @Test
    void aRegularRunIsSmall() {
        List<Cell> cells = new ArrayList<>();
        for (int i = 0; i < 4096; i++) {
            cells.add(cell(i & 15, i >> 8, i >> 4 & 15, "minecraft:stone", null));
        }
        byte[] frame = UndoJournal.frame(new Batch(0, cells, List.of(), List.of()));
        // Un journal de 100 000 blocs ne doit pas peser des mégaoctets de coordonnées : l'écart d'une place à la suivante
        // est écrit, pas la place. Invariant de format, pas une mesure.
        assertTrue(frame.length < 4096 * 3, "a run of 4096 identical cells takes " + frame.length + " bytes");
    }

    @Test
    void anEmptyBatchAndEmptyListsAreAllowed() {
        Batch empty = new Batch(0, List.of(), List.of(), List.of());
        assertSameBatch(empty, UndoJournal.read(file(MOVE, empty)).entries().get(0));
    }

    @Test
    void aJournalOnDiskIsAppendedThenRead() throws IOException {
        Path file = dir.resolve("jobs").resolve(JOB + ".undo");
        Batch batch = batch();
        UndoJournal.append(file, concat(UndoJournal.prefix(MOVE), UndoJournal.frame(batch)));
        UndoJournal.append(file, UndoJournal.frame(new PhaseDone(0)));
        Contents read = UndoJournal.read(file);
        assertEquals(MOVE, read.header());
        assertEquals(2, read.entries().size());
        assertSameBatch(batch, read.entries().get(0));
        UndoJournal.append(file, UndoJournal.frame(new Committed()));
        assertEquals(Outcome.COMMITTED, UndoJournal.read(file).outcome());
    }

    @Test
    void aRetryAfterAnErrorInTheMiddleOfAWriteLeavesNoHalfRecord() throws IOException {
        Path file = dir.resolve("retry").resolve(JOB + ".undo");
        byte[] head = concat(UndoJournal.prefix(MOVE), UndoJournal.frame(batch()));
        UndoJournal.append(file, head);
        byte[] more = UndoJournal.frame(batch());
        int[] calls = {0};
        UndoJournal.append(file, more, (channel, bytes) -> {
            if (calls[0]++ == 0) {
                // La moitié de l'enregistrement part, puis le système de fichiers refuse : l'ajout est retenté en entier.
                byte[] half = new byte[more.length / 2];
                bytes.get(half);
                channel.write(ByteBuffer.wrap(half));
                throw new FileSystemException(file.toString(), null, "simulated");
            }
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
        });
        assertEquals(2, calls[0], "the write was not retried");
        assertArrayEquals(concat(head, more), Files.readAllBytes(file), "a half record stayed in the file");
        Contents read = UndoJournal.read(file);
        assertFalse(read.torn());
        assertFalse(read.damaged());
        assertEquals(2, read.entries().size());
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] all = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }

    // Ce qu'on en fait

    @Test
    void aFinishedJobNeedsNothing() {
        assertEquals(Outcome.COMMITTED, UndoJournal.read(file(MOVE, batch(), new Committed())).outcome());
    }

    @Test
    void anUnfinishedJobIsUndoneNewestFirst() {
        Batch first = new Batch(0, List.of(cell(1, 1, 1, "a:b", null)), List.of(), List.of());
        Batch second = new Batch(0, List.of(cell(2, 2, 2, "a:c", null)), List.of(), List.of());
        Batch third = new Batch(1, List.of(cell(3, 3, 3, "a:d", null)), List.of(), List.of());
        Contents read = UndoJournal.read(file(MOVE, first, second, new PhaseDone(0), third));
        assertEquals(Outcome.UNDO, read.outcome());
        List<Batch> order = read.undoOrder();
        assertEquals(3, order.size());
        assertSameBatch(third, order.get(0));
        assertSameBatch(second, order.get(1));
        assertSameBatch(first, order.get(2));
    }

    @Test
    void aJournalWithOnlyAHeaderHasNothingToUndoButIsNotDone() {
        Contents read = UndoJournal.read(file(MOVE));
        assertEquals(Outcome.UNDO, read.outcome());
        assertTrue(read.undoOrder().isEmpty());
    }

    @Test
    void aFinishedJobIsNeverUndoneEvenWithBatches() {
        Contents read = UndoJournal.read(file(MOVE, batch(), new Committed()));
        assertTrue(read.undoOrder().isEmpty(), "a committed job has nothing to undo");
    }

    // Ce qu'une coupure laisse

    @Test
    void aFileCutAnywhereInTheLastRecordLosesOnlyThatRecord() {
        Batch first = batch();
        byte[] head = file(MOVE, first);
        byte[] last = UndoJournal.frame(new Batch(0, List.of(cell(5, 5, 5, "minecraft:dirt", new byte[] {4, 4})),
                List.of(UUID.randomUUID()), List.of()));
        byte[] whole = concat(head, last);
        for (int cut = head.length; cut < whole.length; cut++) {
            Contents read = UndoJournal.read(Arrays.copyOf(whole, cut));
            assertEquals(MOVE, read.header(), "cut at " + cut);
            assertEquals(1, read.entries().size(), "cut at " + cut + " of " + whole.length);
            assertSameBatch(first, read.entries().get(0));
            assertFalse(read.damaged(), "a cut is not damage, cut at " + cut);
            assertEquals(cut > head.length, read.torn(), "cut at " + cut);
            assertEquals(Outcome.UNDO, read.outcome());
        }
        assertEquals(2, UndoJournal.read(whole).entries().size());
        assertFalse(UndoJournal.read(whole).torn());
    }

    @Test
    void aFileCutInTheHeaderHasNoHeader() {
        byte[] prefix = UndoJournal.prefix(MOVE);
        for (int cut = 0; cut < prefix.length; cut++) {
            Contents read = UndoJournal.read(Arrays.copyOf(prefix, cut));
            assertNull(read.header(), "cut at " + cut + " of " + prefix.length);
            assertEquals(Outcome.EMPTY, read.outcome(), "cut at " + cut);
            assertTrue(read.entries().isEmpty());
            assertTrue(read.undoOrder().isEmpty());
        }
        assertEquals(MOVE, UndoJournal.read(prefix).header());
    }

    @Test
    void aWrongSumAtTheEndIsATornRecord() {
        byte[] whole = file(MOVE, batch(), new PhaseDone(0));
        whole[whole.length - 1] ^= 0x5A;
        Contents read = UndoJournal.read(whole);
        assertEquals(1, read.entries().size());
        assertTrue(read.torn());
        assertFalse(read.damaged());
    }

    @Test
    void aBadRecordInTheMiddleIsDamageAndStopsTheReading() {
        Batch first = new Batch(0, List.of(cell(1, 1, 1, "a:b", null)), List.of(), List.of());
        byte[] head = file(MOVE, first);
        byte[] middle = UndoJournal.frame(batch());
        byte[] tail = UndoJournal.frame(new PhaseDone(0));
        byte[] whole = concat(concat(head, middle), tail);
        whole[head.length + middle.length / 2] ^= 0x7F;
        Contents read = UndoJournal.read(whole);
        assertTrue(read.damaged(), "a record that is not the last one cannot be skipped");
        assertEquals(1, read.entries().size(), "what comes before the damage is kept");
        assertSameBatch(first, read.entries().get(0));
        assertEquals(Outcome.UNDO, read.outcome());
    }

    @Test
    void aFlippedByteAnywhereNeverThrowsAndNeverInventsAnEntry() {
        byte[] whole = file(MOVE, batch(), new PhaseDone(0), new Committed());
        for (int i = 8; i < whole.length; i++) {
            byte[] copy = whole.clone();
            copy[i] ^= 0x01;
            Contents read = UndoJournal.read(copy);
            assertTrue(read.entries().size() <= 3, "byte " + i);
            if (read.header() != null && !read.torn() && !read.damaged()) {
                assertEquals(3, read.entries().size(), "byte " + i + " changed the file and nothing noticed");
            }
        }
    }

    // Refusé

    @Test
    void whatIsNotAJournalIsRefused() {
        byte[] other = "this is not a journal at all".getBytes();
        assertThrows(IllegalArgumentException.class, () -> UndoJournal.read(other));
    }

    @Test
    void aNewerFormatIsRefusedAsSuch() {
        byte[] whole = file(MOVE, batch());
        whole[7] = 99;
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> UndoJournal.read(whole));
        assertTrue(e.getMessage().contains("newer"), e.getMessage());
    }

    @Test
    void anAbsurdLengthDoesNotAllocateAndIsATornRecord() {
        byte[] head = file(MOVE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(head);
        out.writeBytes(new byte[] {0x7F, -1, -1, -1, 2, 1, 2, 3});
        Contents read = UndoJournal.read(out.toByteArray());
        assertEquals(MOVE, read.header());
        assertTrue(read.entries().isEmpty());
        assertTrue(read.torn());
    }

    @Test
    void aRecordWithASoundSumButNonsenseInsideIsDamageNotAnException() throws IOException {
        // Une somme juste ne prouve pas que le contenu a un sens (fichier fabriqué, ou écrit par un autre programme).
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(raw)) {
            data.writeByte(2);
            data.writeInt(0);
            data.writeInt(Integer.MAX_VALUE);
            data.writeInt(5);
        }
        byte[] payload = raw.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(payload);
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(frame)) {
            data.writeInt(payload.length);
            data.write(payload);
            data.writeInt((int) crc.getValue());
        }
        byte[] whole = concat(file(MOVE), frame.toByteArray());
        Contents read = UndoJournal.read(whole);
        assertTrue(read.damaged(), "the record has no sense and was taken for a record");
        assertTrue(read.entries().isEmpty());
    }

    @Test
    void aRecordOfAnUnknownKindIsDamage() throws IOException {
        byte[] payload = {99, 1, 2};
        CRC32 crc = new CRC32();
        crc.update(payload);
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(frame)) {
            data.writeInt(payload.length);
            data.write(payload);
            data.writeInt((int) crc.getValue());
        }
        Contents read = UndoJournal.read(concat(file(MOVE, batch()), frame.toByteArray()));
        assertTrue(read.damaged() || read.torn(), "an unknown kind of record was read as something");
        assertEquals(1, read.entries().size());
    }

    @Test
    void aHeaderWithoutAZoneOrWithABatchOfAnotherZoneIsHandledNotAssumed() {
        // Une tranche qui nomme une zone que l'en-tête n'a pas : le fichier se lit, c'est à celui qui défait de la juger.
        Batch stray = new Batch(7, List.of(cell(1, 1, 1, "a:b", null)), List.of(), List.of());
        Contents read = UndoJournal.read(file(MOVE, stray));
        assertEquals(7, ((Batch) read.entries().get(0)).zone());
    }
}
