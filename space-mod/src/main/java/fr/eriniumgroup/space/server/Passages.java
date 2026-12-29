package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.VesselUndockEvent;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.BodySeat;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.transit.TransitRequest;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Passage;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/**
 * Les engins qui passent d'un monde à un autre avec leur équipage et leur état. L'arrivée est chargée d'abord, sans
 * bloquer le tick ; puis, d'un seul tick : on vérifie que le corps peut changer de monde (avant de toucher à quoi que ce
 * soit), une note est écrite, les attaches sont défaites, les occupants descendent, l'engin change de monde, et chacun
 * retrouve sa place. Un échec laisse tout au départ : occupants rassis, attaches refaites, voile levé.
 *
 * <p>La note reste écrite après un passage réussi jusqu'à ce que les deux mondes aient été sauvegardés : la flotte est
 * écrite aussitôt, mais les chunks et les joueurs seulement à la sauvegarde suivante, et un arrêt brutal entre-temps
 * laisse l'engin dans un monde et le véhicule dans l'autre. Une note trouvée au démarrage est résolue par l'endroit où
 * est réellement l'engin : arrivé, il est où le passage le menait ; resté, le véhicule reprend l'état d'avant. Fil du
 * serveur.
 */
final class Passages {
    /** La cause d'immobilisation d'un engin pendant son passage, puis tant que son véhicule n'est pas en vol. */
    static final Id HELD = new Id(EriniumSpace.ID, "passage");
    private static final int ARRIVAL_RADIUS = 2;
    /** Les ticks avant de retenter un passage qui a échoué. */
    private static final int RETRY_TICKS = 100;
    private static final long MAXIMUM_NANOS = 30_000_000_000L;
    /** Au-delà, une note dont l'engin ne se montre pas ne tient plus de chunks ; elle reste. */
    private static final int SEARCH_TICKS = 600;
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("eriniumspace_passage", Comparator.comparingLong(ChunkPos::toLong), 40);

    /**
     * Ce qu'on demande.
     *
     * @param vessel    le véhicule
     * @param to        le monde d'arrivée
     * @param at        la place d'arrivée ; son orientation n'est que celle du moment de la demande
     * @param departure l'état du véhicule avant le passage, celui qu'une note retrouvée après un arrêt lui rend si l'engin
     *                  n'est pas parti
     * @param arrival   l'état du véhicule une fois arrivé, lu juste avant la copie, avec la place d'arrivée telle qu'elle
     *                  sera (orientation relue à cet instant)
     * @param velocity  la vitesse à reposer à l'arrivée, ou {@code null} pour laisser l'engin immobilisé
     * @param heading   ce qu'on fait de l'orientation que l'engin a au moment de la copie (il a pu tourner pendant les
     *                  44 ticks du voile), ou {@code null} pour imposer celle de {@code at}
     * @param keepSpin  vrai pour rendre à l'engin sa vitesse de rotation d'avant la copie
     * @param wanted    vrai tant que le passage a encore lieu d'être
     * @param veil      le voile montré à ce qui est à bord
     * @param arrived   ce qu'on fait une fois l'engin arrivé
     * @param failed    ce qu'on fait quand rien n'est parti
     */
    record Order(UUID vessel, ServerLevel to, WorldPos at, VesselState departure,
            BiFunction<PilotableBody, WorldPos, VesselState> arrival,
            @Nullable Function<PilotableBody, Vec3d> velocity, @Nullable UnaryOperator<Quat> heading, boolean keepSpin,
            Predicate<FleetVessel> wanted, Veil veil, Runnable arrived, Runnable failed) {
    }

    /**
     * Le voile d'un passage : son effet, ce qu'il reçoit, et les ticks qu'il demande (-1 : ceux du serveur).
     */
    record Veil(Id effect, CompoundTag data, int minimumTicks) {
        /** Le voile du moteur, dans ce sens. */
        static Veil atmosphere(boolean exit) {
            CompoundTag data = new CompoundTag();
            data.putBoolean("exit", exit);
            return new Veil(TransitService.ATMOSPHERE, data, -1);
        }
    }

    private static final class Run {
        private final Order order;
        private final ServerLevel from;
        private final long started = System.nanoTime();
        /** Vrai quand des occupants attendent derrière le voile : c'est lui qui donne le moment. */
        private boolean veiled;
        /** La note d'un passage précédent, pas encore sauvegardée, que celui-ci a recouverte. */
        @Nullable
        private Passage previous;
        /** Vrai une fois l'engin copié dans l'autre monde. */
        private boolean copied;

