package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.FlightStrayEvent;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.TrajectoryLoadingRule;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.flight.FlightGrid;
import fr.eriniumgroup.space.api.layouts.FlightArrangement;
import fr.eriniumgroup.space.core.flight.FlightGroups;
import fr.eriniumgroup.space.core.flight.FlightMath;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.MinecraftForge;

/**
 * Les véhicules en vol. AxionEngine (ou le mod du corps) les fait voler dans la zone de vol de leur système ; d'après
 * ce chemin, le moteur tient leur place dans l'espace, met les voisins dans une même case, ramène chaque groupe près de
 * l'origine de sa case, immobilise ceux que personne ne regarde et repêche les joueurs restés sans siège. Fil du serveur.
 */
final class Flights {
    static final Id UNMANNED = new Id(EriniumSpace.ID, "unmanned");
    /** Tient les chunks d'un engin que le moteur doit déplacer ou faire apparaître ; expire seul. */
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("eriniumspace_flight", Comparator.comparingLong(ChunkPos::toLong), 40);
    /** Le temps qu'un véhicule parti en vol sans corps tient ses chunks pour en recevoir un. */
    private static final int EMBODY_TICKS = 600;
    private static final double AT_REST = 0.01;
    /**
     * Les ticks laissés à un engin qui vient de sauter avant de le déplacer encore : ce qui est debout dessus n'est
     * de nouveau compté comme porté qu'après s'y être reposé.
     */
    private static final int SETTLE_TICKS = 5;
    /** Le rayon du billet d'un engin : les entités tournent sur les 3 x 3 chunks autour de lui. */
    private static final int KEPT_RADIUS = 3;
    /** Les chunks tenus devant un engin le sont tous les tant de blocs, et pas plus loin que cela. */
    private static final double AHEAD_STEP = 32;
    /** Le temps de vol devant un engin où AxionEngine exige un chunk prêt, sans quoi il le tient sur place (R-649). */
    private static final double GUARD_SECONDS = 0.1;
    /** Les blocs que cette garde regarde au plus, quelle que soit la vitesse. */
    private static final double GUARD_BLOCKS = 1024;
    /** Une vitesse tombée d'un coup sous cette part d'elle-même n'est pas un freinage. */
    private static final double DROPPED = 0.05;
    /** Les ticks laissés à un engin tenu pour repartir une fois sa course prête ; au-delà, il s'est vraiment arrêté. */
    private static final int REST_TICKS = 20;
    /** Les ticks laissés à un corps revenu avec son chunk pour dire sa vitesse. */
    private static final int BACK_TICKS = 2;
    /** Le temps au plus qu'on attend les chunks d'une arrivée avant d'y déplacer un engin quand même. */
    private static final int PRELOAD_TICKS = 100;
    /** La marge en hauteur au moins qu'une dimension de vol laisse sous ses cases : le plancher du réglage. */
    private static final int LEAST_MARGIN = 8;

    private final SpaceServer space;
    /** Ce que le moteur sait d'un corps en vol depuis qu'il le voit ; rien après un redémarrage. */
    private final Map<UUID, Seen> seen = new HashMap<>();
    /** Depuis quel tick un véhicule en vol attend son premier corps. */
    private final Map<UUID, Integer> wanted = new HashMap<>();
    private final Map<UUID, Integer> strays = new HashMap<>();
    /** Les engins dont on fait charger la course. */
    private final Map<UUID, Loading> loading = new HashMap<>();
    /** Les règles de chargement de course dont la panne a déjà été dite. */
    private final Set<Id> failedRules = new HashSet<>();
    /** Les zones dont l'environnement et l'échelle sont posés, par dimension. */
    private final Map<Id, FlightZone> applied = new HashMap<>();
    private final Set<String> told = new HashSet<>();
    private Map<Id, FlightZone> zones = Map.of();
    /** La liste des zones des datapacks qu'on a lue, pour ne la relire que si elle change. */
    private Map<Id, FlightZone> read;
    private Universe readIn;
    private List<Double> readWith = List.of();
    private int ticks;

    private static final class Seen {
        /** Sa place dans la zone au tick précédent. */
        private Vec3d last;
        /** Arrêté, par nous ou parce que ses chunks ne tournaient pas ; inconnu à la première vue. */
        @Nullable
        private Boolean held;
        /** Le tick de son dernier saut, 0 pour aucun. */
        private int jumped;
        /** Ses chunks ne tournaient pas : revenu à l'arrêt, sa vitesse lui est rendue. */
        private boolean stalled;
        /** L'attente des chunks où le déplacer, {@code null} sans attente. */
        @Nullable
        private Wait waiting;
        /** La vitesse qui dit où il va : la sienne, ou celle d'avant quand elle vient de tomber d'un coup. */
        private Vec3d course = Vec3d.ZERO;
        /** Les ticks depuis lesquels sa course est prête alors que sa vitesse est tombée. */
        private int rested;

        private Seen(Vec3d at) {
            last = at;
        }
    }

    /** Une attente avant un déplacement : depuis quel tick et quelle place, et le dernier tick où on l'a voulue. */
    private static final class Wait {
        private final int since;
        private final Vec3d from;
        private int last;

        private Wait(int since, Vec3d from) {
            this.since = since;
            this.from = from;
        }
    }

