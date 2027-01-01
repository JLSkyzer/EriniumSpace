package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Les véhicules du serveur et leur sauvegarde. Un enregistrement illisible, ou écrit par un moteur plus récent, est
 * signalé, ignoré et laissé tel quel. Les écritures partent avec le prochain vidage du magasin.
 */
public final class Fleet {
    private static final String TABLE = "fleet";
    /** Les corps de véhicules retirés : reparus plus tard, ils sont à retirer. Un enregistrement vide par corps. */
    private static final String ABANDONED = "fleet_abandoned";
    private static final String REPLACED = "fleet_replaced";
    /** Les passages d'un monde à l'autre pas encore terminés. */
    private static final String PASSAGES = "fleet_passages";
    private static final String CONVOYS = "fleet_convoys";
    private static final int FORMAT = 1;

    /** Ce que l'enregistrement demande aux types déclarés. */
    public interface SaveRules {
        /** La version actuelle des clés d'un type de destination, négative s'il est inconnu. */
        int keyVersion(Id destinationType);

        String upgradeKey(Id destinationType, String key, int fromVersion);

        /** La version actuelle d'une loi de mouvement, négative si elle est inconnue. */
        int motionVersion(Id law);
    }

    private final Records store;
    private final SaveRules rules;
    private final Map<UUID, FleetVessel> vessels = new LinkedHashMap<>();
    private final Map<UUID, UUID> aboard = new HashMap<>();
    private final Set<UUID> abandoned = new HashSet<>();
    private final Set<UUID> replaced = new HashSet<>();
    private final Map<UUID, Passage> passages = new HashMap<>();
    /** Les passages dont un lieu est écrit sous une clé qu'on ne sait pas lire. */
    private final Set<UUID> vague = new HashSet<>();
    private final Map<UUID, Convoy> convoys = new HashMap<>();
    private final List<Notice> problems = new ArrayList<>();
    /** Les véhicules et les passages qui ne se lisent pas : un convoi ou un corps écarté ne place rien dans l'espace. */
    private int unreadable;
    private Consumer<UUID> onChange = id -> {
    };

