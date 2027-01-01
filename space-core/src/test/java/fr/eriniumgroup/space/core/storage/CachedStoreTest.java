package fr.eriniumgroup.space.core.storage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CachedStoreTest {
    @TempDir
    Path dir;

    private static final Key A = new Key("t", "0", "a");
    private static final Key B = new Key("t", "1", "b");
    private static final Key C = new Key("u", "0", "c");
    private static final Executor SAME_THREAD = Runnable::run;

    private static byte[] bytes(String s) {
        return s.getBytes(UTF_8);
    }

    private static String read(Records records, Key key) {
        return records.get(key).map(b -> new String(b, UTF_8)).orElse(null);
    }

    private RecordStore reopen() throws IOException {
        return RecordStore.open(dir);
    }

    /** Un support qui compte les lots et peut refuser. */
    private static final class Counting implements StorageBackend {
        private final StorageBackend real;
        final AtomicInteger commits = new AtomicInteger();
        boolean broken;

        Counting(StorageBackend real) {
            this.real = real;
        }

        @Override
        public Map<String, byte[]> read(String table, String shard) {
            return real.read(table, shard);
        }

        @Override
        public void commit(Transaction transaction) {
            if (broken) {
                throw new UncheckedIOException(new IOException("disk full"));
            }
            commits.incrementAndGet();
            real.commit(transaction);
        }

        @Override
        public List<String> tables() {
            return real.tables();
        }

        @Override
        public List<String> shards(String table) {
            return real.shards(table);
        }
    }

    private Counting counting() throws IOException {
        return new Counting(RecordBackend.open(dir));
    }

    @Test
    void aBatchCutInTheMiddleIsWholeAfterReopening() throws IOException {
        StorageBackend backend = RecordBackend.open(dir, step -> {
            if (step.equals("shard:1")) {
                throw new IOException("power cut");
            }
        });
        CachedStore store = new CachedStore(backend, SAME_THREAD);
        assertThrows(UncheckedIOException.class, () -> store.batch(true, () -> {
            store.commit(new Transaction().put(A, bytes("1")));
            store.commit(new Transaction().put(B, bytes("2")));
            store.commit(new Transaction().put(C, bytes("3")));
        }));
        RecordStore again = reopen();
        assertEquals("1", read(again, A));
        assertEquals("2", read(again, B));
        assertEquals("3", read(again, C));
    }

    @Test
    void aWriteIsReadBeforeItReachesTheDisk() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), SAME_THREAD);
        store.commit(new Transaction().put(A, bytes("new")));
        assertEquals("new", read(store, A));
        assertEquals(null, read(reopen(), A));
        assertEquals(List.of("t"), store.tables());
        assertEquals(List.of("0"), store.shards("t"));
        store.flush();
        assertEquals("new", read(reopen(), A));

        store.commit(new Transaction().remove(A));
        assertEquals(null, read(store, A));
        assertTrue(store.tables().isEmpty(), "a table emptied in memory no longer exists");
        assertTrue(store.shards("t").isEmpty());
        assertTrue(store.readShard("t", "0").isEmpty());
    }

    @Test
    void tenThousandWritesOfOneKeyCostOneCommit() throws IOException {
        Counting backend = counting();
        CachedStore store = new CachedStore(backend, SAME_THREAD);
        for (int i = 0; i < 10_000; i++) {
            store.commit(new Transaction().put(A, bytes(Integer.toString(i))));
        }
        assertEquals(0, backend.commits.get());
        store.flushLater();
        store.flushLater();
        assertEquals(1, backend.commits.get());
        assertEquals("9999", read(reopen(), A));
    }

    @Test
    void aBatchThatThrowsLeavesNothing() throws IOException {
        Counting backend = counting();
        CachedStore store = new CachedStore(backend, SAME_THREAD);
        store.commit(new Transaction().put(A, bytes("before")));
        List<String> undone = new ArrayList<>();
        assertThrows(IllegalStateException.class, () -> store.batch(true, () -> {
            store.commit(new Transaction().put(A, bytes("inside")).put(B, bytes("inside")));
            store.onRollback(() -> undone.add("first"));
            store.onRollback(() -> undone.add("second"));
            assertEquals("inside", read(store, A), "the batch sees its own writes");
            assertEquals(List.of("t"), store.tables());
            throw new IllegalStateException("not enough money");
        }));
        assertEquals("before", read(store, A));
        assertEquals(null, read(store, B));
        assertEquals(List.of("second", "first"), undone);
        assertEquals(0, backend.commits.get());

        // Un lot dans un lot en fait partie ; rattrapé, seul ce qu'il a fait est défait.
        undone.clear();
        store.batch(false, () -> {
            store.commit(new Transaction().put(A, bytes("outer")));
            store.onRollback(() -> undone.add("outer"));
            assertThrows(IllegalStateException.class, () -> store.batch(true, () -> {
                store.commit(new Transaction().put(B, bytes("nested")));
                store.onRollback(() -> undone.add("nested"));
                throw new IllegalStateException("no");
            }));
            store.batch(true, () -> store.commit(new Transaction().put(C, bytes("kept"))));
            assertEquals(0, backend.commits.get(), "nothing is written before the outer batch ends");
        });
        assertEquals(List.of("nested"), undone);
        assertEquals(1, backend.commits.get(), "a nested immediate batch makes the whole batch immediate");
        assertEquals("outer", read(reopen(), A));
        assertEquals(null, read(reopen(), B));
        assertEquals("kept", read(reopen(), C));
    }

    @Test
    void anotherThreadIsNotPartOfTheBatch() throws Exception {
        CachedStore store = new CachedStore(RecordBackend.open(dir), SAME_THREAD);
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            Thread other = new Thread(() -> store.commit(new Transaction().put(B, bytes("chunk"))));
            other.start();
            try {
                other.join();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            throw new IllegalStateException("no");
        }));
        assertEquals("chunk", read(store, B));
    }

    @Test
    void aRefusedWriteIsKeptAndTriedAgain() throws IOException {
        Counting backend = counting();
        CachedStore store = new CachedStore(backend, SAME_THREAD);
        List<RuntimeException> failures = new ArrayList<>();
        store.onFailure(failures::add);
        backend.broken = true;
        store.commit(new Transaction().put(A, bytes("old")).put(B, bytes("b")));
        store.flushLater();
        assertEquals(1, failures.size());
        assertThrows(UncheckedIOException.class, store::flush);
        store.commitNow(new Transaction().put(A, bytes("newer")));
        assertEquals(2, failures.size(), "commitNow reports and keeps the data, it does not throw");
        assertEquals("newer", read(store, A));
        backend.broken = false;
        store.flush();
        assertEquals("newer", read(reopen(), A));
        assertEquals("b", read(reopen(), B));
    }

    @Test
    void aTableIsConvertedOnceAndNewerValuesAreNeverRewritten() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), SAME_THREAD);
        VersionedTable first = new VersionedTable(store, "api/t:x", 1, (key, value, from) -> value);
        first.put("k", bytes("v1"));
        first.put("bad", bytes("broken"));
        store.flush();

        AtomicInteger conversions = new AtomicInteger();
        VersionedTable second = new VersionedTable(store, "api/t:x", 2, (key, value, from) -> {
            assertEquals(1, from);
            if (new String(value, UTF_8).equals("broken")) {
                throw new IllegalStateException("cannot convert");
            }
            conversions.incrementAndGet();
            return bytes(new String(value, UTF_8) + "+2");
        });
        assertEquals("v1+2", new String(second.get("k").orElseThrow(), UTF_8));
        assertEquals("v1+2", new String(second.get("k").orElseThrow(), UTF_8));
        assertEquals(1, conversions.get());
        assertThrows(VersionedTable.NewerDataException.class, () -> second.get("bad"));
        assertThrows(VersionedTable.NewerDataException.class, () -> second.put("bad", bytes("x")));
        assertThrows(VersionedTable.NewerDataException.class, () -> second.remove("bad"));
        store.flush();

        // Retour à l'ancienne version du mod : ce qui a été converti est devenu trop récent pour elle.
        VersionedTable old = new VersionedTable(store, "api/t:x", 1, (key, value, from) -> value);
        assertThrows(VersionedTable.NewerDataException.class, () -> old.get("k"));
        assertThrows(VersionedTable.NewerDataException.class, () -> old.put("k", bytes("x")));
        assertThrows(VersionedTable.NewerDataException.class, () -> old.remove("k"));
        assertEquals("broken", new String(old.get("bad").orElseThrow(), UTF_8), "kept as it was");
        assertEquals(Set.of("k", "bad"), old.keys());
        old.put("new", bytes("n"));
        old.remove("new");
        assertEquals(Set.of("k", "bad"), old.keys());
        assertTrue(old.get("new").isEmpty());
    }

    @Test
    void whatCannotBeUndoneWaitsForTheBatch() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), SAME_THREAD);
        List<String> done = new ArrayList<>();
        store.afterCommit(() -> done.add("outside"));
        assertEquals(List.of("outside"), done);
        done.clear();
        store.batch(false, () -> {
            store.afterCommit(() -> done.add("outer"));
            assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
                store.afterCommit(() -> done.add("abandoned inside"));
                throw new IllegalStateException("not paid");
            }));
            assertTrue(done.isEmpty(), "done before the batch ended");
        });
        assertEquals(List.of("outer"), done);
        done.clear();
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            store.afterCommit(() -> done.add("abandoned"));
            throw new IllegalStateException("not paid");
        }));
        assertTrue(done.isEmpty());
    }

    /** Une suite de lot retrouve ce qui valait quand on l'a demandée, et le rend. */
    @Test
    void whatFollowsABatchRemembersWhatItComesFrom() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), SAME_THREAD);
        String[] doing = {"nothing"};
        List<String> seen = new ArrayList<>();
        store.carrying(work -> {
            String then = doing[0];
            return () -> {
                String now = doing[0];
                doing[0] = then;
                work.run();
                doing[0] = now;
            };
        });
        store.batch(false, () -> {
            for (String each : List.of("one", "other")) {
                doing[0] = each;
                store.afterCommit(() -> seen.add(doing[0]));
            }
            doing[0] = "the rest";
        });
        assertEquals(List.of("one", "other"), seen);
        assertEquals("the rest", doing[0]);
    }

    @Test
    void aKeyTheFilesCannotHoldIsRefusedAndBlocksNothing() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), SAME_THREAD);
        for (Key bad : new Key[] {new Key("t", "0", "x".repeat(70_000)),
                new Key("t".repeat(300), "0", "a"), new Key("t", "s".repeat(300), "a")}) {
            assertThrows(IllegalArgumentException.class,
                    () -> store.commit(new Transaction().put(bad, bytes("1"))));
            assertThrows(IllegalArgumentException.class, () -> store.commit(new Transaction().remove(bad)));
        }
        store.commit(new Transaction().put(A, bytes("1")));
        store.flush();
        assertEquals("1", read(reopen(), A));
    }

    @Test
    void aWriteSaysWhenItHasReachedTheDisk() throws IOException {
        Counting backend = new Counting(RecordBackend.open(dir));
        CachedStore store = new CachedStore(backend, SAME_THREAD);
        assertTrue(store.saved(store.written()), "nothing was written yet");
        store.commit(new Transaction().put(A, bytes("1")));
        long first = store.written();
        assertFalse(store.saved(first), "it still waits");
        backend.broken = true;
        assertThrows(UncheckedIOException.class, store::flush);
        assertFalse(store.saved(first), "the disk refused it");
        backend.broken = false;
        store.flush();
        assertTrue(store.saved(first));
        store.commit(new Transaction().remove(A));
        assertFalse(store.saved(store.written()), "a later one");
        assertTrue(store.saved(first));
    }

    @Test
    void aBatchInABatchCopiesWhatWaitsAndSaysSo() throws Exception {
        CachedStore store = new CachedStore(RecordBackend.open(dir), SAME_THREAD);
        assertFalse(store.inBatch());
        store.batch(false, () -> {
            assertTrue(store.inBatch());
            boolean[] elsewhere = {true};
            Thread other = new Thread(() -> elsewhere[0] = store.inBatch());
            other.start();
            try {
                other.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            assertFalse(elsewhere[0], "the batch of another thread");
            store.commit(new Transaction().put(A, bytes("1")));
            assertEquals(0, store.copied());
            store.batch(false, () -> {
            });
            assertEquals(1, store.copied());
        });
        assertFalse(store.inBatch());
        store.batch(false, () -> store.commit(new Transaction().put(A, bytes("2"))));
        assertEquals(1, store.copied(), "a batch on its own copies nothing");
    }
}