    /** Une demande de chargement de course en cours. */
    private static final class Loading {
        private final PilotableBody body;
        /** Le tick de la dernière demande, qui dure {@code flight.trajectoryTicks}. */
        private int asked;
        /** Le dernier tick où cet engin en voulait. */
        private int wanted;

        private Loading(PilotableBody body) {
            this.body = body;
        }
    }

    /** Un véhicule en vol le temps d'un tick. */
    private static final class Craft {
        private final FleetVessel record;
        private final VesselState.Flying before;
        @Nullable
        private final PilotableBody body;
        private final FlightZone zone;
        /** Faux tant que les chunks où il est ne tournent pas : il est alors arrêté et sa vitesse ne veut rien dire. */
        private boolean ticking;
        private Ref around;
        private Vec3d offset;
        private Vec3d velocity;
        private WorldPos at;
        private SpacePos position;

        private Craft(FleetVessel record, VesselState.Flying state, @Nullable PilotableBody body, FlightZone zone) {
            this.record = record;
            this.before = state;
            this.body = body;
            this.zone = zone;
            this.around = state.around();
            this.offset = state.offset();
            this.velocity = state.velocity();
            this.at = state.at();
        }

        private UUID id() {
            return record.id();
        }

        private VesselState.Flying state() {
            return new VesselState.Flying(around, offset,
                    body == null ? before.orientation() : at.orientation(), velocity, at);
        }
    }

    Flights(SpaceServer space) {
        this.space = space;
        refresh();
    }

    // Zones

    boolean isZone(Id dimension) {
        return zones.containsKey(dimension);
    }

    /** {@return la zone de vol de ce monde, ou {@code null}} */
    @Nullable
    FlightZone zone(Id dimension) {
        return zones.get(dimension);
    }

    Optional<FlightZone> zoneOf(Id system) {
        refresh();
        return zones.values().stream().filter(zone -> zone.system().equals(system)).findFirst();
    }

    /** Les zones des data packs que les réglages et ce serveur permettent ; leur environnement est posé. */
    private void refresh() {
        Universe universe = space.universe().universe();
        // Les datapacks et l'univers ne changent qu'à un /reload : sans nouvelle liste, les zones sont celles d'avant.
        Map<Id, FlightZone> listed = Definitions.flightZones();
        List<Double> limits = List.of(SpaceConfig.JOIN_DISTANCE.get(), SpaceConfig.SPLIT_DISTANCE.get(),
                SpaceConfig.RECENTER_RADIUS.get(), SpaceConfig.RECENTER_HEIGHT.get());
        if (listed == read && universe == readIn && limits.equals(readWith)) {
            apply();
            return;
        }
        read = listed;
        readIn = universe;
        readWith = limits;
        Map<Id, FlightZone> usable = new LinkedHashMap<>();
        Set<Id> systems = new HashSet<>();
        List<Notice> problems = new ArrayList<>();
        Definitions.flightZones().forEach((file, zone) -> {
            Optional<Notice> problem = problem(zone, universe, usable.keySet(), systems);
            if (problem.isPresent()) {
                problems.add(Notice.of("data.flight_zone_file", "flight zone %1$s: %2$s", file, problem.get()));
            } else {
                usable.put(zone.dimension(), zone);
                systems.add(zone.system());
            }
        });
        for (Notice problem : problems) {
            if (told.add(problem.text())) {
                EriniumSpace.LOGGER.error("Refused {}", problem.text());
            }
        }
        Definitions.flightProblems(problems);
        usable.values().forEach(this::tellMargin);
        zones = usable;
        apply();
    }

    private static double join(FlightZone zone) {
        return zone.grouping().joinDistance().orElseGet(SpaceConfig.JOIN_DISTANCE::get);
    }

    private static double split(FlightZone zone) {
        return zone.grouping().splitDistance().orElseGet(SpaceConfig.SPLIT_DISTANCE::get);
    }

    private static double radius(FlightZone zone) {
        return zone.grouping().recenterRadius().orElseGet(SpaceConfig.RECENTER_RADIUS::get);
    }

    private static double height(FlightZone zone) {
        return zone.grouping().recenterHeight().orElseGet(SpaceConfig.RECENTER_HEIGHT::get);
    }

    private Optional<Notice> problem(FlightZone zone, Universe universe, Set<Id> dimensions, Set<Id> systems) {
        double join = join(zone);
        double split = split(zone);
        double radius = radius(zone);
        // Les distances ne contraignent que le rangement du moteur : celui d'un mod répond de ses cases.
        boolean ours = zone.grouping().arrangement().isEmpty();
        ServerLevel level = Convert.level(space.server(), zone.dimension());
        Notice said = null;
        if (level == null) {
            said = Notice.of("flight.no_dimension", "this server has no dimension %1$s", zone.dimension());
        } else if (dimensions.contains(zone.dimension()) || systems.contains(zone.system())) {
            said = Notice.of("flight.taken", "another zone already takes its dimension or its system");
        } else if (universe.bodies().stream().anyMatch(body -> body.surfaces().stream()
                .anyMatch(surface -> surface.dimension().equals(zone.dimension())))) {
            said = Notice.of("flight.surface_world", "%1$s is the world of a surface", zone.dimension());
        } else if (!ours && EriniumSpace.registrations().flightArrangements
                .get(zone.grouping().arrangement().get()).isEmpty()) {
            said = Notice.of("flight.no_arrangement", "no flight arrangement %1$s is declared",
                    zone.grouping().arrangement().get());
        } else if (ours && !(join < split && split < zone.near())) {
            said = Notice.of("flight.distances", "flight.joinDistance < flight.splitDistance < near is required: "
                    + "%1$s, %2$s, %3$s", join, split, zone.near());
        } else if (ours && !(zone.cellSpacing() - 2 * radius - 2 * split > zone.far())) {
            said = Notice.of("flight.spacing", "cell_spacing - 2 * flight.recenterRadius - 2 * flight.splitDistance "
                    + "must be over 'far': %1$s - %2$s - %3$s is not over %4$s", zone.cellSpacing(), 2 * radius, 2 * split,
                    zone.far());
        } else if (zone.height() - LEAST_MARGIN < level.getMinBuildHeight()
                || zone.height() >= level.getMaxBuildHeight()) {
            said = Notice.of("flight.height", "height %1$s must stay %2$s blocks over the floor %3$s and under the "
                    + "roof %4$s of the dimension", zone.height(), LEAST_MARGIN, level.getMinBuildHeight(),
                    level.getMaxBuildHeight());
        }
        return Optional.ofNullable(said);
    }

