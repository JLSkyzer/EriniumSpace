package fr.eriniumgroup.space.core.stations;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.storage.RecordStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StationsTest {
    @TempDir
    Path dir;

    @Test
    void parcelsSpiralWithoutOverlapAndInvert() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            int x = Parcels.centerX(i);
            int z = Parcels.centerZ(i);
            assertTrue(seen.add(x + "," + z), "parcel " + i + " reuses a cell");
            assertEquals(i, Parcels.indexAt(x, z));
            assertEquals(i, Parcels.indexAt(x - 2048, z - 2048));
            assertEquals(i, Parcels.indexAt(x + 2047, z + 2047));
        }
    }

    @Test
    void parcelBoundsAndDock() {
        int x = Parcels.centerX(3);
        int z = Parcels.centerZ(3);
        assertTrue(Parcels.contains(3, x - 256, 0, z + 255));
        assertFalse(Parcels.contains(3, x + 256, 96, z));
        assertFalse(Parcels.contains(3, x, -1, z));
        assertFalse(Parcels.contains(3, x, 256, z));
        assertTrue(Parcels.isDock(3, x + 3, Parcels.DOCK_Y, z - 3));
        assertTrue(Parcels.isDock(3, x, Parcels.DOCK_Y + 2, z));
        assertFalse(Parcels.isDock(3, x + 4, Parcels.DOCK_Y, z));
        assertFalse(Parcels.isDock(3, x, Parcels.DOCK_Y + 3, z));
    }

    @Test
    void namesAreTrimmedAndChecked() {
        assertEquals("Base", Station.cleanName("  Base "));
        for (String bad : new String[] {"   ", "x".repeat(33), "§cRed", "a\nb"}) {
            assertThrows(IllegalArgumentException.class, () -> Station.cleanName(bad), bad);
        }
    }

    @Test
    void rolesDecideWhoBuildsAndVisits() {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        Station closed = new Station(UUID.randomUUID(), "Base", alice, Set.of(), false, 1, null);
        assertEquals(Station.Role.STRANGER, closed.roleOf(bob));
        assertFalse(closed.mayVisit(bob));
        Station open = new Station(closed.id(), "Base", alice, Set.of(), true, 1, null);
        assertTrue(open.mayVisit(bob));
        assertFalse(open.mayBuild(bob));
        Station guest = new Station(closed.id(), "Base", alice, Set.of(bob), false, 1, null);
        assertTrue(guest.mayBuild(bob));
        assertTrue(guest.mayBuild(alice));
    }

    @Test
    void silhouetteCoarsensToFit() {
        short[] blocks = new short[MirrorCell.VOLUME];
        for (int x = 0; x < 16; x++) {
            blocks[MirrorCell.index(x, 0, 0)] = 1;
        }
        Map<StationMirror.CellPos, MirrorCell> cells = Map.of(new StationMirror.CellPos(0, 6, 0),
                new MirrorCell(List.of(MirrorCell.AIR, "minecraft:stone"), blocks, Map.of()));
        assertArrayEquals(new byte[] {4, 0, 0, 0, 1, 0, 0, 2, 0, 0, 3, 0, 0}, Silhouette.of(cells, 0, 96, 0, 100));
        assertArrayEquals(new byte[] {8, 0, 0, 0, 1, 0, 0}, Silhouette.of(cells, 0, 96, 0, 2));
        assertArrayEquals(new byte[] {4, 0, 0, 0, 1, 0, 0, -2, 0, 0, -1, 0, 0}, Silhouette.of(cells, 8, 96, 0, 100));
    }

    @Test
    void mirrorCellsRoundTripAndEmptyOnesAreDropped() throws IOException {
        List<String> palette = new ArrayList<>(List.of(MirrorCell.AIR));
        for (int i = 0; i < 300; i++) {
            palette.add("minecraft:note_block[note=" + i + "]");
        }
        short[] blocks = new short[MirrorCell.VOLUME];
        blocks[MirrorCell.index(1, 2, 3)] = 299;
        MirrorCell cell = new MirrorCell(palette, blocks, Map.of(MirrorCell.index(1, 2, 3), new byte[] {4, 5}));
        MirrorCell copy = MirrorCell.decode(cell.encode());
        assertEquals("minecraft:note_block[note=298]", copy.stateAt(MirrorCell.index(1, 2, 3)));
        assertArrayEquals(new byte[] {4, 5}, copy.data().get(MirrorCell.index(1, 2, 3)));
        assertThrows(IllegalArgumentException.class,
                () -> MirrorCell.decode(java.util.Arrays.copyOf(cell.encode(), 40)));

        StationMirror mirror = new StationMirror(RecordStore.open(dir));
        StationMirror.CellPos pos = new StationMirror.CellPos(-5, 6, 7);
        UUID station = UUID.randomUUID();
        List<String> problems = new ArrayList<>();
        mirror.save(station, Map.of(pos, cell, new StationMirror.CellPos(9, 0, 9), cell));
        assertEquals(2, mirror.load(station, problems).size());
        mirror.save(station, Map.of(pos, new MirrorCell(palette, new short[MirrorCell.VOLUME], Map.of())));
        assertEquals(1, mirror.load(station, problems).size());
        mirror.delete(station);
        assertTrue(mirror.load(station, problems).isEmpty());
        assertTrue(problems.isEmpty());
    }
}
