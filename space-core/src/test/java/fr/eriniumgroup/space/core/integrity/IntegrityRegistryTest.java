package fr.eriniumgroup.space.core.integrity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.integrity.IntegrityMath.Role;
import fr.eriniumgroup.space.core.integrity.IntegrityMath.Taker;
import fr.eriniumgroup.space.core.integrity.IntegrityRecord.Part;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.objects.ObjectRegistry;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IntegrityRegistryTest {
    private static final Ref SHIP = Ref.vessel(UUID.fromString("7f2c1b9e-3b1f-4c55-9d1a-6a2f4f1f9e01"));
    private static final Ref MOON = Ref.body(Id.parse("t:moon"));
    private static final double NEVER = Double.NEGATIVE_INFINITY;

    @TempDir
    Path dir;

    private CachedStore store() throws IOException {
        return new CachedStore(RecordBackend.open(dir), Runnable::run);
    }

    /** La sauvegarde relue par un serveur qui redémarre à cette heure. */
    private IntegrityRegistry reopened(CachedStore store, double now) throws IOException {
        store.flush();
        return new IntegrityRegistry(store(), now);
    }

    private static IntegrityRecord hull(double points) {
        return IntegrityRecord.INTACT.with("hull", new Part(points, 100, 0, 0, 10, 10));
    }

    /** Un bouclier de deux cents points, qui en reprend dix par seconde cinq secondes après un coup. */
    private static Part shield(double points, double since, double hitAt) {
        return new Part(points, 200, 10, 5, since, hitAt);
    }

    /** Le seul enregistrement de cette sauvegarde. */
    private static Key only(CachedStore store) {
        return store.shards("integrity").stream().flatMap(shard -> store.readShard("integrity", shard).keySet().stream()
                .map(id -> new Key("integrity", shard, id))).findFirst().orElseThrow();
    }

    @Test
    void anIntactThingStoresNothing() throws IOException {
        CachedStore store = store();
        IntegrityRegistry integrity = new IntegrityRegistry(store, 0);
        assertEquals(IntegrityRecord.INTACT, integrity.get(SHIP));
        integrity.put(SHIP, IntegrityRecord.INTACT);
        assertEquals(List.of(), store.shards("integrity"));

        integrity.put(SHIP, hull(40));
        integrity.put(MOON, hull(70));
        assertEquals(hull(40), reopened(store, 20).get(SHIP));
        assertEquals(hull(70), reopened(store, 20).get(MOON));
        // Réparée, elle ne laisse rien derrière elle.
        integrity.put(SHIP, IntegrityRecord.INTACT);
        integrity.remove(MOON);
        assertEquals(List.of(), store.shards("integrity"));
        assertEquals(IntegrityRecord.INTACT, reopened(store, 20).get(SHIP));
    }

    @Test
    void regenerationIsComputedFromTime() {
        Part broken = shield(0, 1000, 1000);
        assertEquals(0, IntegrityMath.points(broken, 1000));
        assertEquals(0, IntegrityMath.points(broken, 1005));
        assertEquals(50, IntegrityMath.points(broken, 1010));
        assertEquals(200, IntegrityMath.points(broken, 1025));
        assertEquals(200, IntegrityMath.points(broken, 1e12), "never more than its maximum");
        assertEquals(0, IntegrityMath.points(new Part(0, 200, 0, 5, 1000, 1000), 1e12), "no speed: it stays as it is");
        // Réparé de 20 pendant l'attente : il attend toujours la fin du même délai.
        assertEquals(20, IntegrityMath.points(shield(20, 1003, 1000), 1005));
        assertEquals(30, IntegrityMath.points(shield(20, 1003, 1000), 1006));
        // Réglé sans coup : aucun délai.
        assertEquals(30, IntegrityMath.points(shield(20, 1003, NEVER), 1004));
    }

    @Test
    void aClockSetBackNeverHurts() throws IOException {
        Part part = shield(40, 1000, 1000);
        assertEquals(40, IntegrityMath.points(part, 3), "before it was written");

        CachedStore store = store();
        IntegrityRegistry integrity = new IntegrityRegistry(store, 1000);
        integrity.put(SHIP, IntegrityRecord.INTACT.with("shield", part));
        integrity.put(MOON, IntegrityRecord.INTACT.with("hull", shield(40, 1000, NEVER)));
        // À 1008, il a repris 30 points ; l'heure recule de 900 secondes.
        integrity.shift(-900);
        Part later = integrity.get(SHIP).parts().get("shield");
        assertEquals(70, IntegrityMath.points(later, 108), "what came back is neither lost nor given again");
        assertEquals(80, IntegrityMath.points(later, 109));
        assertEquals(NEVER, integrity.get(MOON).parts().get("hull").hitAt());
        assertEquals(later, reopened(store, 108).get(SHIP).parts().get("shield"));

        // Écrit par une heure que la sauvegarde n'a pas gardée : il repart de maintenant au lieu d'attendre.
        Part ahead = reopened(store, 50).get(SHIP).parts().get("shield");
        assertEquals(40, IntegrityMath.points(ahead, 50));
        assertEquals(50, IntegrityMath.points(ahead, 56));
    }

    private static Map<String, Double> taken(Object... entries) {
        Map<String, Double> map = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) {
            map.put((String) entries[i], ((Number) entries[i + 1]).doubleValue());
        }
        return map;
    }

    @Test
    void absorbersTakeFirst() {
        List<Taker> ship = List.of(new Taker("hull", 100, Role.PLAIN), new Taker("shield", 30, Role.FIRST),
                new Taker("engine", 20, Role.PLAIN), new Taker("plating", 10, Role.FIRST));
        assertEquals(taken("shield", 25), IntegrityMath.spread(ship, 25, null));
        assertEquals(taken("shield", 30, "plating", 10, "hull", 5), IntegrityMath.spread(ship, 45, null));
        assertEquals(taken("shield", 30, "plating", 10, "engine", 5), IntegrityMath.spread(ship, 45, "engine"));
        // Ce qui dépasse un composant visé est perdu ; sans rien viser, le suivant le prend.
        assertEquals(taken("shield", 30, "plating", 10, "engine", 20), IntegrityMath.spread(ship, 1000, "engine"));
        assertEquals(taken("shield", 30, "plating", 10, "hull", 100, "engine", 20),
                IntegrityMath.spread(ship, 1000, null));
        assertEquals(taken("shield", 30, "plating", 5), IntegrityMath.spread(ship, 35, "shield"));

        // Vidé, celui qui absorbe est quand même atteint : il n'a rien pris, mais son attente recommence.
        List<Taker> spent = List.of(new Taker("shield", 0, Role.FIRST), new Taker("hull", 0, Role.PLAIN),
                new Taker("engine", 20, Role.PLAIN));
        assertEquals(taken("shield", 0, "engine", 5), IntegrityMath.spread(spent, 5, null));
        assertEquals(taken("shield", 0, "hull", 0), IntegrityMath.spread(spent, 5, "hull"));

        // Fait pour une autre sorte de dégât, il laisse passer celle-ci, sauf si c'est lui qu'on vise.
        List<Taker> other = List.of(new Taker("shield", 30, Role.ASIDE), new Taker("hull", 100, Role.PLAIN));
        assertEquals(taken("hull", 45), IntegrityMath.spread(other, 45, null));
        assertEquals(taken("shield", 30), IntegrityMath.spread(other, 45, "shield"));
        assertEquals(taken(), IntegrityMath.spread(other, 0, null));
    }

    /** Ce qu'a ce composant à l'instant où son plan change, et {@code later} secondes après. */
    private static List<Double> changed(Part written, double max, double speed, double delay, double time, double later) {
        Part now = IntegrityMath.follow(written, max, speed, delay, time);
        return List.of(IntegrityMath.points(now, time), IntegrityMath.points(now, time + later));
    }

    @Test
    void aNewMaximumKeepsTheShareItHasNow() {
        Part half = new Part(50, 100, 0, 0, 10, 10);
        assertEquals(List.of(100.0, 100.0), changed(half, 200, 0, 0, 20, 10));
        assertEquals(List.of(5.0, 5.0), changed(half, 10, 0, 0, 20, 10));
        assertEquals(List.of(0.0, 0.0), changed(new Part(0, 100, 0, 0, 10, 10), 200, 0, 0, 20, 10), "broken stays broken");
        assertEquals(List.of(0.3, 1.3), changed(new Part(0.3, 7, 0, 0, 10, 10), 7, 1, 0, 20, 1), "the same maximum: exact");
        // Ce qu'il avait déjà repris compte dans sa part : revenu entier, il le reste.
        assertEquals(List.of(1000.0, 1000.0), changed(shield(0, 0, 0), 1000, 10, 5, 25, 10), "full again, then bigger");
        assertEquals(List.of(500.0, 510.0), changed(shield(0, 0, 0), 1000, 10, 5, 15, 1), "half way, then bigger");
        assertEquals(List.of(10.0, 11.0), changed(shield(0, 0, 0), 20, 1, 5, 15, 1), "half way, then smaller and slower");
    }

    /** La recharge qui s'arrête, qui commence ou qui change ne refait pas le passé. */
    @Test
    void aNewRechargeStartsNow() {
        Part shield = shield(0, 0, 0);
        assertEquals(List.of(200.0, 200.0), changed(shield, 200, 0, 0, 60, 1000), "full, then without any recharge");
        assertEquals(List.of(50.0, 50.0), changed(shield, 200, 0, 0, 10, 1000), "stopped on the way");
        Part hull = new Part(10, 500, 0, 0, 0, 0);
        assertEquals(List.of(10.0, 15.0), changed(hull, 500, 1, 0, 1000, 5), "hurt, and much later in a workshop");
        // Une attente plus longue compte encore depuis le coup.
        assertEquals(List.of(10.0, 10.0), changed(shield, 200, 10, 20, 6, 14), "it waits longer");
        assertEquals(List.of(10.0, 20.0), changed(shield, 200, 10, 20, 6, 15), "then goes on");
        assertEquals(List.of(0.0, 10.0), changed(shield, 200, 10, 0, 3, 1), "it waits no more");
        assertSame(shield, IntegrityMath.follow(shield, 200, 10, 5, 60), "nothing changed: nothing to write");
    }

    @Test
    void aVanishedComponentIsKept() throws IOException {
        CachedStore store = store();
        IntegrityRecord both = hull(40).with("antenna of a mod that is gone", new Part(3, 10, 0.5, 2, 10, NEVER));
        new IntegrityRegistry(store, 10).put(SHIP, both);
        IntegrityRegistry again = reopened(store, 20);
        assertEquals(both, again.get(SHIP));
        // Ce qui reste est réparé : ce qu'on ne connaît pas ne part pas avec.
        again.put(SHIP, again.get(SHIP).without((name, part) -> name.equals("hull")));
        assertEquals(List.of("antenna of a mod that is gone"),
                List.copyOf(again.get(SHIP).parts().keySet()));
    }

    @Test
    void aNewerFormatIsKept() throws IOException {
        CachedStore store = store();
        new IntegrityRegistry(store, 10).put(SHIP, hull(40));
        Key key = only(store);
        byte[] newer = Wire.bytes(out -> Wire.data(out, new Blob(7, new byte[] {1, 2, 3})));
        store.commit(new Transaction().put(key, newer));
        IntegrityRegistry registry = reopened(store, 20);
        assertEquals(1, registry.problems().size());
        assertTrue(registry.problems().get(0).text().contains("newer"), registry.problems().get(0).text());
        assertTrue(registry.unknown(SHIP));
        assertFalse(registry.unknown(MOON));
        assertThrows(IllegalStateException.class, () -> registry.put(SHIP, hull(10)));
        registry.shift(-5);
        assertArrayEquals(newer, store.get(key).orElseThrow());

        // Abîmé : laissé aussi, et dit.
        byte[] broken = Wire.bytes(out -> Wire.data(out, new Blob(1, new byte[] {0, 0, 0, 9})));
        store.commit(new Transaction().put(key, broken));
        IntegrityRegistry damaged = new IntegrityRegistry(store, 20);
        assertEquals(1, damaged.problems().size());
        assertArrayEquals(broken, store.get(key).orElseThrow());
        // Seuls le retrait de la chose ou la demande expresse d'un mod ou d'un opérateur l'effacent.
        damaged.remove(SHIP);
        assertFalse(damaged.unknown(SHIP));
        assertEquals(List.of(), damaged.problems());
        assertEquals(List.of(), store.shards("integrity"));
    }

    @Test
    void aRolledBackHitIsForgotten() throws IOException {
        CachedStore store = store();
        IntegrityRegistry integrity = new IntegrityRegistry(store, 10);
        integrity.put(SHIP, hull(40));
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            integrity.put(SHIP, hull(5));
            integrity.put(MOON, hull(1));
            integrity.shift(-3);
            integrity.remove(SHIP);
            throw new IllegalStateException("a hit that breaks");
        }));
        assertEquals(hull(40), integrity.get(SHIP));
        assertEquals(IntegrityRecord.INTACT, integrity.get(MOON));
        IntegrityRegistry again = reopened(store, 10);
        assertEquals(hull(40), again.get(SHIP));
        assertEquals(IntegrityRecord.INTACT, again.get(MOON));
    }

    /**
     * Le retrait de la chose, ses débris et la fin de sa fiche dans un seul lot, coupé n'importe où : tout y est, ou rien.
     */
    @ParameterizedTest
    @ValueSource(strings = {"never written", "journal", "shard:0", "shard:1", "shard:2", "cleanup"})
    void aCutDestructionIsAllOrNothing(String step) throws IOException {
        UUID rock = UUID.randomUUID();
        CachedStore before = store();
        before.batch(true, () -> {
            new ObjectRegistry(before, law -> 0).add(object(rock));
            new IntegrityRegistry(before, 0).put(Ref.object(rock), hull(0));
        });
        CachedStore cut = new CachedStore(RecordBackend.open(dir, at -> {
            if (at.equals(step)) {
                throw new IOException("power cut at " + at);
            }
        }), Runnable::run);
        ObjectRegistry objects = new ObjectRegistry(cut, law -> 0);
        IntegrityRegistry integrity = new IntegrityRegistry(cut, 0);
        cut.batch(false, () -> {
            objects.remove(rock);
            integrity.remove(Ref.object(rock));
            for (int i = 0; i < 20; i++) {
                objects.add(object(UUID.randomUUID()));
            }
        });
        if (!step.equals("never written")) {
            assertThrows(UncheckedIOException.class, cut::flush);
        }

        CachedStore after = store();
        ObjectRegistry found = new ObjectRegistry(after, law -> 0);
        boolean there = found.get(rock).isPresent();
        assertEquals(step.equals("never written"), there, "once in the journal, all of it is done");
        assertEquals(there ? 1 : 20, found.all().size(), "the thing or its debris, never both nor neither");
        assertEquals(there ? hull(0) : IntegrityRecord.INTACT, new IntegrityRegistry(after, 10).get(Ref.object(rock)));
    }

    private static FreeObject object(UUID id) {
        return new FreeObject(id, Id.parse("t:rock"), new Anchor(MOON, Motion.fixed(1, 2, 3)), null, Blob.EMPTY,
                Double.POSITIVE_INFINITY, null);
    }
}