    /** La marge en hauteur de cette zone : la réglée, ou ce que le plancher de sa dimension laisse. */
    private double heightMargin(FlightZone zone) {
        double wanted = height(zone);
        ServerLevel level = Convert.level(space.server(), zone.dimension());
        return level == null ? wanted : FlightMath.margin(wanted, zone.height(), level.getMinBuildHeight());
    }

    /** Dit une fois qu'une dimension est trop peu profonde pour la marge réglée. */
    private void tellMargin(FlightZone zone) {
        double used = heightMargin(zone);
        String said = "flight zone of " + zone.dimension() + ": flight.recenterHeight " + height(zone)
                + " does not fit over the floor of the dimension under cells at height " + zone.height() + ", " + used
                + " blocks are used (a lower min_y in its dimension type gives the full margin)";
        if (used < height(zone) && told.add(said)) {
            EriniumSpace.LOGGER.warn("{}", said);
        }
    }

    private void apply() {
        if (!AxionBridge.ready()) {
            return;
        }
        for (Id dimension : List.copyOf(applied.keySet())) {
            if (!zones.containsKey(dimension)) {
                SpaceServer.guard("flight zone " + dimension, () -> {
                    AxionBridge.clearZone(dimension);
                    space.axionEnvironments().forget(dimension);
                });
                applied.remove(dimension);
            }
        }
        zones.forEach((dimension, zone) -> {
            if (!zone.equals(applied.get(dimension))) {
                SpaceServer.guard("flight zone " + dimension, () -> {
                    AxionBridge.zone(dimension, zone.scale(), zone.near(), zone.far());
                    space.axionEnvironments().flightZone(zone);
                    applied.put(dimension, zone);
                });
            }
        });
    }

    /** Une case de la zone qu'aucun véhicule n'occupe ni ne va occuper, ni un engin qu'un véhicule y a laissé. */
    FlightGrid.Cell freeCell(FlightZone zone) {
        Set<FlightGrid.Cell> used = new HashSet<>();
        for (FleetVessel vessel : space.vessels().records()) {
            WorldPos flying = vessel.state() instanceof VesselState.Flying state ? state.at() : null;
            WorldPos body = vessel.bodyLink().map(Embodiment::at).orElse(null);
            for (WorldPos at : Arrays.asList(flying, body)) {
                if (at != null && at.dimension().equals(zone.dimension())) {
                    used.add(FlightGrid.at(zone, at.position()));
                }
            }
        }
        space.passages().heading(zone.dimension()).forEach(at -> used.add(FlightGrid.at(zone, at)));
        space.vessels().travelPlaces(zone.dimension()).forEach(at -> used.add(FlightGrid.at(zone, at)));
        space.vessels().strays(zone.dimension()).forEach(at -> used.add(FlightGrid.at(zone, at)));
        return FlightGrid.free(used);
    }

    /** Le moteur ne mène plus ce corps : s'il le reprend, il le voit pour la première fois. */
    void letGo(UUID vessel) {
        seen.remove(vessel);
    }

    /** Ce véhicule vient de partir en vol : ses chunks sont tenus le temps qu'il reçoive un corps. */
    void expect(UUID vessel) {
        wanted.put(vessel, space.server().getTickCount());
    }

    /**
     * Met dans l'espace, à cette pose, un véhicule en vol : sa place dans la zone ne change pas. Faux s'il ne vole pas
     * dans le système de la pose.
     */
    boolean relocate(UUID id, Pose pose) {
        Vessel vessel = space.vessels().get(id).orElse(null);
        if (vessel == null || !(vessel.state() instanceof VesselState.Flying flying)) {
            return false;
        }
        FlightZone zone = zones.get(flying.at().dimension());
        if (zone == null || !zone.system().equals(pose.position().system())) {
            return false;
        }
        double time = space.simulation().clock().time();
        MotionContext context = space.places().context(time);
        Ref around = frame(pose.position(), zone, time);
        return context.poseOf(around).map(centre -> {
            space.vessels().flightState(id, new VesselState.Flying(around,
                    pose.position().relativeTo(centre.position()), pose.orientation(), flying.velocity(), flying.at()));
            return true;
        }).orElse(false);
    }

