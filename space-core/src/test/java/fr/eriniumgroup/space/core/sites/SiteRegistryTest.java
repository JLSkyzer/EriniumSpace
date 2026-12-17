package fr.eriniumgroup.space.core.sites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.stations.ParcelAllocator;
import fr.eriniumgroup.space.core.storage.RecordStore;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SiteRegistryTest {
    @TempDir
    Path dir;

    private static final Anchor ANCHOR = new Anchor(Id.parse("test:sun"),
            new OrbitElements(1000, 0, 0.1, 0.2, 0, 0.3, 600));

    private SiteRegistry open() throws IOException {
        RecordStore store = RecordStore.open(dir);
        return new SiteRegistry(store, new ParcelAllocator(store));
    }

    @Test
    void aSiteKeepsItsParcelAcrossRestarts() throws IOException {
        Site first = open().materialise("asteroid:test:belt#1", "Rock 1", ANCHOR, 10, 100);
        SiteRegistry reopened = open();
        assertEquals(first, reopened.get("asteroid:test:belt#1").orElseThrow());
        assertEquals(first, reopened.materialise("asteroid:test:belt#1", "other", ANCHOR, 50, 100));
        Site second = reopened.materialise("asteroid:test:belt#2", "Rock 2", ANCHOR, 10, 100);
        assertTrue(second.parcel() > first.parcel());
        assertEquals(second, reopened.atParcel(second.parcel()).orElseThrow());
    }

    @Test
    void onlyUntouchedSitesExpire() throws IOException {
        SiteRegistry sites = open();
        sites.materialise("a", "A", ANCHOR, 0, 100);
        sites.materialise("b", "B", ANCHOR, 0, 100);
        sites.keep("b");
        assertTrue(sites.expired(99).isEmpty());
        assertEquals("a", sites.expired(100).get(0).key());
        assertEquals(1, sites.expired(1e18).size());
        sites.forget("a");
        SiteRegistry reopened = open();
        assertFalse(reopened.get("a").isPresent());
        assertTrue(reopened.get("b").orElseThrow().permanent());
    }
}
