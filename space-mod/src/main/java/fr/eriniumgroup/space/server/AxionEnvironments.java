package fr.eriniumgroup.space.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.bridge.axion.EnvironmentPush;
import fr.eriniumgroup.space.config.ApplyMode;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.AirFit;
import fr.eriniumgroup.space.core.environment.CellSet;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.environment.Reading;
import fr.eriniumgroup.space.server.environment.ZoneLayer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * Ce qu'AxionEngine sait de l'environnement, pour ses engins (M5b) : il ne nous interroge pas, le moteur pousse ce que
 * sa chaîne dit. Trois choses : l'environnement d'un monde entier (sa pesanteur et son air), les zones de conditions
 * propres fixées à ce monde, et, dans un monde de vol, la pesanteur de l'astre qui domine chaque engin. Refait tous les
 * {@code environment.sampleTicks} ; la pesanteur radiale à chaque tick. Fil du serveur.
 */
final class AxionEnvironments {
    /** L'air d'AxionEngine au sol quand personne n'en dit la température ni la hauteur d'échelle. */
    private static final double TEMPERATURE = EnvironmentPush.World.FLIGHT.air().temperature();
    private static final double SCALE_HEIGHT = EnvironmentPush.World.FLIGHT.air().scaleHeight();
    /** Les hauteurs où l'air d'une surface est lu pour l'approcher d'une exponentielle. */
    private static final int HEIGHTS = 32;
    /** Sous cette pesanteur poussée en un point, l'engin n'en reçoit aucune : la radiale ne double rien. */
    private static final double WEIGHTLESS = 0.01;

    /** Une zone qu'on voudrait pousser, et si sa forme est plus large que la sienne. */
    private record Wanted(EnvironmentPush.Zone zone, boolean approximated) {
    }

    /** La forme d'une zone dans le monde, et si elle est plus large que la sienne. */
    private record Geometry(Vec3d centre, Vec3d half, double radius, boolean approximated) {
    }

    private final SpaceServer space;
    /** Ce que chaque monde a reçu ; absent : rien, il n'est alors pas touché. */
    private final Map<Id, EnvironmentPush.World> worlds = new HashMap<>();
    /** Les zones données à chaque monde au dernier passage, par identifiant. */
    private final Map<Id, Map<String, EnvironmentPush.Zone>> zones = new HashMap<>();
    private final Map<Id, EnvironmentPush.Status> status = new HashMap<>();

    AxionEnvironments(SpaceServer space) {
        this.space = space;
    }

    void tick(int ticks) {
        if (!AxionBridge.ready()) {
            return;
        }
        if (ticks % SpaceConfig.ENVIRONMENT_SAMPLE_TICKS.get() == 0) {
            for (ServerLevel level : space.server().getAllLevels()) {
                SpaceServer.guard("AxionEngine environment of " + Convert.dimension(level), () -> refresh(level));
            }
        }
        pull();
    }

    /** La zone de vol vient d'être posée : son monde reçoit son environnement sans attendre. */
    void flightZone(FlightZone zone) {
        ServerLevel level = Convert.level(space.server(), zone.dimension());
        if (level != null) {
            give(zone.dimension(), world(level, zone.dimension(), zone));
        }
    }

    /** Ce monde n'a plus de zone de vol : il reprend ses réglages, et le passage suivant redit le reste. */
    void forget(Id dimension) {
        give(dimension, EnvironmentPush.World.NOTHING);
    }

    /**
     * Ce monde se ferme. AxionEngine garde en mémoire les zones d'une dimension rouverte sous la même clé : les nôtres
     * sont retirées, sinon elles y reviendraient.
     */
    void unloaded(ServerLevel level) {
        if (!AxionBridge.ready()) {
            return;
        }
        Id dimension = Convert.dimension(level);
        zones.remove(dimension);
        status.remove(dimension);
        if (AxionBridge.environmentSupported()) {
            AxionBridge.environmentZones(dimension, List.of(), 0);
        }
        give(dimension, EnvironmentPush.World.NOTHING);
    }

    /** Le serveur s'arrête : rien de ce qui a été donné ne reste pour le suivant. */
    void stop() {
        for (ServerLevel level : space.server().getAllLevels()) {
            SpaceServer.guard("AxionEngine environment of " + Convert.dimension(level), () -> unloaded(level));
        }
    }

    EnvironmentPush.Status status(ServerLevel level) {
        return status.getOrDefault(Convert.dimension(level), EnvironmentPush.Status.NONE);
    }