    /**
     * {@return où est dans l'espace ce bloc d'un monde de vol : la place du véhicule le plus proche dans sa parcelle,
     * décalée d'un mètre par bloc ; vide hors d'un monde de vol et dans une parcelle sans véhicule}
     */
    Optional<Pose> poseAt(Id dimension, BlockPos pos) {
        FlightZone zone = zones.get(dimension);
        if (zone == null) {
            return Optional.empty();
        }
        Vec3d block = new Vec3d(pos.getX(), pos.getY(), pos.getZ());
        FlightGrid.Cell cell = FlightGrid.at(zone, block);
        FleetVessel nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (FleetVessel vessel : space.vessels().flying()) {
            if (vessel.state() instanceof VesselState.Flying flying && flying.at().dimension().equals(dimension)
                    && FlightGrid.at(zone, flying.at().position()).equals(cell)) {
                double distance = block.minus(flying.at().position()).length();
                if (distance < best) {
                    nearest = vessel;
                    best = distance;
                }
            }
        }
        if (nearest == null) {
            return Optional.empty();
        }
        Vec3d aside = block.minus(((VesselState.Flying) nearest.state()).at().position());
        UUID id = nearest.id();
        return space.places().context(space.simulation().clock().time()).poseOf(Ref.vessel(id))
                .map(craft -> Pose.at(craft.position().plus(aside)));
    }

    /** Ce depuis quoi compter une place : l'astre dans la sphère duquel elle est, sinon le système. */
    Ref frame(SpacePos position, FlightZone zone, double time) {
        return space.universe().universe().dominantBodyAt(position, time).map(body -> Ref.body(body.id()))
                .orElseGet(() -> Ref.system(zone.system()));
    }

    // Tick

    void tick() {
        ticks++;
        refresh();
        if (zones.isEmpty()) {
            stopLoading();
            return;
        }
        double time = space.simulation().clock().time();
        MotionContext context = space.places().context(time);
        Map<UUID, Craft> crafts = read(context);
        seen.keySet().retainAll(crafts.keySet());
        wanted.keySet().retainAll(crafts.keySet());
        for (FlightZone zone : zones.values()) {
            List<Craft> here = crafts.values().stream()
                    .filter(craft -> craft.zone == zone && craft.position != null).toList();
            arrange(zone, here);
            for (List<Craft> group : cells(zone, here).values()) {
                anchor(zone, group, context, time);
                attend(zone, group);
            }
        }
        stopLoading();
        // Le seul endroit où une place écrite est un chemin parcouru : partout ailleurs, c'est un saut.
        space.collisions().gliding(() -> crafts.values()
                .forEach(craft -> space.vessels().flightState(craft.id(), craft.state())));
        int sync = SpaceConfig.FLIGHT_SYNC_TICKS.get();
        if (ticks % sync == 0) {
            crafts.values().stream().filter(craft -> craft.body != null).forEach(this::show);
        }
        recall(crafts);
    }

    /** Ce que chaque corps a fait depuis le tick précédent. */
    private Map<UUID, Craft> read(MotionContext context) {
        Map<UUID, Craft> crafts = new LinkedHashMap<>();
        double maxStep = SpaceConfig.MAX_STEP.get();
        for (FleetVessel vessel : space.vessels().flying()) {
            VesselState.Flying state = (VesselState.Flying) vessel.state();
            FlightZone zone = zones.get(state.at().dimension());
            if (zone == null || space.passages().passing(vessel.id())) {
                continue;
            }
            PilotableBody body = space.vessels().pilotable(vessel.id()).orElse(null);
            WorldPos now = body == null ? null : ModCalls.ask("body of vessel " + vessel.id(), null, body::location);
            if (now != null && !now.dimension().equals(zone.dimension())) {
                now = null;
            }
            Craft craft = new Craft(vessel, state, now == null ? null : body, zone);
            ServerLevel level = Convert.level(space.server(), zone.dimension());
            craft.ticking = now != null && level != null
                    && level.isPositionEntityTicking(Convert.block(now.position()));
            if (now == null) {
                seen.remove(vessel.id());
            } else {
                wanted.remove(vessel.id());
                Seen known = seen.get(vessel.id());
                if (known == null) {
                    // Première vue : pas de chemin à compter, et sa vitesse est celle qu'on avait notée.
                    seen.put(vessel.id(), new Seen(now.position()));
                } else {
                    double limit = maxStep;
                    if (!craft.ticking) {
                        // Ses chunks ne tournent pas : ce qui est dessus se repose après.
                        known.stalled = true;
                        known.jumped = ticks;
                    }
                    // Le chemin fait compte même alors : AxionEngine avance un engin dans un chunk pas encore éveillé,
                    // et un chemin oublié change son orbite.
                    if (Boolean.FALSE.equals(known.held)) {
                        double factor = ModCalls.ask("body of vessel " + vessel.id(), 1.0, body::distanceFactor);
                        Vec3d velocity = ModCalls.ask("body of vessel " + vessel.id(), state.velocity(),
                                body::velocity);
                        // Un engin rapide fait plus de chemin par tick que maxStep : sa vitesse dit ce qui est du vol.
                        limit = FlightMath.stepLimit(maxStep, Math.max(velocity.isFinite() ? velocity.length() : 0,
                                state.velocity().length()), factor);
                        craft.offset = FlightMath.advance(state.offset(), known.last, now.position(), factor, limit);
                        // Au tick qui suit un saut, AxionEngine dit encore zéro. Dans un chunk pas encore éveillé,
                        // l'engin avance et prend de la vitesse : elle compte, tant qu'il en dit une.
                        boolean told = craft.ticking ? ticks - known.jumped > 1 && !known.stalled
                                : velocity.length() >= AT_REST && !now.position().equals(known.last);
                        if (velocity.isFinite() && told) {
                            craft.velocity = velocity;
                        }
                    }
                    if (now.position().minus(known.last).length() > limit) {
                        known.jumped = ticks;
                    }
                    known.last = now.position();
                }
                craft.at = now;
            }
            craft.position = context.poseOf(craft.around)
                    .map(centre -> centre.position().plus(craft.offset)).orElse(null);
            crafts.put(vessel.id(), craft);
        }
        return crafts;
    }

