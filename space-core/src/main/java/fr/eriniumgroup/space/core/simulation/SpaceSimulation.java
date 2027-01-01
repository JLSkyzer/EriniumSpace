package fr.eriniumgroup.space.core.simulation;

import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Throttle;
import fr.eriniumgroup.space.core.persistence.UniverseState;
import fr.eriniumgroup.space.core.mirror.BlockMirror;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.CommitHook;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.StorageBackend;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.time.UniverseClock;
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
import java.util.OptionalLong;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

/**
 * L'état vivant d'un monde : horloge, secteurs, stockage. {@code directory} reçoit les sous-dossiers {@code data}
 * et {@code backups}. Hors {@link #backup}, à appeler depuis un seul fil.
 */
public final class SpaceSimulation {
    private static final Key CLOCK = new Key("universe", "state", "clock");
    private static final Key UNREADABLE_CLOCK = new Key("universe", "state", "clock.unreadable");

    /** Les secondes d'univers à ajouter au redémarrage. */
    @FunctionalInterface
    public interface CatchUp {
        double seconds(double stoppedRealSeconds, double rate);

        /** Le temps a passé comme si le serveur avait tourné. */
        CatchUp ELAPSED = (stopped, rate) -> stopped * rate;
        /** Le temps reprend où il en était. */
        CatchUp NONE = (stopped, rate) -> 0;
    }

    public record Settings(int backupsKept, double maxRate, CatchUp catchUp) {

        public Settings(int backupsKept) {
            this(backupsKept, UniverseClock.MAX_RATE, CatchUp.ELAPSED);
        }
    }

    private final Path directory;
    private final Settings settings;
    private final StorageBackend backend;
    private final CachedStore store;
    private final BlockMirror mirror;
    private final UniverseClock clock;
    private final List<Notice> problems = new ArrayList<>();
    /** Un support en panne échoue à chaque vidage : seuls le compte et le dernier échec sont gardés. */
    private final Object failures = new Object();
    private long failed;
    private String lastFailure;
    private final Throttle failureLog = new Throttle(60_000);
    private volatile ObjLongConsumer<RuntimeException> onWriteFailure = (failure, count) -> {
    };
    private volatile Consumer<Notice> onProblem = problem -> {
    };

