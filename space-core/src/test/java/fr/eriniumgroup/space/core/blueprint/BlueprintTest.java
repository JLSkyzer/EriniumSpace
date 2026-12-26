package fr.eriniumgroup.space.core.blueprint;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BlueprintTest {
    private static final String STONE = "minecraft:stone";
    private static final String DOOR = "minecraft:oak_door[facing=east,half=lower]";

    private static void refused(Runnable action, String... mentions) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, action::run);
        for (String mention : mentions) {
            assertTrue(e.getMessage().contains(mention), "the message does not say '" + mention + "': " + e.getMessage());
        }
    }

    @Test
    void thePaletteHasNoDuplicateAndStartsWithVoid() {
        Blueprint plan = Blueprint.builder(3, 2, 2).block(0, 0, 0, STONE).block(1, 0, 0, STONE).block(2, 1, 1, DOOR)
                .block(0, 1, 0, STONE).build();
        assertEquals(List.of(Blueprint.VOID, STONE, DOOR), plan.palette());
    }

    @Test
    void thePlacesFollowTheDocumentedOrder() {
        Blueprint plan = Blueprint.builder(4, 3, 5).block(3, 2, 4, STONE).block(1, 0, 2, DOOR).build();
        assertEquals(3 + 4 * (4 + 5 * 2), plan.index(3, 2, 4));
        assertEquals(1 + 4 * 2, plan.index(1, 0, 2));
        assertEquals(60, plan.volume());
        assertEquals(STONE, plan.stateAt(3, 2, 4));
        assertEquals(DOOR, plan.stateAt(1, 0, 2));
        assertEquals(Blueprint.VOID, plan.stateAt(0, 0, 0), "a place nobody said is void");
        short[] blocks = plan.blocks();
        assertEquals(1, blocks[plan.index(3, 2, 4)]);
        assertEquals(2, blocks[plan.index(1, 0, 2)]);
    }

    @Test
    void airIsAPlacedBlockAndVoidIsNot() {
        Blueprint plan = Blueprint.builder(2, 1, 1).block(0, 0, 0, "minecraft:air").build();
        assertEquals("minecraft:air", plan.stateAt(0, 0, 0));
        assertEquals(Blueprint.VOID, plan.stateAt(1, 0, 0));
        assertEquals(0, plan.blockCount(), "air and void are not counted as blocks");
        Blueprint solid = Blueprint.builder(3, 1, 1).block(0, 0, 0, "minecraft:air").block(1, 0, 0, STONE)
                .block(2, 0, 0, "minecraft:cave_air").build();
        assertEquals(1, solid.blockCount());
        assertTrue(Blueprint.isAir("minecraft:air"));
        assertFalse(Blueprint.isAir("minecraft:airy_block"));
    }

    @Test
    void settingAPlaceBackToVoidDropsItsData() {
        Blueprint plan = Blueprint.builder(1, 1, 1).block(0, 0, 0, "minecraft:chest").data(0, 0, 0, new byte[] {1, 2})
                .block(0, 0, 0, Blueprint.VOID).build();
        assertTrue(plan.blockData().isEmpty());
    }

    @Test
    void aPaletteOfMoreThan256StatesWorks() {
        Blueprint.Builder builder = Blueprint.builder(50, 1, 40);
        for (int i = 0; i < 2000; i++) {
            builder.block(i % 50, 0, i / 50, "mod:block_" + i);
        }
        Blueprint plan = builder.build();
        assertEquals(2001, plan.palette().size());
        assertEquals("mod:block_1999", plan.stateAt(49, 0, 39));
        assertEquals("mod:block_300", plan.stateAt(0, 0, 6));
    }

    @Test
    void aPaletteOfTheMaximumSizeIsKeptAndOneMoreIsRefused() {
        Blueprint.Builder builder = Blueprint.builder(256, 1, 256);
        for (int i = 1; i < Blueprint.MAX_PALETTE; i++) {
            builder.block(i % 256, 0, i / 256, "m:b" + i);
        }
        Blueprint plan = builder.build();
        assertEquals(Blueprint.MAX_PALETTE, plan.palette().size());
        assertEquals("m:b65535", plan.stateAt(255, 0, 255), "the last index, 65 535, is read without sign");
        refused(() -> builder.block(0, 0, 0, "m:one_more"), "palette");
    }

    @Test
    void sizesAndVolumeAreBoundedWithoutAllocating() {
        refused(() -> Blueprint.builder(0, 1, 1), "at least 1");
        refused(() -> Blueprint.builder(1, -1, 1), "at least 1");
        refused(() -> Blueprint.builder(100_000, 100_000, 100_000), "at most");
        refused(() -> Blueprint.builder(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE), "at most");
        refused(() -> Blueprint.volumeOf(1 << 14, 1 << 14, 1), "at most");
        assertEquals(Blueprint.MAX_VOLUME, Blueprint.volumeOf(1 << 13, 1 << 13, 1));
    }

    @Test
    void placesOutsideThePlanAreRefused() {
        Blueprint.Builder builder = Blueprint.builder(2, 2, 2);
        refused(() -> builder.block(2, 0, 0, STONE), "outside");
        refused(() -> builder.block(0, -1, 0, STONE), "outside");
        refused(() -> builder.data(0, 0, 2, new byte[0]), "outside");
        refused(() -> builder.anchor("a", 0, 0, 2), "outside");
        refused(() -> builder.entity(2.5, 0, 0, new byte[0]), "out of a plan");
        refused(() -> builder.entity(Double.NaN, 0, 0, new byte[0]), "finite");
        refused(() -> builder.entity(0, Double.POSITIVE_INFINITY, 0, new byte[0]), "finite");
        Blueprint plan = Blueprint.builder(2, 2, 2).entity(2, 2, 2, new byte[0]).build();
        assertEquals(1, plan.entities().size(), "the upper faces of the box are inside it");
        refused(() -> plan.index(2, 0, 0), "outside");
        refused(() -> plan.stateAt(0, 2, 0), "outside");
        refused(() -> plan.dataAt(0, 0, -1), "outside");
    }

    @Test
    void dataOnAnEmptyPlaceIsRefused() {
        Blueprint.Builder builder = Blueprint.builder(2, 1, 1).data(0, 0, 0, new byte[] {1});
        refused(builder::build, "nothing");
    }

    @Test
    void badStatesAreRefused() {
        Blueprint.Builder builder = Blueprint.builder(1, 1, 1);
        refused(() -> builder.block(0, 0, 0, ""), "1 to");
        refused(() -> builder.block(0, 0, 0, "a".repeat(Blueprint.MAX_STATE + 1)), "1 to");
        refused(() -> builder.block(0, 0, 0, "minecraft:stone\n"), "control");
        assertThrows(NullPointerException.class, () -> builder.block(0, 0, 0, null));
    }

    @Test
    void theCanonicalFormRefusesWhatTheBuilderWouldNeverMake() {
        List<String> palette = List.of(Blueprint.VOID, STONE);
        short[] blocks = {1, 0};
        Map<String, int[]> none = Map.of();
        Map<String, String> noMeta = Map.of();
        new Blueprint(2, 1, 1, palette, blocks, List.of(), List.of(), none, 0, noMeta);
        refused(() -> new Blueprint(2, 1, 1, List.of(STONE, Blueprint.VOID), blocks, List.of(), List.of(), none, 0, noMeta),
                "starts with");
        refused(() -> new Blueprint(2, 1, 1, List.of(), blocks, List.of(), List.of(), none, 0, noMeta), "starts with");
        refused(() -> new Blueprint(2, 1, 1, List.of(Blueprint.VOID, STONE, STONE), blocks, List.of(), List.of(), none, 0,
                noMeta), "twice");
        refused(() -> new Blueprint(2, 1, 1, palette, new short[] {1}, List.of(), List.of(), none, 0, noMeta), "places");
        refused(() -> new Blueprint(2, 1, 1, palette, new short[] {1, 2}, List.of(), List.of(), none, 0, noMeta), "palette");
        refused(() -> new Blueprint(2, 1, 1, palette, new short[] {1, -1}, List.of(), List.of(), none, 0, noMeta),
                "palette");
        refused(() -> new Blueprint(2, 1, 1, palette, blocks, List.of(), List.of(), none, -1, noMeta), "data version");
        refused(() -> new Blueprint(2, 1, 1, palette, blocks,
                List.of(new BlockData(1, new byte[0])), List.of(), none, 0, noMeta), "nothing");
        refused(() -> new Blueprint(2, 1, 1, palette, blocks,
                List.of(new BlockData(5, new byte[0])), List.of(), none, 0, noMeta), "plan has");
        refused(() -> new Blueprint(2, 1, 1, palette, new short[] {1, 1},
                List.of(new BlockData(1, new byte[0]), new BlockData(0, new byte[0])), List.of(), none, 0, noMeta),
                "increasing");
        refused(() -> new Blueprint(2, 1, 1, palette, new short[] {1, 1},
                List.of(new BlockData(1, new byte[0]), new BlockData(1, new byte[0])), List.of(), none, 0, noMeta),
                "increasing");
        refused(() -> new Blueprint(2, 1, 1, palette, blocks, List.of(), List.of(), Map.of("a", new int[] {0, 0}), 0,
                noMeta), "anchor");
        refused(() -> new Blueprint(2, 1, 1, palette, blocks, List.of(), List.of(), Map.of("a", new int[] {2, 0, 0}), 0,
                noMeta), "anchor");
    }

    @Test
    void limitsOnEntitiesAnchorsMetaAndDataAreEnforced() {
        List<EntityData> entities = new ArrayList<>();
        for (int i = 0; i <= Blueprint.MAX_ENTITIES; i++) {
            entities.add(new EntityData(0, 0, 0, new byte[0]));
        }
        refused(() -> new Blueprint(1, 1, 1, List.of(Blueprint.VOID), new short[1], List.of(), entities, Map.of(), 0,
                Map.of()), "entities");
        Map<String, int[]> anchors = new LinkedHashMap<>();
        for (int i = 0; i <= Blueprint.MAX_ANCHORS; i++) {
            anchors.put("a" + i, new int[] {0, 0, 0});
        }
        refused(() -> new Blueprint(1, 1, 1, List.of(Blueprint.VOID), new short[1], List.of(), List.of(), anchors, 0,
                Map.of()), "anchors");
        Map<String, String> meta = new LinkedHashMap<>();
        for (int i = 0; i <= Blueprint.MAX_META; i++) {
            meta.put("k" + i, "v");
        }
        refused(() -> new Blueprint(1, 1, 1, List.of(Blueprint.VOID), new short[1], List.of(), List.of(), Map.of(), 0,
                meta), "meta");
        refused(() -> Blueprint.builder(1, 1, 1).meta("k", "v".repeat(Blueprint.MAX_VALUE + 1)).build(), "meta value");
        refused(() -> Blueprint.builder(1, 1, 1).meta("", "v").build(), "meta key");
        refused(() -> new BlockData(0, new byte[Blueprint.MAX_NBT + 1]), "block data");
        refused(() -> new EntityData(0, 0, 0, new byte[Blueprint.MAX_NBT + 1]), "entity data");
        refused(() -> new BlockData(-1, new byte[0]), "negative");
    }

    @Test
    void thePlanKeepsItsOwnCopies() {
        short[] blocks = {1, 0};
        byte[] nbt = {1, 2, 3};
        int[] at = {0, 0, 0};
        Map<String, int[]> anchors = new LinkedHashMap<>();
        anchors.put("door", at);
        List<BlockData> data = new ArrayList<>(List.of(new BlockData(0, nbt)));
        Blueprint plan = new Blueprint(2, 1, 1, List.of(Blueprint.VOID, "minecraft:chest"), blocks, data, List.of(), anchors,
                0, Map.of());
        blocks[0] = 0;
        nbt[0] = 99;
        at[0] = 1;
        anchors.clear();
        data.clear();
        assertEquals("minecraft:chest", plan.stateAt(0, 0, 0));
        assertArrayEquals(new byte[] {1, 2, 3}, plan.dataAt(0, 0, 0));
        assertArrayEquals(new int[] {0, 0, 0}, plan.anchor("door"));
        plan.blocks()[0] = 0;
        plan.anchor("door")[0] = 1;
        plan.anchors().get("door")[1] = 1;
        plan.blockData().get(0).nbt()[0] = 7;
        assertEquals("minecraft:chest", plan.stateAt(0, 0, 0));
        assertArrayEquals(new int[] {0, 0, 0}, plan.anchor("door"));
        assertArrayEquals(new byte[] {1, 2, 3}, plan.blockData().get(0).nbt());
        assertNull(plan.anchor("nothing"));
        assertNull(plan.dataAt(1, 0, 0));
        assertThrows(UnsupportedOperationException.class, () -> plan.palette().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> plan.meta().put("a", "b"));
    }

    @Test
    void dataIsFoundByItsPlace() {
        Blueprint.Builder builder = Blueprint.builder(10, 1, 1);
        for (int x = 0; x < 10; x += 2) {
            builder.block(x, 0, 0, "minecraft:chest").data(x, 0, 0, new byte[] {(byte) x});
        }
        builder.block(1, 0, 0, STONE);
        Blueprint plan = builder.build();
        for (int x = 0; x < 10; x++) {
            if (x % 2 == 0) {
                assertArrayEquals(new byte[] {(byte) x}, plan.dataAt(x, 0, 0));
            } else {
                assertNull(plan.dataAt(x, 0, 0));
            }
        }
    }

    @Test
    void equalPlansAreEqualWhateverTheOrderTheyWereBuiltIn() {
        Blueprint a = Blueprint.builder(2, 1, 1).block(0, 0, 0, STONE).anchor("a", 0, 0, 0).anchor("b", 1, 0, 0)
                .meta("x", "1").meta("y", "2").build();
        Blueprint b = Blueprint.builder(2, 1, 1).block(0, 0, 0, STONE).anchor("b", 1, 0, 0).anchor("a", 0, 0, 0)
                .meta("y", "2").meta("x", "1").build();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, Blueprint.builder(2, 1, 1).block(1, 0, 0, STONE).build());
        assertNotEquals(a, Blueprint.builder(2, 1, 1).block(0, 0, 0, STONE).anchor("a", 0, 0, 0).anchor("b", 0, 0, 0)
                .meta("x", "1").meta("y", "2").build());
    }
}