        private Run(Order order, ServerLevel from) {
            this.order = order;
            this.from = from;
        }
    }

    private final SpaceServer space;
    private final Map<UUID, Run> pending = new LinkedHashMap<>();
    /** Depuis quand on cherche l'engin de chaque note restée. */
    private final Map<UUID, Integer> searching = new HashMap<>();
    private final Map<UUID, Integer> blocked = new HashMap<>();
    /**
     * Les passages faits dont la note reste écrite : les dimensions qui n'ont pas encore été sauvegardées depuis. Un
     * véhicule dans ce cas n'est pas « en passage » : il vole, se pose, repart.
     */
    private final Map<UUID, Set<Id>> awaiting = new HashMap<>();
    private int ticks;
    /** Les vitesses choisies par un mod qu'un engin arrivé n'a pas encore prises. */
    private final Map<UUID, Insisted> insisted = new LinkedHashMap<>();
    private static final int INSIST_TICKS = 100;

    private static final class Insisted {
        private final Vec3d motion;
        private int left = INSIST_TICKS;
        private boolean asked;

        private Insisted(Vec3d motion) {
            this.motion = motion;
        }
    }

    Passages(SpaceServer space) {
        this.space = space;
    }

    /** Vrai tant que l'engin de ce véhicule est entre deux mondes, ou qu'on ne sait pas encore où il est. */
    boolean passing(UUID vessel) {
        return pending.containsKey(vessel)
                || space.vessels().passageNote(vessel).isPresent() && !awaiting.containsKey(vessel);
    }

    /** Vrai si la note de ce véhicule attend la sauvegarde des mondes, pour les essais. */
    boolean awaitingSave(UUID vessel) {
        return awaiting.containsKey(vessel);
    }

    /** Un monde vient d'être sauvegardé : les notes qui n'attendaient plus que lui sont effacées. */
    void saved(Id dimension) {
        for (Map.Entry<UUID, Set<Id>> entry : List.copyOf(awaiting.entrySet())) {
            entry.getValue().remove(dimension);
            if (entry.getValue().isEmpty()) {
                awaiting.remove(entry.getKey());
                space.vessels().clearPassage(entry.getKey());
            }
        }
    }

    /** Vrai pendant le délai qui suit un échec. */
    boolean blocked(UUID vessel) {
        Integer until = blocked.get(vessel);
        return until != null && ticks < until;
    }

    /** Les places que des passages en cours vont occuper dans ce monde. */
    List<Vec3d> heading(Id dimension) {
        return pending.values().stream().map(run -> run.order.at()).filter(at -> at.dimension().equals(dimension))
                .map(WorldPos::position).toList();
    }

    /** Charge les chunks de cette place un moment, pour qu'un engin qui y attend se montre. */
    void load(WorldPos at) {
        ServerLevel level = Convert.level(space.server(), at.dimension());
        if (level != null) {
            ChunkPos chunk = new ChunkPos(block(at));
            level.getChunkSource().addRegionTicket(TICKET, chunk, ARRIVAL_RADIUS + 1, chunk);
        }
    }

    /**
     * Vrai si l'engin de ce véhicule peut partir maintenant : il n'est pas déjà en passage, son corps est chargé, et
     * personne à bord n'est déjà dans un autre transit. Se demande avant d'interroger les mods sur le passage, pour ne
     * pas les interroger à chaque tour d'un passage que rien ne laisse partir.
     */
    boolean ready(UUID id) {
        return look(id) != null;
    }

    /** Le corps et le monde de départ de ce véhicule s'il peut partir, sinon {@code null}. */
    @Nullable
    private Departure look(UUID id) {
        if (passing(id)) {
            return null;
        }
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        if (body == null) {
            return null;
        }
        WorldPos now = ModCalls.ask("body of vessel " + id, null, body::location);
        ServerLevel from = now == null ? null : Convert.level(space.server(), now.dimension());
        if (from == null) {
            return null;
        }
        List<Entity> occupants = List.copyOf(occupants(body, from).values());
        if (occupants.stream().anyMatch(entity -> space.transits().pending(entity.getUUID()))) {
            return null;
        }
        return new Departure(body, from, occupants);
    }

    private record Departure(PilotableBody body, ServerLevel from, List<Entity> occupants) {
    }

