package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

/**
 * Fait arriver les événements, sans joueur et même pendant que le serveur est éteint. Les occurrences passées
 * restent en historique, dans la limite de {@link #HISTORY}.
 */
public final class EventManager {
    public static final int HISTORY = 200;
    /** Au retour d'une longue absence, on ne reconstitue que les dernières occurrences. */
    static final int CATCH_UP = 20;

    private final int historyKept;
    private final int caughtUp;

    private static final String TABLE = "events";
    private static final String CURSORS = "event_cursors";
    private static final int VERSION = 1;

    private final Records store;
    private final long worldSeed;
    private final Map<UUID, Entry> events = new HashMap<>();
    private final List<String> problems = new ArrayList<>();

    private record Entry(SpaceEvent event, SpaceEvent.State seen) {
    }

    /** Un événement vient de commencer ou de finir. */
    public record Change(SpaceEvent event, SpaceEvent.State state) {
    }

    public EventManager(Records store, long worldSeed) {
        this(store, worldSeed, HISTORY, CATCH_UP);
    }

    /**
     * @param historyKept combien d'événements terminés on garde
     * @param caughtUp    au retour d'une longue absence, combien d'occurrences on reconstitue par type, celle du
     *                    moment comprise ; au moins une
     */
    public EventManager(Records store, long worldSeed, int historyKept, int caughtUp) {
        this.historyKept = historyKept;
        this.caughtUp = Math.max(1, caughtUp);
        this.store = store;
        this.worldSeed = worldSeed;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    Entry entry = decode(UUID.fromString(id), bytes);
                    events.put(entry.event().id(), entry);
                } catch (IOException | IllegalArgumentException e) {
                    problems.add("unreadable event " + id + ": " + e.getMessage());
                }
            });
        }
    }

    /**
     * Crée les occurrences dues et fait avancer les états. Un monde neuf ne reçoit pas d'événements antérieurs à sa
     * première heure.
     */
    public List<Change> advance(Universe universe, Collection<? extends EventType> types, double now) {
        Transaction transaction = new Transaction();
        for (EventType type : types) {
            if (!(type.interval() >= 1)) {
                continue;
            }
            Key cursor = new Key(CURSORS, "all", type.id().toString());
            long due = (long) Math.floor(now / type.interval());
            Optional<byte[]> saved = store.get(cursor);
            long last = saved.map(bytes -> ByteBuffer.wrap(bytes).getLong()).orElse(due);
            for (long rank = Math.max(last + 1, due - caughtUp + 1); rank <= due; rank++) {
                add(create(universe, type, rank), transaction);
            }
            if (saved.isEmpty() || due > last) {
                transaction.put(cursor, ByteBuffer.allocate(8).putLong(due).array());
            }
        }
        List<Change> changes = new ArrayList<>();
        for (Entry entry : new ArrayList<>(events.values())) {
            SpaceEvent.State state = entry.event().stateAt(now);
            if (state.compareTo(entry.seen()) > 0) {
                changes.add(new Change(entry.event(), state));
                put(new Entry(entry.event(), state), transaction);
            }
        }
        trimHistory(transaction);
        if (!transaction.isEmpty()) {
            store.commit(transaction);
        }
        changes.sort(Comparator.comparingDouble(change -> change.event().start()));
        return changes;
    }

    /** Ajoute un événement décidé par un administrateur ou un autre mod ; {@link #advance} le fera commencer. */
    public void schedule(SpaceEvent event) {
        Transaction transaction = new Transaction();
        add(event, transaction);
        store.commit(transaction);
    }

    public Optional<SpaceEvent> get(UUID id) {
        return Optional.ofNullable(events.get(id)).map(Entry::event);
    }

    public List<SpaceEvent> active(double now) {
        return events.values().stream().map(Entry::event)
                .filter(event -> event.stateAt(now) == SpaceEvent.State.ACTIVE)
                .sorted(Comparator.comparingDouble(SpaceEvent::start)).toList();
    }

    /** Les événements terminés, du plus récent au plus ancien. */
    public List<SpaceEvent> history(double now) {
        return events.values().stream().map(Entry::event)
                .filter(event -> event.stateAt(now) == SpaceEvent.State.ENDED)
                .sorted(Comparator.comparingDouble(SpaceEvent::end).reversed()).toList();
    }

    public List<String> problems() {
        return List.copyOf(problems);
    }

    private SpaceEvent create(Universe universe, EventType type, long rank) {
        UUID id = UUID.nameUUIDFromBytes((worldSeed + "/" + type.id() + "/" + rank).getBytes(StandardCharsets.UTF_8));
        Random random = new Random(id.getMostSignificantBits() ^ id.getLeastSignificantBits());
        double start = rank * type.interval();
        return new SpaceEvent(id, type.id(), start, start + type.duration(),
                type.place(universe, random).orElse(null));
    }

    private void add(SpaceEvent event, Transaction transaction) {
        if (!events.containsKey(event.id())) {
            put(new Entry(event, SpaceEvent.State.SCHEDULED), transaction);
        }
    }

    private void put(Entry entry, Transaction transaction) {
        events.put(entry.event().id(), entry);
        transaction.put(key(entry.event().id()), encode(entry));
    }

    private void trimHistory(Transaction transaction) {
        List<SpaceEvent> ended = events.values().stream().filter(e -> e.seen() == SpaceEvent.State.ENDED)
                .map(Entry::event).sorted(Comparator.comparingDouble(SpaceEvent::end)).toList();
        for (int i = 0; i < ended.size() - historyKept; i++) {
            events.remove(ended.get(i).id());
            transaction.remove(key(ended.get(i).id()));
        }
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private static byte[] encode(Entry entry) {
        SpaceEvent event = entry.event();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeUTF(event.type().toString());
            out.writeDouble(event.start());
            out.writeDouble(event.end());
            out.writeByte(entry.seen().ordinal());
            Anchor anchor = event.anchor();
            out.writeBoolean(anchor != null);
            if (anchor != null) {
                out.writeUTF(anchor.body().toString());
                OrbitElements o = anchor.orbit();
                out.writeDouble(o.semiMajorAxis());
                out.writeDouble(o.eccentricity());
                out.writeDouble(o.inclination());
                out.writeDouble(o.ascendingNode());
                out.writeDouble(o.argumentOfPeriapsis());
                out.writeDouble(o.meanAnomalyAtEpoch());
                out.writeDouble(o.period());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static Entry decode(UUID id, byte[] bytes) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = in.readByte();
            if (version != VERSION) {
                throw new IllegalArgumentException("written by another version of the mod: " + version);
            }
            Id type = Id.parse(in.readUTF());
            double start = in.readDouble();
            double end = in.readDouble();
            SpaceEvent.State seen = SpaceEvent.State.values()[in.readByte()];
            Anchor anchor = null;
            if (in.readBoolean()) {
                Id body = Id.parse(in.readUTF());
                anchor = new Anchor(body, new OrbitElements(in.readDouble(), in.readDouble(), in.readDouble(),
                        in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble()));
            }
            return new Entry(new SpaceEvent(id, type, start, end, anchor), seen);
        }
    }
}
