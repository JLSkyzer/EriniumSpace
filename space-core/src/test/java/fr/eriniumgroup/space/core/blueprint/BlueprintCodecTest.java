package fr.eriniumgroup.space.core.blueprint;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class BlueprintCodecTest {
    private static final long MAX = 1_000_000;
    private static final String STONE = "minecraft:stone";

    // Un plan qui a de tout

    private static Blueprint full() {
        Blueprint.Builder builder = Blueprint.builder(4, 3, 5).dataVersion(3465).meta("name", "a house of ünïcode ☃")
                .meta("author", "someone");
        for (int y = 0; y < 3; y++) {
            for (int z = 0; z < 5; z++) {
                for (int x = 0; x < 4; x++) {
                    builder.block(x, y, z, (x + y + z) % 3 == 0 ? STONE : (x + z) % 2 == 0 ? "minecraft:air" : "mod:b" + (x * z));
                }
            }
        }
        return builder.block(1, 1, 1, "minecraft:chest[facing=north]").data(1, 1, 1, new byte[] {10, 0, 1, 2, 3})
                .block(3, 2, 4, "minecraft:oak_sign").data(3, 2, 4, new byte[] {7})
                .block(0, 0, 0, Blueprint.VOID).anchor("door", 2, 0, 0).anchor("roof", 0, 2, 4)
                .entity(1.5, 0, 2.25, new byte[] {9, 9}).entity(4, 3, 5, new byte[0]).build();
    }

    private static void sameAfterARoundTrip(Blueprint plan) {
        byte[] file = BlueprintCodec.write(plan);
        assertEquals(plan, BlueprintCodec.read(file, MAX));
    }

    // Payloads fabriqués, pour ce qu'aucun écrivain honnête ne produit

    private static final class Payload {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Payload varint(long value) {
            long rest = value;
            while ((rest & ~0x7FL) != 0) {
                out.write((int) ((rest & 0x7F) | 0x80));
                rest >>>= 7;
            }
            out.write((int) rest);
            return this;
        }

        Payload text(String text) {
            byte[] raw = text.getBytes(StandardCharsets.UTF_8);
            varint(raw.length);
            out.writeBytes(raw);
            return this;
        }

        Payload raw(int... bytes) {
            for (int b : bytes) {
                out.write(b);
            }
            return this;
        }

        Payload zeros(int count) {
            out.writeBytes(new byte[count]);
            return this;
        }

        Payload bytes(byte[] bytes) {
            varint(bytes.length);
            out.writeBytes(bytes);
            return this;
        }

        Payload dbl(double value) {
            try {
                new DataOutputStream(out).writeDouble(value);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return this;
        }

        /** La palette de {@code states}, puis une seule série de {@code run} places de l'état {@code state}. */
        Payload paletteAndRun(String[] states, int run, int state) {
            varint(states.length);
            Arrays.stream(states).forEach(this::text);
            return varint(1).varint(run).varint(state);
        }

        /** Ni données de bloc, ni entités, ni ancres, ni meta. */
        Payload nothingElse() {
            return varint(0).varint(0).varint(0).varint(0);
        }

        byte[] done() {
            return out.toByteArray();
        }
    }

    private static byte[] gzip(byte[] raw) {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(packed)) {
            out.write(raw);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return packed.toByteArray();
    }

    private static byte[] repaired(byte[] file) {
        byte[] copy = file.clone();
        CRC32 crc = new CRC32();
        crc.update(copy, 0, copy.length - 4);
        int value = (int) crc.getValue();
        for (int i = 0; i < 4; i++) {
            copy[copy.length - 4 + i] = (byte) (value >>> (24 - 8 * i));
        }
        return copy;
    }

    /** Un fichier bien formé autour de ce corps, avec la taille annoncée. */
    private static byte[] file(int sizeX, int sizeY, int sizeZ, byte[] payload) {
        byte[] body = gzip(payload);
        return file(1, sizeX, sizeY, sizeZ, 0, body, body.length);
    }

    private static byte[] file(int format, int sizeX, int sizeY, int sizeZ, int dataVersion, byte[] body, int announced) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.write(new byte[] {'E', 'S', 'B', 'P'});
            out.writeInt(format);
            out.writeInt(sizeX);
            out.writeInt(sizeY);
            out.writeInt(sizeZ);
            out.writeInt(dataVersion);
            out.writeInt(announced);
            out.write(body);
            out.writeInt(0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return repaired(bytes.toByteArray());
    }

    private static void refused(byte[] file, String mention) {
        refused(file, MAX, mention);
    }

    private static void refused(byte[] file, long maxVolume, String mention) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BlueprintCodec.read(file, maxVolume));
        assertTrue(e.getMessage().contains(mention), "the refusal does not say '" + mention + "': " + e.getMessage());
    }

    @Test
    void aPlanOverTheVolumeIsRefusedAsTooBigBeforeAnyAllocation() {
        byte[] file = BlueprintCodec.write(full());
        BlueprintCodec.TooBig e = assertThrows(BlueprintCodec.TooBig.class, () -> BlueprintCodec.read(file, 2));
        assertTrue(e.getMessage().contains("at most 2"), e.getMessage());
    }

    // Aller-retour

    @Test
    void aPlanWithEverythingComesBackIdentical() {
        Blueprint plan = full();
        assertTrue(plan.palette().size() > 4);
        sameAfterARoundTrip(plan);
        Blueprint back = BlueprintCodec.read(BlueprintCodec.write(plan), MAX);
        assertEquals(3465, back.dataVersion());
        assertEquals("a house of ünïcode ☃", back.meta().get("name"));
        assertArrayEquals(new byte[] {10, 0, 1, 2, 3}, back.dataAt(1, 1, 1));
        assertArrayEquals(new int[] {2, 0, 0}, back.anchor("door"));
        assertEquals(1.5, back.entities().get(0).x());
        assertEquals(2.25, back.entities().get(0).z());
        assertEquals(Blueprint.VOID, back.stateAt(0, 0, 0), "a void place stays void, it does not become air");
    }

    @Test
    void aPaletteOfMoreThan256StatesRoundTrips() {
        Blueprint.Builder builder = Blueprint.builder(20, 20, 20);
        for (int i = 0; i < 8000; i++) {
            builder.block(i % 20, i / 400, i / 20 % 20, "mod:state_" + (i % 700) + "[a=" + i % 7 + "]");
        }
        Blueprint plan = builder.build();
        assertTrue(plan.palette().size() > 700);
        sameAfterARoundTrip(plan);
    }

    @Test
    void thePaletteAtItsLimitRoundTrips() {
        Blueprint.Builder builder = Blueprint.builder(256, 1, 256);
        for (int i = 1; i < Blueprint.MAX_PALETTE; i++) {
            builder.block(i % 256, 0, i / 256, "m:b" + i);
        }
        sameAfterARoundTrip(builder.build());
    }

    @Test
    void anEmptyPlanRoundTrips() {
        Blueprint plan = Blueprint.builder(1, 1, 1).build();
        assertEquals(1, plan.palette().size());
        sameAfterARoundTrip(plan);
        sameAfterARoundTrip(Blueprint.builder(30, 20, 10).build());
    }

    @Test
    void aBigSolidPlanIsSmallThanksToTheRuns() {
        Blueprint.Builder builder = Blueprint.builder(100, 100, 100);
        for (int y = 0; y < 100; y++) {
            for (int z = 0; z < 100; z++) {
                for (int x = 0; x < 100; x++) {
                    builder.block(x, y, z, y < 50 ? STONE : "minecraft:air");
                }
            }
        }
        Blueprint plan = builder.build();
        byte[] file = BlueprintCodec.write(plan);
        assertTrue(file.length < 400, "a million places in two layers took " + file.length + " bytes");
        assertEquals(plan, BlueprintCodec.read(file, 1_000_000));
    }

    @Test
    void bigDataAndManyEntitiesRoundTrip() {
        Blueprint.Builder builder = Blueprint.builder(3, 1, 1).block(0, 0, 0, "minecraft:chest").block(1, 0, 0, "minecraft:barrel");
        byte[] big = new byte[Blueprint.MAX_NBT];
        new Random(1).nextBytes(big);
        builder.data(0, 0, 0, big).data(1, 0, 0, new byte[] {1});
        for (int i = 0; i < 2000; i++) {
            builder.entity(i % 3, 0, 0.5, new byte[] {(byte) i, 5});
        }
        Blueprint plan = builder.build();
        byte[] file = BlueprintCodec.write(plan);
        assertEquals(plan, BlueprintCodec.read(file, MAX));
    }

    @Test
    void twoEqualPlansAreWrittenByTheSameBytes() {
        Blueprint a = Blueprint.builder(2, 1, 1).block(0, 0, 0, STONE).anchor("a", 0, 0, 0).anchor("b", 1, 0, 0).meta("x", "1")
                .meta("y", "2").build();
        Blueprint b = Blueprint.builder(2, 1, 1).block(0, 0, 0, STONE).anchor("b", 1, 0, 0).anchor("a", 0, 0, 0).meta("y", "2")
                .meta("x", "1").build();
        assertArrayEquals(BlueprintCodec.write(a), BlueprintCodec.write(b));
        assertArrayEquals(BlueprintCodec.write(a), BlueprintCodec.write(a));
    }

    @Test
    void theFileStartsWithItsNameAndVersion() {
        byte[] file = BlueprintCodec.write(full());
        assertEquals("ESBP", new String(file, 0, 4, StandardCharsets.US_ASCII));
        assertEquals(BlueprintCodec.FORMAT, ((file[4] & 0xFF) << 24) | ((file[5] & 0xFF) << 16) | ((file[6] & 0xFF) << 8)
                | (file[7] & 0xFF));
    }

    // Fichiers abîmés

    @Test
    void aFileCutAtAnyLengthIsRefusedCleanly() {
        byte[] file = BlueprintCodec.write(full());
        for (int length = 0; length < file.length; length++) {
            byte[] cut = Arrays.copyOf(file, length);
            assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.read(cut, MAX), "cut at " + length);
        }
    }

    @Test
    void aFileWithMoreAfterItIsRefused() {
        byte[] file = BlueprintCodec.write(full());
        refused(Arrays.copyOf(file, file.length + 1), "cut short or has more");
    }

    @Test
    void anyChangedByteIsCaughtByTheChecksum() {
        byte[] file = BlueprintCodec.write(full());
        for (int at = 0; at < file.length; at++) {
            byte[] changed = file.clone();
            changed[at] ^= 0x55;
            assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.read(changed, MAX), "byte " + at);
        }
    }

    @Test
    void aChangedByteWithAMendedChecksumIsRefusedOrReadButNeverCrashes() {
        byte[] file = BlueprintCodec.write(full());
        int refusals = 0;
        for (int at = 0; at < file.length - 4; at++) {
            for (int flip : new int[] {0x01, 0x80, 0xFF}) {
                byte[] changed = file.clone();
                changed[at] ^= (byte) flip;
                try {
                    assertNotNull(BlueprintCodec.read(repaired(changed), MAX));
                } catch (IllegalArgumentException refused) {
                    refusals++;
                }
            }
        }
        assertTrue(refusals > file.length, "almost every change must be refused, " + refusals + " were");
    }

    @Test
    void randomDamageNeverEscapesAsAnotherException() {
        byte[] file = BlueprintCodec.write(full());
        Random random = new Random(42);
        for (int round = 0; round < 3000; round++) {
            byte[] changed = file.clone();
            int edits = 1 + random.nextInt(4);
            for (int i = 0; i < edits; i++) {
                changed[random.nextInt(changed.length)] = (byte) random.nextInt(256);
            }
            if (random.nextInt(4) == 0) {
                changed = Arrays.copyOf(changed, random.nextInt(changed.length + 8));
            }
            byte[] tried = random.nextBoolean() && changed.length >= 4 ? repaired(changed) : changed;
            try {
                BlueprintCodec.read(tried, MAX);
            } catch (IllegalArgumentException refused) {
                // Le seul refus permis.
            }
        }
    }

    @Test
    void notAPlanAtAll() {
        refused(new byte[0], "too short");
        refused("this is not a plan, it is a sentence of some length".getBytes(StandardCharsets.UTF_8), "ESBP");
        byte[] good = BlueprintCodec.write(full());
        byte[] wrongMagic = good.clone();
        wrongMagic[0] = 'X';
        refused(repaired(wrongMagic), "ESBP");
        assertThrows(NullPointerException.class, () -> BlueprintCodec.read(null, MAX));
    }

    @Test
    void aNewerFormatIsRefusedAsSuch() {
        byte[] body = gzip(new Payload().paletteAndRun(new String[] {Blueprint.VOID, STONE}, 2, 1).nothingElse().done());
        refused(file(2, 2, 1, 1, 0, body, body.length), "newer format");
        refused(file(1000, 2, 1, 1, 0, body, body.length), "newer format");
        refused(file(0, 2, 1, 1, 0, body, body.length), "unknown");
        refused(file(-1, 2, 1, 1, 0, body, body.length), "unknown");
        // Le même corps, en version 1 : lisible, la preuve que seul le numéro le refuse.
        assertEquals(2, BlueprintCodec.read(file(1, 2, 1, 1, 0, body, body.length), MAX).volume());
    }

    @Test
    void theAnnouncedBodyLengthMustBeExact() {
        byte[] body = gzip(new Payload().paletteAndRun(new String[] {Blueprint.VOID, STONE}, 2, 1).nothingElse().done());
        refused(file(1, 2, 1, 1, 0, body, body.length + 1), "announces a body");
        refused(file(1, 2, 1, 1, 0, body, body.length - 1), "announces a body");
        refused(file(1, 2, 1, 1, 0, body, -1), "announces a body");
        refused(file(1, 2, 1, 1, 0, body, Integer.MAX_VALUE), "announces a body");
        refused(file(1, 2, 1, 1, -5, body, body.length), "data version");
    }

    // Tailles annoncées

    @Test
    void aGiantAnnouncedVolumeIsRefusedBeforeAnythingIsAllocated() {
        byte[] body = gzip(new Payload().paletteAndRun(new String[] {Blueprint.VOID, STONE}, 2, 1).nothingElse().done());
        long before = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        refused(file(1, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, 0, body, body.length), "at most");
        refused(file(1, 100_000, 100_000, 100_000, 0, body, body.length), "at most");
        refused(file(1, 1 << 20, 1 << 20, 1, 0, body, body.length), "at most");
        refused(file(1, 1, 1, Integer.MAX_VALUE, 0, body, body.length), "at most");
        refused(file(1, 0, 1, 1, 0, body, body.length), "at least 1");
        refused(file(1, 1, -1, 1, 0, body, body.length), "at least 1");
        refused(file(1, Integer.MIN_VALUE, 1, 1, 0, body, body.length), "at least 1");
        long after = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        assertTrue(after - before < 64L << 20, "the refusals took " + (after - before) + " bytes of memory");
    }

    @Test
    void theVolumeLimitIsTheCallers() {
        Blueprint plan = Blueprint.builder(10, 10, 10).block(0, 0, 0, STONE).build();
        byte[] file = BlueprintCodec.write(plan);
        assertEquals(plan, BlueprintCodec.read(file, 1000));
        refused(file, 999, "at most 999");
        refused(file, 0, "at most");
        assertEquals(plan, BlueprintCodec.read(file, Long.MAX_VALUE), "a caller cannot raise the limit above the format's");
        byte[] huge = file(1 << 13, 1 << 13, 2, new Payload().done());
        refused(huge, Long.MAX_VALUE, "at most");
    }

    // Corps fabriqués : la forme est bonne, le contenu ne l'est pas

    private static final String[] TWO = {Blueprint.VOID, STONE};

    @Test
    void aWellFormedHandMadeFileIsRead() {
        Blueprint plan = BlueprintCodec.read(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).nothingElse().done()), MAX);
        assertEquals(STONE, plan.stateAt(1, 0, 0));
    }

    @Test
    void hostileCountsAreRefusedWithoutAllocating() {
        refused(file(2, 1, 1, new Payload().varint(Integer.MAX_VALUE).done()), "palette");
        refused(file(2, 1, 1, new Payload().varint(Blueprint.MAX_PALETTE + 1).done()), "palette");
        refused(file(2, 1, 1, new Payload().varint(2).text(Blueprint.VOID).text(STONE).varint(Integer.MAX_VALUE).done()), "runs");
        refused(file(2, 1, 1, new Payload().varint(2).text(Blueprint.VOID).text(STONE).varint(3).done()), "runs");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(Integer.MAX_VALUE).done()), "block data");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(3).done()), "block data");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(Integer.MAX_VALUE).done()), "entities");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(Blueprint.MAX_ENTITIES + 1).done()),
                "entities");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(0).varint(Integer.MAX_VALUE).done()),
                "anchors");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(0).varint(0).varint(Integer.MAX_VALUE)
                .done()), "meta");
    }

    @Test
    void hostileLengthsAreRefusedWithoutAllocating() {
        refused(file(2, 1, 1, new Payload().varint(2).varint(Integer.MAX_VALUE).done()), "at most");
        refused(file(2, 1, 1, new Payload().varint(2).varint(1 << 30).done()), "at most");
        refused(file(2, 1, 1, new Payload().varint(2).varint(Blueprint.MAX_STATE * 3 + 1).done()), "at most");
        // Un bloc dont les données annoncent un gigaoctet, ou un octet de plus que la limite.
        Payload prefix = new Payload().paletteAndRun(TWO, 2, 1).varint(1).varint(0);
        refused(file(2, 1, 1, prefix.varint(1 << 30).done()), "data of");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(1).varint(0).varint(Blueprint.MAX_NBT + 1).done()),
                "data of");
        // Une entité de même.
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(1).dbl(0).dbl(0).dbl(0).varint(1 << 30)
                .done()), "data of");
    }

    @Test
    void runsThatDoNotAddUpAreRefused() {
        refused(file(2, 1, 1, new Payload().varint(2).text(Blueprint.VOID).text(STONE).varint(1).varint(0).varint(1).done()),
                "run of 0");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 3, 1).nothingElse().done()), "run of 3");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 2).nothingElse().done()), "state 2");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 1, 1).nothingElse().done()), "cover 1");
        refused(file(2, 1, 1, new Payload().varint(2).text(Blueprint.VOID).text(STONE).varint(0).done()), "cover 0");
    }

    @Test
    void anInconsistentPaletteOrBlockIsRefused() {
        refused(file(2, 1, 1, new Payload().paletteAndRun(new String[] {STONE, Blueprint.VOID}, 2, 1).nothingElse().done()),
                "starts with");
        refused(file(2, 1, 1, new Payload().paletteAndRun(new String[] {Blueprint.VOID, STONE, STONE}, 2, 1).nothingElse()
                .done()), "twice");
        refused(file(2, 1, 1, new Payload().paletteAndRun(new String[] {Blueprint.VOID, ""}, 2, 1).nothingElse().done()),
                "1 to");
        refused(file(2, 1, 1, new Payload().paletteAndRun(new String[] {Blueprint.VOID, "a\u0000b"}, 2, 1).nothingElse().done()),
                "control");
        // Des données sur une place vide, ou hors du plan, ou qui ne croissent pas.
        refused(file(2, 1, 1, new Payload().varint(2).text(Blueprint.VOID).text(STONE).varint(1).varint(2).varint(0)
                .varint(1).varint(0).bytes(new byte[1]).varint(0).varint(0).varint(0).done()), "nothing");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(1).varint(5).bytes(new byte[1]).varint(0)
                .varint(0).varint(0).done()), "plan has");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(2).varint(0).bytes(new byte[1]).varint(0)
                .bytes(new byte[1]).varint(0).varint(0).varint(0).done()), "do not increase");
    }

    @Test
    void anEntityOrAnAnchorOutsideThePlanIsRefused() {
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(1).dbl(9).dbl(0).dbl(0).bytes(new byte[0])
                .varint(0).varint(0).done()), "out of a plan");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(1).dbl(Double.NaN).dbl(0).dbl(0)
                .bytes(new byte[0]).varint(0).varint(0).done()), "finite");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(0).varint(1).text("a").varint(5).varint(0)
                .varint(0).varint(0).done()), "anchor a");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(0).varint(2).text("a").varint(0)
                .varint(0).varint(0).text("a").varint(0).varint(0).varint(0).varint(0).done()), "twice");
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(0).varint(0).varint(2).text("k").text("1")
                .text("k").text("2").done()), "twice");
    }

    @Test
    void aBadNumberIsRefused() {
        refused(file(2, 1, 1, new Payload().raw(0x80, 0x80, 0x80, 0x80, 0x80, 0x01).done()), "more than five bytes");
        refused(file(2, 1, 1, new Payload().varint(1L << 32).done()), "over 2^31");
        refused(file(2, 1, 1, new Payload().raw(0x80).done()), "cut short");
        refused(file(2, 1, 1, new byte[0]), "cut short");
    }

    @Test
    void anythingAfterTheLastPartIsRefused() {
        refused(file(2, 1, 1, new Payload().paletteAndRun(TWO, 2, 1).nothingElse().raw(0).done()), "more after");
    }

    @Test
    void aTextThatIsNotUtf8IsReadAsReplacementsNotACrash() {
        // Les octets d'un texte invalide deviennent des caractères de remplacement : l'état n'est alors pas un nom de jeu,
        // mais le fichier ne plante rien ; c'est à la pose de juger l'état.
        Blueprint plan = BlueprintCodec.read(file(2, 1, 1, new Payload().varint(2).text(Blueprint.VOID).varint(2).raw(0xC3, 0x28)
                .varint(1).varint(2).varint(1).nothingElse().done()), MAX);
        assertEquals(2, plan.palette().size());
    }

    private static void refusedAsTooBig(byte[] file, long extra) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.read(file, MAX, extra));
        assertTrue(e.getMessage().contains("larger than") || e.getMessage().contains("left in the plan"),
                "the refusal does not say the body is too big: " + e.getMessage());
    }

    @Test
    void aBodyThatUnpacksToMoreThanItMayIsRefusedWithoutUnpackingIt() {
        // Six entités de 1 Mio de zéros : six Mio une fois dépliés, pour un fichier minuscule ; la marge est de quatre.
        Payload payload = new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(6);
        for (int i = 0; i < 6; i++) {
            payload.dbl(0).dbl(0).dbl(0).varint(Blueprint.MAX_NBT).zeros(Blueprint.MAX_NBT);
        }
        byte[] file = file(2, 1, 1, payload.varint(0).varint(0).done());
        assertTrue(file.length < 64 << 10, "the hostile file itself is small: " + file.length);
        long start = System.nanoTime();
        refusedAsTooBig(file, 4 << 20);
        assertTrue(System.nanoTime() - start < 20_000_000_000L, "the refusal took too long");
        assertEquals(6, BlueprintCodec.read(file, MAX, 8 << 20).entities().size(), "with a margin that fits, it reads");
    }

    @Test
    void aPaletteThatUnpacksToMoreThanItMayIsRefusedByTheCountOfUnpackedBytes() {
        // Cent états de mille caractères : cent Kio de texte, pour une marge de dix mille octets.
        String[] states = new String[101];
        states[0] = Blueprint.VOID;
        for (int i = 1; i < states.length; i++) {
            states[i] = (i + ":").repeat(1) + "x".repeat(1000);
        }
        byte[] file = file(2, 1, 1, new Payload().paletteAndRun(states, 2, 1).nothingElse().done());
        refusedAsTooBig(file, 10_000);
        assertEquals(101, BlueprintCodec.read(file, MAX, 200_000).palette().size());
    }

    @Test
    void theMarginForTheBodyIsTheCallers() {
        Payload payload = new Payload().paletteAndRun(TWO, 2, 1).varint(0).varint(50);
        for (int i = 0; i < 50; i++) {
            payload.dbl(0).dbl(0).dbl(0).bytes(new byte[100]);
        }
        byte[] file = file(2, 1, 1, payload.varint(0).varint(0).done());
        assertEquals(50, BlueprintCodec.read(file, MAX).entities().size());
        refusedAsTooBig(file, 1000);
        assertEquals(50, BlueprintCodec.read(file, MAX, 10_000).entities().size());
    }
}