    /** Faux si ce véhicule n'a pas d'engin à faire passer maintenant. */
    boolean start(Order order) {
        UUID id = order.vessel();
        Departure departure = look(id);
        if (departure == null || departure.from() == order.to()) {
            return false;
        }
        ServerLevel from = departure.from();
        List<Entity> occupants = departure.occupants();
        Run run = new Run(order, from);
        pending.put(id, run);
        if (!occupants.isEmpty()) {
            run.veiled = true;
            TransitRequest request = space.transits().request(order.to(), block(order.at()));
            if (order.veil().minimumTicks() >= 0) {
                request.minimumTicks(order.veil().minimumTicks());
            }
            request.passengers(occupants).preload(ARRIVAL_RADIUS)
                    .effect(order.veil().effect(), order.veil().data())
                    .validIf(entity -> entity.isAlive() && pending.get(id) == run)
                    .mover(moved -> swap(run, moved))
                    .start().whenComplete((moved, error) -> {
                        // Annulé avant le déplacement : rien n'est parti.
                        if (pending.get(id) == run) {
                            fail(run, "the veil was cancelled", List.of());
                        }
                    });
        }
        return true;
    }

    /** Ce qui est assis ou debout sur l'engin, les créatures d'abord : la première mène le voile. */
    private Map<UUID, Entity> occupants(PilotableBody body, ServerLevel level) {
        List<Entity> all = new ArrayList<>();
        ModCalls.tell("riders of a vessel body", () -> {
            for (BodySeat seat : body.seats()) {
                body.occupant(seat.name()).map(entity -> Convert.entity(space.server(), entity)).ifPresent(all::add);
            }
            all.addAll(body.carried());
        });
        all.sort(Comparator.comparing(entity -> entity instanceof ServerPlayer));
        Map<UUID, Entity> present = new LinkedHashMap<>();
        all.stream().filter(entity -> entity.isAlive() && entity.level() == level)
                .forEach(entity -> present.put(entity.getUUID(), entity));
        return present;
    }

    /**
     * Redit à l'engin de ce véhicule la vitesse qu'un mod lui a choisie, jusqu'à ce qu'il la prenne. AxionEngine retient
     * un engin tant que ses chunks ne sont pas prêts, et jette alors une vitesse imposée sans composante horizontale.
     */
    void insist(UUID vessel, Vec3d motion) {
        insisted.put(vessel, new Insisted(motion));
    }

    /** À chaque tick. */
    void repeatMotions() {
        for (Iterator<Map.Entry<UUID, Insisted>> all = insisted.entrySet().iterator(); all.hasNext(); ) {
            Map.Entry<UUID, Insisted> entry = all.next();
            Insisted wanted = entry.getValue();
            PilotableBody body = space.vessels().pilotable(entry.getKey()).orElse(null);
            if (body == null || pending.containsKey(entry.getKey()) || wanted.left-- <= 0) {
                all.remove();
                continue;
            }
            double close = Math.max(0.6, Math.min(2, wanted.motion.length() * 0.25));
            if (wanted.asked && body.velocity().minus(wanted.motion).length() <= close) {
                all.remove();
                continue;
            }
            wanted.asked = true;
            SpaceServer.guard("velocity of vessel " + entry.getKey(),
                    () -> body.setMotion(wanted.motion, body.angularVelocity()));
        }
    }

    void tick() {
        // Les délais se comptent en ticks du jeu, et ce tick ne tourne que tous les dix.
        ticks = (int) space.server().getTickCount();
        for (Run run : List.copyOf(pending.values())) {
            SpaceServer.guard("passage of vessel " + run.order.vessel(), () -> tick(run));
        }
        awaiting.keySet().removeIf(id -> space.vessels().passageNote(id).isEmpty());
        for (Map.Entry<UUID, Passage> note : space.vessels().passageNotes().entrySet()) {
            if (!pending.containsKey(note.getKey()) && !awaiting.containsKey(note.getKey())) {
                SpaceServer.guard("passage note of vessel " + note.getKey(),
                        () -> resolve(note.getKey(), note.getValue()));
            }
        }
    }

