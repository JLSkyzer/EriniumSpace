package fr.eriniumgroup.space.core.simulation;

import fr.eriniumgroup.space.core.events.EventManager;
import fr.eriniumgroup.space.core.sites.SiteRegistry;
import fr.eriniumgroup.space.core.persistence.UniverseState;
import fr.eriniumgroup.space.core.sectors.SectorStore;
import fr.eriniumgroup.space.core.stations.ParcelAllocator;
import fr.eriniumgroup.space.core.stations.StationMirror;
import fr.eriniumgroup.space.core.stations.StationRegistry;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.StorageBackend;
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
import java.util.concurrent.Executor;

/**
 * L'état vivant d'un monde : horloge, secteurs, stockage. {@code directory} reçoit les sous-dossiers {@code data}
 * et {@code backups}. Hors {@link #backup}, à appeler depuis un seul fil.
 */
public final class SpaceSimulation {
    private static final Key CLOCK = new Key("universe", "state", "clock");
    private static final Key UNREADABLE_CLOCK = new Key("universe", "state", "clock.unreadable");
    /** Intervalle, en secondes réelles, entre deux passages du nettoyage. */
    private static final double SWEEP_EVERY = 60;

    /** Les secondes d'univers à ajouter au redémarrage. */
    @FunctionalInterface
    public interface CatchUp {
        double seconds(double stoppedRealSeconds, double rate);

        /** Le temps a passé comme si le serveur avait tourné. */
        CatchUp ELAPSED = (stopped, rate) -> stopped * rate;
        /** Le temps reprend où il en était. */
        CatchUp NONE = (stopped, rate) -> 0;
    }

    public record Settings(int sectorSize, double emptySectorGraceSeconds, int backupsKept, double maxRate,
            CatchUp catchUp, int eventHistory, int eventCatchUp) {

        public Settings(int sectorSize, double emptySectorGraceSeconds, int backupsKept) {
            this(sectorSize, emptySectorGraceSeconds, backupsKept, UniverseClock.MAX_RATE, CatchUp.ELAPSED,
                    EventManager.HISTORY, 20);
        }
    }

    private final Path directory;
    private final Settings settings;
    private final StorageBackend backend;
    private final CachedStore store;
    private final SectorStore sectors;
    private final StationRegistry stations;
    private final VesselRegistry vessels;
    private final SiteRegistry sites;
    private final ParcelAllocator parcels;
    private final EventManager events;
    private final StationMirror mirror;
    private final UniverseClock clock;
    private final List<String> problems = new ArrayList<>();
    private final List<String> writeFailures = new ArrayList<>();
    private double sinceSweep;

    private SpaceSimulation(Path directory, Settings settings, long nowMillis, StorageBackend backend,
            Executor writer) throws IOException {
        this.directory = directory;
        this.settings = settings;
        this.backend = backend;
        this.store = new CachedStore(backend, writer);
        store.onFailure(failure -> {
            synchronized (writeFailures) {
                writeFailures.add("a write failed and will be retried: " + failure.getMessage());
            }
        });
        this.sectors = new SectorStore(store, settings.sectorSize(), settings.emptySectorGraceSeconds());
        this.parcels = new ParcelAllocator(store);
        this.stations = new StationRegistry(store, parcels);
        this.vessels = new VesselRegistry(store, parcels);
        this.sites = new SiteRegistry(store, parcels);
        this.events = new EventManager(store, worldSeed(), settings.eventHistory(), settings.eventCatchUp());
        // Écrit depuis d'autres fils et volumineux : il va droit au support.
        this.mirror = new StationMirror(Records.direct(backend));
        this.clock = loadClock(nowMillis);
    }

    /** Sur des fichiers, les vidages faits par le fil appelant. */
    public static SpaceSimulation open(Path directory, Settings settings, long nowMillis) throws IOException {
        return open(directory, settings, nowMillis, RecordBackend.open(directory.resolve("data")), Runnable::run);
    }