    /** Vrai si ce véhicule a sauté à ce tick : sa place n'est pas au bout d'un chemin. */
    boolean jumped(UUID id) {
        Seen known = seen.get(id);
        return known != null && known.jumped == ticks;
    }

    /** Le rangement d'un mod : seuls ceux qui peuvent bouger, à des places finies ; une erreur ne déplace personne. */
    private static Map<UUID, Vec3d> arrangedBy(FlightArrangement mod, FlightZone zone,
            List<FlightGroups.Unit> arranged, FlightGroups.Limits limits) {
        Set<UUID> movable = arranged.stream().filter(FlightGroups.Unit::movable).map(FlightGroups.Unit::id)
                .collect(Collectors.toSet());
        Map<UUID, Vec3d> moves = ModCalls.ask("flight arrangement of " + zone.dimension(), Map.<UUID, Vec3d>of(),
                () -> Map.copyOf(mod.arrange(zone, List.copyOf(arranged), limits)));
        Map<UUID, Vec3d> kept = new LinkedHashMap<>();
        new TreeMap<>(moves).forEach((id, to) -> {
            if (movable.contains(id) && to.isFinite()) {
                kept.put(id, to);
            }
        });
        return kept;
    }

    /** Rapproche, sépare et recentre ; ce qui est attaché ne fait qu'un. */
    private void arrange(FlightZone zone, List<Craft> here) {
        Map<UUID, Craft> byId = new HashMap<>();
        here.forEach(craft -> byId.put(craft.id(), craft));
        Map<UUID, List<Craft>> units = new LinkedHashMap<>();
        Set<UUID> taken = new HashSet<>();
        // Ceux qui ont un corps d'abord : c'est par l'un d'eux qu'on déplace le tout.
        List<Craft> order = here.stream().sorted(Comparator.comparing((Craft craft) -> craft.body == null)
                .thenComparing(craft -> -craft.record.crew().size()).thenComparing(Craft::id)).toList();
        for (Craft first : order) {
            if (!taken.add(first.id())) {
                continue;
            }
            List<Craft> unit = new ArrayList<>(List.of(first));
            for (int i = 0; i < unit.size(); i++) {
                PilotableBody body = unit.get(i).body;
                if (body == null) {
                    continue;
                }
                for (BodyLink link : space.vessels().linksOf(unit.get(i).id(), body)) {
                    link.otherVessel().map(byId::get).filter(other -> taken.add(other.id())).ifPresent(unit::add);
                }
            }
            units.put(first.id(), unit);
        }
        List<FlightGroups.Unit> arranged = new ArrayList<>();
        SpacePos common = SpacePos.origin(zone.system());
        units.forEach((id, unit) -> arranged.add(new FlightGroups.Unit(id, unit.get(0).at.position(),
                unit.get(0).position.relativeTo(common), unit.stream().allMatch(this::settled) && unit.get(0).body != null,
                unit.stream().mapToInt(craft -> craft.record.crew().size()).sum())));
        FlightGroups.Limits limits =
                new FlightGroups.Limits(radius(zone), heightMargin(zone), join(zone), split(zone));
        Map<UUID, Vec3d> moves = zone.grouping().arrangement()
                .flatMap(id -> EriniumSpace.registrations().flightArrangements.get(id))
                .map(mod -> arrangedBy(mod, zone, arranged, limits))
                .orElseGet(() -> FlightGroups.arrange(zone, arranged, limits));
        moves.forEach((id, to) -> {
            List<Craft> unit = units.get(id);
            Craft leader = unit.get(0);
            Vec3d by = to.minus(leader.at.position());
            SpaceServer.guard("moving vessel " + id, () -> {
                if (!ready(zone, unit, leader, to, by)) {
                    return;
                }
                space.vessels().moveInZone(Objects.requireNonNull(leader.body),
                        new WorldPos(zone.dimension(), to, leader.at.orientation()));
                for (Craft craft : unit) {
                    craft.at = new WorldPos(zone.dimension(), craft.at.position().plus(by), craft.at.orientation());
                    if (craft != leader && craft.body != null) {
                        space.vessels().settle(craft.body, craft.at);
                    }
                    Seen known = seen.get(craft.id());
                    if (known != null) {
                        // Ce saut n'est pas du chemin.
                        known.last = craft.at.position();
                        known.jumped = ticks;
                    }
                }
            });
        });
    }