    private SpaceSimulation(Path directory, Settings settings, long nowMillis, StorageBackend backend,
            Executor writer) throws IOException {
        this.directory = directory;
        this.settings = settings;
        this.backend = backend;
        this.store = new CachedStore(backend, writer);
        store.onFailure(this::writeFailed);
        // Écrit depuis d'autres fils et volumineux : il va droit au support.
        this.mirror = new BlockMirror(Records.direct(backend));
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

    private void writeFailed(RuntimeException failure) {
        long count;
        synchronized (failures) {
            count = ++failed;
            lastFailure = String.valueOf(failure.getMessage());
        }
        if (failureLog.pass(System.nanoTime() / 1_000_000)) {
            onWriteFailure.accept(failure, count);
        }
    }

    /**
     * À qui dire qu'une écriture a échoué, avec le nombre d'échecs depuis l'ouverture : une fois par minute au plus.
     * Appelé du fil qui écrit.
     */
    public void onWriteFailure(ObjLongConsumer<RuntimeException> listener) {
        onWriteFailure = listener;
    }

    /**
     * À qui dire ce qui se trouve abîmé dans les données, chaque chose une fois : aussitôt ce que l'ouverture a trouvé, puis
     * le reste au fil des lectures, du fil qui lit. Un support fourni par un mod dit les siens comme il veut.
     */
    public void onProblem(Consumer<Notice> listener) {
        onProblem = listener;
        problems.forEach(listener);
        if (backend instanceof RecordBackend files) {
            files.onProblem(listener);
        }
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

    /** L'heure posée, sauvegardée avec la prochaine écriture groupée. */
    public void setTime(double time, long nowMillis) {
        double before = clock.time();
        store.onRollback(() -> clock.setTime(before));
        clock.setTime(time);
        putClock(nowMillis);
    }

    /** La vitesse de l'heure, sauvegardée avec la prochaine écriture groupée. */
    public void setTimeRate(double rate, long nowMillis) {
        double before = clock.rate();
        store.onRollback(() -> clock.setRate(before));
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
    public long worldSeed() {
        return worldSeed(OptionalLong.empty());
    }

    /**
     * Comme {@link #worldSeed()}, avec la graine voulue pour un monde qui n'en a pas encore : elle n'est prise qu'à la
     * création, une graine déjà écrite ne change plus (les astres engendrés en dépendent).
     *
     * @param wanted la graine à écrire si le monde n'en a pas, sinon une graine au hasard
     */
    public long worldSeed(OptionalLong wanted) {
        Key key = new Key("meta", "world", "seed");
        Optional<byte[]> saved = store.get(key);
        if (saved.isPresent() && saved.get().length == Long.BYTES) {
            return ByteBuffer.wrap(saved.get()).getLong();
        }
        long seed = wanted.orElseGet(() -> ThreadLocalRandom.current().nextLong());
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
                problems.add(Notice.of("data.clock", "the saved universe clock is unreadable, restarting at zero: %1$s",
                        e.getMessage()));
            }
        }
        return new UniverseClock(0, Math.min(1, settings.maxRate()), settings.maxRate());
    }

    /** Ce que la règle d'un mod ajoute ; si elle lève, on reprend où l'on en était. */
    private double stopped(double realSeconds, double rate) {
        try {
            return settings.catchUp().seconds(realSeconds, rate);
        } catch (RuntimeException e) {
            problems.add(Notice.of("data.clock_policy", "the clock policy failed, time resumes where it stopped: %1$s",
                    e));
            return 0;
        }
    }

    public UniverseClock clock() {
        return clock;
    }

    /** Seul objet de la simulation utilisable d'un autre fil. */
    public BlockMirror mirror() {
        return mirror;
    }

    public void tick(double realSeconds) {
        clock.advance(realSeconds);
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

    /** Le miroir des régions tel qu'il était dans une sauvegarde. */
    public BlockMirror mirrorOf(String backup) throws IOException {
        if (!backups().contains(backup)) {
            throw new IllegalArgumentException("No backup named " + backup);
        }
        RecordBackend files = RecordBackend.open(directory.resolve("backups").resolve(backup), CommitHook.NONE,
                problem -> onProblem.accept(Notice.of("data.backup", "backup %1$s: %2$s", backup, problem)));
        return new BlockMirror(Records.direct(files));
    }

    /**
     * Écrit ce qui attend puis relit tous les fichiers ; un support qui refuse est rendu comme un problème.
     *
     * @return ce qui a été trouvé depuis l'ouverture, et chaque fichier abîmé tant que personne ne l'a retiré
     */
    public List<Notice> verify() {
        List<Notice> found = new ArrayList<>(problems);
        try {
            store.flush();
        } catch (RuntimeException e) {
            writeFailed(e);
            found.add(Notice.of("data.pending_writes", "the pending writes cannot reach the disk: %1$s",
                    e.getMessage()));
        }
        if (backend instanceof RecordBackend files) {
            found.addAll(files.verify());
        }
        return found;
    }

    public List<Notice> problems() {
        List<Notice> all = new ArrayList<>(problems);
        if (backend instanceof RecordBackend files) {
            all.addAll(files.problems());
        }
        writeFailures().ifPresent(all::add);
        return all;
    }

    /**
     * Combien de fichiers abîmés ont été mis de côté et attendent que quelqu'un les retire ; un support fourni par un mod
     * garde les siens pour lui.
     */
    public int damagedFiles() {
        return backend instanceof RecordBackend files ? files.damaged() : 0;
    }

    /** Ce que les écritures ratées depuis l'ouverture ont à dire, s'il y en a eu. */
    public Optional<Notice> writeFailures() {
        synchronized (failures) {
            return failed == 0 ? Optional.empty()
                    : Optional.of(Notice.of("data.write_failures",
                            "%1$s write(s) failed since the start, the data is retried; the last: %2$s", failed,
                            lastFailure));
        }
    }
}
