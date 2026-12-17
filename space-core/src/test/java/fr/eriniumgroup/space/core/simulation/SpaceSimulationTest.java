package fr.eriniumgroup.space.core.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.sectors.StaticObject;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpaceSimulationTest {
    @TempDir
    Path dir;

    private static final Id FRAME = Id.parse("t:moon");

    private SpaceSimulation open(long nowMillis) throws IOException {
        return SpaceSimulation.open(dir, new SpaceSimulation.Settings(256, 100, 3), nowMillis);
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
        SpaceSimulation.Settings paused = new SpaceSimulation.Settings(256, 100, 3, 1_000_000,
                SpaceSimulation.CatchUp.NONE, 5, 2);
        SpaceSimulation first = SpaceSimulation.open(dir, paused, 1_000);
        first.tick(10);
        first.setTimeRate(500_000, 2_000);
        first.tick(1);
        first.save(3_000);
        SpaceSimulation again = SpaceSimulation.open(dir, paused, 9_000_000);
        assertEquals(500_010, again.clock().time(), "time does not move while stopped");
        assertEquals(500_000, again.clock().rate());

        // Le maximum a baissé, et la règle d'un mod lève : l'heure reprend, à la vitesse permise.
        SpaceSimulation third = SpaceSimulation.open(dir, new SpaceSimulation.Settings(256, 100, 3, 100,
                (stopped, rate) -> {
                    throw new IllegalStateException("boom");
                }, 5, 2), 9_000_000);
        assertEquals(500_010, third.clock().time());
        assertEquals(100, third.clock().rate());
        assertFalse(third.problems().isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> third.setTimeRate(101, 0));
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

    @Test
    void temporaryObjectsExpireWhileTicking() throws IOException {
        SpaceSimulation simulation = open(0);
        simulation.sectors().put(FRAME,
                new StaticObject(new UUID(0, 1), Id.parse("t:debris"), Vec3d.ZERO, 30, new byte[0]));
        for (int i = 0; i < 100; i++) {
            simulation.tick(1);
        }
        assertTrue(simulation.sectors().near(FRAME, Vec3d.ZERO, 10).isEmpty());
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
    void aBackupKeepsTheStationMirrorAsItWas() throws IOException {
        SpaceSimulation simulation = open(0);
        java.util.UUID station = java.util.UUID.randomUUID();
        var pos = new fr.eriniumgroup.space.core.stations.StationMirror.CellPos(0, 0, 0);
        short[] blocks = new short[4096];
        blocks[0] = 1;
        var cell = new fr.eriniumgroup.space.core.stations.MirrorCell(
                java.util.List.of("minecraft:air", "minecraft:stone"), blocks, java.util.Map.of());
        simulation.mirror().save(station, java.util.Map.of(pos, cell));
        simulation.backup(5_000);
        simulation.mirror().delete(station);
        var problems = new java.util.ArrayList<String>();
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
}
