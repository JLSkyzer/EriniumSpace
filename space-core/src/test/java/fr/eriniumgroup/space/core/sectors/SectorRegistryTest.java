package fr.eriniumgroup.space.core.sectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.objects.ObjectRegistry;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.CommitHook;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SectorRegistryTest {
    private static final Ref MOON = Ref.body(Id.parse("t:moon"));
    private static final Ref DEEP = Ref.system(Id.parse("t:sol"));
    private static final SectorKey HERE = new SectorKey(MOON, 0, -1, 3);
    private static final SectorKey THERE = new SectorKey(DEEP, 5, 0, -1_000_000_000_000L);
    private static final Id ROCKS = Id.parse("t:rocks");
    private static final Id WRECKS = Id.parse("other:wrecks");
    private static final Id ROCK = Id.parse("t:rock");
    private static final ToIntFunction<Id> LAWS = law -> law.equals(Motion.FIXED) ? 0 : -1;

    @TempDir
    Path dir;

    private CachedStore store() throws IOException {
        return new CachedStore(RecordBackend.open(dir), Runnable::run);
    }

    /** La sauvegarde relue par un serveur qui redémarre à cette heure. */
    private SectorRegistry reopened(CachedStore store, double now) throws IOException {
        store.flush();
        return new SectorRegistry(store(), now);
    }

    /** Le seul secteur de cette sauvegarde. */
    private static Key only(CachedStore store) {
        return store.shards("sectors").stream().flatMap(shard -> store.readShard("sectors", shard).keySet().stream()
                .map(id -> new Key("sectors", shard, id))).findFirst().orElseThrow();
    }

    private static FreeObject rock(SectorKey sector, double x) {
        return new FreeObject(UUID.randomUUID(), ROCK, new Anchor(sector.frame(), Motion.fixed(x, 0, 0)), null, Blob.EMPTY,
                Double.POSITIVE_INFINITY, new FreeObject.Origin(sector, ROCKS));
    }

    @Test
    void sectorsRoundTrip() throws IOException {
        CachedStore store = store();
        SectorRegistry sectors = new SectorRegistry(store, 0);
        assertTrue(sectors.isEmpty());
        assertEquals(OptionalInt.empty(), sectors.size());
        sectors.fill(HERE, ROCKS, 512);
        sectors.fill(HERE, WRECKS, 512);
        sectors.fill(THERE, ROCKS, 512);
        assertTrue(sectors.touch(HERE));
        assertFalse(sectors.touch(HERE), "already touched");
        sectors.rest(HERE, 12.5);
        sectors.rest(THERE, 99);
        SectorRegistry again = reopened(store, 200);
        assertEquals(List.of(), again.problems());
        assertEquals(new SectorRecord(HERE, 512, Set.of(ROCKS, WRECKS), 12.5, true), again.get(HERE).orElseThrow());
        assertEquals(new SectorRecord(THERE, 512, Set.of(ROCKS), 99, false), again.get(THERE).orElseThrow());
        assertEquals(OptionalInt.of(512), again.size());
        assertEquals(Set.of(MOON, DEEP), again.frames());
        assertEquals(2, again.all().size());
        again.remove(HERE);
        again.remove(THERE);
        assertTrue(again.isEmpty());
        assertEquals(Set.of(), again.frames());
        assertEquals(OptionalInt.empty(), again.size());
    }

    /** Un arrêt brutal pendant qu'on y est ne dit pas quand : c'est l'heure du redémarrage qui compte, et elle reste. */
    @Test
    void aSectorAwakeAtTheStopRestsFromTheRestart() throws IOException {
        CachedStore store = store();
        SectorRegistry sectors = new SectorRegistry(store, 0);
        sectors.fill(HERE, ROCKS, 1024);
        assertEquals(Double.POSITIVE_INFINITY, sectors.get(HERE).orElseThrow().lastActivity());
        sectors.rest(HERE, 10);
        sectors.wake(HERE);
        store.flush();
        CachedStore second = store();
        assertEquals(50, new SectorRegistry(second, 50).get(HERE).orElseThrow().lastActivity());
        assertEquals(50, reopened(second, 80).get(HERE).orElseThrow().lastActivity(), "a second restart");
    }

    @Test
    void whatRestsSinceLongIsListedOldestFirst() throws IOException {
        SectorRegistry sectors = new SectorRegistry(store(), 0);
        SectorKey touched = new SectorKey(MOON, 9, 9, 9);
        SectorKey awake = new SectorKey(MOON, 8, 8, 8);
        for (SectorKey key : List.of(HERE, THERE, touched, awake)) {
            sectors.fill(key, ROCKS, 1024);
        }
        sectors.rest(HERE, 20);
        sectors.rest(THERE, 10);
        sectors.rest(touched, 5);
        sectors.touch(touched);
        assertEquals(List.of(THERE, HERE), sectors.untouchedSince(20));
        assertEquals(List.of(THERE), sectors.untouchedSince(19));
        sectors.wake(THERE);
        assertEquals(List.of(HERE), sectors.untouchedSince(1000));
    }

    @Test
    void whatIsNearIsFoundWhateverTheNumber() throws IOException {
        SectorRegistry sectors = new SectorRegistry(store(), 0);
        SectorKey centre = new SectorKey(MOON, 0, 0, 0);
        Set<SectorKey> wanted = new HashSet<>();
        int filled = 0;
        for (int x = -6; x <= 6; x++) {
            for (int y = -6; y <= 6; y++) {
                for (int z = -6; z <= 6; z++) {
                    SectorKey key = new SectorKey(MOON, x, y, z);
                    sectors.fill(key, ROCKS, 1024);
                    if (x * x + y * y + z * z <= 4) {
                        wanted.add(key);
                    }
                    if (++filled == 1) {
                        assertEquals(Set.of(), sectors.near(centre, 2048), "one far away");
                        assertEquals(Set.of(key), sectors.near(centre, 1e17), "a wide search among few");
                    }
                }
            }
        }
        sectors.fill(new SectorKey(DEEP, 0, 0, 0), ROCKS, 1024);
        assertEquals(wanted, sectors.near(centre, 2048), "a narrow search among many");
        assertEquals(filled, sectors.near(centre, 1e17).size());
        assertEquals(Set.of(), sectors.near(new SectorKey(MOON, 1000, 0, 0), 2048));
    }

    /** L'enregistrement d'un moteur plus récent n'est ni lu, ni écrasé, ni pris pour un secteur jamais rempli. */
    @Test
    void aNewerFormatIsKept() throws IOException {
        CachedStore store = store();
        new SectorRegistry(store, 0).fill(HERE, ROCKS, 1024);
        Key at = only(store);
        byte[] newer = Wire.bytes(out -> out.writeInt(99));
        store.commit(new Transaction().put(at, newer));
        store.flush();
        CachedStore second = store();
        SectorRegistry again = new SectorRegistry(second, 0);
        assertEquals(1, again.problems().size());
        assertTrue(again.get(HERE).isEmpty());
        assertTrue(again.unreadable(HERE));
        assertFalse(again.isEmpty());
        again.wake(HERE);
        again.rest(HERE, 4);
        assertTrue(again.touch(HERE));
        again.remove(HERE);
        assertThrows(IllegalStateException.class, () -> again.fill(HERE, WRECKS, 1024));
        assertEquals(List.of(), again.untouchedSince(Double.MAX_VALUE));
        second.flush();
        assertArrayEquals(newer, store().get(at).orElseThrow());
    }

    /** Changé pendant qu'il ne se lisait pas : noté à part, une fois, puis su dès qu'il se relit. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void whatChangesWhileItCannotBeReadIsKnownOnceItIs(boolean awake) throws IOException {
        CachedStore store = store();
        SectorRegistry first = new SectorRegistry(store, 0);
        first.fill(HERE, ROCKS, 1024);
        if (!awake) {
            first.rest(HERE, 3);
        }
        Key at = only(store);
        byte[] written = store.readShard(at.table(), at.shard()).get(at.id());
        store.commit(new Transaction().put(at, new byte[] {0, 0, 0, 99}));

        SectorRegistry lost = new SectorRegistry(store, 4);
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            assertTrue(lost.touch(HERE));
            throw new IllegalStateException("a change that breaks");
        }));
        assertTrue(lost.touch(HERE), "the first change was given up");
        assertFalse(lost.touch(HERE), "noted once");
        assertFalse(new SectorRegistry(store, 5).touch(HERE), "noted before the restart");
        assertTrue(lost.untouchedSince(Double.MAX_VALUE).isEmpty());

        store.commit(new Transaction().put(at, written));
        store.flush();
        CachedStore second = store();
        SectorRegistry found = new SectorRegistry(second, 6);
        SectorRecord known = new SectorRecord(HERE, 1024, Set.of(ROCKS), awake ? 6 : 3, true);
        assertEquals(known, found.get(HERE).orElseThrow());
        assertEquals(List.of(), found.untouchedSince(Double.MAX_VALUE));
        second.flush();
        assertEquals(List.of("sectors"), store().tables(), "the note is gone");
        assertEquals(known, new SectorRegistry(store(), 7).get(HERE).orElseThrow());
    }

    /** Son enregistrement s'est perdu avec un fichier abîmé : rempli de nouveau, il n'est pas pour autant à reprendre. */
    @Test
    void whatChangedInALostSectorIsKnownWhenItIsFilledAgain() throws IOException {
        CachedStore store = store();
        SectorRegistry sectors = new SectorRegistry(store, 0);
        assertTrue(sectors.touch(HERE));
        assertFalse(sectors.touch(HERE), "noted once");
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            assertTrue(sectors.fill(HERE, ROCKS, 1024).touched());
            throw new IllegalStateException("a filler that breaks");
        }));
        assertTrue(sectors.get(HERE).isEmpty());
        assertFalse(sectors.touch(HERE), "still noted");
        assertTrue(sectors.fill(HERE, ROCKS, 1024).touched());
        assertFalse(sectors.fill(THERE, ROCKS, 1024).touched(), "another one");
        store.flush();
        assertEquals(List.of("sectors"), store().tables(), "the note is gone");
    }

    /**
     * Son enregistrement s'est perdu et ce qu'il contient est resté : il est rempli par ceux dont il reste quelque chose, et
     * touché puisque plus personne ne sait s'il l'était.
     */
    @Test
    void aLostSectorIsFilledAndTouchedByWhatIsLeftOfIt() throws IOException {
        CachedStore store = store();
        SectorRegistry sectors = new SectorRegistry(store, 0);
        sectors.fill(THERE, ROCKS, 512);
        sectors.rest(THERE, 3);
        assertFalse(sectors.adopt(THERE, Set.of(WRECKS), 1024, 40), "known");
        assertEquals(new SectorRecord(THERE, 512, Set.of(ROCKS), 3, false), sectors.get(THERE).orElseThrow());

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            assertTrue(sectors.adopt(HERE, Set.of(ROCKS, WRECKS), 512, 40));
            throw new IllegalStateException("a batch that breaks");
        }));
        assertTrue(sectors.get(HERE).isEmpty(), "after a rollback");
        assertEquals(Set.of(DEEP), sectors.frames());

        assertTrue(sectors.adopt(HERE, Set.of(ROCKS, WRECKS), 512, 40));
        assertFalse(sectors.adopt(HERE, Set.of(ROCKS), 512, 50), "adopted once");
        SectorRecord adopted = new SectorRecord(HERE, 512, Set.of(ROCKS, WRECKS), 40, true);
        assertEquals(adopted, sectors.get(HERE).orElseThrow());
        assertEquals(List.of(THERE), sectors.untouchedSince(1000));
        assertEquals(adopted, reopened(store, 90).get(HERE).orElseThrow(), "after a restart");
    }

    /**
     * Le remède de CONFIGURATION.md. Toutes les fiches sont perdues et le réglage n'a plus l'arête de ce monde : les secteurs
     * sont repris à la mauvaise. La table retirée et l'arête remise, serveur arrêté, ils le sont à la bonne.
     */
    @Test
    void sectorsTakenBackAtTheWrongEdgeAreTakenBackAgainOnceTheirTableIsRemoved() throws IOException {
        CachedStore store = store();
        new ObjectRegistry(store, LAWS).add(rock(HERE, 1));
        new SectorRegistry(store, 0).fill(HERE, ROCKS, 512);
        store.flush();
        Path table = dir.resolve("t_sectors");
        try (var files = Files.list(table)) {
            for (Path file : files.toList()) {
                Files.write(file, new byte[] {1, 2, 3});
            }
        }
        CachedStore wrong = store();
        SectorRegistry lost = new SectorRegistry(wrong, 0);
        assertEquals(OptionalInt.empty(), lost.size(), "nothing tells the edge any more");
        assertTrue(lost.adopt(HERE, Set.of(ROCKS), 1024, 0));
        assertEquals(OptionalInt.of(1024), reopened(wrong, 0).size(), "the wrong edge stays");

        try (var files = Files.list(table)) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
        }
        Files.delete(table);
        CachedStore right = store();
        SectorRegistry again = new SectorRegistry(right, 0);
        assertTrue(again.isEmpty());
        FreeObject left = new ObjectRegistry(right, LAWS).all().iterator().next();
        assertEquals(HERE, left.origin().sector(), "what it contains still tells where it comes from");
        assertTrue(again.adopt(left.origin().sector(), Set.of(left.origin().filler()), 512, 0));
        SectorRegistry restarted = reopened(right, 0);
        assertEquals(OptionalInt.of(512), restarted.size());
        assertEquals(Set.of(ROCKS), restarted.get(HERE).orElseThrow().filledBy());
    }

    /** Un enregistrement qu'on ne sait pas lire n'est pas perdu : il n'est pas remplacé. */
    @Test
    void aSectorItCannotReadIsNotAdopted() throws IOException {
        CachedStore store = store();
        new SectorRegistry(store, 0).fill(HERE, ROCKS, 512);
        Key at = only(store);
        byte[] newer = {0, 0, 0, 99};
        store.commit(new Transaction().put(at, newer));
        store.flush();
        CachedStore second = store();
        SectorRegistry sectors = new SectorRegistry(second, 0);
        assertFalse(sectors.adopt(HERE, Set.of(ROCKS), 512, 40));
        assertTrue(sectors.get(HERE).isEmpty());
        assertArrayEquals(newer, second.readShard(at.table(), at.shard()).get(at.id()));
    }

    /** Ce qu'on y avait changé sans pouvoir l'écrire chez lui est rendu à l'enregistrement adopté. */
    @Test
    void whatWasNotedOfALostSectorGoesWithItsAdoption() throws IOException {
        CachedStore store = store();
        SectorRegistry sectors = new SectorRegistry(store, 0);
        assertTrue(sectors.touch(HERE));
        assertTrue(sectors.adopt(HERE, Set.of(ROCKS), 512, 40));
        store.flush();
        assertEquals(List.of("sectors"), store().tables(), "the note is gone");
    }

    /** L'arête est le deuxième nombre de tout enregistrement, d'aujourd'hui ou de plus tard : elle se lit toujours. */
    @Test
    void whatItCannotReadStillTellsTheEdge() throws IOException {
        CachedStore store = store();
        new SectorRegistry(store, 0).fill(HERE, ROCKS, 512);
        Key at = only(store);
        store.commit(new Transaction().put(at, Wire.bytes(out -> {
            out.writeInt(99);
            out.writeInt(512);
            out.writeUTF("something new");
        })));
        SectorRegistry newer = reopened(store, 0);
        assertEquals(1, newer.unreadable());
        assertEquals(OptionalInt.of(512), newer.size());
        // Coupé court, abîmé, ou d'une arête impossible : personne ne sait.
        for (byte[] lost : new byte[][] {{0, 0, 0, 99}, {0, 0, 0, 1, 0, 0}, {0, 0, 0, 99, -1, 0, 0, 0},
                {0, 0, 0, 1, 0, 0, 2, 0}}) {
            store.commit(new Transaction().put(at, lost));
            SectorRegistry broken = reopened(store, 0);
            assertEquals(1, broken.unreadable());
            assertEquals(OptionalInt.empty(), broken.size());
            assertEquals(Set.of(), broken.near(HERE, 5000));
        }
        store.commit(new Transaction().put(at, Wire.bytes(out -> {
            out.writeInt(99);
            out.writeInt(512);
        })));
        SectorRegistry mixed = reopened(store, 0);
        mixed.fill(THERE, ROCKS, 512);
        assertEquals(Set.of(THERE), mixed.near(THERE, 0));
        mixed.remove(THERE);
        assertEquals(OptionalInt.of(512), mixed.size());
    }

    @Test
    void aRolledBackFillLeavesNoMark() throws IOException {
        CachedStore store = store();
        SectorRegistry sectors = new SectorRegistry(store, 0);
        ObjectRegistry objects = new ObjectRegistry(store, LAWS);
        sectors.fill(THERE, ROCKS, 1024);
        sectors.rest(THERE, 7);
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            objects.add(rock(HERE, 1));
            sectors.fill(HERE, ROCKS, 1024);
            sectors.fill(THERE, WRECKS, 1024);
            sectors.touch(THERE);
            sectors.wake(THERE);
            assertEquals(1, objects.madeIn(HERE).size());
            throw new IllegalStateException("a filler that breaks");
        }));
        assertTrue(sectors.get(HERE).isEmpty());
        assertEquals(List.of(), objects.madeIn(HERE));
        assertEquals(Set.of(DEEP), sectors.frames());
        assertEquals(Set.of(), sectors.near(HERE, 0));
        assertEquals(new SectorRecord(THERE, 1024, Set.of(ROCKS), 7, false), sectors.get(THERE).orElseThrow());
        assertEquals(List.of(THERE), sectors.untouchedSince(7));
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            sectors.remove(THERE);
            throw new IllegalStateException("a reclaim that breaks");
        }));
        assertEquals(List.of(THERE), sectors.untouchedSince(7));
        SectorRegistry again = reopened(store, 100);
        assertTrue(again.get(HERE).isEmpty());
        assertEquals(sectors.get(THERE), again.get(THERE));
    }

    /** Ouvre la sauvegarde avec un disque qui coupe à cette étape de l'écriture. */
    private static CachedStore cutting(Path root, String step) throws IOException {
        CommitHook hook = at -> {
            if (at.equals(step)) {
                throw new IOException("power cut at " + at);
            }
        };
        return new CachedStore(RecordBackend.open(root, hook), Runnable::run);
    }

    /**
     * Un objet qui change de secteur est rangé par son identifiant : coupé n'importe où, il est à une seule place, et son
     * secteur n'est dit touché que s'il a bougé.
     */
    @ParameterizedTest
    @ValueSource(strings = {"journal", "shard:0", "shard:1", "cleanup"})
    void crossingASectorSurvivesACutAtEveryStep(String step) throws IOException {
        CachedStore before = new CachedStore(RecordBackend.open(dir), Runnable::run);
        FreeObject rock = rock(HERE, 10);
        before.batch(true, () -> {
            new ObjectRegistry(before, LAWS).add(rock);
            SectorRegistry sectors = new SectorRegistry(before, 0);
            sectors.fill(HERE, ROCKS, 1024);
            sectors.rest(HERE, 1);
        });
        CachedStore cut = cutting(dir, step);
        ObjectRegistry objects = new ObjectRegistry(cut, LAWS);
        SectorRegistry sectors = new SectorRegistry(cut, 5);
        fail(cut, () -> {
            objects.update(objects.get(rock.id()).orElseThrow().withAnchor(new Anchor(MOON, Motion.fixed(5000, 0, 0))));
            sectors.touch(HERE);
        });

        CachedStore after = new CachedStore(RecordBackend.open(dir), Runnable::run);
        List<FreeObject> found = List.copyOf(new ObjectRegistry(after, LAWS).all());
        assertEquals(1, found.size(), "one object, at one place");
        assertEquals(rock.origin(), found.get(0).origin());
        String at = found.get(0).anchor().motion().params();
        boolean moved = at.equals(Motion.fixed(5000, 0, 0).params());
        assertTrue(moved || at.equals(rock.anchor().motion().params()), found.toString());
        assertEquals(moved, new SectorRegistry(after, 9).get(HERE).orElseThrow().touched(), "both or neither");
    }

    @ParameterizedTest
    @ValueSource(strings = {"journal", "shard:0", "shard:1", "cleanup"})
    void fillingIsAllOrNothing(String step) throws IOException {
        CachedStore cut = cutting(dir, step);
        ObjectRegistry objects = new ObjectRegistry(cut, LAWS);
        SectorRegistry sectors = new SectorRegistry(cut, 0);
        fail(cut, () -> {
            for (int i = 0; i < 20; i++) {
                objects.add(rock(HERE, i));
            }
            sectors.fill(HERE, ROCKS, 1024);
        });

        CachedStore after = new CachedStore(RecordBackend.open(dir), Runnable::run);
        boolean marked = new SectorRegistry(after, 0).get(HERE).isPresent();
        assertEquals(marked ? 20 : 0, new ObjectRegistry(after, LAWS).madeIn(HERE).size(), "marked: " + marked);
    }

    /** Fait ce travail en un lot, dont l'écriture sur le disque est coupée. */
    private static void fail(CachedStore store, Runnable work) {
        store.batch(false, work);
        assertThrows(UncheckedIOException.class, store::flush);
    }

    @Test
    void deletedObjectsFreeTheirFiles() throws IOException {
        CachedStore store = store();
        ObjectRegistry objects = new ObjectRegistry(store, LAWS);
        List<UUID> made = new ArrayList<>();
        store.batch(true, () -> {
            for (int i = 0; i < 10_000; i++) {
                made.add(objects.add(rock(HERE, i)).id());
            }
        });
        assertEquals(10_000, objects.madeIn(HERE).size());
        assertFalse(files().isEmpty(), "nothing was written");
        store.batch(true, () -> made.forEach(objects::remove));
        assertEquals(List.of(), objects.madeIn(HERE));
        assertEquals(Set.of(), files());
        assertTrue(new ObjectRegistry(store(), LAWS).isEmpty());
    }

    private Set<String> files() throws IOException {
        try (var walk = Files.walk(dir)) {
            return walk.map(path -> path.getFileName().toString()).filter(name -> name.startsWith("s_"))
                    .collect(Collectors.toSet());
        }
    }
}