    /**
     * L'arrivée d'abord, et la course de chacun depuis elle : déplacé dans des chunks qui ne tournent pas, ou devant eux,
     * un engin s'arrêterait net. Faux tant qu'on les attend. Il avance pendant ce temps : passé un rayon de recentrage de
     * plus, sa course n'est plus attendue, l'arrivée seule l'est, sans quoi un engin très rapide sortirait de sa case.
     * Remonté ou redescendu sur place, il garde ses chunks et sa course : rien n'est attendu de plus, il tombe peut-être.
     */
    private boolean ready(FlightZone zone, List<Craft> unit, Craft leader, Vec3d to, Vec3d by) {
        ServerLevel level = Convert.level(space.server(), zone.dimension());
        Seen known = seen.get(leader.id());
        if (level == null || known == null) {
            return false;
        }
        boolean across = Math.hypot(by.x(), by.z()) >= 1;
        boolean there = true;
        boolean ahead = true;
        // Ce qui lui est attaché arrive d'un seul bloc : ses chunks d'arrivée aussi, sans quoi AxionEngine les charge
        // d'un coup pendant le saut.
        for (Craft member : unit) {
            Vec3d arrival = member == leader ? to : member.at.position().plus(by);
            keep(level, new ChunkPos(Convert.block(arrival)));
            there &= awake(level, arrival);
            ahead &= !across || member.body == null || keepAhead(level, member, arrival);
        }
        Wait wait = known.waiting;
        if (wait == null || ticks - wait.last > PRELOAD_TICKS) {
            // La première, ou celle d'un déplacement auquel on a renoncé depuis longtemps.
            wait = new Wait(ticks, leader.at.position());
            known.waiting = wait;
        }
        wait.last = ticks;
        boolean gone = leader.at.position().minus(wait.from).length() > radius(zone);
        if (ticks - wait.since < PRELOAD_TICKS && !(there && (ahead || gone))) {
            return false;
        }
        known.waiting = null;
        return true;
    }

    /** Vrai si le chunk de cette place tourne et a ses entités : AxionEngine n'y laisse pas entrer un engin avant. */
    private static boolean awake(ServerLevel level, Vec3d at) {
        BlockPos block = Convert.block(at);
        return level.isPositionEntityTicking(block) && level.areEntitiesLoaded(ChunkPos.asLong(block));
    }

    /** Vrai s'il n'a pas sauté à l'instant ; un engin sans corps ne bouge pas. */
    private boolean settled(Craft craft) {
        Seen known = seen.get(craft.id());
        return known == null || known.jumped == 0 || ticks - known.jumped >= SETTLE_TICKS;
    }

    private static void keep(ServerLevel level, ChunkPos chunk) {
        level.getChunkSource().addRegionTicket(TICKET, chunk, KEPT_RADIUS, chunk);
    }

    private static Map<FlightGrid.Cell, List<Craft>> cells(FlightZone zone, List<Craft> here) {
        Map<FlightGrid.Cell, List<Craft>> cells = new LinkedHashMap<>();
        here.forEach(craft -> cells.computeIfAbsent(FlightGrid.at(zone, craft.at.position()),
                cell -> new ArrayList<>()).add(craft));
        return cells;
    }

    /** Un groupe compte depuis un même repère, celui de l'astre qui domine le plus peuplé de ses engins. */
    private void anchor(FlightZone zone, List<Craft> group, MotionContext context, double time) {
        Craft leader = group.stream().min(Comparator.comparing((Craft craft) -> craft.body == null)
                .thenComparing(craft -> -craft.record.crew().size()).thenComparing(Craft::id)).orElseThrow();
        if (!celestial(leader.around)) {
            return;
        }
        Ref frame = frame(leader.position, zone, time);
        context.poseOf(frame).ifPresent(centre -> group.stream()
                .filter(craft -> celestial(craft.around) && !craft.around.equals(frame)).forEach(craft -> {
                    craft.offset = craft.position.relativeTo(centre.position());
                    craft.around = frame;
                }));
    }

    /** Un repère qu'un mod a choisi (véhicule, objet) est laissé. */
    private static boolean celestial(Ref ref) {
        return ref.kind().equals(Ref.BODY) || ref.kind().equals(Ref.SYSTEM);
    }

    /** Quelqu'un à bord ou près : le groupe vole, et ses chunks sont tenus. Personne : il attend. */
    private void attend(FlightZone zone, List<Craft> group) {
        ServerLevel level = Convert.level(space.server(), zone.dimension());
        if (level == null) {
            return;
        }
        double nearby = SpaceConfig.NEARBY_RADIUS.get();
        boolean attended = space.server().getPlayerList().getPlayers().stream()
                .filter(player -> player.level() == level)
                .anyMatch(player -> group.stream().anyMatch(craft ->
                        craft.record.crew().stream().map(CrewMember::entity).anyMatch(player.getUUID()::equals)
                                || player.position().distanceTo(Convert.position(craft.at.position())) <= nearby));
        for (Craft craft : group) {
            if (craft.body == null) {
                Integer since = wanted.get(craft.id());
                if (attended || since != null && space.server().getTickCount() - since < EMBODY_TICKS) {
                    keep(level, new ChunkPos(Convert.block(craft.at.position())));
                }
                continue;
            }
            boolean held = !attended && SpaceConfig.HOLD_UNMANNED.get() && holds(craft.record);
            if (!held) {
                keep(level, new ChunkPos(Convert.block(craft.at.position())));
                boolean ready = keepAhead(level, craft, craft.at.position());
                Seen known = Objects.requireNonNull(seen.get(craft.id()));
                known.rested = ready && dropped(craft, known) ? known.rested + 1 : 0;
                loadAhead(zone, craft, craft.body);
            }
            if (craft.ticking) {
                hold(craft, held);
                resume(craft);
            }
        }
    }

