package fr.eriniumgroup.space.core.mirror;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.storage.RecordStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BlockMirrorTest {
    @TempDir
    Path dir;

    @Test
    void silhouetteCoarsensToFit() {
        short[] blocks = new short[MirrorCell.VOLUME];
        for (int x = 0; x < 16; x++) {
            blocks[MirrorCell.index(x, 0, 0)] = 1;
        }
        Map<BlockMirror.CellPos, MirrorCell> cells = Map.of(new BlockMirror.CellPos(0, 6, 0),
                new MirrorCell(List.of(MirrorCell.AIR, "minecraft:stone"), blocks, Map.of()));
        assertArrayEquals(new byte[] {4, 0, 0, 0, 1, 0, 0, 2, 0, 0, 3, 0, 0}, Silhouette.of(cells, 0, 96, 0, 100));
        assertArrayEquals(new byte[] {8, 0, 0, 0, 1, 0, 0}, Silhouette.of(cells, 0, 96, 0, 2));
        assertArrayEquals(new byte[] {4, 0, 0, 0, 1, 0, 0, -2, 0, 0, -1, 0, 0}, Silhouette.of(cells, 8, 96, 0, 100));
        // Trop loin du point pour des cubes de 4 : la maille grandit au lieu de perdre des blocs.
        byte[] far = Silhouette.of(cells, -1000, 96, 0, 100);
        assertEquals(8, far[0]);
        assertEquals(1 + 3 * 2, far.length);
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

        BlockMirror mirror = new BlockMirror(RecordStore.open(dir));
        BlockMirror.CellPos pos = new BlockMirror.CellPos(-5, 6, 7);
        UUID region = UUID.randomUUID();
        List<String> problems = new ArrayList<>();
        mirror.save(region, Map.of(pos, cell, new BlockMirror.CellPos(9, 0, 9), cell));
        assertEquals(2, mirror.load(region, problems).size());
        mirror.save(region, Map.of(pos, new MirrorCell(palette, new short[MirrorCell.VOLUME], Map.of())));
        assertEquals(1, mirror.load(region, problems).size());
        mirror.delete(region);
        assertTrue(mirror.load(region, problems).isEmpty());
        assertTrue(problems.isEmpty());
    }
}
