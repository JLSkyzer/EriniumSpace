package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.chunks.ChunkHoldRequest;
import fr.eriniumgroup.space.api.chunks.ChunkHoldService;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.holds.HoldLedger;
import fr.eriniumgroup.space.core.holds.HoldRecord;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Records;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.world.ForgeChunkManager;

/**
 * Les chunks tenus chargés sans joueur (lot 3, tâche 5) : les prises que les mods demandent, leurs billets de
 * {@code ForgeChunkManager}, leur échéance et leur retour après un redémarrage. Fil du serveur seulement.
 *
 * <p><b>Le registre fait foi, les billets en sont l'effet.</b> Une prise s'écrit d'abord au registre, sur le disque ; les
 * billets se posent ensuite, {@code chunks.laidPerTick} par tick, parce que Forge charge un chunk entièrement à l'instant
 * où son billet se pose. Une prise se relâche dans l'autre sens : registre, puis billets. Un arrêt entre les deux laisse
 * soit une entrée sans billet (reposée au démarrage), soit un billet sans entrée (retiré par {@link #validate}, que Forge
 * appelle pour chaque monde qui en a, au chargement).
 *
 * <p>Les billets appartiennent à l'identifiant de la prise, sous le nom de mod du moteur : ils ne se mêlent pas à ceux
 * des autres mods ni à {@code /forceload}.
 */
final class ChunkHolds implements ChunkHoldService {
    /**
     * Les prises dont la raison commence ainsi sont celles des travaux de constructions du moteur : ni la prise ni son
     * relâchement ne sont forcés jusqu'au disque (le registre s'écrit au prochain vidage). Un arrêt entre-temps laisse soit une
     * entrée, que le démarrage suivant relâche ({@code StructureServiceImpl}), soit un billet sans entrée, que
     * {@link #validate} retire. Les prises des autres ne changent pas.
     */
    private static final String TRANSIENT = fr.eriniumgroup.space.server.structures.StructureServiceImpl.HOLD_PREFIX;

    /** Le nom de mod sous lequel les billets sont posés. */
    static final String MOD = EriniumSpace.ID;
    /** Les chunks regardés au plus à chaque tick pour poser ou lever des billets, y compris ceux qui y sont déjà. */
    private static final int MAX_LOOKUPS = 4096;
    /** Les chunks regardés au plus, tout de suite, quand une prise se relâche ; le reste suit tick après tick. */
    private static final int INLINE_LOOKUPS = 4096;
    private static final int EXPIRY_CHECK_TICKS = 10;

    /**
     * Le registre dont le validateur juge les billets. Le validateur de démarrage de Forge s'exécute <b>avant</b> que le
     * moteur soit construit : le registre est alors lu en avance ({@link #readEarly}), puis remplacé par le vivant. Vide si
     * le moteur ne tourne pas : un billet qu'on ne peut pas juger n'est jamais retiré.
     */
    private static volatile HoldLedger judge;

    private final SpaceServer space;
    private final MinecraftServer server;
    private final CachedStore store;
    private HoldLedger ledger;
    /** Les prises dont des billets restent à poser, dans l'ordre des demandes. */
    private final Map<UUID, Job> laying = new LinkedHashMap<>();
    /** Les prises relâchées dont des billets restent à lever (les grandes seulement). */
    private final Map<UUID, Job> unlaying = new LinkedHashMap<>();
    private int ticks;

    /** Le travail sur une prise : où en est le parcours de son rectangle. */
    private static final class Job {
        private final HoldRecord hold;
        private long next;

        private Job(HoldRecord hold) {
            this.hold = hold;
        }
    }

    ChunkHolds(SpaceServer space, MinecraftServer server, CachedStore store) {
        this.space = space;
        this.server = server;
        this.store = store;
        this.ledger = read();
        ledger.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        enqueueAll();
    }

    private HoldLedger read() {
        HoldLedger fresh = new HoldLedger(store);
        judge = fresh;
        return fresh;
    }

    /** Relit le registre depuis le magasin et repose tout, comme au démarrage. */
    void restart() {
        laying.clear();
        unlaying.clear();
        ledger = read();
        enqueueAll();
    }

    HoldLedger ledger() {
        return ledger;
    }

    private void enqueueAll() {
        ledger.all().forEach(hold -> laying.put(hold.id(), new Job(hold)));
    }

    // Le validateur de Forge

