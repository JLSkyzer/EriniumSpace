package fr.eriniumgroup.space.core.simulation;

import fr.eriniumgroup.space.core.events.EventManager;
import fr.eriniumgroup.space.core.sites.SiteRegistry;
import fr.eriniumgroup.space.core.persistence.UniverseState;
import fr.eriniumgroup.space.core.sectors.SectorStore;
import fr.eriniumgroup.space.core.stations.ParcelAllocator;
import fr.eriniumgroup.space.core.stations.StationMirror;
import fr.eriniumgroup.space.core.stations.StationRegistry;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.core.legacy.vessels.VesselRegistry;
import java.nio.ByteBuffer;
import java.util.concurrent.ThreadLocalRandom;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * L'état vivant d'un monde : horloge, secteurs, stockage. {@code directory} reçoit les sous-dossiers {@code data}
 * et {@code backups}. Hors {@link #backup}, à appeler depuis un seul fil.
 */
public final class SpaceSimulation {
    private static final Key CLOCK = new Key("universe", "state", "clock");
    private static final Key UNREADABLE_CLOCK = new Key("universe", "state", "clock.unreadable");
    /** Intervalle, en secondes réelles, entre deux passages du nettoyage. */
    private static final double SWEEP_EVERY = 60;

    public record Settings(int sectorSize, double emptySectorGraceSeconds, int backupsKept) {
    }

    private final Path directory;
    private final Settings settings;
    private final RecordStore store;
    private final SectorStore sectors;
    private final StationRegistry stations;
    private final VesselRegistry vessels;
    private final SiteRegistry sites;
    private final EventManager events;
    private final StationMirror mirror;
    private final UniverseClock clock;
    private final List<String> problems = new ArrayList<>();
    private double sinceSweep;

    private SpaceSimulation(Path directory, Settings settings, long nowMillis) throws IOException {
        this.directory = directory;
        this.settings = settings;
        this.store = RecordStore.open(directory.resolve("data"));
        this.sectors = new SectorStore(store, settings.sectorSize(), settings.emptySectorGraceSeconds());
        ParcelAllocator parcels = new ParcelAllocator(store);
        this.stations = new StationRegistry(store, parcels);
        this.vessels = new VesselRegistry(store, parcels);
        this.sites = new SiteRegistry(store, parcels);
        this.events = new EventManager(store, worldSeed());
        this.mirror = new StationMirror(store);
        this.clock = loadClock(nowMillis);
    }

    public static SpaceSimulation open(Path directory, Settings settings, long nowMillis) throws IOException {
        return new SpaceSimulation(directory, settings, nowMillis);
    }

    /** Propre à ce monde : deux mondes n'ont pas les mêmes événements. */
    private long worldSeed() {
        Key key = new Key("meta", "world", "seed");
        Optional<byte[]> saved = store.get(key);
        if (saved.isPresent() && saved.get().length == Long.BYTES) {
            return ByteBuffer.wrap(saved.get()).getLong();
        }
        long seed = ThreadLocalRandom.current().nextLong();
        store.commit(new Transaction().put(key, ByteBuffer.allocate(Long.BYTES).putLong(seed).array()));
        return seed;
    }

    private UniverseClock loadClock(long nowMillis) {
        Optional<byte[]> saved = store.get(CLOCK);
        if (saved.isPresent()) {
            try {
                UniverseState state = UniverseState.decode(saved.get());
                UniverseClock loaded = new UniverseClock(state.time(), state.rate());
                loaded.catchUp(state.savedAtEpochMillis(), nowMillis);
                return loaded;
            } catch (IllegalArgumentException e) {
                // Gardé sous un autre nom avant que la prochaine sauvegarde ne l'écrase.
                store.commit(new Transaction().put(UNREADABLE_CLOCK, saved.get()));
                problems.add("the saved universe clock is unreadable, restarting at zero: " + e.getMessage());
            }
        }
        return new UniverseClock(0, 1);
    }

    public UniverseClock clock() {
        return clock;
    }

    public SectorStore sectors() {
        return sectors;
    }

    public StationRegistry stations() {
        return stations;
    }

    public VesselRegistry vessels() {
        return vessels;
    }

    public SiteRegistry sites() {
        return sites;
    }

    public EventManager events() {
        return events;
    }

    /** Seul objet de la simulation utilisable d'un autre fil. */
    public StationMirror mirror() {
        return mirror;
    }

    public void tick(double realSeconds) {
        clock.advance(realSeconds);
        sinceSweep += realSeconds;
        if (sinceSweep >= SWEEP_EVERY) {
            sinceSweep = 0;
            sectors.sweep(clock.time());
        }
    }

    public void save(long nowMillis) {
        store.commit(new Transaction().put(CLOCK,
                new UniverseState(clock.time(), clock.rate(), nowMillis).encode()));
    }

    /** Copie datée des données ; les écritures attendent sa fin. Peut être appelée d'un autre fil. */
    public Path backup(long nowMillis) throws IOException {
        return store.snapshot(directory.resolve("backups"), settings.backupsKept(), nowMillis);
    }

    /** Les sauvegardes disponibles, la plus récente d'abord. */
    public List<String> backups() {
        Path folder = directory.resolve("backups");
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (var entries = Files.list(folder)) {
            return entries.map(path -> path.getFileName().toString()).filter(name -> name.startsWith("snapshot-"))
                    .sorted(Comparator.reverseOrder()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Le miroir des stations tel qu'il était dans une sauvegarde. */
    public StationMirror mirrorOf(String backup) throws IOException {
        if (!backups().contains(backup)) {
            throw new IllegalArgumentException("No backup named " + backup);
        }
        return new StationMirror(RecordStore.open(directory.resolve("backups").resolve(backup)));
    }

    /** Relit tous les fichiers. */
    public List<String> verify() {
        return store.verify();
    }

    public List<String> problems() {
        List<String> all = new ArrayList<>(problems);
        all.addAll(stations.problems());
        all.addAll(vessels.problems());
        all.addAll(sites.problems());
        all.addAll(events.problems());
        all.addAll(store.problems());
        return all;
    }
}
