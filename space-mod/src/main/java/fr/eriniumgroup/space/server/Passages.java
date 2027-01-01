package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.VesselTowLoadEvent;
import fr.eriniumgroup.space.api.event.VesselUndockEvent;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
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
import fr.eriniumgroup.space.core.fleet.Convoy;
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
import java.util.Objects;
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
 * <p>Ce qui est amarré à l'engin passe avec lui, d'un bloc ({@link Convoy}) : les liens sont défaits, chacun change de
 * monde à sa place relative, et les liens sont refaits. Qu'un seul ne passe pas, tous reviennent.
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
        /** Les véhicules emmenés, décidés au départ, et ceux qui restent. */
        private Set<UUID> followers = Set.of();
        private Set<UUID> stays = Set.of();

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
    private final List<Loose> loose = new ArrayList<>();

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
                || pending.values().stream().anyMatch(run -> run.followers.contains(vessel))
                || space.vessels().passageNote(vessel).isPresent() && !awaiting.containsKey(vessel);
    }

    /** Vrai si la note de ce véhicule attend la sauvegarde des mondes, pour les essais. */
    boolean awaitingSave(UUID vessel) {
        return awaiting.containsKey(vessel);
    }

    /** {@return les notes qui attendent ce monde, chacune avec ses dimensions encore attendues} */
    Map<UUID, Set<Id>> awaiting(Id dimension) {
        Map<UUID, Set<Id>> found = new HashMap<>();
        awaiting.forEach((vessel, unsaved) -> {
            if (unsaved.contains(dimension)) {
                found.put(vessel, unsaved);
            }
        });
        return found;
    }

    /**
     * Ce monde est sur le disque : les notes qui n'attendaient plus que lui sont effacées.
     *
     * @param dimension le monde
     * @param then      les notes qui attendaient quand il a été écrit : une note refaite depuis attend la suivante
     */
    void saved(Id dimension, Map<UUID, Set<Id>> then) {
        for (Map.Entry<UUID, Set<Id>> entry : List.copyOf(awaiting.entrySet())) {
            if (then.get(entry.getKey()) != entry.getValue()) {
                continue;
            }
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
        VesselServiceImpl.Company company;
        try {
            company = space.vessels().company(id, departure.body());
        } catch (SpaceRefusedException refused) {
            EriniumSpace.LOGGER.info("[passage] vessel {} stays: {}", id, refused.getMessage());
            blocked.put(id, (int) space.server().getTickCount() + SpaceConfig.PASSAGE_RETRY_TICKS.get());
            return false;
        }
        Map<UUID, Entity> aboard = new LinkedHashMap<>();
        departure.occupants().forEach(entity -> aboard.put(entity.getUUID(), entity));
        for (UUID follower : company.followers().keySet()) {
            if (passing(follower)) {
                return false;
            }
            Departure other = look(follower);
            if (other == null || other.from() != from) {
                return false;
            }
            other.occupants().forEach(entity -> aboard.put(entity.getUUID(), entity));
        }
        List<Entity> occupants = aboard.values().stream()
                .sorted(Comparator.comparing(entity -> entity instanceof ServerPlayer)).toList();
        Run run = new Run(order, from);
        run.followers = Set.copyOf(company.followers().keySet());
        run.stays = Set.copyOf(company.stays());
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
        for (Iterator<Loose> all = loose.iterator(); all.hasNext(); ) {
            Loose wanted = all.next();
            PilotableBody holder = member(wanted.tie.holder());
            PilotableBody other = member(wanted.tie.other());
            if (holder != null && other != null && dock(wanted.tie, holder, other)) {
                all.remove();
            } else if (wanted.left-- <= 0) {
                EriniumSpace.LOGGER.warn("[passage] the link {} could not be made again", wanted.tie.socket());
                all.remove();
            }
        }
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
        Map<UUID, Convoy> convoys = space.vessels().convoys();
        Set<UUID> followers = new HashSet<>();
        convoys.forEach((leader, convoy) -> followers.addAll(convoy.followers()));
        for (Map.Entry<UUID, Passage> note : space.vessels().passageNotes().entrySet()) {
            Convoy convoy = convoys.get(note.getKey());
            if (pending.containsKey(note.getKey()) || awaiting.containsKey(note.getKey())) {
                continue;
            }
            if (convoy != null) {
                SpaceServer.guard("convoy of vessel " + note.getKey(),
                        () -> resolve(note.getKey(), note.getValue(), convoy));
            } else if (!followers.contains(note.getKey())) {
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
        } else if (System.nanoTime() - run.started > SpaceConfig.PASSAGE_TIMEOUT_SECONDS.get() * 1_000_000_000L) {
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

    /** Un membre de ce qui passe : le véhicule qui mène, un véhicule emmené, ou un corps traîné qui n'en est pas un. */
    private static final class Member {
        /** Le véhicule, ou la clé du corps quand ce n'en est pas un. */
        private final UUID id;
        private final boolean vessel;
        private PilotableBody body;
        private final WorldPos now;
        private final WorldPos target;
        private boolean lasting = true;
        private VesselState departure;
        private VesselState arrival;
        private Map<UUID, Entity> riders = Map.of();
        private final Map<UUID, String> seats = new LinkedHashMap<>();
        private Vec3d motion;
        private Vec3d before;
        private Vec3d spin;
        private PilotableBody copy;

        private Member(UUID id, boolean vessel, PilotableBody body, WorldPos now, WorldPos target) {
            this.id = id;
            this.vessel = vessel;
            this.body = body;
            this.now = now;
            this.target = target;
        }
    }

    /** Un lien à défaire, vu du membre qui le porte, et ce qu'il faut pour le refaire. */
    private record Undone(UUID owner, BodyLink link, @Nullable Convoy.Tie tie, boolean byOther) {
    }

    /** La place d'un membre à l'arrivée : la même par rapport au meneur, tournée comme lui. */
    static WorldPos beside(WorldPos member, WorldPos leader, WorldPos target) {
        Quat turn = target.orientation().multiply(leader.orientation().conjugate());
        return new WorldPos(target.dimension(),
                target.position().plus(turn.rotate(member.position().minus(leader.position()))),
                turn.multiply(member.orientation()));
    }

    /**
     * L'état de celui qu'on emmène, d'après celui du meneur.
     *
     * @param at    la place de son engin
     * @param aside de la place du meneur à la sienne, en blocs
     */
    static VesselState follow(VesselState leader, WorldPos at, Vec3d aside) {
        if (leader instanceof VesselState.Flying flying) {
            return new VesselState.Flying(flying.around(), flying.offset().plus(aside), at.orientation(),
                    flying.velocity(), at);
        }
        if (leader instanceof VesselState.Landed landed) {
            return new VesselState.Landed(landed.body(), landed.surface(), at);
        }
        return leader;
    }

    /** Les membres après le meneur : ses véhicules, puis ce qu'ils traînent. {@code null} s'il en manque un. */
    @Nullable
    private List<Member> gather(Run run, Member leader, WorldPos target) {
        List<Member> members = new ArrayList<>(List.of(leader));
        if (!space.vessels().docked(leader.id, leader.body, run.stays).equals(run.followers)) {
            return null;
        }
        for (UUID follower : run.followers) {
            PilotableBody body = space.vessels().pilotable(follower).orElse(null);
            WorldPos at = body == null ? null : ModCalls.ask("body of vessel " + follower, null, body::location);
            FleetVessel record = space.vessels().record(follower).orElse(null);
            if (at == null || record == null || !at.dimension().equals(leader.now.dimension())) {
                return null;
            }
            Member member = new Member(follower, true, body, at, beside(at, leader.now, target));
            member.lasting = space.vessels().keepsBody(follower);
            member.departure = record.state();
            members.add(member);
        }
        // Ce que les membres traînent sans être un véhicule, de proche en proche.
        Set<UUID> known = new HashSet<>();
        members.forEach(member -> member.body.key().ifPresent(known::add));
        for (int i = 0; i < members.size(); i++) {
            for (BodyLink link : linksOf(members.get(i))) {
                UUID other = link.otherBody().orElse(null);
                if (other == null || link.otherVessel().isPresent() || !known.add(other)) {
                    continue;
                }
                PilotableBody body = AxionBridge.loose(other).orElse(null);
                WorldPos at = body == null ? null : body.location();
                if (at == null || !at.dimension().equals(leader.now.dimension())) {
                    continue;
                }
                FleetVessel holder = space.vessels().record(members.get(i).id)
                        .or(() -> space.vessels().record(leader.id)).orElse(null);
                if (holder == null) {
                    return null;
                }
                VesselTowLoadEvent event = new VesselTowLoadEvent(space.vessels().view(holder), link,
                        SpaceConfig.DOCKED_MOVE_TOGETHER.get());
                if (!ModCalls.accepted(event)) {
                    return null;
                }
                if (event.follows()) {
                    members.add(new Member(other, false, body, at, beside(at, leader.now, target)));
                }
            }
        }
        return members;
    }

    private List<BodyLink> linksOf(Member member) {
        return member.vessel ? space.vessels().linksOf(member.id, member.body)
                : ModCalls.ask("links of a body", List.<BodyLink>of(), member.body::links);
    }

    /** Tous les liens des membres : ceux entre eux seront refaits, les autres restent défaits. */
    private List<Undone> links(List<Member> members) {
        Map<UUID, UUID> byKey = new HashMap<>();
        Set<UUID> ids = new HashSet<>();
        members.forEach(member -> {
            ids.add(member.id);
            member.body.key().ifPresent(key -> byKey.put(key, member.id));
        });
        List<Undone> found = new ArrayList<>();
        Set<Set<String>> seen = new HashSet<>();
        for (Member member : members) {
            for (BodyLink link : linksOf(member)) {
                UUID other = link.anchor().isPresent() ? null
                        : link.otherVessel().filter(ids::contains)
                                .orElseGet(() -> link.otherBody().map(byKey::get).orElse(null));
                // Lu tout de suite : défaire le lien l'oublie.
                boolean outward = other == null && !space.vessels().initiated(member.id, link.socket())
                        && link.otherVessel().map(vessel -> space.vessels().initiated(vessel, link.otherSocket()))
                                .orElse(false);
                if (other == null) {
                    found.add(new Undone(member.id, link, null, outward));
                } else if (seen.add(Set.of(member.id + "/" + link.socket(), other + "/" + link.otherSocket()))) {
                    // Depuis le bout qui l'avait faite : AxionEngine garde les paramètres de sa prise.
                    boolean byOther = !space.vessels().initiated(member.id, link.socket())
                            && space.vessels().initiated(other, link.otherSocket());
                    found.add(new Undone(member.id, link, byOther
                            ? new Convoy.Tie(other, link.otherSocket(), member.id, link.socket())
                            : new Convoy.Tie(member.id, link.socket(), other, link.otherSocket()), byOther));
                }
            }
        }
        return found;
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
        Member leader = new Member(id, true, body, now, target);
        leader.lasting = space.vessels().keepsBody(id);
        leader.departure = order.departure();
        List<Member> members = gather(run, leader, target);
        if (members == null) {
            fail(run, "what is docked to it changed or may not move", veiled);
            return;
        }
        // Rien n'est touché avant de savoir que tous les corps peuvent partir : ni siège, ni attache, ni événement.
        for (Member member : members) {
            if (member.lasting && !ModCalls.allows("body of vessel " + member.id,
                    () -> member.body.canChangeWorld(to, member.target))) {
                fail(run, "its body cannot change world", veiled);
                return;
            }
            to.getChunk(block(member.target));
        }
        leader.arrival = order.arrival().apply(body, target);
        // Ce qu'on emmène, relu à l'instant : quelqu'un a pu monter ou descendre pendant le chargement. Personne si le
        // véhicule n'aura aucun corps là-bas : on ne fait pas descendre qui n'ira nulle part.
        boolean carries = leader.lasting || leader.arrival instanceof VesselState.Flying
                || leader.arrival instanceof VesselState.Landed || space.vessels().carriedOnTrips(id);
        Set<UUID> taken = new HashSet<>();
        for (Member member : members) {
            if (member != leader && member.vessel) {
                member.arrival = follow(leader.arrival, member.target, member.target.position().minus(target.position()));
            }
            if (carries) {
                Map<UUID, Entity> riders = occupants(member.body, run.from);
                riders.keySet().removeIf(entity -> !taken.add(entity));
                member.riders = riders;
                for (BodySeat seat : member.body.seats()) {
                    member.body.occupant(seat.name()).filter(riders::containsKey)
                            .ifPresent(entity -> member.seats.put(entity, seat.name()));
                }
            }
            member.motion = order.velocity() == null ? null : order.velocity().apply(member.body);
            member.before = member.body.velocity();
            member.spin = member.body.angularVelocity();
        }

        // Les liens, et les accords qu'il faut pour défaire ceux qui ne seront pas refaits, avant de rien écrire.
        List<Undone> links = links(members);
        for (Undone undone : links) {
            FleetVessel owner = space.vessels().record(undone.owner()).orElse(null);
            if (undone.tie() == null && owner != null && !ModCalls.accepted(
                    new VesselUndockEvent(space.vessels().view(owner), undone.link(), null))) {
                fail(run, "a link may not be undone", veiled);
                return;
            }
        }

        // La note d'abord, sur le disque : arrêté au milieu, on saura où chercher. Si un passage précédent attend encore
        // sa sauvegarde, c'est son départ qui compte : c'est ce que les fichiers du monde disent encore.
        run.previous = awaiting.containsKey(id) ? space.vessels().passageNote(id).orElse(null) : null;
        Map<UUID, WorldPos> cargo = new LinkedHashMap<>();
        members.stream().filter(member -> !member.vessel).forEach(member -> cargo.put(member.id, member.target));
        Convoy convoy = new Convoy(members.stream().filter(member -> member != leader && member.vessel)
                .map(member -> member.id).toList(), cargo,
                links.stream().map(Undone::tie).filter(Objects::nonNull).toList());
        if (!convoy.empty()) {
            space.vessels().noteConvoy(id, convoy);
        }
        for (Member member : members) {
            if (!member.vessel) {
                continue;
            }
            Passage previous = awaiting.containsKey(member.id)
                    ? space.vessels().passageNote(member.id).orElse(null) : null;
            space.vessels().notePassage(member.id, previous == null
                    ? new Passage(member.departure, member.arrival, Convert.dimension(run.from), member.target,
                            member.seats)
                    : new Passage(previous.departure(), member.arrival, previous.from(), member.target, member.seats));
        }

        Map<UUID, Member> byId = new LinkedHashMap<>();
        members.forEach(member -> byId.put(member.id, member));
        for (Undone undone : links) {
            Member owner = byId.get(undone.owner());
            space.vessels().acting(() -> owner.body.undock(undone.link().socket()));
            if (owner.vessel) {
                space.vessels().unlinked(owner.id, undone.link());
            }
        }
        for (Member member : members) {
            member.body.hold(HELD);
            member.riders.values().stream().filter(entity -> member.seats.containsKey(entity.getUUID()))
                    .forEach(entity -> space.vessels().acting(() -> member.body.unseat(entity)));
        }

        for (Member member : members) {
            member.copy = ModCalls.ask("body of vessel " + member.id, Optional.<PilotableBody>empty(),
                    () -> member.body.changeWorld(to, member.target)).orElse(null);
            if (member.copy == null && member.lasting) {
                // Refusé malgré tout (un autre mod a annulé le changement de monde) : chacun est remis comme il était.
                if (restore(run, members, byId, links)) {
                    fail(run, "the craft could not change world", veiled);
                } else {
                    run.copied = true;
                    pending.remove(id);
                    lift(veiled, run);
                }
                return;
            }
        }
        run.copied = true;
        for (Member member : members) {
            if (!member.vessel) {
                continue;
            }
            if (member.copy != null) {
                space.vessels().adopt(member.id, member.copy);
            }
            space.vessels().setState(member.id, member.arrival);
            if (member.copy == null) {
                // Un corps qui ne dure pas : retiré ici, refait là-bas.
                if (member.arrival instanceof VesselState.Travelling) {
                    space.vessels().travelPlace(member.id, member.target);
                }
                space.vessels().rebody(member.id);
            }
        }

        Set<UUID> carried = new HashSet<>();
        for (Member member : members) {
            // Ce qui est debout sur un engin tourne avec lui s'il a tourné pendant l'attente.
            Quat turn = member.target.orientation().multiply(member.now.orientation().conjugate());
            for (Entity entity : member.riders.values()) {
                Vec3d offset = member.seats.containsKey(entity.getUUID()) ? new Vec3d(0, 1, 0)
                        : turn.rotate(new Vec3d(entity.getX(), entity.getY(), entity.getZ())
                                .minus(member.now.position()));
                carried.add(entity.getUUID());
                SpaceServer.guard("passage of " + entity.getScoreboardName(),
                        () -> carry(entity, to, member.target.position().plus(offset)));
            }
            member.seats.forEach((entity, seat) -> space.vessels().wantSeat(member.id, entity, seat));
        }
        // Prévenu derrière le voile mais resté au départ : le voile se lève.
        lift(veiled.stream().filter(entity -> !carried.contains(entity.getUUID())).toList(), run);

        members.forEach(member -> {
            // Refait par son fournisseur, un corps qui ne dure pas peut ne pas être encore là.
            member.body = member.copy != null ? member.copy
                    : member.vessel ? space.vessels().pilotable(member.id).orElse(null) : member.body;
        });
        tie(links, byId);
        for (Member member : members) {
            if (member.copy != null && member.motion != null) {
                member.copy.unhold(HELD);
                member.copy.setMotion(member.motion, order.keepSpin() ? member.spin : Vec3d.ZERO);
            }
        }
        // La flotte est écrite, mais pas les mondes : les notes attendent leur sauvegarde pour s'effacer.
        for (Member member : members) {
            if (!member.vessel) {
                continue;
            }
            Set<Id> unsaved = new HashSet<>(Set.of(Convert.dimension(run.from), Convert.dimension(to)));
            Set<Id> earlier = awaiting.get(member.id);
            if (earlier != null) {
                unsaved.addAll(earlier);
            }
            awaiting.put(member.id, unsaved);
        }
        pending.remove(id);
        EriniumSpace.LOGGER.info("[passage] vessel {} is in {}{}", id, order.at().dimension(),
                members.size() > 1 ? " with " + (members.size() - 1) + " docked to it" : "");
        ModCalls.tell("arrival of vessel " + id, order.arrived());
        // Ceux qui voyageaient avec lui sont arrivés du même coup.
        if (leader.departure instanceof VesselState.Travelling leg
                && !(leader.arrival instanceof VesselState.Travelling)) {
            for (Member member : members) {
                if (member != leader && member.vessel && member.departure instanceof VesselState.Travelling) {
                    ModCalls.tell("arrival of vessel " + member.id,
                            () -> space.vessels().arrived(member.id, member.arrival, leg.to()));
                }
            }
        }
    }

    /**
     * Un des membres n'a pas pu partir : ceux déjà passés reviennent, chacun retrouve sa place, ses liens et son élan.
     * Faux si l'un d'eux ne peut pas revenir : les notes restent, et la reprise amènera tout le monde à l'arrivée.
     */
    private boolean restore(Run run, List<Member> members, Map<UUID, Member> byId, List<Undone> links) {
        boolean all = true;
        for (Member member : members) {
            if (member.copy == null) {
                continue;
            }
            PilotableBody back = ModCalls.ask("body of vessel " + member.id, Optional.<PilotableBody>empty(),
                    () -> member.copy.changeWorld(run.from, member.now)).orElse(null);
            if (back == null) {
                EriniumSpace.LOGGER.error("[passage] {} could not be brought back to {}", member.id,
                        run.from.dimension().location());
                all = false;
                continue;
            }
            member.body = back;
            member.copy = null;
            if (member.vessel) {
                space.vessels().adopt(member.id, back);
            }
        }
        if (!all) {
            return false;
        }
        for (Member member : members) {
            member.seats.forEach((entity, seat) -> space.vessels()
                    .acting(() -> member.body.sit(seat, member.riders.get(entity))));
            member.body.unhold(HELD);
            member.body.setMotion(member.before, member.spin);
        }
        redock(links, byId);
        return true;
    }

    /** Refait les liens entre membres ; ceux qui ne prennent pas tout de suite sont retentés. */
    private void tie(List<Undone> links, Map<UUID, Member> byId) {
        for (Undone undone : links) {
            Convoy.Tie tie = undone.tie();
            if (tie == null) {
                continue;
            }
            PilotableBody holder = byId.get(tie.holder()).body;
            PilotableBody other = byId.get(tie.other()).body;
            if (holder == null || other == null || !dock(tie, holder, other)) {
                loose.add(new Loose(tie));
            }
        }
    }

    /**
     * Un passage qui n'a pas eu lieu : les attaches défaites sont refaites, avec ce que le corps sait refaire, depuis le
     * bout qui les avait faites, et dites rétablies.
     */
    private void redock(List<Undone> links, Map<UUID, Member> byId) {
        tie(links, byId);
        for (Undone undone : links) {
            BodyLink link = undone.link();
            if (undone.tie() != null) {
                continue;
            }
            Member owner = byId.get(undone.owner());
            if (link.anchor().isPresent()) {
                boolean[] held = {false};
                ModCalls.tell("anchor of a body", () -> space.vessels().acting(
                        () -> held[0] = owner.body.anchor(link.socket(), link.anchor().get())));
                if (held[0] && owner.vessel) {
                    space.vessels().relinked(owner.id, link, false);
                } else if (!held[0]) {
                    EriniumSpace.LOGGER.warn("[passage] the anchor {} could not be made again", link.socket());
                }
                continue;
            }
            // Vers l'extérieur du convoi.
            PilotableBody other = link.otherVessel().flatMap(space.vessels()::pilotable).orElse(null);
            if (other == null) {
                EriniumSpace.LOGGER.warn("[passage] the link {} could not be made again: nothing to hold it to",
                        link.socket());
                continue;
            }
            boolean byOther = undone.byOther();
            DockResult[] result = {DockResult.REFUSED};
            ModCalls.tell("dock of a body", () -> space.vessels().acting(
                    () -> result[0] = byOther ? other.dock(link.otherSocket(), owner.body, link.socket())
                            : owner.body.dock(link.socket(), other, link.otherSocket())));
            if (DockResult.DOCKED.equals(result[0])) {
                space.vessels().relinked(owner.id, link, byOther);
            } else {
                EriniumSpace.LOGGER.warn("[passage] the link {} could not be made again: {}", link.socket(),
                        result[0].reason());
            }
        }
    }

    /** Refait un lien du convoi et le dit aux véhicules qu'il tient ; faux s'il n'a pas pris. */
    private boolean dock(Convoy.Tie tie, PilotableBody holder, PilotableBody other) {
        UUID holds = holder.key().orElse(null);
        UUID held = other.key().orElse(null);
        boolean there = holds != null && held != null && ModCalls.ask("links of a body", List.<BodyLink>of(),
                holder::links).stream().anyMatch(link -> link.socket().equals(tie.socket())
                        && link.otherBody().map(held::equals).orElse(false));
        DockResult[] result = {there ? DockResult.DOCKED : DockResult.REFUSED};
        if (!there) {
            ModCalls.tell("dock of a body", () -> space.vessels().acting(
                    () -> result[0] = holder.dock(tie.socket(), other, tie.otherSocket())));
        }
        if (!DockResult.DOCKED.equals(result[0])) {
            return false;
        }
        boolean holderVessel = space.vessels().record(tie.holder()).isPresent();
        boolean otherVessel = space.vessels().record(tie.other()).isPresent();
        if (holderVessel) {
            space.vessels().relinked(tie.holder(), BodyLink.builder(tie.socket())
                    .otherVessel(otherVessel ? tie.other() : null).otherBody(held).otherSocket(tie.otherSocket())
                    .build(), false);
        } else if (otherVessel) {
            space.vessels().relinked(tie.other(), BodyLink.builder(tie.otherSocket()).otherBody(holds)
                    .otherSocket(tie.socket()).build(), false);
        }
        return true;
    }

    /** Un lien qu'on n'a pas encore pu refaire. */
    private static final class Loose {
        private final Convoy.Tie tie;
        private int left = INSIST_TICKS;

        private Loose(Convoy.Tie tie) {
            this.tie = tie;
        }
    }

    /** Le corps d'un membre, véhicule ou non. */
    @Nullable
    private PilotableBody member(UUID id) {
        return space.vessels().record(id).isPresent() ? space.vessels().pilotable(id).orElse(null)
                : AxionBridge.loose(id).orElse(null);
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
        for (UUID follower : run.followers) {
            if (!awaiting.containsKey(follower)) {
                space.vessels().clearPassage(follower);
            }
        }
        if (run.previous != null) {
            space.vessels().notePassage(id, run.previous);
        } else if (!awaiting.containsKey(id)) {
            space.vessels().clearPassage(id);
        }
        blocked.put(id, ticks + SpaceConfig.PASSAGE_RETRY_TICKS.get());
        EriniumSpace.LOGGER.info("[passage] vessel {} stays: {}", id, reason);
        ModCalls.tell("failed passage of vessel " + id, run.order.failed());
    }

    /** Vrai pour un véhicule retiré, ou une épave : il n'a pas d'engin à attendre. */
    private boolean lost(UUID id) {
        return space.vessels().record(id).map(space.vessels()::view).filter(vessel -> !vessel.wrecked()).isEmpty();
    }

    /** Une note sans passage en cours, d'avant un arrêt : l'engin dit s'il est arrivé. */
    private void resolve(UUID id, Passage note) {
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        if (lost(id)) {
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

    /**
     * Les notes d'un convoi, d'avant un arrêt : une fois tous les engins là, si l'un est arrivé les autres le
     * rejoignent, sinon tous restent ; puis les liens sont refaits. Rien ne se décide tant qu'il en manque un.
     */
    private void resolve(UUID leader, Passage note, Convoy convoy) {
        Map<UUID, Passage> notes = new LinkedHashMap<>();
        notes.put(leader, note);
        convoy.followers().forEach(id -> space.vessels().passageNote(id).ifPresent(found -> notes.put(id, found)));
        notes.keySet().removeIf(this::lost);
        Map<UUID, PilotableBody> bodies = new LinkedHashMap<>();
        boolean missing = false;
        List<UUID> ids = new ArrayList<>(notes.keySet());
        ids.addAll(convoy.towed().keySet());
        for (UUID id : ids) {
            PilotableBody body = member(id);
            if (body == null) {
                missing = true;
            } else {
                bodies.put(id, body);
            }
        }
        if (notes.isEmpty()) {
            space.vessels().clearPassage(leader);
            return;
        }
        if (missing) {
            if (ticks - searching.computeIfAbsent(leader, unused -> ticks) < SEARCH_TICKS) {
                notes.values().forEach(each -> {
                    load(each.at());
                    departure(each).ifPresent(this::load);
                });
                convoy.towed().values().forEach(this::load);
            }
            return;
        }
        searching.remove(leader);
        Id destination = note.at().dimension();
        boolean arrived = bodies.values().stream().anyMatch(body -> body.location().dimension().equals(destination));
        if (arrived) {
            ServerLevel to = Convert.level(space.server(), destination);
            for (Map.Entry<UUID, PilotableBody> entry : bodies.entrySet()) {
                WorldPos at = notes.containsKey(entry.getKey()) ? notes.get(entry.getKey()).at()
                        : convoy.towed().get(entry.getKey());
                if (entry.getValue().location().dimension().equals(destination)) {
                    continue;
                }
                PilotableBody copy = to == null ? null : ModCalls.ask("body of vessel " + entry.getKey(),
                        Optional.<PilotableBody>empty(), () -> entry.getValue().changeWorld(to, at)).orElse(null);
                if (copy == null) {
                    load(at);
                    return;
                }
                entry.setValue(copy);
            }
        }
        notes.forEach((id, each) -> {
            PilotableBody body = bodies.get(id);
            space.vessels().setState(id, arrived ? each.arrival() : each.departure());
            space.vessels().adopt(id, body);
            if (arrived) {
                each.seats().forEach((entity, seat) -> space.vessels().wantSeat(id, entity, seat));
            }
            VesselState state = space.vessels().record(id).orElseThrow().state();
            if (state instanceof VesselState.Flying || state instanceof VesselState.Landed) {
                body.unhold(HELD);
            }
        });
        for (Convoy.Tie tie : convoy.ties()) {
            PilotableBody holder = bodies.get(tie.holder());
            PilotableBody other = bodies.get(tie.other());
            if (holder != null && other != null && !dock(tie, holder, other)) {
                loose.add(new Loose(tie));
            }
        }
        convoy.followers().forEach(space.vessels()::clearPassage);
        space.vessels().clearPassage(leader);
        EriniumSpace.LOGGER.warn("[passage] vessel {} and what was docked to it were found {}", leader,
                arrived ? "arrived, or brought to where the others are" : "where they left from");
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
