package fr.eriniumgroup.space.core.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpaceSimulationTest {
    @TempDir
    Path dir;

    private SpaceSimulation open(long nowMillis) throws IOException {
        return SpaceSimulation.open(dir, new SpaceSimulation.Settings(3), nowMillis);
    }

    @Test
    void theWantedSeedIsTakenOnlyAtCreationAndNeverChangesAfter() throws IOException {
        SpaceSimulation first = open(0);
        assertEquals(424242L, first.worldSeed(java.util.OptionalLong.of(424242L)));
        assertEquals(424242L, first.worldSeed(), "written once");
        first.save(0);
        SpaceSimulation again = open(0);
        assertEquals(424242L, again.worldSeed(java.util.OptionalLong.of(7L)), "a world keeps the seed it was born with");
        assertEquals(424242L, again.worldSeed());
    }

    @Test
    void withoutAWantedSeedTheWorldDrawsOneAndKeepsIt() throws IOException {
        SpaceSimulation first = open(0);
        long drawn = first.worldSeed(java.util.OptionalLong.empty());
        first.save(0);
        assertEquals(drawn, open(0).worldSeed());
    }

    @Test
    void timeSurvivesARestartAndCatchesUp() throws IOException {
        SpaceSimulation first = open(1_000_000);
        first.tick(10);
        first.clock().setRate(5);
        first.tick(2);
        first.save(1_012_000);
        assertEquals(20, first.clock().time());

        SpaceSimulation again = open(1_072_000);
        assertEquals(5, again.clock().rate());
        assertEquals(20 + 60 * 5, again.clock().time());
    }

    @Test
    void theClockPolicyAndTheMaximumRateComeFromTheSettings() throws IOException {
        SpaceSimulation.Settings paused = new SpaceSimulation.Settings(3, 1_000_000,
                SpaceSimulation.CatchUp.NONE);
        SpaceSimulation first = SpaceSimulation.open(dir, paused, 1_000);
        first.tick(10);
        first.setTimeRate(500_000, 2_000);
        first.tick(1);
        first.save(3_000);
        SpaceSimulation again = SpaceSimulation.open(dir, paused, 9_000_000);
        assertEquals(500_010, again.clock().time(), "time does not move while stopped");
        assertEquals(500_000, again.clock().rate());

        // Le maximum a baissé, et la règle d'un mod lève : l'heure reprend, à la vitesse permise.
        SpaceSimulation third = SpaceSimulation.open(dir, new SpaceSimulation.Settings(3, 100,
                (stopped, rate) -> {
                    throw new IllegalStateException("boom");
                }), 9_000_000);
        assertEquals(500_010, third.clock().time());
        assertEquals(100, third.clock().rate());
        assertFalse(third.problems().isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> third.setTimeRate(101, 0));
    }

    @Test
    void theTimeSetByHandGoesEitherWayAndSurvivesARestart() throws IOException {
        SpaceSimulation simulation = open(0);
        simulation.setTime(1_000, 0);
        assertEquals(1_000, simulation.clock().time());
        simulation.setTime(-50, 0);
        assertEquals(-50, simulation.clock().time());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> simulation.setTime(Double.NaN, 0));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> simulation.store().batch(false, () -> {
                    simulation.setTime(9_999, 0);
                    throw new IllegalStateException("not paid");
                }));
        assertEquals(-50, simulation.clock().time(), "an abandoned batch kept the new time");
        simulation.save(0);
        assertEquals(-50, open(0).clock().time());
    }

    @Test
    void aNewWorldStartsAtZeroAtNormalRate() throws IOException {
        SpaceSimulation simulation = open(5);
        assertEquals(0, simulation.clock().time());
        assertEquals(1, simulation.clock().rate());
        assertTrue(simulation.problems().isEmpty());
    }

    @Test
    void anUnreadableClockIsReportedAndRestartsFromZero() throws IOException {
        RecordStore.open(dir.resolve("data"))
                .commit(new Transaction().put(new Key("universe", "state", "clock"), new byte[] {9}));
        SpaceSimulation simulation = open(5);
        assertEquals(0, simulation.clock().time());
        assertFalse(simulation.problems().isEmpty());
    }

    /** Abîmé pendant que le serveur tourne, et lu plus tard : dit une fois, et nommé par le contrôle. */
    @Test
    void aFileDamagedWhileRunningIsSaidOnceAndNamedByTheCheck() throws IOException {
        Key dose = new Key("doses", "near", "a");
        RecordStore.open(dir.resolve("data")).commit(new Transaction().put(dose, new byte[] {1})
                .put(new Key("universe", "state", "clock"), new byte[] {9}));
        SpaceSimulation simulation = open(5);
        List<String> said = new ArrayList<>();
        simulation.onProblem(problem -> said.add(problem.text()));
        assertEquals(1, said.size(), "the clock, found while opening: " + said);

        Files.write(dir.resolve("data/t_doses/s_near.esr"), new byte[] {1, 2, 3});
        assertTrue(simulation.store().get(dose).isEmpty());
        assertEquals(2, said.size(), "a file read after the opening: " + said);
        assertTrue(said.get(1).contains("s_near.esr"), said.toString());
        for (String when : List.of("the check", "a second check")) {
            List<String> found = simulation.verify().stream().map(Notice::text).toList();
            assertEquals(2, found.size(), when + ": " + found);
            assertTrue(found.containsAll(said), when + ": " + found);
        }
        assertEquals(2, said.size(), "said again: " + said);
    }

    /** Une sauvegarde relue pour y reprendre une région peut être abîmée aussi : elle dit laquelle. */
    @Test
    void aDamagedBackupIsSaidToo() throws IOException {
        SpaceSimulation simulation = open(0);
        UUID station = UUID.randomUUID();
        short[] blocks = new short[4096];
        blocks[0] = 1;
        simulation.mirror().save(station, java.util.Map.of(new fr.eriniumgroup.space.core.mirror.BlockMirror.CellPos(0, 0, 0),
                new fr.eriniumgroup.space.core.mirror.MirrorCell(List.of("minecraft:air", "minecraft:stone"), blocks,
                        java.util.Map.of())));
        simulation.backup(5_000);
        List<String> said = new ArrayList<>();
        simulation.onProblem(problem -> said.add(problem.text()));
        String backup = simulation.backups().get(0);
        try (var walk = Files.walk(dir.resolve("backups").resolve(backup))) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                Files.write(file, new byte[] {1, 2, 3});
            }
        }
        assertTrue(simulation.mirrorOf(backup).load(station, new ArrayList<>()).isEmpty());
        assertFalse(said.isEmpty(), "nothing said of a damaged backup");
        assertTrue(said.stream().allMatch(text -> text.contains(backup)), said.toString());
    }

    @Test
    void backupIsWrittenBesideTheData() throws IOException {
        SpaceSimulation simulation = open(0);
        simulation.save(1_000);
        Path snapshot = simulation.backup(2_000);
        assertTrue(snapshot.startsWith(dir.resolve("backups")));
        assertTrue(Files.isDirectory(snapshot));
        assertTrue(simulation.verify().isEmpty());
    }

    @Test
    void aBackupKeepsTheRegionMirrorAsItWas() throws IOException {
        SpaceSimulation simulation = open(0);
        java.util.UUID station = java.util.UUID.randomUUID();
        var pos = new fr.eriniumgroup.space.core.mirror.BlockMirror.CellPos(0, 0, 0);
        short[] blocks = new short[4096];
        blocks[0] = 1;
        var cell = new fr.eriniumgroup.space.core.mirror.MirrorCell(
                java.util.List.of("minecraft:air", "minecraft:stone"), blocks, java.util.Map.of());
        simulation.mirror().save(station, java.util.Map.of(pos, cell));
        simulation.backup(5_000);
        simulation.mirror().delete(station);
        var problems = new java.util.ArrayList<Notice>();
        String backup = simulation.backups().get(0);
        assertTrue(simulation.mirrorOf(backup).load(station, problems).containsKey(pos));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> simulation.mirrorOf("../data"));
    }

    @Test
    void anUnreadableClockIsKeptAside() throws IOException {
        Key clock = new Key("universe", "state", "clock");
        RecordStore.open(dir.resolve("data")).commit(new Transaction().put(clock, new byte[] {9, 9}));
        open(5).save(10);
        byte[] kept = RecordStore.open(dir.resolve("data"))
                .get(new Key("universe", "state", "clock.unreadable")).orElseThrow();
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[] {9, 9}, kept);
    }

    @Test
    void failedWritesAreListedWithoutGrowingForEver() throws IOException {
        fr.eriniumgroup.space.core.storage.RecordBackend files =
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir.resolve("data"));
        SpaceSimulation simulation = SpaceSimulation.open(dir, new SpaceSimulation.Settings(3), 0,
                new fr.eriniumgroup.space.core.storage.StorageBackend() {
                    @Override
                    public java.util.Map<String, byte[]> read(String table, String shard) {
                        return files.read(table, shard);
                    }

                    @Override
                    public void commit(Transaction transaction) {
                        throw new java.io.UncheckedIOException(new IOException("disk full"));
                    }

                    @Override
                    public java.util.List<String> tables() {
                        return files.tables();
                    }

                    @Override
                    public java.util.List<String> shards(String table) {
                        return files.shards(table);
                    }
                }, Runnable::run);
        for (int i = 0; i < 500; i++) {
            simulation.saveLater(i);
        }
        assertFalse(simulation.problems().isEmpty());
        assertTrue(simulation.problems().size() <= 20, simulation.problems().size() + " problems kept");
        assertFalse(simulation.verify().isEmpty(), "a refusing backend is not reported by the check");
    }

    @Test
    void anAbandonedBatchKeepsTheClockRate() throws IOException {
        SpaceSimulation simulation = open(0);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> simulation.store().batch(false, () -> {
                    simulation.setTimeRate(50, 0);
                    throw new IllegalStateException("not paid");
                }));
        assertEquals(1, simulation.clock().rate());
    }
}