    /**
     * Lit les prises avant que le moteur ne soit construit, pour que le validateur du premier chargement des mondes
     * sache ce qui est tenu.
     *
     * @param records le support, ouvert
     */
    static void readEarly(Records records) {
        judge = new HoldLedger(records);
    }

    /** Oublie le registre : plus rien n'est jugé, donc rien n'est retiré. */
    static void forget() {
        judge = null;
    }

    /**
     * Appelé par Forge pour chaque monde qui a des billets à notre nom, à son chargement : retire ceux que le registre ne
     * connaît pas, ou qui ne disent pas la même chose que lui (autre monde, autre genre, hors de la zone). Sans registre,
     * ne retire rien.
     *
     * @param level   le monde qui se charge
     * @param tickets les billets du moteur dans ce monde
     */
    static void validate(ServerLevel level, ForgeChunkManager.TicketHelper tickets) {
        HoldLedger known = judge;
        if (known == null) {
            return;
        }
        Id dimension = Convert.dimension(level);
        // Le moteur ne pose jamais de billet de bloc.
        new ArrayList<>(tickets.getBlockTickets().keySet()).forEach(tickets::removeAllTickets);
        tickets.getEntityTickets().forEach((owner, chunks) -> {
            HoldRecord hold = known.get(owner).orElse(null);
            if (hold == null || !hold.dimension().equals(dimension)) {
                tickets.removeAllTickets(owner);
                return;
            }
            // Le genre que la prise n'a pas, puis ce qui est hors de sa zone.
            removeChunks(tickets, owner, hold.ticking() ? chunks.getFirst() : chunks.getSecond(), !hold.ticking(), hold,
                    true);
            removeChunks(tickets, owner, hold.ticking() ? chunks.getSecond() : chunks.getFirst(), hold.ticking(), hold,
                    false);
        });
    }

    private static void removeChunks(ForgeChunkManager.TicketHelper tickets, UUID owner, LongSet chunks, boolean ticking,
            HoldRecord hold, boolean all) {
        for (long chunk : new LongArrayList(chunks)) {
            if (all || !hold.contains(ChunkPos.getX(chunk), ChunkPos.getZ(chunk))) {
                tickets.removeTicket(owner, chunk, ticking);
            }
        }
    }

    // Le service

    private void onServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    /**
     * L'heure où l'on compte la durée d'une prise : l'heure du <b>monde réel</b> (secondes depuis 1970), pas celle de
     * l'univers. Une prise est une ressource de la machine (des chunks chargés), pas un phénomène du monde : un univers
     * accéléré (×300 pour voir passer un jour de Luna), sauté (un opérateur avance l'heure) ou rattrapé après un arrêt ne doit
     * pas relâcher les chunks sous un travail qui, lui, se compte en secondes de la machine.
     */
    private static double now() {
        return System.currentTimeMillis() / 1000.0;
    }

    private static ChunkHold view(HoldRecord hold) {
        return new ChunkHold(hold.id(), hold.owner(), hold.dimension(), hold.minX(), hold.minZ(), hold.maxX(),
                hold.maxZ(), hold.ticking(), hold.expiresAt(), hold.reason());
    }

    @Override
    public ChunkHoldRequest request(Id dimension) {
        onServerThread();
        return new Request(Objects.requireNonNull(dimension, "dimension"));
    }

    @Override
    public Optional<ChunkHold> get(UUID id) {
        onServerThread();
        return ledger.get(Objects.requireNonNull(id, "id")).map(ChunkHolds::view);
    }

    @Override
    public List<ChunkHold> all() {
        onServerThread();
        return ledger.all().stream().map(ChunkHolds::view).toList();
    }

    @Override
    public List<ChunkHold> heldBy(UUID owner) {
        onServerThread();
        return ledger.heldBy(Objects.requireNonNull(owner, "owner")).stream().map(ChunkHolds::view).toList();
    }

    @Override
    public void release(UUID id) {
        onServerThread();
        Objects.requireNonNull(id, "id");
        HoldRecord hold = ledger.get(id).orElse(null);
        if (hold == null) {
            return;
        }
        // Le registre d'abord, sur le disque ; les billets quand le lot est acquis, jamais s'il est abandonné. La prise d'un
        // travail de constructions se relâche sans attendre le disque (voir TRANSIENT) : mesuré à 6 ms sur le fil du serveur par
        // prise, et le démarrage suivant relâche de lui-même celles qu'un arrêt a laissées.
        store.batch(!hold.reason().startsWith(TRANSIENT), () -> {
            ledger.remove(id);
            store.afterCommit(() -> unlay(hold));
        });
    }

