package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Rows;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.ToIntFunction;

/**
 * Les événements datés et leur sauvegarde. Les occurrences spontanées arrivent sans joueur, et aussi pour le temps
 * passé serveur éteint, dans la limite fixée. Un fil à la fois ; un auditeur peut rappeler le registre.
 *
 * <p>Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé, ignoré et laissé tel quel.
 */
public final class EventRegistry {
    private static final String TABLE = "events";
    private static final String CURSORS = "event_cursors";
    private static final int FORMAT = 3;
    /** Sans rang d'enchaînement ni dates réelles. */
    private static final int FIRST_DATED = 2;

    /** Ce qu'un type prépare pour une occurrence. */
    public record Prepared(Anchor anchor, Blob data) {
    }

    /** Un type d'événement qui peut se déclencher seul. */
    public interface Source {
        Id type();

        /** Secondes d'univers entre deux occurrences ; zéro ou moins : aucune. */
        double interval();

        double duration();

        /**
         * @param random  ne dépend que du monde, du type, de la période et du rang : le rattrapage donne le même
         *                résultat qu'en direct
         * @param catchUp l'occurrence commence avant que le moteur ne tourne
         * @return vide pour sauter cette occurrence
         */
        Optional<Prepared> prepare(double start, Random random, boolean catchUp);

        /** Occurrences reconstituées au retour d'une absence pour ce type ; zéro ou moins : la limite du registre. */
        default int caughtUp() {
            return 0;
        }
    }

    /** Pourquoi un événement en cours s'est terminé. */
    public enum EndReason {
        EXPIRED, STOPPED, CONDITION, ERROR
    }

    /** Qui est prévenu. */
    public interface Listener {
        /** {@return {@code false} pour que cet événement n'ait pas lieu : il est oublié} */
        boolean starting(SpaceEventImpl event);

        void ended(SpaceEventImpl event);

        default void ended(SpaceEventImpl event, EndReason reason) {
            ended(event);
        }
    }

    private final Records store;
    private final long worldSeed;
    private final int historyKept;
    private final int caughtUp;
    private final ToIntFunction<Id> lawVersion;
    private final LongSupplier millis;
    /** Par type, l'heure d'univers de la dernière fin : l'historique, borné, l'oublie. */
    private final Rows<Double> lastEnds;
    private final Map<UUID, SpaceEventImpl> events = new LinkedHashMap<>();
    private final List<Notice> problems = new ArrayList<>();
    private int unreadable;

    /**
     * @param historyKept combien d'événements terminés on garde
     * @param caughtUp    au retour d'une longue absence, combien d'occurrences on reconstitue par type, celle du
     *                    moment comprise ; au moins une
     * @param lawVersion  la version actuelle d'une loi de mouvement, négative si elle est inconnue
     */
    public EventRegistry(Records store, long worldSeed, int historyKept, int caughtUp, ToIntFunction<Id> lawVersion) {
        this(store, worldSeed, historyKept, caughtUp, lawVersion, System::currentTimeMillis);
    }

