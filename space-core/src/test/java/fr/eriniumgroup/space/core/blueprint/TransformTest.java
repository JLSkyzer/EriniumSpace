package fr.eriniumgroup.space.core.blueprint;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TransformTest {
    private static final int SX = 3;
    private static final int SY = 2;
    private static final int SZ = 5;

    /** Un plan où chaque place a un état à elle : on suit un bloc à ce qu'il est, pas à où il est. */
    private static Blueprint distinct() {
        Blueprint.Builder builder = Blueprint.builder(SX, SY, SZ);
        for (int y = 0; y < SY; y++) {
            for (int z = 0; z < SZ; z++) {
                for (int x = 0; x < SX; x++) {
                    builder.block(x, y, z, "t:b" + x + "_" + y + "_" + z);
                }
            }
        }
        return builder.anchor("corner", 2, 1, 4).anchor("middle", 1, 0, 2).anchor("origin", 0, 0, 0).build();
    }

    /** Le même plan, chaque bloc à sa place transformée. */
    private static Blueprint moved(Blueprint plan, Transform transform) {
        int[] size = transform.size(plan);
        Blueprint.Builder builder = Blueprint.builder(size[0], size[1], size[2]);
        for (int y = 0; y < plan.sizeY(); y++) {
            for (int z = 0; z < plan.sizeZ(); z++) {
                for (int x = 0; x < plan.sizeX(); x++) {
                    int[] at = transform.apply(plan, x, y, z);
                    builder.block(at[0], at[1], at[2], plan.stateAt(x, y, z));
                }
            }
        }
        plan.anchors().forEach((name, at) -> {
            int[] to = transform.apply(plan, at[0], at[1], at[2]);
            builder.anchor(name, to[0], to[1], to[2]);
        });
        return builder.build();
    }

    private static final Mirror[] MIRRORS = Mirror.values();

    /** Les mêmes blocs aux mêmes places (l'ordre de la palette dépend de l'ordre où on a posé les blocs). */
    private static void sameShape(Blueprint expected, Blueprint found) {
        assertEquals(expected.sizeX(), found.sizeX());
        assertEquals(expected.sizeY(), found.sizeY());
        assertEquals(expected.sizeZ(), found.sizeZ());
        for (int y = 0; y < expected.sizeY(); y++) {
            for (int z = 0; z < expected.sizeZ(); z++) {
                for (int x = 0; x < expected.sizeX(); x++) {
                    assertEquals(expected.stateAt(x, y, z), found.stateAt(x, y, z), x + "," + y + "," + z);
                }
            }
        }
        assertEquals(expected.anchors().keySet(), found.anchors().keySet());
        expected.anchors().forEach((name, at) -> assertArrayEquals(at, found.anchor(name), name));
    }

    @Test
    void fourQuarterTurnsAreTheIdentity() {
        for (Mirror mirror : MIRRORS) {
            Transform turn = new Transform(1, mirror);
            for (int y = 0; y < SY; y++) {
                for (int z = 0; z < SZ; z++) {
                    for (int x = 0; x < SX; x++) {
                        // Quatre fois la rotation seule, la boîte changeant de taille à chaque tour.
                        Transform only = new Transform(1, Mirror.NONE);
                        int[] size = {SX, SY, SZ};
                        int[] at = {x, y, z};
                        for (int i = 0; i < 4; i++) {
                            at = only.apply(size[0], size[1], size[2], at[0], at[1], at[2]);
                            size = only.size(size[0], size[1], size[2]);
                        }
                        assertArrayEquals(new int[] {x, y, z}, at);
                        assertArrayEquals(new int[] {SX, SY, SZ}, size);
                    }
                }
            }
            assertEquals(new Transform(5, mirror), new Transform(1, mirror), "five turns are one");
        }
    }

    @Test
    void fourQuarterTurnsOfPointsAreTheIdentityToo() {
        Transform only = new Transform(1, Mirror.NONE);
        double[] at = {1.25, 0.5, 4.75};
        int[] size = {SX, SY, SZ};
        for (int i = 0; i < 4; i++) {
            at = only.apply(size[0], size[1], size[2], at[0], at[1], at[2]);
            size = only.size(size[0], size[1], size[2]);
        }
        assertArrayEquals(new double[] {1.25, 0.5, 4.75}, at, 1e-12);
    }

    @Test
    void aQuarterTurnThenItsInverseIsTheIdentity() {
        Transform turn = new Transform(1, Mirror.NONE);
        Transform back = new Transform(-1, Mirror.NONE);
        assertEquals(new Transform(3, Mirror.NONE), back);
        for (int y = 0; y < SY; y++) {
            for (int z = 0; z < SZ; z++) {
                for (int x = 0; x < SX; x++) {
                    int[] there = turn.apply(SX, SY, SZ, x, y, z);
                    int[] size = turn.size(SX, SY, SZ);
                    assertArrayEquals(new int[] {x, y, z}, back.apply(size[0], size[1], size[2], there[0], there[1], there[2]));
                }
            }
        }
    }

    @Test
    void twoMirrorsAreTheIdentity() {
        for (Mirror mirror : MIRRORS) {
            Transform flip = new Transform(0, mirror);
            for (int y = 0; y < SY; y++) {
                for (int z = 0; z < SZ; z++) {
                    for (int x = 0; x < SX; x++) {
                        int[] once = flip.apply(SX, SY, SZ, x, y, z);
                        assertArrayEquals(new int[] {x, y, z}, flip.apply(SX, SY, SZ, once[0], once[1], once[2]));
                        double[] pointOnce = flip.apply(SX, SY, SZ, x + 0.3, y + 0.7, z + 0.1);
                        assertArrayEquals(new double[] {x + 0.3, y + 0.7, z + 0.1},
                                flip.apply(SX, SY, SZ, pointOnce[0], pointOnce[1], pointOnce[2]), 1e-12);
                    }
                }
            }
        }
        assertNotEquals(new Transform(0, Mirror.LEFT_RIGHT), new Transform(0, Mirror.FRONT_BACK));
    }

    @Test
    void theSizeIsSwappedForAnOddNumberOfQuarters() {
        Blueprint plan = distinct();
        for (Mirror mirror : MIRRORS) {
            assertArrayEquals(new int[] {SX, SY, SZ}, new Transform(0, mirror).size(plan));
            assertArrayEquals(new int[] {SZ, SY, SX}, new Transform(1, mirror).size(plan));
            assertArrayEquals(new int[] {SX, SY, SZ}, new Transform(2, mirror).size(plan));
            assertArrayEquals(new int[] {SZ, SY, SX}, new Transform(3, mirror).size(plan));
            assertArrayEquals(new int[] {SZ, SY, SX}, new Transform(-1, mirror).size(plan));
        }
        assertTrue(new Transform(1, Mirror.NONE).swapsAxes());
        assertTrue(!new Transform(2, Mirror.NONE).swapsAxes());
    }

    @Test
    void everyTransformIsABijectionOntoItsBox() {
        for (int quarter = 0; quarter < 4; quarter++) {
            for (Mirror mirror : MIRRORS) {
                Transform transform = new Transform(quarter, mirror);
                int[] size = transform.size(SX, SY, SZ);
                Set<String> seen = new HashSet<>();
                for (int y = 0; y < SY; y++) {
                    for (int z = 0; z < SZ; z++) {
                        for (int x = 0; x < SX; x++) {
                            int[] at = transform.apply(SX, SY, SZ, x, y, z);
                            assertTrue(at[0] >= 0 && at[0] < size[0] && at[1] >= 0 && at[1] < size[1] && at[2] >= 0
                                    && at[2] < size[2], transform + " sent " + x + "," + y + "," + z + " out of its box");
                            assertEquals(y, at[1], "a rotation about the vertical axis keeps the height");
                            assertTrue(seen.add(at[0] + "," + at[1] + "," + at[2]), transform + " sent two blocks to one place");
                        }
                    }
                }
                assertEquals(SX * SY * SZ, seen.size());
            }
        }
    }

    @Test
    void aQuarterTurnTurnsClockwiseSeenFromAbove() {
        // Même résultat que Minecraft (StructureTemplate.transform, CLOCKWISE_90) : x' = tailleZ - 1 - z, z' = x.
        Transform turn = new Transform(1, Mirror.NONE);
        assertArrayEquals(new int[] {4, 0, 0}, turn.apply(SX, SY, SZ, 0, 0, 0));
        assertArrayEquals(new int[] {0, 1, 2}, turn.apply(SX, SY, SZ, 2, 1, 4));
        // Est (x croissant) devient sud (z croissant) : la place voisine à l'est se retrouve voisine au sud.
        int[] a = turn.apply(SX, SY, SZ, 0, 0, 2);
        int[] b = turn.apply(SX, SY, SZ, 1, 0, 2);
        assertEquals(a[0], b[0]);
        assertEquals(a[2] + 1, b[2]);
        Transform half = new Transform(2, Mirror.NONE);
        assertArrayEquals(new int[] {2, 1, 4}, half.apply(SX, SY, SZ, 0, 1, 0));
        Transform third = new Transform(3, Mirror.NONE);
        assertArrayEquals(new int[] {0, 0, 2}, third.apply(SX, SY, SZ, 0, 0, 0));
    }

    @Test
    void theMirrorsFollowMinecraftsNames() {
        // LEFT_RIGHT inverse z, FRONT_BACK inverse x, comme net.minecraft.world.level.block.Mirror.
        assertArrayEquals(new int[] {1, 0, 4}, new Transform(0, Mirror.LEFT_RIGHT).apply(SX, SY, SZ, 1, 0, 0));
        assertArrayEquals(new int[] {2, 0, 3}, new Transform(0, Mirror.FRONT_BACK).apply(SX, SY, SZ, 0, 0, 3));
    }

    @Test
    void theMirrorIsDoneBeforeTheRotation() {
        for (int quarter = 1; quarter < 4; quarter++) {
            for (Mirror mirror : new Mirror[] {Mirror.LEFT_RIGHT, Mirror.FRONT_BACK}) {
                Transform both = new Transform(quarter, mirror);
                Transform flip = new Transform(0, mirror);
                Transform turn = new Transform(quarter, Mirror.NONE);
                for (int z = 0; z < SZ; z++) {
                    for (int x = 0; x < SX; x++) {
                        int[] flipped = flip.apply(SX, SY, SZ, x, 0, z);
                        int[] expected = turn.apply(SX, SY, SZ, flipped[0], flipped[1], flipped[2]);
                        assertArrayEquals(expected, both.apply(SX, SY, SZ, x, 0, z), both + " at " + x + "," + z);
                    }
                }
            }
        }
    }

    @Test
    void aPointAtTheCentreOfABlockStaysAtTheCentreOfItsBlock() {
        for (int quarter = 0; quarter < 4; quarter++) {
            for (Mirror mirror : MIRRORS) {
                Transform transform = new Transform(quarter, mirror);
                for (int y = 0; y < SY; y++) {
                    for (int z = 0; z < SZ; z++) {
                        for (int x = 0; x < SX; x++) {
                            int[] block = transform.apply(SX, SY, SZ, x, y, z);
                            double[] centre = transform.apply(SX, SY, SZ, x + 0.5, y + 0.5, z + 0.5);
                            assertArrayEquals(new double[] {block[0] + 0.5, block[1] + 0.5, block[2] + 0.5}, centre, 1e-12,
                                    transform + " at " + x + "," + y + "," + z);
                        }
                    }
                }
            }
        }
    }

    @Test
    void pointsOfTheBoxStayInTheTransformedBox() {
        for (int quarter = 0; quarter < 4; quarter++) {
            for (Mirror mirror : MIRRORS) {
                Transform transform = new Transform(quarter, mirror);
                int[] size = transform.size(SX, SY, SZ);
                for (double x : new double[] {0, SX / 2.0, SX}) {
                    for (double z : new double[] {0, SZ / 3.0, SZ}) {
                        double[] at = transform.apply(SX, SY, SZ, x, SY, z);
                        assertTrue(at[0] >= 0 && at[0] <= size[0] && at[2] >= 0 && at[2] <= size[2], transform + " " + x + "," + z);
                        assertEquals(SY, at[1]);
                    }
                }
            }
        }
    }

    @Test
    void anAnchorStaysOnItsBlock() {
        Blueprint plan = distinct();
        for (int quarter = 0; quarter < 4; quarter++) {
            for (Mirror mirror : MIRRORS) {
                Transform transform = new Transform(quarter, mirror);
                Blueprint turned = moved(plan, transform);
                plan.anchors().forEach((name, at) -> {
                    int[] now = turned.anchor(name);
                    assertEquals(plan.stateAt(at[0], at[1], at[2]), turned.stateAt(now[0], now[1], now[2]),
                            "the anchor " + name + " left its block under " + transform);
                });
                assertEquals(plan.blockCount(), turned.blockCount());
            }
        }
    }

    @Test
    void aBlueprintTurnedFourTimesIsTheBlueprint() {
        Blueprint plan = distinct();
        Blueprint again = plan;
        Transform turn = new Transform(1, Mirror.NONE);
        for (int i = 0; i < 4; i++) {
            again = moved(again, turn);
        }
        sameShape(plan, again);
        Blueprint flipped = moved(moved(plan, new Transform(0, Mirror.LEFT_RIGHT)), new Transform(0, Mirror.LEFT_RIGHT));
        sameShape(plan, flipped);
        // Un quart de tour ne rend pas le même plan que le plan de départ.
        assertNotEquals(plan, moved(plan, turn));
    }

    @Test
    void thePublicTypesAreImmutableValues() {
        assertEquals(Transform.NONE, new Transform(0, Mirror.NONE));
        assertEquals(new Transform(1, Mirror.LEFT_RIGHT).hashCode(), new Transform(5, Mirror.LEFT_RIGHT).hashCode());
        assertEquals(3, new Transform(-1, Mirror.NONE).quarterTurns());
        assertEquals(Mirror.FRONT_BACK, new Transform(0, Mirror.FRONT_BACK).mirror());
    }
}