    private void tick(Run run) {
        Order order = run.order;
        boolean wanted = space.vessels().record(order.vessel()).filter(order.wanted()).isPresent();
        if (!wanted) {
            fail(run, "the vessel changed", List.of());
            return;
        }
        if (run.veiled) {
            return;
        }
        ChunkPos chunk = new ChunkPos(block(order.at()));
        order.to().getChunkSource().addRegionTicket(TICKET, chunk, ARRIVAL_RADIUS + 1, chunk);
        if (order.to().isPositionEntityTicking(block(order.at()))) {
            swap(run, List.of());
        } else if (System.nanoTime() - run.started > MAXIMUM_NANOS) {
            fail(run, "arrival chunks not loaded in time", List.of());
        }
    }

    /** Tout le passage, d'un seul tick. */
    private void swap(Run run, List<Entity> veiled) {
        UUID id = run.order.vessel();
        if (pending.get(id) != run) {
            lift(veiled, run);
            return;
        }
        try {
            exchange(run, veiled);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("[passage] vessel {} failed half-way", id, e);
            if (run.copied) {
                // L'engin est parti : la note reste, et c'est l'endroit où il est qui dira quoi faire.
                pending.remove(id);
                lift(veiled, run);
            } else {
                fail(run, "an error", veiled);
            }
        }
    }

    private void exchange(Run run, List<Entity> veiled) {
        Order order = run.order;
        UUID id = order.vessel();
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        FleetVessel vessel = space.vessels().record(id).filter(order.wanted()).orElse(null);
        WorldPos now = body == null ? null : ModCalls.ask("body of vessel " + id, null, body::location);
        if (vessel == null || now == null || !now.dimension().equals(Convert.dimension(run.from))) {
            fail(run, "the craft is not where it left from", veiled);
            return;
        }
        ServerLevel to = order.to();
        // L'orientation de maintenant : l'engin a pu tourner pendant que le voile se levait.
        WorldPos target = order.heading() == null ? order.at()
                : new WorldPos(order.at().dimension(), order.at().position(), order.heading().apply(now.orientation()));
        boolean lasting = space.vessels().keepsBody(id);
        // Rien n'est touché avant de savoir que le corps peut partir : ni siège, ni attache, ni événement.
        if (lasting && !ModCalls.allows("body of vessel " + id, () -> body.canChangeWorld(to, target))) {
            fail(run, "its body cannot change world", veiled);
            return;
        }
        to.getChunk(block(target));

        VesselState arrival = order.arrival().apply(body, target);
        // Ce qu'on emmène, relu à l'instant : quelqu'un a pu monter ou descendre pendant le chargement. Personne si le
        // véhicule n'aura aucun corps là-bas : on ne fait pas descendre qui n'ira nulle part.
        boolean carries = lasting || arrival instanceof VesselState.Flying || arrival instanceof VesselState.Landed
                || space.vessels().carriedOnTrips(id);
        Map<UUID, Entity> riders = carries ? occupants(body, run.from) : Map.of();
        Map<UUID, String> seats = new LinkedHashMap<>();
        if (carries) {
            for (BodySeat seat : body.seats()) {
                body.occupant(seat.name()).filter(riders::containsKey)
                        .ifPresent(entity -> seats.put(entity, seat.name()));
            }
        }
        Vec3d motion = order.velocity() == null ? null : order.velocity().apply(body);
        Vec3d before = body.velocity();
        Vec3d spin = body.angularVelocity();

        // La note d'abord, sur le disque : arrêté au milieu, on saura où chercher. Si un passage précédent attend encore
        // sa sauvegarde, c'est son départ qui compte : c'est ce que les fichiers du monde disent encore.
        Passage previous = awaiting.containsKey(id) ? space.vessels().passageNote(id).orElse(null) : null;
        run.previous = previous;
        Passage note = previous == null
                ? new Passage(order.departure(), arrival, Convert.dimension(run.from), target, seats)
                : new Passage(previous.departure(), arrival, previous.from(), target, seats);
        space.vessels().notePassage(id, note);

        List<Undone> links = detach(vessel, body);
        if (links == null) {
            fail(run, "a link may not be undone", veiled);
            return;
        }
        body.hold(HELD);
        riders.values().stream().filter(entity -> seats.containsKey(entity.getUUID()))
                .forEach(entity -> space.vessels().acting(() -> body.unseat(entity)));

        PilotableBody copy = ModCalls.ask("body of vessel " + id, Optional.<PilotableBody>empty(),
                () -> body.changeWorld(to, target)).orElse(null);
        if (copy == null && lasting) {
            // Refusé malgré tout (un autre mod a annulé le changement de monde) : chacun est remis comme il était.
            seats.forEach((entity, seat) -> space.vessels().acting(() -> body.sit(seat, riders.get(entity))));
            body.unhold(HELD);
            body.setMotion(before, spin);
            redock(id, body, links);
            fail(run, "the craft could not change world", veiled);
            return;
        }
        run.copied = true;
        if (copy != null) {
            space.vessels().adopt(id, copy);
        }
        space.vessels().setState(id, arrival);
        if (copy == null) {
            // Un corps qui ne dure pas : retiré ici, refait là-bas.
            if (arrival instanceof VesselState.Travelling) {
                space.vessels().travelPlace(id, target);
            }
            space.vessels().rebody(id);
        }

        Vec3d origin = target.position();
        // Ce qui est debout sur l'engin tourne avec lui s'il a tourné pendant l'attente.
        Quat turn = target.orientation().multiply(now.orientation().conjugate());
        for (Entity entity : riders.values()) {
            Vec3d offset = seats.containsKey(entity.getUUID()) ? new Vec3d(0, 1, 0)
                    : turn.rotate(new Vec3d(entity.getX(), entity.getY(), entity.getZ()).minus(now.position()));
            SpaceServer.guard("passage of " + entity.getScoreboardName(),
                    () -> carry(entity, to, origin.plus(offset)));
        }
        seats.forEach((entity, seat) -> space.vessels().wantSeat(id, entity, seat));
        // Prévenu derrière le voile mais resté au départ : le voile se lève.
        lift(veiled.stream().filter(entity -> !riders.containsKey(entity.getUUID())).toList(), run);

        if (copy != null && motion != null) {
            copy.unhold(HELD);
            copy.setMotion(motion, order.keepSpin() ? spin : Vec3d.ZERO);
        }
        // La flotte est écrite, mais pas les mondes : la note attend leur sauvegarde pour s'effacer.
        Set<Id> unsaved = new HashSet<>(Set.of(Convert.dimension(run.from), Convert.dimension(to)));
        Set<Id> earlier = awaiting.get(id);
        if (earlier != null) {
            unsaved.addAll(earlier);
        }
        awaiting.put(id, unsaved);
        pending.remove(id);
        EriniumSpace.LOGGER.info("[passage] vessel {} is in {}", id, order.at().dimension());
        ModCalls.tell("arrival of vessel " + id, order.arrived());
    }