    /** {@return ce qu'un monde a des zones du moteur, pour la commande ; vide s'il n'en est pas question} */
    Optional<String> describe(ServerLevel level) {
        EnvironmentPush.Status here = status(level);
        if (here.equals(EnvironmentPush.Status.NONE)) {
            return Optional.empty();
        }
        return Optional.of("AxionEngine: " + here.pushed() + " zones here, " + here.overLimit()
                + " over environment.axion.maxZones, " + here.refused() + " refused, " + here.hidden() + " hidden, "
                + here.approximated() + " approximated");
    }

    private void refresh(ServerLevel level) {
        Id dimension = Convert.dimension(level);
        give(dimension, world(level, dimension, space.flights().zone(dimension)));
        if (AxionBridge.environmentSupported()) {
            zonesOf(level, dimension);
        }
    }

    private void give(Id dimension, EnvironmentPush.World wanted) {
        // Un monde dont on n'a rien à dire et à qui on n'a rien dit n'est pas touché : un autre mod l'a peut-être réglé.
        if (!wanted.equals(worlds.getOrDefault(dimension, EnvironmentPush.World.NOTHING))) {
            AxionBridge.environment(dimension, wanted);
            if (wanted.equals(EnvironmentPush.World.NOTHING)) {
                worlds.remove(dimension);
            } else {
                worlds.put(dimension, wanted);
            }
        }
    }

    // Les mondes

    private EnvironmentPush.World world(ServerLevel level, Id dimension, @Nullable FlightZone flight) {
        // Au démarrage, les vols posent leurs zones avant que la chaîne existe : le défaut, puis le passage suivant.
        if (!SpaceConfig.AXION_PUSH.get() || space.environment() == null) {
            return flight != null ? EnvironmentPush.World.FLIGHT : EnvironmentPush.World.NOTHING;
        }
        if (flight != null) {
            return flight(flight, space.environment().world(dimension, 0, flight.height(), 0));
        }
        List<EnvironmentPush.World> surfaces = new ArrayList<>();
        for (Body body : space.universe().universe().bodiesIn(dimension)) {
            for (Surface surface : body.surfaces()) {
                if (surface.dimension().equals(dimension)) {
                    surfaces.add(surface(level, dimension, body, surface));
                }
            }
        }
        if (!surfaces.isEmpty()) {
            // Plusieurs surfaces dans un même monde : AxionEngine n'en a qu'un par monde, rien s'ils ne s'accordent pas.
            return surfaces.stream().distinct().count() == 1 ? surfaces.get(0) : EnvironmentPush.World.NOTHING;
        }
        Reading here = space.environment().world(dimension, 0, level.getSeaLevel(), 0);
        EnvironmentPush.Air air = here.declared().contains(Contribution.PRESSURE)
                ? uniform(here, level.getSeaLevel()) : null;
        return new EnvironmentPush.World(gravity(here), false, air);
    }

    private static EnvironmentPush.World flight(FlightZone zone, Reading centre) {
        double gravity = gravity(centre);
        EnvironmentPush.Air air = centre.declared().contains(Contribution.PRESSURE) ? uniform(centre, zone.height())
                : new EnvironmentPush.Air(0, EnvironmentPush.World.FLIGHT.air().referenceY(), SCALE_HEIGHT,
                        temperature(centre));
        return new EnvironmentPush.World(Double.isNaN(gravity) ? 0 : gravity, true, air);
    }

    private static EnvironmentPush.Air uniform(Reading reading, double y) {
        return new EnvironmentPush.Air(density(reading.environment().pressure()), y, AirFit.UNIFORM,
                temperature(reading));
    }

    /** La pesanteur au sol de la surface, et l'exponentielle la plus proche de son air jusqu'à sa sortie. */
    private EnvironmentPush.World surface(ServerLevel level, Id dimension, Body body, Surface surface) {
        double zero = space.environment().altitudes().read(body).map(BodyEnvironment::zeroY)
                .filter(java.util.OptionalDouble::isPresent).map(java.util.OptionalDouble::getAsDouble)
                .orElse((double) level.getSeaLevel());
        Reading ground = space.environment().world(dimension, surface.arrivalX(), zero, surface.arrivalZ());
        EnvironmentPush.Air air = null;
        if (ground.declared().contains(Contribution.PRESSURE)) {
            double pressure = ground.environment().pressure();
            double scale = SCALE_HEIGHT;
            if (pressure > 0) {
                double top = Math.max(surface.exitY() - zero, 64);
                double[] heights = new double[HEIGHTS + 1];
                double[] ratios = new double[HEIGHTS + 1];
                for (int i = 0; i <= HEIGHTS; i++) {
                    heights[i] = top * i / HEIGHTS;
                    ratios[i] = space.environment()
                            .world(dimension, surface.arrivalX(), zero + heights[i], surface.arrivalZ())
                            .environment().pressure() / pressure;
                }
                scale = Math.round(AirFit.scaleHeight(heights, ratios) * 10) / 10.0;
            }
            air = new EnvironmentPush.Air(density(pressure), zero, scale, temperature(ground));
        }
        return new EnvironmentPush.World(gravity(ground), false, air);
    }