    /**
     * @param backend le support des données
     * @param writer  où se font les vidages demandés par {@link #flushLater}
     */
    public static SpaceSimulation open(Path directory, Settings settings, long nowMillis, StorageBackend backend,
            Executor writer) throws IOException {
        return new SpaceSimulation(directory, settings, nowMillis, backend, writer);
    }

    /** Les données, pour les services du moteur et des mods. */
    public CachedStore store() {
        return store;
    }

    public void flushLater() {
        store.flushLater();
    }

    /** Comme {@link #save}, l'écriture faite par le fil d'écriture. */
    public void saveLater(long nowMillis) {
        putClock(nowMillis);
        store.flushLater();
    }

    /** La vitesse de l'heure, sauvegardée avec la prochaine écriture groupée. */
    public void setTimeRate(double rate, long nowMillis) {
        clock.setRate(rate);
        putClock(nowMillis);
    }

    /** Dernière écriture puis fermeture du support. */
    public void close() {
        try {
            store.flush();
        } finally {
            try {
                backend.close();
            } catch (Exception e) {
                throw new IllegalStateException("cannot close the space storage", e);
            }
        }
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
                double max = settings.maxRate();
                UniverseClock loaded = new UniverseClock(state.time(), Math.min(state.rate(), max), max);
                loaded.skip(stopped(Math.max(0, nowMillis - state.savedAtEpochMillis()) / 1000.0, loaded.rate()));
                return loaded;
            } catch (IllegalArgumentException e) {
                // Gardé sous un autre nom avant que la prochaine sauvegarde ne l'écrase.
                store.commit(new Transaction().put(UNREADABLE_CLOCK, saved.get()));
                problems.add("the saved universe clock is unreadable, restarting at zero: " + e.getMessage());
            }
        }
        return new UniverseClock(0, Math.min(1, settings.maxRate()), settings.maxRate());
    }

    /** Ce que la règle d'un mod ajoute ; si elle lève, on reprend où l'on en était. */
    private double stopped(double realSeconds, double rate) {
        try {
            return settings.catchUp().seconds(realSeconds, rate);
        } catch (RuntimeException e) {
            problems.add("the clock policy failed, time resumes where it stopped: " + e);
            return 0;
        }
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

    /** Les places du prototype dans la dimension spatiale. */
    public ParcelAllocator parcels() {
        return parcels;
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
        putClock(nowMillis);
        store.flush();
    }

    private void putClock(long nowMillis) {
        store.commit(new Transaction().put(CLOCK,
                new UniverseState(clock.time(), clock.rate(), nowMillis).encode()));
    }

    /** Vrai pour le support fourni ; les autres se sauvegardent par leurs propres moyens. */
    public boolean canBackup() {
        return backend instanceof RecordBackend;
    }

    /**
     * Copie datée des données ; les écritures attendent sa fin. Peut être appelée d'un autre fil.
     *
     * @throws UnsupportedOperationException si le support n'est pas celui des fichiers
     */
    public Path backup(long nowMillis) throws IOException {
        if (!(backend instanceof RecordBackend files)) {
            throw new UnsupportedOperationException("backups belong to the configured storage backend");
        }
        store.flush();
        return files.snapshot(directory.resolve("backups"), settings.backupsKept(), nowMillis);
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
        return new StationMirror(Records.direct(RecordBackend.open(directory.resolve("backups").resolve(backup))));
    }

    /** Relit tous les fichiers. */
    public List<String> verify() {
        store.flush();
        return backend instanceof RecordBackend files ? files.verify() : List.of();
    }

    public List<String> problems() {
        List<String> all = new ArrayList<>(problems);
        all.addAll(stations.problems());
        all.addAll(vessels.problems());
        all.addAll(sites.problems());
        all.addAll(events.problems());
        if (backend instanceof RecordBackend files) {
            all.addAll(files.problems());
        }
        synchronized (writeFailures) {
            all.addAll(writeFailures);
        }
        return all;
    }
}