    /**
     * Défait ce qui tient à l'engin et rend ce qu'il tenait. {@code null}, sans rien défaire, si un mod s'y oppose.
     */
    @Nullable
    private List<Undone> detach(FleetVessel vessel, PilotableBody body) {
        List<BodyLink> links = space.vessels().linksOf(vessel.id(), body);
        for (BodyLink link : links) {
            if (!ModCalls.accepted(new VesselUndockEvent(space.vessels().view(vessel), link, null))) {
                return null;
            }
        }
        List<Undone> undone = new ArrayList<>();
        links.forEach(link -> {
            // Qui l'a faite, à lire avant que le service oublie la prise.
            boolean byOther = !space.vessels().initiated(vessel.id(), link.socket())
                    && link.otherVessel().map(other -> space.vessels().initiated(other, link.otherSocket())).orElse(false);
            undone.add(new Undone(link, byOther));
            space.vessels().acting(() -> body.undock(link.socket()));
            space.vessels().unlinked(vessel.id(), link);
        });
        return undone;
    }

    /** Une attache défaite pour un passage, et si elle avait été faite depuis l'autre bout. */
    private record Undone(BodyLink link, boolean byOther) {
    }

    /**
     * Un passage qui n'a pas eu lieu : les attaches défaites sont refaites, avec ce que le corps sait refaire, depuis le
     * bout qui les avait faites (AxionEngine garde les paramètres de la prise d'où l'attache part), et dites rétablies.
     */
    private void redock(UUID vessel, PilotableBody body, List<Undone> links) {
        for (Undone undone : links) {
            BodyLink link = undone.link();
            PilotableBody other = link.otherVessel().flatMap(space.vessels()::pilotable).orElse(null);
            if (other == null) {
                EriniumSpace.LOGGER.warn("[passage] the link {} could not be made again: nothing to hold it to",
                        link.socket());
                continue;
            }
            DockResult[] result = {DockResult.REFUSED};
            ModCalls.tell("dock of a body", () -> space.vessels().acting(
                    () -> result[0] = undone.byOther() ? other.dock(link.otherSocket(), body, link.socket())
                            : body.dock(link.socket(), other, link.otherSocket())));
            if (DockResult.DOCKED.equals(result[0])) {
                space.vessels().relinked(vessel, link, undone.byOther());
            } else {
                EriniumSpace.LOGGER.warn("[passage] the link {} could not be made again: {}", link.socket(),
                        result[0].reason());
            }
        }
    }