    /** {@return la pesanteur à pousser, {@code NaN} si le réglage ne la prend pas} */
    private static double gravity(Reading reading) {
        return reading.applies(SpaceConfig.APPLY_GRAVITY.get(), Contribution.GRAVITY)
                ? gravity(reading.environment().gravity()) : Double.NaN;
    }

    /** Dans les bornes d'AxionEngine, sans le bruit des flottants qui ferait repousser sans cesse. */
    private static double gravity(double value) {
        return Math.round(Math.max(-50, Math.min(50, value)) * 1e4) / 1e4;
    }

    private static double density(double pressure) {
        double density = pressure * SpaceConfig.AXION_DENSITY_PER_KPA.get();
        return Math.round(Math.max(0, Math.min(1e4, density)) * 1e4) / 1e4;
    }

    private static double temperature(Reading reading) {
        return reading.applies(SpaceConfig.APPLY_TEMPERATURE.get(), Contribution.TEMPERATURE)
                && reading.environment().temperature() > 0 ? kelvins(reading.environment().temperature()) : TEMPERATURE;
    }

    /** Au kelvin près : le soleil qui monte ne fait pas repousser à chaque passage. */
    private static double kelvins(double value) {
        return Math.max(1, Math.min(1e4, Math.rint(value)));
    }

    // Les zones

    private void zonesOf(ServerLevel level, Id dimension) {
        List<Wanted> wanted = new ArrayList<>();
        int hidden = 0;
        if (SpaceConfig.AXION_PUSH.get()
                && !SpaceConfig.ENVIRONMENT_DISABLED.get().contains(ZoneLayer.ID.toString())) {
            for (ZoneServiceImpl.Standing standing : space.zones().overridesIn(dimension)) {
                CompoundTag data = standing.zone().data();
                EnvironmentField said = ZoneLayer.said(data).finite();
                // Une pièce percée garde sa pesanteur ; son air fuit, AxionEngine n'en reçoit plus.
                boolean leaking = data.getCompound("volume").getBoolean("leaking");
                double gravity = SpaceConfig.APPLY_GRAVITY.get() == ApplyMode.OFF || Double.isNaN(said.gravity())
                        ? Double.NaN : gravity(said.gravity());
                double density = leaking || Double.isNaN(said.pressure()) ? Double.NaN : density(said.pressure());
                double temperature = leaking || SpaceConfig.APPLY_TEMPERATURE.get() == ApplyMode.OFF
                        || !(said.temperature() > 0) ? Double.NaN : kelvins(said.temperature());
                if (Double.isNaN(gravity) && Double.isNaN(density) && Double.isNaN(temperature)) {
                    continue;
                }
                // AxionEngine envoie ses zones aux clients : celles cachées aux joueurs ne lui sont pas données.
                if (!data.getBoolean("visible") && !SpaceConfig.AXION_HIDDEN_ZONES.get()) {
                    hidden++;
                    continue;
                }
                Geometry geometry = geometry(standing);
                // La plus petite est appliquée en dernier, comme dans la chaîne du moteur.
                double extent = extent(geometry.half(), geometry.radius());
                int priority = -(int) Math.round(Math.min(extent * 16, 1e9));
                wanted.add(new Wanted(new EnvironmentPush.Zone(
                        EnvironmentPush.ZONE_PREFIX + standing.zone().id().toString().replace("-", ""), priority,
                        geometry.centre(), geometry.half(), geometry.radius(), gravity, density, temperature),
                        geometry.approximated()));
            }
        }
        int overLimit = envelope(level, wanted);
        Map<String, EnvironmentPush.Zone> before = zones.getOrDefault(dimension, Map.of());
        Map<String, EnvironmentPush.Zone> now = new LinkedHashMap<>();
        double threshold = SpaceConfig.AXION_MOVE_THRESHOLD.get();
        for (Wanted each : wanted) {
            EnvironmentPush.Zone old = before.get(each.zone().id());
            now.put(each.zone().id(), old != null && onlyMoved(old, each.zone(), threshold) ? old : each.zone());
        }
        // Comparé à chaque passage à ce qu'AxionEngine porte, même sans rien vouloir : une zone orpheline est retirée.
        EnvironmentPush.Synced synced = AxionBridge.environmentZones(dimension, List.copyOf(now.values()),
                SpaceConfig.AXION_ZONE_CHANGES.get());
        if (now.isEmpty()) {
            zones.remove(dimension);
        } else {
            zones.put(dimension, now);
        }
        tell(dimension, new EnvironmentPush.Status(synced.pushed(), overLimit, synced.refused(), hidden,
                (int) wanted.stream().filter(Wanted::approximated).count()));
    }