    /** @param millis la date réelle, en millisecondes depuis 1970 */
    public EventRegistry(Records store, long worldSeed, int historyKept, int caughtUp, ToIntFunction<Id> lawVersion,
            LongSupplier millis) {
        this.millis = Objects.requireNonNull(millis, "millis");
        this.lastEnds = new Rows<>(store, "event_last", 1, new Rows.Codec<>() {
            @Override
            public void write(DataOutputStream out, Double time) throws IOException {
                out.writeDouble(time);
            }

            @Override
            public Double read(String key, DataInputStream in) throws IOException {
                return in.readDouble();
            }
        });
        this.problems.addAll(lastEnds.problems());
        this.store = store;
        this.worldSeed = worldSeed;
        this.historyKept = Math.max(0, historyKept);
        this.caughtUp = Math.max(1, caughtUp);
        this.lawVersion = Objects.requireNonNull(lawVersion, "lawVersion");
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    SpaceEventImpl event = Wire.read(bytes, in -> decode(UUID.fromString(id), in));
                    events.put(event.id(), event);
                } catch (IOException | RuntimeException e) {
                    unreadable++;
                    problems.add(Notice.of("data.event", "event %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
    }

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return unreadable;
    }

    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    /** {@return l'heure d'univers de la dernière fin d'un événement de ce type} */
    public OptionalDouble lastEnd(Id type) {
        Optional<Double> last = lastEnds.get(type.toString());
        return last.isPresent() ? OptionalDouble.of(last.get()) : OptionalDouble.empty();
    }

    public Optional<SpaceEventImpl> get(UUID id) {
        return Optional.ofNullable(events.get(id));
    }

    public List<SpaceEventImpl> active() {
        return in(SpaceEventImpl.State.ACTIVE, Comparator.comparingDouble(SpaceEventImpl::start));
    }

    public List<SpaceEventImpl> scheduled() {
        return in(SpaceEventImpl.State.SCHEDULED, Comparator.comparingDouble(SpaceEventImpl::start));
    }

    /** Les événements terminés, du plus récent au plus ancien. */
    public List<SpaceEventImpl> history() {
        return in(SpaceEventImpl.State.ENDED, Comparator.comparingDouble(SpaceEventImpl::end).reversed());
    }

    private List<SpaceEventImpl> in(SpaceEventImpl.State state, Comparator<SpaceEventImpl> order) {
        return events.values().stream().filter(event -> event.state() == state).sorted(order).toList();
    }

    /**
     * Crée les occurrences dues puis fait commencer et finir ce dont l'heure est venue.
     *
     * @param liveSince l'heure d'univers depuis laquelle le moteur tourne : ce qui s'est terminé avant entre dans
     *                  l'historique sans que personne soit prévenu
     */
    public void advance(Collection<? extends Source> sources, double now, double liveSince, Listener listener) {
        sources.forEach(source -> occur(source, now, liveSince));
        List<SpaceEventImpl> pending = events.values().stream()
                .filter(event -> event.state() != SpaceEventImpl.State.ENDED)
                .sorted(Comparator.comparingDouble(SpaceEventImpl::start)).toList();
        pending.forEach(event -> settle(event.id(), now, liveSince, listener));
        trimHistory();
    }

    /**
     * Ajoute un événement demandé ; s'il a déjà commencé, l'auditeur est prévenu tout de suite.
     *
     * @return vide si l'auditeur l'a refusé, ou retiré pendant qu'on l'en prévenait
     */
    public Optional<SpaceEventImpl> add(SpaceEventImpl event, double now, Listener listener) {
        if (events.containsKey(event.id())) {
            throw new IllegalArgumentException("event " + event.id() + " already exists");
        }
        put(event.withState(SpaceEventImpl.State.SCHEDULED));
        settle(event.id(), now, Double.NEGATIVE_INFINITY, listener);
        Optional<SpaceEventImpl> added = get(event.id());
        trimHistory();
        return added;
    }

    /** {@return vrai si un événement en cours ou programmé a été arrêté} Un programmé disparaît sans bruit. */
    public boolean end(UUID id, double now, Listener listener) {
        return end(id, now, listener, EndReason.STOPPED);
    }

    /** Comme {@link #end(UUID, double, Listener)}, en disant pourquoi à l'auditeur. */
    public boolean end(UUID id, double now, Listener listener, EndReason reason) {
        SpaceEventImpl event = events.get(id);
        if (event == null || event.state() == SpaceEventImpl.State.ENDED) {
            return false;
        }
        if (event.state() == SpaceEventImpl.State.SCHEDULED) {
            remove(id);
        } else {
            finish(event.endedAt(Math.max(event.start(), Math.min(now, event.end()))), listener, reason);
            trimHistory();
        }
        return true;
    }

    /** @throws IllegalArgumentException s'il n'est ni en cours ni programmé */
    public SpaceEventImpl setData(UUID id, Blob data) {
        SpaceEventImpl event = events.get(id);
        if (event == null || event.state() == SpaceEventImpl.State.ENDED) {
            throw new IllegalArgumentException("no active or scheduled event " + id);
        }
        return put(event.withData(data));
    }

    /** @throws IllegalArgumentException s'il n'est ni en cours ni programmé, ou si la fin précède le début */
    public SpaceEventImpl setEnd(UUID id, double end) {
        SpaceEventImpl event = events.get(id);
        if (event == null || event.state() == SpaceEventImpl.State.ENDED) {
            throw new IllegalArgumentException("no active or scheduled event " + id);
        }
        return put(event.withEnd(end));
    }

    /** Récrit un événement connu : conversion de ses données au chargement. */
    public SpaceEventImpl update(SpaceEventImpl event) {
        if (!events.containsKey(event.id())) {
            throw new IllegalArgumentException("no event " + event.id());
        }
        return put(event);
    }

    public Collection<SpaceEventImpl> all() {
        return List.copyOf(events.values());
    }

    private void occur(Source source, double now, double liveSince) {
        Key cursor = new Key(CURSORS, "all", source.type().toString());
        double interval = source.interval();
        Optional<byte[]> saved = store.get(cursor);
        if (!(interval > 0) || interval == Double.POSITIVE_INFINITY) {
            // Un type arrêté repartira de l'heure où on le relance, sans rattraper.
            if (saved.isPresent()) {
                store.commit(new Transaction().remove(cursor));
            }
            return;
        }
        long due = (long) Math.floor(now / interval);
        ByteBuffer read = saved.filter(bytes -> bytes.length == 2 * Long.BYTES).map(ByteBuffer::wrap).orElse(null);
        // Une autre période donne d'autres rangs : on repart du rang courant.
        long last = read != null && read.getDouble() == interval ? Math.min(read.getLong(), due) : due;
        int kept = source.caughtUp() > 0 ? source.caughtUp() : caughtUp;
        for (long rank = Math.max(last + 1, due - kept + 1); rank <= due; rank++) {
            create(source, interval, rank, liveSince);
        }
        byte[] next = ByteBuffer.allocate(2 * Long.BYTES).putDouble(interval).putLong(due).array();
        if (saved.map(bytes -> !java.util.Arrays.equals(bytes, next)).orElse(true)) {
            store.commit(new Transaction().put(cursor, next));
        }
    }

    private void create(Source source, double interval, long rank, double liveSince) {
        UUID id = UUID.nameUUIDFromBytes((worldSeed + "/" + source.type() + "/" + interval + "/" + rank)
                .getBytes(StandardCharsets.UTF_8));
        double start = rank * interval;
        double duration = source.duration();
        if (events.containsKey(id) || !(duration >= 0)) {
            return;
        }
        Random random = new Random(id.getMostSignificantBits() ^ id.getLeastSignificantBits());
        source.prepare(start, random, start < liveSince)
                .ifPresent(prepared -> put(new SpaceEventImpl(id, source.type(), start, start + duration,
                        prepared.anchor(), prepared.data(), SpaceEventImpl.State.SCHEDULED)));
    }

    /** Fait passer un événement aux états que l'heure demande. L'auditeur peut le changer entre-temps. */
    private void settle(UUID id, double now, double liveSince, Listener listener) {
        SpaceEventImpl event = events.get(id);
        if (event == null) {
            return;
        }
        if (event.state() == SpaceEventImpl.State.SCHEDULED && event.start() <= now) {
            if (event.end() <= liveSince) {
                // Arrivé sans le moteur : il n'a pas de date réelle.
                put(event.withState(SpaceEventImpl.State.ENDED));
                mark(event);
                return;
            }
            boolean accepted = listener.starting(event);
            event = events.get(id);
            if (event == null || event.state() != SpaceEventImpl.State.SCHEDULED) {
                return;
            }
            if (!accepted) {
                remove(id);
                return;
            }
            event = put(event.startedOn(millis.getAsLong()));
        }
        if (event.state() == SpaceEventImpl.State.ACTIVE && event.end() <= now) {
            finish(event.withState(SpaceEventImpl.State.ENDED), listener, EndReason.EXPIRED);
        }
    }

    private void finish(SpaceEventImpl closed, Listener listener, EndReason reason) {
        SpaceEventImpl ended = put(closed.endedOn(millis.getAsLong()));
        mark(ended);
        listener.ended(ended, reason);
    }

    private void mark(SpaceEventImpl ended) {
        String type = ended.type().toString();
        if (Double.isFinite(ended.end()) && lastEnds.get(type).map(last -> last < ended.end()).orElse(true)) {
            lastEnds.put(type, ended.end());
        }
    }

    private void trimHistory() {
        List<SpaceEventImpl> ended = history();
        for (int i = historyKept; i < ended.size(); i++) {
            remove(ended.get(i).id());
        }
    }

    private SpaceEventImpl put(SpaceEventImpl event) {
        byte[] bytes = encode(event);
        remember(event.id());
        events.put(event.id(), event);
        store.commit(new Transaction().put(key(event.id()), bytes));
        return event;
    }

    /** Si le lot en cours est abandonné, cet événement revient à ce qu'il est maintenant. */
    private void remember(UUID id) {
        SpaceEventImpl before = events.get(id);
        store.onRollback(() -> {
            if (before == null) {
                events.remove(id);
            } else {
                events.put(id, before);
            }
        });
    }

    private void remove(UUID id) {
        remember(id);
        events.remove(id);
        store.commit(new Transaction().remove(key(id)));
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private byte[] encode(SpaceEventImpl event) {
        return Wire.bytes(out -> {
            out.writeInt(FORMAT);
            Wire.id(out, event.type());
            out.writeDouble(event.start());
            out.writeDouble(event.end());
            out.writeByte(event.state().ordinal());
            out.writeBoolean(event.anchor() != null);
            if (event.anchor() != null) {
                Wire.anchor(out, event.anchor(), lawVersion);
            }
            Wire.data(out, event.data());
            out.writeInt(event.depth());
            out.writeBoolean(event.unconditional());
            out.writeLong(event.startedMillis());
            out.writeLong(event.endedMillis());
        });
    }

    private static SpaceEventImpl decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT && format != FIRST_DATED) {
            throw new IOException("unknown event format " + format);
        }
        Id type = Wire.id(in);
        double start = in.readDouble();
        double end = in.readDouble();
        SpaceEventImpl.State state = SpaceEventImpl.State.values()[in.readByte()];
        Anchor anchor = in.readBoolean() ? Wire.anchor(in) : null;
        SpaceEventImpl event = new SpaceEventImpl(id, type, start, end, anchor, Wire.data(in), state);
        if (format == FIRST_DATED) {
            return event;
        }
        return new SpaceEventImpl(id, type, start, end, anchor, event.data(), state, in.readInt(), in.readBoolean(),
                in.readLong(), in.readLong());
    }
}