    /**
     * Les chunks où sa vitesse le mène sont demandés d'avance : entré dans des chunks absents, il s'arrêterait. Celui que la
     * garde d'AxionEngine regarde devant lui l'est aussi, avec la même avance.
     *
     * @param from d'où sa course part : là où il est, ou là où on va le déplacer
     * @return vrai si tous tournent déjà
     */
    private boolean keepAhead(ServerLevel level, Craft craft, Vec3d from) {
        double factor = Math.max(1, ModCalls.ask("body of vessel " + craft.id(), 1.0,
                Objects.requireNonNull(craft.body)::distanceFactor));
        Vec3d way = course(craft);
        double speed = way.length();
        double length = Math.min(speed * SpaceConfig.PRELOAD_SECONDS.get() / factor, SpaceConfig.PRELOAD_BLOCKS.get())
                + Math.min(speed * GUARD_SECONDS / factor, GUARD_BLOCKS);
        boolean ticking = true;
        for (double along = AHEAD_STEP; along < length + AHEAD_STEP; along += AHEAD_STEP) {
            double reached = Math.min(along, length);
            Vec3d at = from.plus(way.scale(reached / speed));
            Vec3d before = from.plus(way.scale(Math.max(0, reached - AHEAD_STEP / 2) / speed));
            keep(level, new ChunkPos(Convert.block(at)));
            ticking &= awake(level, at) && awake(level, before);
        }
        return ticking;
    }

    /**
     * {@return la vitesse qui dit où va cet engin} Tenu devant un chunk pas prêt (R-649), il dit presque zéro et repartira
     * avec toute sa vitesse : on garde celle d'avant, sans quoi le chunk qu'il attend ne serait plus demandé et il y
     * resterait. S'il ne repart pas une fois sa course prête, il s'est vraiment arrêté.
     */
    private Vec3d course(Craft craft) {
        Seen known = Objects.requireNonNull(seen.get(craft.id()));
        if (!dropped(craft, known) || known.rested > REST_TICKS) {
            known.course = craft.velocity;
        }
        return known.course;
    }

    private static boolean dropped(Craft craft, Seen known) {
        return craft.velocity.length() < known.course.length() * DROPPED;
    }

    /**
     * Fait charger la course d'un engin par ce qui le simule : devant un chunk pas prêt, il attend et repart avec sa
     * vitesse. AxionEngine ne le fait de lui-même que pour un véhicule conduit : un autre entre dans le chunk, y perd son
     * corps, et le retrouve plus tard sans la dernière poussée.
     */
    private void loadAhead(FlightZone zone, Craft craft, PilotableBody body) {
        if (!loads(zone, craft, body)) {
            return;
        }
        Loading known = loading.get(craft.id());
        boolean first = known == null || known.body != body;
        if (first) {
            known = new Loading(body);
            loading.put(craft.id(), known);
        }
        known.wanted = ticks;
        int lasts = SpaceConfig.TRAJECTORY_TICKS.get();
        if (first || ticks - known.asked >= lasts / 2) {
            known.asked = ticks;
            if (!ModCalls.ask("path of vessel " + craft.id(), false, () -> body.loadAhead(lasts))
                    && told.add("trajectory loading")) {
                EriniumSpace.LOGGER.warn("The path of vessel {} is not loaded ahead of it: AxionEngine refuses it"
                        + " (world.trajectory.allow_api is false or one of its limits is 0) or its body cannot. Said"
                        + " once", craft.id());
            }
        }
    }

    /** {@return si la course de cet engin est à charger : le réglage, puis les règles des mods, la dernière décidant} */
    private boolean loads(FlightZone zone, Craft craft, PilotableBody body) {
        Body around = craft.around.kind().equals(Ref.BODY)
                ? space.universe().universe().body(Id.parse(craft.around.key())).orElse(null) : null;
        boolean wanted = switch (SpaceConfig.TRAJECTORY_LOADING.at(new SettingPlace(zone.dimension(), around))) {
            case OFF -> false;
            case UNDRIVEN -> !ModCalls.ask("body of vessel " + craft.id(), false, body::loadsOwnPath);
            case ALL -> true;
        };
        for (TrajectoryLoadingRule rule : EriniumSpace.registrations().trajectoryLoadingRules.all()) {
            try {
                wanted = rule.loads(space.vessels().view(craft.record), wanted);
            } catch (RuntimeException | LinkageError error) {
                if (failedRules.add(rule.id())) {
                    EriniumSpace.LOGGER.error("The trajectory loading ignores {}, which failed; said once", rule.id(),
                            error);
                }
            }
        }
        return wanted;
    }

    /** Retire la demande des engins qui n'en veulent plus : posés, partis, retenus, conduits, retirés. */
    private void stopLoading() {
        loading.entrySet().removeIf(entry -> {
            if (entry.getValue().wanted == ticks) {
                return false;
            }
            SpaceServer.guard("path of vessel " + entry.getKey(), entry.getValue().body::stopLoadingAhead);
            return true;
        });
    }