    private void tell(Id dimension, EnvironmentPush.Status here) {
        EnvironmentPush.Status before = here.equals(EnvironmentPush.Status.NONE) ? status.remove(dimension)
                : status.put(dimension, here);
        int[] left = before == null ? new int[2] : new int[] {before.overLimit(), before.refused()};
        // Dit quand ce qui est laissé change, pas à chaque passage qui remplit le monde.
        if ((here.overLimit() > 0 || here.refused() > 0)
                && (here.overLimit() != left[0] || here.refused() != left[1])) {
            EriniumSpace.LOGGER.warn("AxionEngine environment of {}: {} zones given, {} left out by "
                    + "environment.axion.maxZones, {} refused by AxionEngine", dimension, here.pushed(),
                    here.overLimit(), here.refused());
        }
    }

    /** Ne garde que les zones les plus proches d'un engin, au plus le réglé ; rend le nombre laissé. */
    private static int envelope(ServerLevel level, List<Wanted> wanted) {
        int most = SpaceConfig.AXION_MAX_ZONES.get();
        List<Vec3d> craft = wanted.size() > most ? AxionBridge.craft(level) : List.of();
        wanted.sort(Comparator.<Wanted>comparingDouble(each -> craft.stream()
                .mapToDouble(at -> Math.max(0, at.minus(each.zone().centre()).length()
                        - extent(each.zone().half(), each.zone().radius())))
                .min().orElse(0)).thenComparing(each -> each.zone().id()));
        int left = Math.max(0, wanted.size() - most);
        wanted.subList(wanted.size() - left, wanted.size()).clear();
        return left;
    }

    private static double extent(Vec3d half, double radius) {
        return radius > 0 ? radius : half.length();
    }

    private static boolean onlyMoved(EnvironmentPush.Zone old, EnvironmentPush.Zone now, double threshold) {
        return new EnvironmentPush.Zone(old.id(), old.priority(), now.centre(), old.half(), old.radius(), old.gravity(),
                old.density(), old.temperature()).equals(now) && old.centre().minus(now.centre()).length() < threshold;
    }

    /**
     * La sphère et la boîte droite sont exactes. Une boîte tournée devient sa boîte droite, un ensemble de cellules la
     * boîte qui les tient, une forme d'un mod la sphère de son rayon.
     */
    private static Geometry geometry(ZoneServiceImpl.Standing standing) {
        ZoneShape shape = standing.zone().shape();
        Vec3d centre = standing.centre();
        try {
            if (shape.type().equals(ZoneShapes.BOX)) {
                JsonObject params = JsonParser.parseString(shape.params()).getAsJsonObject();
                return box(centre, standing.orientation(), vector(params.getAsJsonArray("min")),
                        vector(params.getAsJsonArray("max")), false);
            }
            if (shape.type().equals(ZoneShapes.CELLS)) {
                return cells(centre, standing.orientation(), shape);
            }
        } catch (RuntimeException e) {
            // Une forme qui se dit d'un type du moteur sans en avoir les paramètres : sa sphère.
            EriniumSpace.LOGGER.debug("Shape of zone {} read as a sphere", standing.zone().id(), e);
        }
        double radius = Math.max(0.01, ModCalls.ask("size of zone " + standing.zone().id(), 0.0,
                shape::boundingRadius));
        return new Geometry(centre, Vec3d.ZERO, radius, !shape.type().equals(ZoneShapes.SPHERE));
    }

