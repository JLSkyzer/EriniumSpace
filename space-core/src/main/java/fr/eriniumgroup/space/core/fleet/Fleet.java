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
    /**
     * Les corps de véhicules retirés : reparus dans le monde où on les savait, ils sont à retirer. Par corps, ce monde ; un
     * enregistrement vide, d'avant qu'on le retienne, vaut pour tous.
     */
    private static final String ABANDONED = "fleet_abandoned";
    /** Les corps que plus aucun véhicule n'a, et que le moteur n'efface pas. */
    private static final String STRAYS = "fleet_strays";
    /** Les seconds exemplaires d'un engin qu'on connaît ailleurs : un enregistrement par engin, ses exemplaires à la suite. */
    private static final String COPIES = "fleet_copies";
    /** Les passages d'un monde à l'autre pas encore terminés. */
    private static final String PASSAGES = "fleet_passages";
    private static final String CONVOYS = "fleet_convoys";
    private static final int FORMAT = 1;
    /** À qui est le corps d'un lien : au véhicule, à lui-même, ou à reprendre. */
    private static final int OWN = 0;
    private static final int WRECK = 1;
    private static final int CLAIMED = 2;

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
    /** Par corps, le monde où on le savait, {@code null} pour tous. */
    private final Map<UUID, Id> abandoned = new HashMap<>();
    private final Map<UUID, Stray> strays = new HashMap<>();
    /** Par engin, puis par monde. Une entrée n'est jamais vide, ni changée sur place. */
    private final Map<UUID, Map<Id, Stray>> copies = new HashMap<>();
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
        for (String shard : store.shards(ABANDONED)) {
            store.readShard(ABANDONED, shard).forEach((id, bytes) -> body(ABANDONED, id,
                    () -> abandoned.put(UUID.fromString(id), bytes.length == 0 ? null : Wire.read(bytes, Wire::id))));
        }
        for (String shard : store.shards(STRAYS)) {
            store.readShard(STRAYS, shard).forEach((id, bytes) -> body(STRAYS, id,
                    () -> strays.put(UUID.fromString(id), Wire.read(bytes, Fleet::stray))));
        }
        for (String shard : store.shards(COPIES)) {
            store.readShard(COPIES, shard).forEach((id, bytes) -> body(COPIES, id, () -> copies.put(UUID.fromString(id),
                    Wire.read(bytes, in -> {
                        Map<Id, Stray> found = new HashMap<>();
                        for (int i = in.readInt(); i > 0; i--) {
                            Stray copy = stray(in);
                            found.put(copy.at().dimension(), copy);
                        }
                        return Map.copyOf(found);
                    }))));
        }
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
        // Tant qu'une fiche ne se lisait pas, son corps était noté comme celui de personne : elle se lit, il est à elle.
        vessels.values().forEach(vessel -> {
            vessel.bodyLink().flatMap(Embodiment::keyIfAny).ifPresent(this::owned);
            arrived(null, vessel.embodiment());
        });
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

    private interface BodyReading {
        void run() throws IOException;
    }

    /** Lit ce qui est gardé d'un corps ; ce qui ne se lit pas est signalé et ignoré. */
    private void body(String table, String id, BodyReading reading) {
        try {
            reading.run();
        } catch (IOException | RuntimeException e) {
            problems.add(Notice.of("data.body", "body %1$s of %2$s is unreadable and ignored", id, table));
        }
    }

    private static Key bodyKey(String table, UUID body) {
        return new Key(table, body.toString().substring(0, 1), body.toString());
    }

    /**
     * {@return les corps que plus aucun véhicule n'a et qui restent dans les mondes, par ce par quoi ils se reconnaissent
     * ({@link Embodiment#handle})} Celui qu'une épave connaît encore n'y est pas : sa fiche le dit.
     */
    public Map<UUID, Stray> strays() {
        return Map.copyOf(strays);
    }

    public Optional<Stray> stray(UUID body) {
        return Optional.ofNullable(strays.get(body));
    }

    /**
     * Retient un corps que plus aucun véhicule n'a, ou ce qu'il devient. Le jour où la fiche d'un véhicule le nomme de nouveau,
     * il n'y est plus. Un second exemplaire noté dans le même monde ({@link #copies}) n'en est plus un : c'est lui.
     *
     * @param body ce par quoi il se reconnaît
     */
    public void putAside(UUID body, Stray stray) {
        if (stray.equals(strays.get(body))) {
            return;
        }
        rememberStray(body);
        strays.put(body, stray);
        store.commit(new Transaction().put(bodyKey(STRAYS, body), Wire.bytes(out -> write(out, stray))));
        forgetCopy(body, stray.at().dimension());
    }

    private static void write(DataOutputStream out, Stray stray) throws IOException {
        Wire.worldPos(out, stray.at());
        out.writeBoolean(stray.heldBy() != null);
        if (stray.heldBy() != null) {
            Wire.id(out, stray.heldBy());
        }
    }

    private static Stray stray(DataInputStream in) throws IOException {
        return new Stray(Wire.worldPos(in), in.readBoolean() ? Wire.id(in) : null);
    }

    /** Ce corps n'est plus dans aucun monde. Sans effet s'il n'est pas de ceux que plus aucun véhicule n'a. */
    public void forget(UUID body) {
        if (strays.containsKey(body)) {
            rememberStray(body);
            strays.remove(body);
            store.commit(new Transaction().remove(bodyKey(STRAYS, body)));
        }
    }

    /** Ce monde n'est plus : les corps que plus aucun véhicule n'a et qui y étaient s'en vont avec lui. */
    public void forgetWorld(Id dimension) {
        strays().forEach((body, stray) -> {
            if (stray.at().dimension().equals(dimension)) {
                forget(body);
            }
        });
        copies().keySet().forEach(body -> forgetCopy(body, dimension));
    }

    /**
     * {@return les seconds exemplaires d'un engin, nés d'un arrêt brutal entre la sauvegarde de deux mondes, par ce par quoi il
     * se reconnaît puis par monde} Celui qu'on connaît, à un véhicule ({@link Embodiment}) ou à personne ({@link #strays}), n'y
     * est pas.
     */
    public Map<UUID, Map<Id, Stray>> copies() {
        return Map.copyOf(copies);
    }

    public Optional<Stray> copy(UUID body, Id world) {
        return Optional.ofNullable(copies.getOrDefault(body, Map.of()).get(world));
    }

    /**
     * Retient un second exemplaire dans le monde où il est, ou ce qu'il devient. Celui qu'on connaît arrivé là, il n'y est plus.
     * Ce qu'on garde dans ce monde n'y est plus à retirer, même une fois oublié.
     */
    public void putCopy(UUID body, Stray copy) {
        if (!copy.equals(copy(body, copy.at().dimension()).orElse(null))) {
            if (copy.at().dimension().equals(abandoned.get(body))) {
                spare(body);
            }
            Map<Id, Stray> now = new HashMap<>(copies.getOrDefault(body, Map.of()));
            now.put(copy.at().dimension(), copy);
            writeCopies(body, now);
        }
    }

    /** Il n'y a plus de second exemplaire de ce corps dans ce monde. Sans effet s'il n'y en avait pas. */
    public void forgetCopy(UUID body, Id world) {
        if (copy(body, world).isPresent()) {
            Map<Id, Stray> now = new HashMap<>(copies.get(body));
            now.remove(world);
            writeCopies(body, now);
        }
    }

    private void writeCopies(UUID body, Map<Id, Stray> now) {
        Map<Id, Stray> before = copies.get(body);
        store.onRollback(() -> {
            if (before == null) {
                copies.remove(body);
            } else {
                copies.put(body, before);
            }
        });
        if (now.isEmpty()) {
            copies.remove(body);
            store.commit(new Transaction().remove(bodyKey(COPIES, body)));
            return;
        }
        copies.put(body, Map.copyOf(now));
        store.commit(new Transaction().put(bodyKey(COPIES, body), Wire.bytes(out -> {
            out.writeInt(now.size());
            for (Stray copy : new TreeMap<>(now).values()) {
                write(out, copy);
            }
        })));
    }

    private void rememberStray(UUID body) {
        Stray before = strays.get(body);
        store.onRollback(() -> {
            if (before == null) {
                strays.remove(body);
            } else {
                strays.put(body, before);
            }
        });
    }

    /** Vrai si ce corps est celui d'un véhicule retiré. */
    public boolean abandoned(UUID body) {
        return abandoned.containsKey(body);
    }

    /**
     * Vrai si ce corps, reparu dans ce monde, est à retirer : c'est là qu'on savait celui du véhicule retiré. Dans un autre, c'est
     * un second exemplaire, ou sa place était mal connue : on ne l'efface pas.
     */
    public boolean abandoned(UUID body, Id world) {
        Id known = abandoned.get(body);
        return abandoned.containsKey(body) && (known == null || known.equals(world));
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
            Embodiment link = vessel.embodiment();
            // Un mod a donné ce corps à un autre véhicule : il est à lui, et ne s'en va pas avec cette fiche.
            boolean shared = link != null && link.key() != null && vessels.values().stream().map(FleetVessel::embodiment)
                    .anyMatch(other -> other != null && link.key().equals(other.key()));
            if (link != null && link.leftBehind() && !shared) {
                // Celui d'une épave est à lui-même : il ne s'en va pas avec elle.
                putAside(link.handle(id), new Stray(link.at(), null));
            } else if (link != null && !link.wrecked() && link.key() != null && !shared) {
                // Ce véhicule l'avait : il n'était pas déjà à retirer (voir owned).
                Id world = link.at().dimension();
                abandoned.put(link.key(), world);
                store.onRollback(() -> abandoned.remove(link.key()));
                changes.put(bodyKey(ABANDONED, link.key()), Wire.bytes(out -> Wire.id(out, world)));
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
        vessel.bodyLink().flatMap(Embodiment::keyIfAny).ifPresent(this::owned);
        arrived(vessels.get(vessel.id()), vessel.embodiment());
        remember(vessel.id());
        index(vessel);
        onChange.accept(vessel.id());
        return vessel;
    }

    /** Un véhicule a ce corps, d'où qu'il le tienne : il n'est plus de ceux que personne n'a, ni de ceux à retirer. */
    private void owned(UUID body) {
        forget(body);
        spare(body);
    }

    /** Ce corps n'est plus à retirer. */
    private void spare(UUID body) {
        if (abandoned.containsKey(body)) {
            Id world = abandoned.remove(body);
            store.onRollback(() -> abandoned.put(body, world));
            store.commit(new Transaction().remove(bodyKey(ABANDONED, body)));
        }
    }

    /** Le corps d'un véhicule arrivé dans un monde n'y est plus un second exemplaire de lui-même. */
    private void arrived(FleetVessel before, Embodiment link) {
        Embodiment had = before == null ? null : before.embodiment();
        if (link != null && link.key() != null && (had == null || !link.key().equals(had.key())
                || !link.at().dimension().equals(had.at().dimension()))) {
            forgetCopy(link.key(), link.at().dimension());
        }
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
            out.writeByte(body.wrecked() ? WRECK : body.claimed() ? CLAIMED : OWN);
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
        Embodiment body = in.available() == 0 ? null : embodiment(in);
        return new FleetVessel(id, type, owner, name, state, crew, data, attachments, kept, body);
    }

    private static Embodiment embodiment(DataInputStream in) throws IOException {
        Id provider = Wire.id(in);
        UUID key = in.readBoolean() ? Wire.uuid(in) : null;
        WorldPos at = Wire.worldPos(in);
        int tie = in.readByte();
        if (tie < OWN || tie > CLAIMED) {
            throw new IOException("unknown body link " + tie);
        }
        return new Embodiment(provider, key, at, tie == WRECK, tie == CLAIMED);
    }
}