    /** Le voile levé pour ceux qui l'attendent : un client resterait couvert jusqu'à son délai sans cela. */
    private void lift(Collection<Entity> veiled, Run run) {
        veiled.stream().filter(ServerPlayer.class::isInstance).map(ServerPlayer.class::cast)
                .filter(player -> !player.hasDisconnected()).forEach(player -> SpaceNetwork.transit(player,
                        SpaceNetwork.TRANSIT_ABORT, run.from.dimension().location(), null, new CompoundTag()));
    }

    private void carry(Entity entity, ServerLevel to, Vec3d at) {
        Transits.unbound(entity);
        entity.stopRiding();
        entity.teleportTo(to, at.x(), at.y(), at.z(), Set.of(), entity.getYRot(), entity.getXRot());
        Entity there = entity.isRemoved() ? to.getEntity(entity.getUUID()) : entity;
        if (there != null) {
            there.resetFallDistance();
            there.setDeltaMovement(0, 0, 0);
        }
    }

    /**
     * Rien n'est parti : l'engin et l'équipage restent au départ, le voile se lève pour ceux qu'il couvre, et un
     * passage précédent encore en attente de sauvegarde retrouve sa note.
     */
    private void fail(Run run, String reason, Collection<Entity> veiled) {
        UUID id = run.order.vessel();
        if (pending.remove(id) != run) {
            return;
        }
        lift(veiled, run);
        if (run.previous != null) {
            space.vessels().notePassage(id, run.previous);
        } else if (!awaiting.containsKey(id)) {
            space.vessels().clearPassage(id);
        }
        blocked.put(id, ticks + RETRY_TICKS);
        EriniumSpace.LOGGER.info("[passage] vessel {} stays: {}", id, reason);
        ModCalls.tell("failed passage of vessel " + id, run.order.failed());
    }

    /** Une note sans passage en cours, d'avant un arrêt : l'engin dit s'il est arrivé. */
    private void resolve(UUID id, Passage note) {
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        if (space.vessels().record(id).isEmpty()) {
            space.vessels().clearPassage(id);
            return;
        }
        if (body == null) {
            // Ses chunks, d'arrivée et de départ, sont chargés un temps : s'il est dans l'un, il se montrera.
            if (ticks - searching.computeIfAbsent(id, unused -> ticks) < SEARCH_TICKS) {
                load(note.at());
                departure(note).ifPresent(this::load);
            }
            return;
        }
        searching.remove(id);
        WorldPos now = body.location();
        if (now.dimension().equals(note.at().dimension())) {
            // Arrivé : le véhicule est comme le passage l'a voulu.
            space.vessels().setState(id, note.arrival());
            space.vessels().adopt(id, body);
            note.seats().forEach((entity, seat) -> space.vessels().wantSeat(id, entity, seat));
        } else if (now.dimension().equals(note.from())) {
            // Resté au départ (le monde d'arrivée n'a pas été sauvegardé, ou la copie n'a pas eu lieu) : le véhicule
            // reprend l'état d'avant, et son engin n'a plus de raison d'être immobilisé.
            space.vessels().setState(id, note.departure());
            space.vessels().adopt(id, body);
            EriniumSpace.LOGGER.warn("[passage] vessel {} was found where it left from: it is as it was before", id);
        }
        VesselState state = space.vessels().record(id).orElseThrow().state();
        // À l'arrêt, libre ou en trajet, son engin reste immobilisé.
        if (state instanceof VesselState.Flying || state instanceof VesselState.Landed) {
            body.unhold(HELD);
        }
        space.vessels().clearPassage(id);
    }

    /** La place que le véhicule avait au départ, quand l'état d'avant la dit. */
    private static Optional<WorldPos> departure(Passage note) {
        return note.departure() instanceof VesselState.Landed landed ? Optional.of(landed.at())
                : note.departure() instanceof VesselState.Flying flying ? Optional.of(flying.at()) : Optional.empty();
    }

    private static BlockPos block(WorldPos at) {
        return Convert.block(at.position());
    }
}