    private static Geometry cells(Vec3d centre, Quat orientation, ZoneShape shape) {
        JsonArray array = JsonParser.parseString(shape.params()).getAsJsonObject().getAsJsonArray("runs");
        int[] numbers = new int[array.size()];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = array.get(i).getAsInt();
        }
        CellSet set = CellSet.read(numbers, ZoneShapes.MOST_CELLS);
        int[] runs = set.runs();
        int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] high = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int i = 0; i < runs.length; i += 4) {
            int[] last = {runs[i] + runs[i + 3] - 1, runs[i + 1], runs[i + 2]};
            for (int axis = 0; axis < 3; axis++) {
                low[axis] = Math.min(low[axis], runs[i + axis]);
                high[axis] = Math.max(high[axis], last[axis]);
            }
        }
        long volume = (long) (high[0] - low[0] + 1) * (high[1] - low[1] + 1) * (high[2] - low[2] + 1);
        return box(centre, orientation, new Vec3d(low[0] - 0.5, low[1] - 0.5, low[2] - 0.5),
                new Vec3d(high[0] + 0.5, high[1] + 0.5, high[2] + 0.5), volume != set.size());
    }

    private static Geometry box(Vec3d centre, Quat orientation, Vec3d min, Vec3d max, boolean approximated) {
        boolean turned = Math.abs(orientation.w()) < 1 - 1e-9;
        if (turned) {
            Vec3d low = new Vec3d(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE);
            Vec3d high = low.scale(-1);
            for (int corner = 0; corner < 8; corner++) {
                Vec3d at = orientation.rotate(new Vec3d((corner & 1) == 0 ? min.x() : max.x(),
                        (corner & 2) == 0 ? min.y() : max.y(), (corner & 4) == 0 ? min.z() : max.z()));
                low = new Vec3d(Math.min(low.x(), at.x()), Math.min(low.y(), at.y()), Math.min(low.z(), at.z()));
                high = new Vec3d(Math.max(high.x(), at.x()), Math.max(high.y(), at.y()), Math.max(high.z(), at.z()));
            }
            min = low;
            max = high;
        }
        return new Geometry(centre.plus(min.plus(max).scale(0.5)), max.minus(min).scale(0.5), 0, approximated || turned);
    }

    private static Vec3d vector(JsonArray array) {
        return new Vec3d(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble());
    }

    // La pesanteur radiale

    /** La pesanteur de l'astre qui domine sur chaque engin en vol d'un monde de vol. */
    private void pull() {
        if (!SpaceConfig.AXION_PUSH.get() || !SpaceConfig.AXION_RADIAL_GRAVITY.get()
                || SpaceConfig.APPLY_GRAVITY.get() == ApplyMode.OFF || !AxionBridge.environmentSupported()) {
            return;
        }
        List<FleetVessel> flying = space.vessels().flying().stream()
                .filter(vessel -> vessel.state() instanceof VesselState.Flying state
                        && space.flights().isZone(state.at().dimension()) && !space.passages().passing(vessel.id()))
                .collect(Collectors.toList());
        if (flying.isEmpty()) {
            return;
        }
        double time = space.simulation().clock().time();
        MotionContext context = space.places().context(time);
        Universe universe = space.universe().universe();
        for (FleetVessel vessel : flying) {
            SpaceServer.guard("radial gravity of vessel " + vessel.id(), () -> pull(vessel, universe, context, time));
        }
    }

    private void pull(FleetVessel vessel, Universe universe, MotionContext context, double time) {
        PilotableBody body = space.vessels().pilotable(vessel.id()).orElse(null);
        Pose pose = body == null ? null : context.poseOf(Ref.vessel(vessel.id())).orElse(null);
        Body around = pose == null ? null : universe.dominantBodyAt(pose.position(), time).orElse(null);
        if (around == null) {
            return;
        }
        // Ce que l'astre et les fournisseurs disent en ce point ; les zones et les mondes sont déjà chez AxionEngine.
        Reading here = space.environment().open(pose);
        double gravity = here.environment().gravity();
        if (!here.applies(SpaceConfig.APPLY_GRAVITY.get(), Contribution.GRAVITY) || !(gravity > 0)) {
            return;
        }
        Vec3d toward = context.poseOf(Ref.body(around.id())).orElseThrow().position().relativeTo(pose.position());
        double distance = toward.length();
        ServerLevel level = Convert.level(space.server(),
                ((VesselState.Flying) vessel.state()).at().dimension());
        if (level == null || !(distance > 0)
                || AxionBridge.gravityAt(level, body.location().position()) > WEIGHTLESS) {
            return;
        }
        AxionBridge.pull(body, toward.scale(gravity / distance));
    }
}