    /**
     * Après des chunks arrêtés, un engin qui reste à l'arrêt reprend sa vitesse. Revenu avec son chunk, il dit encore zéro
     * alors que ce qui le simule lui rend la sienne, plus juste que celle qu'on a notée : on lui en laisse le temps.
     */
    private void resume(Craft craft) {
        Seen known = seen.get(craft.id());
        if (known == null || !known.stalled || Boolean.TRUE.equals(known.held)) {
            return;
        }
        PilotableBody body = Objects.requireNonNull(craft.body);
        if (ticks - known.jumped <= BACK_TICKS && craft.velocity.length() >= AT_REST
                && ModCalls.ask("body of vessel " + craft.id(), Vec3d.ZERO, body::velocity).length() < AT_REST) {
            return;
        }
        known.stalled = false;
        SpaceServer.guard("resuming vessel " + craft.id(), () -> {
            if (craft.velocity.length() >= AT_REST && body.velocity().length() < AT_REST) {
                body.setMotion(craft.velocity, Vec3d.ZERO);
            }
        });
    }

    private boolean holds(FleetVessel vessel) {
        VesselType type = EriniumSpace.registrations().vesselTypes.get(vessel.type()).orElse(null);
        return type == null || ModCalls.ask("unattended rule of " + vessel.type(), true,
                () -> type.holdWhenUnattended(space.vessels().view(vessel)));
    }

    private void hold(Craft craft, boolean held) {
        Seen known = seen.get(craft.id());
        if (known == null || Boolean.valueOf(held).equals(known.held)) {
            return;
        }
        PilotableBody body = Objects.requireNonNull(craft.body);
        SpaceServer.guard("holding vessel " + craft.id(), () -> {
            if (held) {
                body.hold(UNMANNED);
            } else {
                body.unhold(UNMANNED);
                // Rendu au mouvement, un engin repart à l'arrêt : sa vitesse lui est rendue. À la première vue, un
                // engin qui bouge déjà est laissé tel quel.
                if (craft.velocity.length() >= AT_REST
                        && (known.held != null || body.velocity().length() < AT_REST)) {
                    body.setMotion(craft.velocity, Vec3d.ZERO);
                }
            }
            known.held = held;
        });
    }

    /** L'équipage voit son véhicule à cette cadence, sans attendre le prochain envoi général. */
    private void show(Craft craft) {
        for (CrewMember member : craft.record.crew()) {
            ServerPlayer player = space.server().getPlayerList().getPlayer(member.entity());
            if (player != null) {
                SpaceServer.guard("flight view of " + player.getScoreboardName(),
                        () -> space.visibility().updateVessel(player, craft.id()));
            }
        }
    }

    // Repêchage

    private void recall(Map<UUID, Craft> crafts) {
        int wait = SpaceConfig.RECALL_SECONDS.get() * 20;
        Set<UUID> straying = new HashSet<>();
        if (wait > 0) {
            for (ServerPlayer player : List.copyOf(space.server().getPlayerList().getPlayers())) {
                ServerLevel level = player.serverLevel();
                if (!zones.containsKey(Convert.dimension(level)) || player.isCreative() || player.isSpectator()
                        || player.isPassenger() || !player.isAlive() || space.vessels().reseating(player.getUUID())
                        || aboard(player)) {
                    continue;
                }
                UUID id = player.getUUID();
                // Sous le monde, on n'attend pas.
                if (strays.merge(id, 1, Integer::sum) < wait && player.getY() > level.getMinBuildHeight() - 32) {
                    straying.add(id);
                    continue;
                }
                SpaceServer.guard("recall of " + player.getScoreboardName(), () -> recall(player));
            }
        }
        strays.keySet().retainAll(straying);
    }

    /** Debout sur un engin, quel que soit l'état de son véhicule, ou en train de changer de monde avec lui. */
    private boolean aboard(ServerPlayer player) {
        return space.vessels().records().stream().anyMatch(vessel -> space.vessels().pilotable(vessel.id())
                .map(body -> ModCalls.ask("riders of vessel " + vessel.id(), false,
                        () -> body.carried().contains(player)))
                .orElse(false))
                || space.vessels().vesselOf(player.getUUID())
                        .map(vessel -> space.passages().passing(vessel.id())).orElse(false);
    }

    private void recall(ServerPlayer player) {
        FleetVessel vessel = space.vessels().vesselOf(player.getUUID())
                .flatMap(found -> space.vessels().record(found.id())).orElse(null);
        if (MinecraftForge.EVENT_BUS.post(new FlightStrayEvent(player,
                vessel == null ? null : space.vessels().view(vessel)))) {
            return;
        }
        WorldPos craft = vessel == null ? null
                : vessel.state() instanceof VesselState.Flying state ? state.at()
                : vessel.bodyLink().map(link -> link.at()).orElse(null);
        ServerLevel level = craft == null || !zones.containsKey(craft.dimension()) ? null
                : Convert.level(space.server(), craft.dimension());
        if (level == null || space.vessels().get(vessel.id()).orElseThrow().bodyMissing()) {
            Transits.toRespawn(player);
            return;
        }
        Vec3d at = space.vessels().location(space.vessels().view(vessel)).map(WorldPos::position)
                .orElse(craft.position());
        Transits.unbound(player);
        player.stopRiding();
        player.teleportTo(level, at.x(), at.y() + 1.5, at.z(), player.getYRot(), player.getXRot());
        player.setDeltaMovement(0, 0, 0);
        player.resetFallDistance();
        space.vessels().seatAgain(vessel.id(), player.getUUID());
    }
}
