package fr.eriniumgroup.space.core.storage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecordStoreTest {
    @TempDir
    Path dir;

    private static final Key A = new Key("sectors", "r.0.0.0", "a");
    private static final Key B = new Key("sectors", "r.1.0.0", "b");

    private static byte[] bytes(String s) {
        return s.getBytes(UTF_8);
    }

    private static String read(RecordStore store, Key key) {
        return store.get(key).map(b -> new String(b, UTF_8)).orElse(null);
    }

    private List<Path> files() throws IOException {
        try (var walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).toList();
        }
    }

    @Test
    void valuesSurviveReopening() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(A, bytes("one")).put(B, bytes("two")));
        RecordStore again = RecordStore.open(dir);
        assertEquals("one", read(again, A));
        assertEquals("two", read(again, B));
        assertEquals(List.of("r.0.0.0", "r.1.0.0"), again.shards("sectors"));
        assertTrue(again.problems().isEmpty());
    }

    @Test
    void emptinessCostsNoFile() throws IOException {
        RecordStore store = RecordStore.open(dir);
        assertEquals(null, read(store, A));
        assertTrue(files().isEmpty());
        store.commit(new Transaction().put(A, bytes("one")));
        assertEquals(1, files().size());
        store.commit(new Transaction().remove(A));
        assertTrue(files().isEmpty());
        assertTrue(store.shards("sectors").isEmpty());
    }

    @Test
    void crashAtAnyStepLeavesOldOrNewNeverAMix() throws IOException {
        for (String step : List.of("journal", "shard:0", "shard:1", "cleanup")) {
            Path root = dir.resolve(step.replace(':', '_'));
            RecordStore.open(root).commit(new Transaction().put(A, bytes("old-a")).put(B, bytes("old-b")));
            RecordStore crashing = RecordStore.open(root, at -> {
                if (at.equals(step)) {
                    throw new IOException("power cut at " + at);
                }
            });
            assertThrows(UncheckedIOException.class, () -> crashing.commit(
                    new Transaction().put(A, bytes("new-a")).put(B, bytes("new-b"))));
            RecordStore after = RecordStore.open(root);
            String a = read(after, A);
            String b = read(after, B);
            assertTrue(a.equals("old-a") && b.equals("old-b") || a.equals("new-a") && b.equals("new-b"),
                    step + " -> " + a + "," + b);
        }
    }

    @Test
    void failedCommitDoesNotLeaveAHalfStateForTheSameProcess() throws IOException {
        List<String> once = new ArrayList<>(List.of("shard:1"));
        RecordStore store = RecordStore.open(dir, at -> {
            if (once.remove(at)) {
                throw new IOException("disk full");
            }
        });
        store.commit(new Transaction().put(A, bytes("old-a")));
        store.commit(new Transaction().put(B, bytes("old-b")));
        once.add("shard:1");
        assertThrows(UncheckedIOException.class, () -> store.commit(
                new Transaction().put(A, bytes("new-a")).put(B, bytes("new-b"))));
        assertEquals("new-a", read(store, A));
        assertEquals("new-b", read(store, B));
    }

    @Test
    void oneDamagedRecordDoesNotLoseTheOthersAndTheFileIsKept() throws IOException {
        Key first = new Key("t", "s", "first");
        Key second = new Key("t", "s", "second");
        RecordStore.open(dir).commit(new Transaction().put(first, bytes("keep me")).put(second, bytes("damaged")));
        Path file = files().get(0);
        byte[] content = Files.readAllBytes(file);
        content[content.length - 1] ^= 0x55;
        Files.write(file, content);

        RecordStore store = RecordStore.open(dir);
        assertEquals("keep me", read(store, first));
        assertEquals(null, read(store, second));
        assertFalse(store.problems().isEmpty());
        Path aside = files().stream().filter(p -> p.getFileName().toString().contains(".corrupt-"))
                .findFirst().orElseThrow();
        assertArrayEquals(content, Files.readAllBytes(aside));
    }

    @Test
    void truncatedAndForeignFilesAreSetAside() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(A, bytes("one")));
        Path file = files().get(0);
        byte[] content = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(content, content.length / 2));
        RecordStore store = RecordStore.open(dir);
        assertEquals(null, read(store, A));
        assertFalse(store.problems().isEmpty());

        Files.write(file, bytes("not a shard at all"));
        assertEquals(null, read(store, A));
        store.commit(new Transaction().put(A, bytes("fresh")));
        assertEquals("fresh", read(store, A));
        assertEquals(2, files().stream().filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
    }

    @Test
    void unreadableJournalIsSetAsideNotApplied() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(A, bytes("one")));
        Files.write(dir.resolve("journal.esj"), bytes("garbage"));
        RecordStore store = RecordStore.open(dir);
        assertEquals("one", read(store, A));
        assertFalse(store.problems().isEmpty());
        assertFalse(Files.exists(dir.resolve("journal.esj")));
    }

    /** Ce qui a été mis de côté compte, après un redémarrage aussi, jusqu'à ce que quelqu'un l'ait retiré. */
    @Test
    void whatIsSetAsideCountsUntilSomeoneRemovesIt() throws IOException {
        Key named = new Key("t", "x.esr.corrupt-1", "k");
        RecordStore.open(dir).commit(new Transaction().put(A, bytes("one")).put(named, bytes("a strange name")));
        assertEquals(0, RecordStore.open(dir).damaged());
        Path file = files().stream().filter(path -> !path.toString().contains("corrupt")).findFirst().orElseThrow();
        Files.write(file, bytes("not a shard at all"));

        RecordStore store = RecordStore.open(dir);
        assertEquals(null, read(store, A));
        assertEquals(1, store.damaged());
        Files.write(dir.resolve("journal.esj"), bytes("garbage"));
        RecordStore again = RecordStore.open(dir);
        assertEquals(2, again.damaged(), "one from before, and the journal");
        assertEquals("a strange name", read(again, named));
        for (Path aside : files().stream().filter(path -> path.getFileName().toString().contains(".corrupt-")).toList()) {
            Files.delete(aside);
        }
        assertEquals(0, again.damaged(), "removed by hand, without a restart");
        assertEquals(0, RecordStore.open(dir).damaged());
    }

    private static final Key NEAR = new Key("doses", "near", "a");
    private static final Key FAR = new Key("doses", "far", "b");

    private void damage(Key key) throws IOException {
        Files.write(dir.resolve("t_" + key.table()).resolve("s_" + key.shard() + ".esr"), bytes("not a shard at all"));
    }

    private List<Path> aside() throws IOException {
        return files().stream().filter(path -> path.getFileName().toString().contains(".corrupt-")).toList();
    }

    /** Trouvé à l'ouverture, avant que quelqu'un écoute, par une lecture ou par une écriture : il se dit, une fois. */
    @Test
    void aDamagedFileIsSaidOnceWheneverItIsFound() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(NEAR, bytes("one")).put(FAR, bytes("two")).put(A, bytes("a")));
        Files.write(dir.resolve("journal.esj"), bytes("garbage"));
        RecordStore store = RecordStore.open(dir);
        damage(NEAR);
        assertEquals(null, read(store, NEAR));
        List<String> said = new ArrayList<>();
        store.onProblem(problem -> said.add(problem.text()));
        assertEquals(2, said.size(), "found before anyone listened: " + said);
        assertTrue(said.get(0).contains("journal.esj") && said.get(1).contains("s_near"), said.toString());

        damage(FAR);
        assertEquals(null, read(store, FAR));
        assertEquals(3, said.size(), "found by a read: " + said);
        assertTrue(said.get(2).contains("s_far"), said.toString());
        damage(NEAR);
        store.commit(new Transaction().put(NEAR, bytes("again")));
        assertEquals(4, said.size(), "found by a write: " + said);

        read(store, NEAR);
        read(store, FAR);
        store.verify();
        List<String> late = new ArrayList<>();
        store.onProblem(problem -> late.add(problem.text()));
        assertEquals(4, said.size(), "said again: " + said);
        assertEquals(List.of(), late, "already said to another");
    }

    /** La copie est faite, la réécriture échoue (disque plein) : il est dit quand même, et une seule fois à force d'essayer. */
    @Test
    void aDamagedFileIsSaidEvenIfItCannotBeWrittenBack() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(NEAR, bytes("one")).put(FAR, bytes("two")));
        boolean[] full = {true};
        List<String> said = new ArrayList<>();
        RecordStore store = RecordStore.open(dir, step -> {
            if (full[0] && step.equals("salvage")) {
                throw new IOException("disk full");
            }
        }, problem -> said.add(problem.text()));
        damage(NEAR);
        assertThrows(UncheckedIOException.class, () -> store.get(NEAR));
        assertEquals(1, said.size(), "said while the disk is full: " + said);
        assertThrows(UncheckedIOException.class, () -> store.get(NEAR));
        assertEquals(1, aside().size(), "one copy is enough: " + aside());
        assertEquals(1, said.size(), "said again: " + said);
        String copy = aside().get(0).getFileName().toString();
        assertTrue(said.get(0).contains(copy), said.toString());
        List<String> checked = store.verify().stream().map(Object::toString).toList();
        assertTrue(checked.stream().anyMatch(text -> text.contains(copy))
                && checked.stream().anyMatch(text -> text.contains("disk full")), "the check: " + checked);

        full[0] = false;
        assertEquals(null, read(store, NEAR));
        assertEquals("two", read(store, FAR));
        assertEquals(1, aside().size(), "still one copy: " + aside());
        assertEquals(1, said.size(), "said again once written back: " + said);
        // Abîmé une autre fois, de la même façon : c'est un autre fichier perdu.
        store.commit(new Transaction().put(NEAR, bytes("again")));
        damage(NEAR);
        assertEquals(null, read(store, NEAR));
        assertEquals(2, said.size(), "damaged a second time: " + said);
        assertEquals(2, aside().size(), "damaged a second time: " + aside());
    }

    /** Ce que l'ouverture a trouvé se dit même si elle échoue ensuite : après elle, plus personne ne le saurait. */
    @Test
    void whatIsFoundWhileOpeningIsSaidEvenIfItThenFails() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(NEAR, bytes("one")).put(FAR, bytes("two")));
        RecordStore cut = RecordStore.open(dir, step -> {
            if (step.equals("shard:0")) {
                throw new IOException("power cut");
            }
        });
        assertThrows(UncheckedIOException.class, () -> cut.commit(
                new Transaction().put(NEAR, bytes("new one")).put(FAR, bytes("new two"))));
        damage(NEAR);
        List<String> said = new ArrayList<>();
        assertThrows(IOException.class, () -> RecordStore.open(dir, step -> {
            if (step.equals("salvage")) {
                throw new IOException("disk full");
            }
        }, problem -> said.add(problem.text())));
        assertEquals(1, said.size(), "said by an opening that failed: " + said);
        assertTrue(said.get(0).contains(aside().get(0).getFileName().toString()), said.toString());
    }

    /** Ce que le contrôle rend : chaque fichier mis de côté, une fois, par cette ouverture ou une autre, tant qu'il est là. */
    @Test
    void theCheckNamesWhatIsSetAsideUntilItIsRemoved() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(NEAR, bytes("one")).put(FAR, bytes("two")));
        RecordStore store = RecordStore.open(dir);
        damage(NEAR);
        read(store, NEAR);
        named(store, 1, "found before the check");
        named(store, 1, "a second check");
        damage(FAR);
        named(store, 2, "found by the check");
        RecordStore again = RecordStore.open(dir);
        named(again, 2, "after a restart");
        Files.delete(aside().get(0));
        named(again, 1, "one removed");
        named(store, 1, "one removed, for who found it");
        Files.delete(aside().get(0));
        named(again, 0, "all removed");
    }

    private void named(RecordStore store, int expected, String when) throws IOException {
        List<String> found = store.verify().stream().map(Object::toString).toList();
        assertEquals(expected, found.size(), when + ": " + found);
        for (Path aside : aside()) {
            assertEquals(1, found.stream().filter(text -> text.contains(aside.getFileName().toString())).count(),
                    when + ": " + aside + " in " + found);
        }
    }

    @Test
    void hostileNamesStayInsideTheFolder() throws IOException {
        Path root = dir.resolve("root");
        RecordStore store = RecordStore.open(root);
        for (String name : List.of("..", "../..", "con", "a:b", "A", "a", "x/y\\z", "nul.txt")) {
            store.commit(new Transaction().put(new Key(name, name, name), bytes(name)));
        }
        for (String name : List.of("..", "../..", "con", "a:b", "A", "a", "x/y\\z", "nul.txt")) {
            assertEquals(name, read(store, new Key(name, name, name)));
            assertEquals(List.of(name), store.shards(name));
        }
        try (var walk = Files.walk(dir)) {
            assertTrue(walk.filter(Files::isRegularFile).allMatch(p -> p.startsWith(root)));
        }
    }

    @Test
    void thousandsOfRecords() throws IOException {
        Transaction tx = new Transaction();
        for (int i = 0; i < 5000; i++) {
            tx.put(new Key("objects", "s" + (i % 64), "id" + i), bytes("value " + i));
        }
        RecordStore.open(dir).commit(tx);
        RecordStore store = RecordStore.open(dir);
        assertEquals("value 4999", read(store, new Key("objects", "s" + (4999 % 64), "id4999")));
        assertTrue(store.verify().isEmpty());
    }

    @Test
    void aFailureWhileSalvagingLosesNothing() throws IOException {
        Key first = new Key("t", "s", "first");
        Key second = new Key("t", "s", "second");
        RecordStore.open(dir).commit(new Transaction().put(first, bytes("keep me")).put(second, bytes("damaged")));
        Path file = files().get(0);
        byte[] content = Files.readAllBytes(file);
        content[content.length - 1] ^= 0x55;
        Files.write(file, content);

        List<String> once = new ArrayList<>(List.of("salvage"));
        RecordStore store = RecordStore.open(dir, at -> {
            if (once.remove(at)) {
                throw new IOException("disk full");
            }
        });
        assertThrows(UncheckedIOException.class, () -> store.get(first));
        assertEquals("keep me", read(store, first));
        assertEquals("keep me", read(RecordStore.open(dir), first));
    }

    @Test
    void aFileFromANewerVersionIsRefusedAndLeftAlone() throws IOException {
        RecordStore.open(dir).commit(new Transaction().put(A, bytes("one")));
        Path file = files().get(0);
        byte[] content = Files.readAllBytes(file);
        content[5] = 99;
        Files.write(file, content);
        RecordStore store = RecordStore.open(dir);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> store.get(A));
        assertTrue(e.getMessage().contains("newer"), e.getMessage());
        assertArrayEquals(content, Files.readAllBytes(file));
        assertEquals(1, files().size());
    }
}