    @Override
    public void releaseAll(UUID owner) {
        onServerThread();
        List<HoldRecord> mine = ledger.heldBy(Objects.requireNonNull(owner, "owner"));
        if (!mine.isEmpty()) {
            store.batch(true, () -> mine.forEach(hold -> release(hold.id())));
        }
    }

    /** Relâche tout ce que tient un monde qui disparaît : le registre seulement, ses billets partent avec lui. */
    void releaseWorld(Id dimension) {
        List<HoldRecord> there = ledger.in(dimension);
        if (there.isEmpty()) {
            return;
        }
        store.batch(true, () -> {
            for (HoldRecord hold : there) {
                ledger.remove(hold.id());
                store.afterCommit(() -> {
                    laying.remove(hold.id());
                    unlaying.remove(hold.id());
                });
            }
        });
    }

    /** {@return le nombre de prises de ce monde} */
    int heldIn(Id dimension) {
        return ledger.in(dimension).size();
    }

    /** Un monde vient de s'ouvrir : ses prises sont reposées (Forge remet ses billets, le reste suit au tick). */
    void opened(ServerLevel level) {
        for (HoldRecord hold : ledger.in(Convert.dimension(level))) {
            laying.put(hold.id(), new Job(hold));
        }
    }

    // Poser, lever, échoir

    void tick() {
        lift(MAX_LOOKUPS);
        lay();
        if (++ticks % EXPIRY_CHECK_TICKS == 0) {
            expire();
        }
    }

    private void lay() {
        if (laying.isEmpty()) {
            return;
        }
        int budget = SpaceConfig.HOLD_LAID_PER_TICK.get();
        int looked = 0;
        int laid = 0;
        for (Job job : new ArrayList<>(laying.values())) {
            if (laid >= budget || looked >= MAX_LOOKUPS) {
                break;
            }
            HoldRecord hold = job.hold;
            ServerLevel level = server.getLevel(Convert.levelKey(hold.dimension()));
            if (level == null || ledger.get(hold.id()).isEmpty()) {
                // Un monde absent attend : sa réouverture remet la prise dans la file.
                laying.remove(hold.id(), job);
                continue;
            }
            long total = hold.chunks();
            long width = (long) hold.maxX() - hold.minX() + 1;
            while (job.next < total && laid < budget && looked < MAX_LOOKUPS) {
                int x = (int) (hold.minX() + job.next % width);
                int z = (int) (hold.minZ() + job.next / width);
                job.next++;
                looked++;
                // Faux : le billet y est déjà (remis par Forge à l'ouverture du monde), rien n'est chargé.
                if (ForgeChunkManager.forceChunk(level, MOD, hold.id(), x, z, true, hold.ticking())) {
                    laid++;
                }
            }
            if (job.next >= total) {
                laying.remove(hold.id(), job);
            }
        }
    }

    /** Lève les billets d'une prise relâchée : tout de suite si elle est petite, sinon un morceau par tick. */
    private void unlay(HoldRecord hold) {
        laying.remove(hold.id());
        if (server.getLevel(Convert.levelKey(hold.dimension())) == null) {
            // Monde fermé : ses billets restent dans son dossier, le validateur les retirera à son ouverture.
            return;
        }
        unlaying.put(hold.id(), new Job(hold));
        lift(INLINE_LOOKUPS);
    }

    private void lift(int lookups) {
        if (unlaying.isEmpty()) {
            return;
        }
        int left = lookups;
        for (Job job : new ArrayList<>(unlaying.values())) {
            if (left <= 0) {
                break;
            }
            HoldRecord hold = job.hold;
            ServerLevel level = server.getLevel(Convert.levelKey(hold.dimension()));
            if (level == null) {
                unlaying.remove(hold.id(), job);
                continue;
            }
            long total = hold.chunks();
            long width = (long) hold.maxX() - hold.minX() + 1;
            while (job.next < total && left > 0) {
                int x = (int) (hold.minX() + job.next % width);
                int z = (int) (hold.minZ() + job.next / width);
                job.next++;
                left--;
                ForgeChunkManager.forceChunk(level, MOD, hold.id(), x, z, false, hold.ticking());
            }
            if (job.next >= total) {
                unlaying.remove(hold.id(), job);
            }
        }
    }

    private void expire() {
        List<HoldRecord> due = ledger.due(now());
        if (!due.isEmpty()) {
            store.batch(true, () -> due.forEach(hold -> release(hold.id())));
        }
    }