    public Fleet(Records store, SaveRules rules) {
        this.store = store;
        this.rules = rules;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    index(Wire.read(bytes, in -> decode(UUID.fromString(id), in)));
                } catch (IOException | RuntimeException e) {
                    unreadable++;
                    problems.add(Notice.of("data.vessel", "vessel %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
        read(ABANDONED, abandoned);
        read(REPLACED, replaced);
        for (String shard : store.shards(PASSAGES)) {
            store.readShard(PASSAGES, shard).forEach((id, bytes) -> {
                try {
                    passages.put(UUID.fromString(id), Wire.read(bytes, in -> passage(UUID.fromString(id), in)));
                } catch (IOException | RuntimeException e) {
                    unreadable++;
                    problems.add(Notice.of("data.passage", "passage of vessel %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
        for (String shard : store.shards(CONVOYS)) {
            store.readShard(CONVOYS, shard).forEach((id, bytes) -> {
                try {
                    convoys.put(UUID.fromString(id), Wire.read(bytes, Fleet::convoy));
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.convoy", "convoy of vessel %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
    }

    /**
     * La place d'arrivée, la dimension de départ de l'engin, les sièges, le véhicule tel qu'il était (précédé de sa
     * longueur), puis tel qu'il sera : sa section finale, le lien du corps, est facultative. Une note d'avant ces champs
     * ne se relit pas : elle est signalée et ignorée (rien n'est publié, et une note ne vit que le temps d'un passage).
     */
    private Passage passage(UUID id, DataInputStream in) throws IOException {
        WorldPos at = Wire.worldPos(in);
        Id from = Wire.id(in);
        Map<UUID, String> seats = new HashMap<>();
        for (int i = in.readInt(); i > 0; i--) {
            seats.put(Wire.uuid(in), Wire.text(in));
        }
        byte[] left = new byte[in.readInt()];
        in.readFully(left);
        FleetVessel departure = Wire.read(left, shut -> decode(id, shut));
        FleetVessel arrival = decode(id, in);
        if (!departure.keptKeys().isEmpty() || !arrival.keptKeys().isEmpty()) {
            vague.add(id);
        }
        return new Passage(departure.state(), arrival.state(), from, at, seats);
    }

    /** Les passages notés et pas encore terminés, par véhicule. */
    public Map<UUID, Passage> passages() {
        return Map.copyOf(passages);
    }

    public Optional<Passage> passage(UUID id) {
        return Optional.ofNullable(passages.get(id));
    }

    /** Note qu'un engin va changer de monde ; le véhicule lui-même ne change pas. */
    public void note(UUID id, Passage passage) {
        FleetVessel arrived = require(id).withState(passage.arrival());
        FleetVessel left = arrived.withState(passage.departure());
        rememberPassage(id);
        passages.put(id, passage);
        vague.remove(id);
        store.commit(new Transaction().put(passageKey(id), Wire.bytes(out -> {
            Wire.worldPos(out, passage.at());
            Wire.id(out, passage.from());
            out.writeInt(passage.seats().size());
            for (Map.Entry<UUID, String> seat : new TreeMap<>(passage.seats()).entrySet()) {
                Wire.uuid(out, seat.getKey());
                Wire.text(out, seat.getValue());
            }
            byte[] before = Wire.bytes(shut -> encode(shut, left));
            out.writeInt(before.length);
            out.write(before);
            encode(out, arrived);
        })));
    }

    /** Si le lot en cours est abandonné, la note de ce véhicule et ce qu'elle emmène redeviennent ce qu'ils sont maintenant. */
    private void rememberPassage(UUID id) {
        Passage before = passages.get(id);
        boolean unknown = vague.contains(id);
        Convoy taken = convoys.get(id);
        store.onRollback(() -> {
            if (before == null) {
                passages.remove(id);
            } else {
                passages.put(id, before);
            }
            if (unknown) {
                vague.add(id);
            } else {
                vague.remove(id);
            }
            if (taken == null) {
                convoys.remove(id);
            } else {
                convoys.put(id, taken);
            }
        });
    }

    public void clearPassage(UUID id) {
        rememberPassage(id);
        vague.remove(id);
        if (passages.remove(id) != null) {
            store.commit(new Transaction().remove(passageKey(id)));
        }
        if (convoys.remove(id) != null) {
            store.commit(new Transaction().remove(convoyKey(id)));
        }
    }

    /** Ce que les passages notés emmènent, par véhicule qui mène. */
    public Map<UUID, Convoy> convoys() {
        return Map.copyOf(convoys);
    }

    /** Note ce qu'un passage emmène ; s'efface avec la note de celui qui mène. */
    public void convoy(UUID leader, Convoy convoy) {
        rememberPassage(leader);
        convoys.put(leader, convoy);
        store.commit(new Transaction().put(convoyKey(leader), Wire.bytes(out -> {
            out.writeInt(convoy.followers().size());
            for (UUID follower : convoy.followers()) {
                Wire.uuid(out, follower);
            }
            out.writeInt(convoy.towed().size());
            for (Map.Entry<UUID, WorldPos> towed : new TreeMap<>(convoy.towed()).entrySet()) {
                Wire.uuid(out, towed.getKey());
                Wire.worldPos(out, towed.getValue());
            }
            out.writeInt(convoy.ties().size());
            for (Convoy.Tie tie : convoy.ties()) {
                Wire.uuid(out, tie.holder());
                Wire.text(out, tie.socket());
                Wire.uuid(out, tie.other());
                Wire.text(out, tie.otherSocket());
            }
        })));
    }

    private static Convoy convoy(DataInputStream in) throws IOException {
        List<UUID> followers = new ArrayList<>();
        for (int i = in.readInt(); i > 0; i--) {
            followers.add(Wire.uuid(in));
        }
        Map<UUID, WorldPos> towed = new HashMap<>();
        for (int i = in.readInt(); i > 0; i--) {
            towed.put(Wire.uuid(in), Wire.worldPos(in));
        }
        List<Convoy.Tie> ties = new ArrayList<>();
        for (int i = in.readInt(); i > 0; i--) {
            ties.add(new Convoy.Tie(Wire.uuid(in), Wire.text(in), Wire.uuid(in), Wire.text(in)));
        }
        return new Convoy(followers, towed, ties);
    }

    private static Key convoyKey(UUID id) {
        return new Key(CONVOYS, id.toString().substring(0, 1), id.toString());
    }

    private static Key passageKey(UUID id) {
        return new Key(PASSAGES, id.toString().substring(0, 1), id.toString());
    }

    /** Un jeu de clés de corps : une table dont seules les clés comptent. */
    private void read(String table, Set<UUID> keys) {
        for (String shard : store.shards(table)) {
            store.readShard(table, shard).keySet().forEach(id -> {
                try {
                    keys.add(UUID.fromString(id));
                } catch (IllegalArgumentException e) {
                    problems.add(Notice.of("data.body", "body %1$s of %2$s is unreadable and ignored", id, table));
                }
            });
        }
    }

    /**
     * {@return {@code true} si ce corps n'est plus celui d'un véhicule qui, lui, existe toujours : remplacé par une
     * réparation ou déclaré perdu par un mod}
     *
     * @param body ce par quoi le corps se reconnaît
     */
    public boolean replaced(UUID body) {
        return replaced.contains(body);
    }

    /**
     * Retient qu'un corps n'est plus celui de son véhicule : s'il reparaît, on ne le reprend pas.
     *
     * @param body ce par quoi il se reconnaît
     */
    public void replace(UUID body) {
        if (replaced.add(body)) {
            store.onRollback(() -> replaced.remove(body));
            store.commit(new Transaction()
                    .put(new Key(REPLACED, body.toString().substring(0, 1), body.toString()), new byte[0]));
        }
    }

    /** Vrai si ce corps est celui d'un véhicule retiré. */
    public boolean abandoned(UUID body) {
        return abandoned.contains(body);
    }

    /**
     * À qui dire qu'un véhicule vient d'être créé, changé ou retiré, lot abandonné compris. Il ne fait que le noter : le
     * registre est au milieu de son travail.
     */
    public void onChange(Consumer<UUID> listener) {
        onChange = Objects.requireNonNull(listener, "listener");
    }

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return unreadable + vague.size();
    }

    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    public Optional<FleetVessel> get(UUID id) {
        return Optional.ofNullable(vessels.get(id));
    }

    public Collection<FleetVessel> all() {
        return List.copyOf(vessels.values());
    }

    public List<FleetVessel> ownedBy(Owner owner) {
        return vessels.values().stream().filter(v -> owner.equals(v.owner())).toList();
    }

    public Optional<FleetVessel> vesselOf(UUID entity) {
        return Optional.ofNullable(aboard.get(entity)).map(vessels::get);
    }

    /** Les trajets terminés à cet instant. */
    public List<FleetVessel> due(double time) {
        return vessels.values().stream()
                .filter(v -> v.state() instanceof VesselState.Travelling leg && leg.arrival() <= time).toList();
    }

    /**
     * @param limit le nombre de véhicules que ce propriétaire peut avoir, négatif pour aucune limite
     * @throws Refused {@code LIMIT_REACHED}
     */
    public FleetVessel add(FleetVessel vessel, int limit) {
        if (vessels.containsKey(vessel.id())) {
            throw new IllegalArgumentException("vessel " + vessel.id() + " already exists");
        }
        checkRoom(vessel.owner(), limit);
        return write(vessel);
    }

    /** Lève {@code LIMIT_REACHED} si ce propriétaire ne peut pas en avoir un de plus. */
    public void checkRoom(Owner owner, int limit) {
        if (owner != null && limit >= 0 && ownedBy(owner).size() >= limit) {
            throw new Refused(Refused.Reason.LIMIT_REACHED, "this owner already has " + limit + " vessels");
        }
    }

    public FleetVessel update(FleetVessel vessel) {
        require(vessel.id());
        return write(vessel);
    }

    public void remove(UUID id) {
        clearPassage(id);
        remember(id);
        FleetVessel vessel = vessels.remove(id);
        if (vessel != null) {
            vessel.crew().forEach(member -> aboard.remove(member.entity()));
            Transaction changes = new Transaction().remove(key(id));
            // Celui d'une épave est à lui-même : il ne s'en va pas avec elle.
            UUID body = vessel.bodyLink().filter(link -> !link.wrecked()).map(Embodiment::key).orElse(null);
            if (body != null && abandoned.add(body)) {
                store.onRollback(() -> abandoned.remove(body));
                changes.put(new Key(ABANDONED, body.toString().substring(0, 1), body.toString()), new byte[0]);
            }
            store.commit(changes);
            onChange.accept(id);
        }
    }

    /**
     * @return faux si l'entité est à bord d'un autre véhicule ou qu'il n'y a plus de place ; une entité déjà à bord
     *         change de rôle
     */
    public boolean board(UUID id, UUID entity, Id role, int capacity) {
        FleetVessel vessel = require(id);
        UUID where = aboard.get(entity);
        if (where != null && !where.equals(id) || where == null && vessel.crew().size() >= capacity) {
            return false;
        }
        List<CrewMember> crew = new ArrayList<>(vessel.crew());
        CrewMember member = new CrewMember(entity, role);
        if (where == null) {
            crew.add(member);
        } else {
            crew.replaceAll(m -> m.entity().equals(entity) ? member : m);
        }
        write(vessel.withCrew(crew));
        return true;
    }

    public boolean leave(UUID id, UUID entity) {
        FleetVessel vessel = require(id);
        if (!id.equals(aboard.get(entity))) {
            return false;
        }
        aboard.remove(entity);
        write(vessel.withCrew(vessel.crew().stream().filter(m -> !m.entity().equals(entity)).toList()));
        return true;
    }

    /** Un véhicule à l'arrêt, libre ou déjà piloté devient piloté à cette pose ; son corps, s'il en a encore un, fait foi. */
    public FleetVessel drive(UUID id, Pose pose) {
        FleetVessel vessel = require(id);
        if (vessel.state() instanceof VesselState.Travelling || vessel.state() instanceof VesselState.Landed
                || vessel.state() instanceof VesselState.Flying
                || vessel.embodiment() != null && !vessel.embodiment().wrecked()) {
            throw new Refused(Refused.Reason.BUSY, "a vessel travelling, in a world or with a body cannot be driven");
        }
        return write(vessel.withState(new VesselState.Driven(pose)));
    }

    private FleetVessel require(UUID id) {
        FleetVessel vessel = vessels.get(id);
        if (vessel == null) {
            throw new IllegalArgumentException("no vessel " + id);
        }
        return vessel;
    }

    private FleetVessel write(FleetVessel vessel) {
        store.commit(new Transaction().put(key(vessel.id()), Wire.bytes(out -> encode(out, vessel))));
        remember(vessel.id());
        index(vessel);
        onChange.accept(vessel.id());
        return vessel;
    }

    /** Si le lot en cours est abandonné, ce véhicule et ses équipiers reviennent à ce qu'ils sont maintenant. */
    private void remember(UUID id) {
        FleetVessel before = vessels.get(id);
        store.onRollback(() -> {
            FleetVessel now = vessels.get(id);
            if (now != null) {
                now.crew().forEach(member -> aboard.remove(member.entity(), id));
            }
            if (before == null) {
                vessels.remove(id);
            } else {
                index(before);
            }
            onChange.accept(id);
        });
    }

    private void index(FleetVessel vessel) {
        vessels.put(vessel.id(), vessel);
        vessel.crew().forEach(member -> aboard.put(member.entity(), vessel.id()));
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private void encode(DataOutputStream out, FleetVessel vessel) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, vessel.type());
        Wire.owner(out, vessel.owner());
        Wire.label(out, vessel.name());
        VesselState state = vessel.state();
        if (state instanceof VesselState.Parked parked) {
            out.writeByte(0);
            write(out, vessel, parked.at());
        } else if (state instanceof VesselState.Landed landed) {
            out.writeByte(1);
            Wire.id(out, landed.body());
            Wire.id(out, landed.surface());
            Wire.worldPos(out, landed.at());
        } else if (state instanceof VesselState.Travelling leg) {
            out.writeByte(2);
            out.writeBoolean(leg.from().isPresent());
            if (leg.from().isPresent()) {
                write(out, vessel, leg.from().get());
            }
            write(out, vessel, leg.to());
            out.writeDouble(leg.departure());
            out.writeDouble(leg.arrival());
            Wire.pose(out, leg.start());
            Wire.id(out, leg.planner());
            Wire.text(out, leg.params());
            out.writeInt(leg.version());
        } else if (state instanceof VesselState.Free free) {
            out.writeByte(3);
            Wire.anchor(out, free.anchor(), law -> Math.max(rules.motionVersion(law), -1));
        } else if (state instanceof VesselState.Custom custom) {
            out.writeByte(6);
            Wire.id(out, custom.type());
            Wire.anchor(out, custom.anchor(), law -> Math.max(rules.motionVersion(law), -1));
            Wire.text(out, custom.params());
            out.writeInt(custom.version());
        } else if (state instanceof VesselState.Flying flying) {
            out.writeByte(5);
            Wire.id(out, flying.around().kind());
            Wire.text(out, flying.around().key());
            Wire.vec(out, flying.offset());
            Wire.quat(out, flying.orientation());
            Wire.vec(out, flying.velocity());
            Wire.worldPos(out, flying.at());
        } else {
            out.writeByte(4);
            Wire.pose(out, ((VesselState.Driven) state).pose());
        }
        out.writeInt(vessel.crew().size());
        for (CrewMember member : vessel.crew()) {
            Wire.uuid(out, member.entity());
            Wire.id(out, member.role());
        }
        Wire.data(out, vessel.data());
        out.writeInt(vessel.attachments().size());
        for (Map.Entry<Id, Blob> attachment : new TreeMap<>(vessel.attachments()).entrySet()) {
            Wire.id(out, attachment.getKey());
            Wire.data(out, attachment.getValue());
        }
        // En queue et seulement s'il y en a un : un enregistrement écrit sans lui se lit toujours.
        Embodiment body = vessel.embodiment();
        if (body != null) {
            Wire.id(out, body.provider());
            out.writeBoolean(body.key() != null);
            if (body.key() != null) {
                Wire.uuid(out, body.key());
            }
            Wire.worldPos(out, body.at());
            out.writeBoolean(body.wrecked());
        }
    }

    private void write(DataOutputStream out, FleetVessel vessel, Destination destination) throws IOException {
        Wire.id(out, destination.type());
        Wire.text(out, destination.key());
        Integer kept = vessel.keptKeys().get(destination);
        out.writeInt(kept != null ? kept : Math.max(0, rules.keyVersion(destination.type())));
    }

    private Destination destination(DataInputStream in, Map<Destination, Integer> kept) throws IOException {
        Id type = Wire.id(in);
        String key = Wire.text(in);
        int written = in.readInt();
        int current = rules.keyVersion(type);
        Destination saved = new Destination(type, key);
        if (written == current) {
            return saved;
        }
        if (current >= 0 && written < current) {
            try {
                return new Destination(type, rules.upgradeKey(type, key, written));
            } catch (RuntimeException e) {
                problems.add(Notice.of("data.destination", "destination %1$s %2$s could not be converted: %3$s",
                        type, key, e));
            }
        }
        kept.put(saved, written);
        return saved;
    }

    private FleetVessel decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown vessel format " + format);
        }
        Id type = Wire.id(in);
        Owner owner = Wire.owner(in);
        var name = Wire.label(in);
        Map<Destination, Integer> kept = new HashMap<>();
        int tag = in.readByte();
        VesselState state = switch (tag) {
            case 0 -> new VesselState.Parked(destination(in, kept));
            case 1 -> new VesselState.Landed(Wire.id(in), Wire.id(in), Wire.worldPos(in));
            case 2 -> {
                Optional<Destination> from =
                        in.readBoolean() ? Optional.of(destination(in, kept)) : Optional.empty();
                yield new VesselState.Travelling(from, destination(in, kept), in.readDouble(), in.readDouble(),
                        Wire.pose(in), Wire.id(in), Wire.text(in), in.readInt());
            }
            case 3 -> new VesselState.Free(Wire.anchor(in));
            case 4 -> new VesselState.Driven(Wire.pose(in));
            case 5 -> new VesselState.Flying(new Ref(Wire.id(in), Wire.text(in)), Wire.vec(in), Wire.quat(in),
                    Wire.vec(in), Wire.worldPos(in));
            case 6 -> new VesselState.Custom(Wire.id(in), Wire.anchor(in), Wire.text(in), in.readInt());
            default -> throw new IOException("unknown vessel state " + tag);
        };
        List<CrewMember> crew = new ArrayList<>();
        for (int i = in.readInt(); i > 0; i--) {
            crew.add(new CrewMember(Wire.uuid(in), Wire.id(in)));
        }
        Blob data = Wire.data(in);
        Map<Id, Blob> attachments = new HashMap<>();
        for (int i = in.readInt(); i > 0; i--) {
            attachments.put(Wire.id(in), Wire.data(in));
        }
        Embodiment body = in.available() == 0 ? null : new Embodiment(Wire.id(in),
                in.readBoolean() ? Wire.uuid(in) : null, Wire.worldPos(in), in.readBoolean());
        return new FleetVessel(id, type, owner, name, state, crew, data, attachments, kept, body);
    }
}