    // Les demandes

    private final class Request implements ChunkHoldRequest {
        private final Id dimension;
        private boolean zoned;
        private int minX;
        private int minZ;
        private int maxX;
        private int maxZ;
        @Nullable
        private UUID owner;
        private boolean ticking;
        private double lifetime = Double.POSITIVE_INFINITY;
        private String reason = "";
        private boolean used;

        private Request(Id dimension) {
            this.dimension = dimension;
        }

        @Override
        public ChunkHoldRequest chunks(int minX, int minZ, int maxX, int maxZ) {
            if (minX > maxX || minZ > maxZ) {
                throw new IllegalArgumentException("a hold needs min <= max: x " + minX + ".." + maxX + ", z " + minZ
                        + ".." + maxZ);
            }
            if (Math.abs((long) minX) > HoldRecord.MAX_COORD || Math.abs((long) maxX) > HoldRecord.MAX_COORD
                    || Math.abs((long) minZ) > HoldRecord.MAX_COORD || Math.abs((long) maxZ) > HoldRecord.MAX_COORD) {
                throw new IllegalArgumentException("a hold stays within " + HoldRecord.MAX_COORD
                        + " chunks of the centre, got x " + minX + ".." + maxX + ", z " + minZ + ".." + maxZ);
            }
            this.minX = minX;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxZ = maxZ;
            this.zoned = true;
            return this;
        }

        @Override
        public ChunkHoldRequest box(Box box) {
            Objects.requireNonNull(box, "box");
            return chunks(box.minX() >> 4, box.minZ() >> 4, box.maxX() >> 4, box.maxZ() >> 4);
        }

        @Override
        public ChunkHoldRequest owner(UUID owner) {
            this.owner = Objects.requireNonNull(owner, "owner");
            return this;
        }

        @Override
        public ChunkHoldRequest ticking(boolean ticking) {
            this.ticking = ticking;
            return this;
        }

        @Override
        public ChunkHoldRequest lifetime(double seconds) {
            if (!(seconds > 0)) {
                throw new IllegalArgumentException("a lifetime must be positive, got " + seconds);
            }
            this.lifetime = seconds;
            return this;
        }

        @Override
        public ChunkHoldRequest reason(String reason) {
            Objects.requireNonNull(reason, "reason");
            if (reason.length() > ChunkHold.MAX_REASON) {
                throw new IllegalArgumentException("a reason is " + ChunkHold.MAX_REASON + " characters at most, got "
                        + reason.length());
            }
            this.reason = reason;
            return this;
        }

        @Override
        public ChunkHold hold() {
            onServerThread();
            if (used) {
                throw new IllegalStateException("this request was already made: ask for another");
            }
            if (!zoned) {
                throw new IllegalStateException("no zone: call chunks(...) or box(...)");
            }
            if (owner == null) {
                throw new IllegalStateException("no owner: call owner(...)");
            }
            if (ticking && !SpaceConfig.HOLD_ALLOW_TICKING.get()) {
                throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED,
                        "holds that tick are off (chunks.allowTicking)");
            }
            if (server.getLevel(Convert.levelKey(dimension)) == null) {
                throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE,
                        "the world " + dimension + " is not loaded");
            }
            double expiresAt = lifetime == Double.POSITIVE_INFINITY ? lifetime : now() + lifetime;
            HoldRecord hold = new HoldRecord(UUID.randomUUID(), owner, dimension, minX, minZ, maxX, maxZ, ticking,
                    expiresAt, reason);
            // Le registre d'abord, les billets au tick, une fois le lot acquis. Il est sur le disque avant eux, sauf pour un
            // travail de constructions (voir TRANSIENT) : cette écriture forcée, mesurée à 8 ms en moyenne sur le fil du
            // serveur, était payée à chaque pose et à chaque cratère.
            int perOwner = OwnerLimits.of(server, OwnerLimit.CHUNKS, Owner.player(owner),
                    SpaceConfig.HOLD_MAX_PER_OWNER.get());
            if (perOwner == 0) {
                throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED, "this owner may hold no chunk");
            }
            Convert.refusing(() -> store.batch(!reason.startsWith(TRANSIENT), () -> {
                ledger.add(hold, perOwner, SpaceConfig.HOLD_MAX_TOTAL.get());
                store.afterCommit(() -> laying.put(hold.id(), new Job(hold)));
                return hold;
            }));
            used = true;
            return view(hold);
        }
    }
}
