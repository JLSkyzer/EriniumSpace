package fr.eriniumgroup.space.server;

import net.minecraft.core.BlockPos;
import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.api.vessels.RadialGravityRule;
import fr.eriniumgroup.space.api.vessels.Vessel;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.weather.SpaceWeatherService;
import fr.eriniumgroup.space.api.zones.Zone;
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
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.environment.Reading;
import fr.eriniumgroup.space.server.environment.ZoneLayer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * Ce qu'AxionEngine sait de l'environnement, pour ses engins (M5b) : il ne nous interroge pas, le moteur pousse ce que
 * sa chaîne dit. Trois choses : l'environnement d'un monde entier (sa pesanteur et son air), les zones de conditions
 * propres fixées à ce monde, et, dans un monde de vol, la pesanteur de l'astre qui domine chaque engin. Mondes et zones
 * sont refaits tous les {@code environment.sampleTicks} ; la pesanteur radiale est lue (quel astre, quelle force, quelles
 * règles) tous les {@code environment.axion.radialSampleTicks}, et sa direction et sa décroissance avec la distance
 * recalculées à chaque tick. Fil du serveur.
 */
final class AxionEnvironments {
    /** La place que prend un rang de priorité dans celle d'AxionEngine, et les rangs d'un côté de 0. */
    private static final int BAND = 1 << 24;
    private static final int RANKS = 126;
    /** L'air d'AxionEngine au sol quand personne n'en dit la température ni la hauteur d'échelle. */
    private static final double TEMPERATURE = EnvironmentPush.World.FLIGHT.air().temperature();
    private static final double SCALE_HEIGHT = EnvironmentPush.World.FLIGHT.air().scaleHeight();
    /** Les hauteurs où l'air d'une surface est lu pour l'approcher d'une exponentielle. */
    private static final int HEIGHTS = 32;
    /** Sous cette pesanteur poussée en un point, l'engin n'en reçoit aucune : la radiale ne double rien. */
    private static final double WEIGHTLESS = 0.01;
    /** La durée d'un tick de la physique, en secondes. */
    private static final double TICK_SECONDS = 0.05;
    /** Sous cette vitesse (m/s), un engin qui n'avance pas est posé : rien à lui rendre quand il repart. */
    private static final double MOVING = 1;

    /** Le vent le plus fort qu'AxionEngine accepte, en m/s. */
    private static final double MAX_WIND = 1.0e4;

    /** Ce qu'un monde entier reçoit : son environnement, et la pluie et le mouillé, qui ne passent que par une zone. */
    private record Around(EnvironmentPush.World world, double rain, double wet) {
    }

    /** Une zone qu'on voudrait pousser, et si sa forme est plus large que la sienne. */
    private record Wanted(EnvironmentPush.Zone zone, boolean approximated) {
    }

    /** La forme d'une zone dans le monde, et si elle est plus large que la sienne. */
    private record Geometry(Vec3d centre, Vec3d half, double radius, boolean approximated) {
    }

    /**
     * La pesanteur d'un astre sur un engin, telle que lue à cette distance de son centre.
     *
     * @param gravity  l'accélération vers le centre, parts des règles comprises ; négative, elle repousse
     * @param falloff  elle décroît comme le carré de la distance ({@code gravity.falloff})
     */
    private record Attraction(Id body, double gravity, double distance, boolean falloff) {
    }

    /**
     * Ce qui a été décidé pour la pesanteur locale d'un engin : une accélération fixe à ajouter, ou, vers un astre, ce
     * qu'il faut retrancher ({@code axion}) de l'attraction recalculée à chaque tick.
     */
    private record Local(int computed, @Nullable Vec3d push, @Nullable Attraction attraction, @Nullable Vec3d axion) {
    }

    /** La lecture en cours pour un engin, et la poussée du dernier tick ; absentes : rien à lui donner. */
    private record Radial(int computed, Id dimension, @Nullable Attraction attraction,
            @Nullable EnvironmentPush.Radial pull) {
    }

    /** Où un engin tiré vers un astre se trouvait à ce tick ; {@code stopped} : sa vitesse s'il est arrêté, sinon nul. */
    private record Place(int tick, Vec3d at, @Nullable Vec3d stopped) {
    }

    private final SpaceServer space;
    private final AtmosphereBrake brake;
    /** Ce que chaque monde a reçu ; absent : rien, il n'est alors pas touché. */
    private final Map<Id, EnvironmentPush.World> worlds = new HashMap<>();
    /** Les zones données à chaque monde au dernier passage, par identifiant. */
    private final Map<Id, Map<String, EnvironmentPush.Zone>> zones = new HashMap<>();
    private final Map<Id, EnvironmentPush.Status> status = new HashMap<>();
    /** Les zones d'un monde qui attendent d'être envoyées, la plus ancienne d'abord. */
    private final Map<Id, Set<String>> waiting = new HashMap<>();
    private final Map<UUID, Radial> radial = new HashMap<>();
    /** La pesanteur locale de chaque engin d'AxionEngine, quand le réglage la demande. */
    private final Map<UUID, Local> local = new HashMap<>();
    /** Où chaque engin tiré vers un astre était au dernier tick, pour voir ses arrêts. */
    private final Map<UUID, Place> places = new HashMap<>();
    /** Les règles de mods dont la panne a été dite. */
    private final Set<Id> failedRules = new HashSet<>();
    private long pullNanos;
    private long pullTicks;
    private long pullComputations;

    AxionEnvironments(SpaceServer space) {
        this.space = space;
        this.brake = new AtmosphereBrake(space);
    }

    void tick(int ticks) {
        if (!AxionBridge.ready()) {
            return;
        }
        if (ticks % SpaceConfig.ENVIRONMENT_SAMPLE_TICKS.get() == 0) {
            Map<Id, List<EnvironmentPush.Zone>> air = AxionBridge.environmentSupported() ? brake.apply() : Map.of();
            for (ServerLevel level : space.server().getAllLevels()) {
                Id dimension = Convert.dimension(level);
                SpaceServer.guard("AxionEngine environment of " + dimension,
                        () -> refresh(level, air.getOrDefault(dimension, List.of())));
            }
        }
        long before = System.nanoTime();
        pull(ticks);
        local(ticks);
        places.values().removeIf(place -> place.tick() != ticks);
        pullNanos += System.nanoTime() - before;
        pullTicks++;
    }

    /** {@return depuis le démarrage : ticks, nanosecondes passées à la pesanteur radiale, pesanteurs calculées} */
    long[] radialCost() {
        return new long[] {pullTicks, pullNanos, pullComputations};
    }

    /** {@return la pesanteur radiale que reçoit cet engin, s'il en reçoit une} */
    Optional<EnvironmentPush.Radial> radialPull(UUID vessel) {
        return Optional.ofNullable(radial.get(vessel)).map(Radial::pull);
    }

    /** La zone de vol vient d'être posée : son monde reçoit son environnement sans attendre. */
    void flightZone(FlightZone zone) {
        ServerLevel level = Convert.level(space.server(), zone.dimension());
        if (level != null) {
            give(zone.dimension(), level, around(level, zone.dimension(), zone).world(), true);
        }
    }

    /** Ce monde n'a plus de zone de vol : il reprend ses réglages, et le passage suivant redit le reste. */
    void forget(Id dimension) {
        give(dimension, Convert.level(space.server(), dimension), EnvironmentPush.World.NOTHING, true);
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
        waiting.remove(dimension);
        if (AxionBridge.environmentSupported()) {
            // Un monde qui se ferme n'a pas d'engin à réveiller : les énumérer referait ce qu'AxionEngine lâche.
            AxionBridge.environmentZones(null, dimension, List.of(), 0, new LinkedHashSet<>());
        }
        give(dimension, level, EnvironmentPush.World.NOTHING, false);
    }

    /** Le serveur s'arrête : rien de ce qui a été donné ne reste pour le suivant. */
    void stop() {
        if (AxionBridge.ready() && AxionBridge.environmentSupported()) {
            SpaceServer.guard("atmosphere drag", brake::release);
        }
        for (ServerLevel level : space.server().getAllLevels()) {
            SpaceServer.guard("AxionEngine environment of " + Convert.dimension(level), () -> unloaded(level));
        }
    }

    EnvironmentPush.Status status(ServerLevel level) {
        return status.getOrDefault(Convert.dimension(level), EnvironmentPush.Status.NONE);
    }

    /** {@return ce qu'un monde a des zones du moteur, pour la commande ; vide s'il n'en est pas question} */
    Optional<net.minecraft.network.chat.Component> describe(ServerLevel level) {
        EnvironmentPush.Status here = status(level);
        if (here.equals(EnvironmentPush.Status.NONE)) {
            return Optional.empty();
        }
        return Optional.of(Say.of("axion.line",
                "AxionEngine: %1$s zones here, %2$s over environment.axion.maxZones, %3$s refused, %4$s hidden, "
                        + "%5$s approximated, %6$s waiting for environment.axion.maxChangesPerRefresh",
                here.pushed(), here.overLimit(), here.refused(), here.hidden(), here.approximated(), here.waiting()));
    }

    private void refresh(ServerLevel level, List<EnvironmentPush.Zone> air) {
        Id dimension = Convert.dimension(level);
        Around around = around(level, dimension, space.flights().zone(dimension));
        give(dimension, level, around.world(), true);
        if (AxionBridge.environmentSupported()) {
            zonesOf(level, dimension, around, air);
        }
    }

    private void give(Id dimension, @Nullable ServerLevel level, EnvironmentPush.World wanted, boolean wake) {
        EnvironmentPush.World before = worlds.getOrDefault(dimension, EnvironmentPush.World.NOTHING);
        // Un autre mod qui pose son vent remplace du même coup tout ce que l'API avait posé, le nôtre compris.
        boolean erased = level != null && wanted.equals(before) && !wanted.equals(EnvironmentPush.World.NOTHING)
                && AxionBridge.environmentSupported() && AxionBridge.environmentErased(level, wanted);
        // Un monde dont on n'a rien à dire et à qui on n'a rien dit n'est pas touché : un autre mod l'a peut-être réglé.
        if (!wanted.equals(before) || erased) {
            AxionBridge.environment(dimension, level, before, wanted);
            // AxionEngine ne réveille pas un engin endormi quand la pesanteur change.
            if (wake && level != null && AxionBridge.environmentSupported()
                    && (erased || Double.compare(before.gravity(), wanted.gravity()) != 0)) {
                AxionBridge.wake(level);
            }
            if (wanted.equals(EnvironmentPush.World.NOTHING)) {
                worlds.remove(dimension);
            } else {
                worlds.put(dimension, wanted);
            }
        }
    }

    // Les mondes

    private Around around(ServerLevel level, Id dimension, @Nullable FlightZone flight) {
        // Au démarrage, les vols posent leurs zones avant que la chaîne existe : le défaut, puis le passage suivant.
        SettingPlace whole = space.environment() == null ? new SettingPlace(dimension, null)
                : space.environment().place(dimension);
        if (!SpaceConfig.AXION_PUSH.at(whole) || space.environment() == null) {
            return new Around(flight != null ? EnvironmentPush.World.FLIGHT : EnvironmentPush.World.NOTHING,
                    Double.NaN, Double.NaN);
        }
        if (flight != null) {
            Reading centre = space.environment().world(dimension, 0, flight.height(), 0);
            return around(whole, flight(whole, flight, centre), centre);
        }
        List<Around> surfaces = new ArrayList<>();
        for (Body body : space.universe().universe().bodiesIn(dimension)) {
            for (Surface surface : body.surfaces()) {
                if (surface.dimension().equals(dimension)) {
                    surfaces.add(surface(level, dimension, body, surface));
                }
            }
        }
        if (!surfaces.isEmpty()) {
            // Plusieurs surfaces dans un même monde : AxionEngine n'en a qu'un par monde, rien s'ils ne s'accordent pas.
            return surfaces.stream().distinct().count() == 1 ? surfaces.get(0)
                    : new Around(EnvironmentPush.World.NOTHING, Double.NaN, Double.NaN);
        }
        Reading here = space.environment().world(dimension, 0, level.getSeaLevel(), 0);
        EnvironmentPush.Air air = here.declared().contains(Contribution.PRESSURE)
                ? uniform(whole, here, level.getSeaLevel()) : null;
        return around(whole, new EnvironmentPush.World(gravity(whole, here), false, air, wind(whole,
                here.environment().value(SpaceWeatherService.WIND_X),
                here.environment().value(SpaceWeatherService.WIND_Y),
                here.environment().value(SpaceWeatherService.WIND_Z))), here);
    }

    private static Around around(SettingPlace place, EnvironmentPush.World world, Reading reading) {
        Environment here = reading.environment();
        return new Around(world, share(place, here.value(SpaceWeatherService.RAIN)),
                share(place, here.value(SpaceWeatherService.WET)));
    }

    /** {@return le vent à pousser, {@code null} si aucune de ses composantes n'est dite} */
    @Nullable
    private static Vec3d wind(SettingPlace place, OptionalDouble x, OptionalDouble y, OptionalDouble z) {
        if (!SpaceConfig.WEATHER_AXION.at(place) || x.isEmpty() && y.isEmpty() && z.isEmpty()) {
            return null;
        }
        Vec3d wind = new Vec3d(centimetres(x.orElse(0)), centimetres(y.orElse(0)), centimetres(z.orElse(0)));
        double speed = wind.length();
        if (!Double.isFinite(speed)) {
            return null;
        }
        // Un peu sous la borne : l'arrondi de la mise à l'échelle ne doit pas la dépasser.
        return speed > MAX_WIND ? wind.scale(MAX_WIND * (1 - 1e-9) / speed) : wind;
    }

    /** Au centimètre par seconde près : un vent qui tremble ne fait pas repousser sans cesse. */
    private static double centimetres(double value) {
        return Double.isFinite(value) ? Math.rint(value * 100) / 100 : 0;
    }

    /** {@return une pluie ou un mouillé à pousser, {@code NaN} s'il n'est pas dit} */
    private static double share(SettingPlace place, OptionalDouble value) {
        if (!SpaceConfig.WEATHER_AXION.at(place) || value.isEmpty() || Double.isNaN(value.getAsDouble())) {
            return Double.NaN;
        }
        return Math.rint(Math.max(0, Math.min(1, value.getAsDouble())) * 1000) / 1000;
    }

    private static EnvironmentPush.World flight(SettingPlace place, FlightZone zone, Reading centre) {
        double gravity = gravity(place, centre);
        EnvironmentPush.Air air = centre.declared().contains(Contribution.PRESSURE)
                ? uniform(place, centre, zone.height())
                : new EnvironmentPush.Air(0, EnvironmentPush.World.FLIGHT.air().referenceY(), SCALE_HEIGHT,
                        temperature(place, centre));
        return new EnvironmentPush.World(Double.isNaN(gravity) ? 0 : gravity, true, air, wind(place,
                centre.environment().value(SpaceWeatherService.WIND_X),
                centre.environment().value(SpaceWeatherService.WIND_Y),
                centre.environment().value(SpaceWeatherService.WIND_Z)));
    }

    private static EnvironmentPush.Air uniform(SettingPlace place, Reading reading, double y) {
        return new EnvironmentPush.Air(density(place, reading.environment().pressure()), y, AirFit.UNIFORM,
                temperature(place, reading));
    }

    /** La pesanteur au sol de la surface, et l'exponentielle la plus proche de son air jusqu'à sa sortie. */
    private Around surface(ServerLevel level, Id dimension, Body body, Surface surface) {
        double zero = space.environment().altitudes().read(body).map(BodyEnvironment::zeroY)
                .filter(java.util.OptionalDouble::isPresent).map(java.util.OptionalDouble::getAsDouble)
                .orElse((double) level.getSeaLevel());
        Reading ground = space.environment().world(dimension, surface.arrivalX(), zero, surface.arrivalZ());
        SettingPlace here = new SettingPlace(dimension, body);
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
                // Un air qui disparaît dès le sol s'arrondirait à zéro, qu'AxionEngine refuse.
                scale = Math.max(0.1, Math.round(AirFit.scaleHeight(heights, ratios) * 10) / 10.0);
            }
            air = new EnvironmentPush.Air(density(here, pressure), zero, scale, temperature(here, ground));
        }
        return around(here, new EnvironmentPush.World(gravity(here, ground), false, air, wind(here,
                ground.environment().value(SpaceWeatherService.WIND_X),
                ground.environment().value(SpaceWeatherService.WIND_Y),
                ground.environment().value(SpaceWeatherService.WIND_Z))), ground);
    }

    /** {@return la pesanteur à pousser, {@code NaN} si le réglage ne la prend pas} */
    private static double gravity(SettingPlace place, Reading reading) {
        return reading.applies(SpaceConfig.APPLY_GRAVITY.at(place), Contribution.GRAVITY)
                ? gravity(reading.environment().gravity()) : Double.NaN;
    }

    /** Dans les bornes d'AxionEngine, sans le bruit des flottants qui ferait repousser sans cesse. */
    private static double gravity(double value) {
        return Math.round(Math.max(-50, Math.min(50, value)) * 1e4) / 1e4;
    }

    static double density(SettingPlace place, double pressure) {
        double density = pressure * SpaceConfig.AXION_DENSITY_PER_KPA.at(place);
        return Math.round(Math.max(0, Math.min(1e4, density)) * 1e4) / 1e4;
    }

    static double temperature(SettingPlace place, Reading reading) {
        return reading.applies(SpaceConfig.APPLY_TEMPERATURE.at(place), Contribution.TEMPERATURE)
                && reading.environment().temperature() > 0 ? kelvins(reading.environment().temperature()) : TEMPERATURE;
    }

    /** Au kelvin près : le soleil qui monte ne fait pas repousser à chaque passage. */
    private static double kelvins(double value) {
        return Math.max(1, Math.min(1e4, Math.rint(value)));
    }

    // Les zones

    @Temporary(until = "AxionEngine D17 (zone dont les conditions varient selon le point)",
            reason = "a zone of a mod's type is given to AxionEngine with what it changes at its centre")
    private void zonesOf(ServerLevel level, Id dimension, Around around, List<EnvironmentPush.Zone> air) {
        List<Wanted> wanted = new ArrayList<>();
        int hidden = 0;
        SettingPlace whole = space.environment() == null ? new SettingPlace(dimension, null)
                : space.environment().place(dimension);
        if (SpaceConfig.AXION_PUSH.at(whole)
                && !SpaceConfig.ENVIRONMENT_DISABLED.get().contains(ZoneLayer.ID.toString())) {
            List<ZoneServiceImpl.Standing> standings = space.zones().environmentalIn(dimension);
            List<Integer> ranks = ranks(standings);
            for (ZoneServiceImpl.Standing standing : standings) {
                CompoundTag data = standing.zone().data();
                // Une zone de conditions propres dit ses données ; les autres, ce que leur type change en leur centre.
                EnvironmentField said = standing.zone().type().equals(EnvironmentOverride.TYPE)
                        ? ZoneLayer.said(data).finite()
                        : space.environment().typedZone(standing.zone(), dimension, standing.centre()).finite();
                // Une pièce percée garde sa pesanteur ; son air fuit, AxionEngine n'en reçoit plus.
                boolean leaking = data.getCompound("volume").getBoolean("leaking");
                double gravity = SpaceConfig.APPLY_GRAVITY.at(whole) == ApplyMode.OFF || Double.isNaN(said.gravity())
                        ? Double.NaN : gravity(said.gravity());
                double density = leaking || Double.isNaN(said.pressure()) ? Double.NaN : density(whole, said.pressure());
                double temperature = leaking || SpaceConfig.APPLY_TEMPERATURE.at(whole) == ApplyMode.OFF
                        || !(said.temperature() > 0) ? Double.NaN : kelvins(said.temperature());
                // Le vent est celui de l'air : perdu avec lui.
                Vec3d wind = leaking ? null : wind(whole, said.value(SpaceWeatherService.WIND_X),
                        said.value(SpaceWeatherService.WIND_Y), said.value(SpaceWeatherService.WIND_Z));
                double rain = share(whole, said.value(SpaceWeatherService.RAIN));
                double wet = share(whole, said.value(SpaceWeatherService.WET));
                if (Double.isNaN(gravity) && Double.isNaN(density) && Double.isNaN(temperature) && wind == null
                        && Double.isNaN(rain) && Double.isNaN(wet)) {
                    continue;
                }
                // AxionEngine envoie ses zones aux clients : celles cachées aux joueurs ne lui sont pas données. Des
                // cellules (un volume, une base) ne le sont jamais : il n'en a pas la forme, et leur boîte la montrerait.
                if (standing.zone().shape().type().equals(ZoneShapes.CELLS)
                        || !data.getBoolean("visible") && !SpaceConfig.AXION_HIDDEN_ZONES.get()) {
                    hidden++;
                    continue;
                }
                Geometry geometry = geometry(standing);
                // La plus forte est appliquée en dernier, comme dans la chaîne du moteur : le rang de sa priorité, puis
                // la plus petite.
                double extent = extent(geometry.half(), geometry.radius());
                int priority = rank(ranks, standing.zone().priority()) * BAND
                        - (int) Math.round(Math.min(extent * 16, BAND - 1));
                wanted.add(new Wanted(new EnvironmentPush.Zone(
                        EnvironmentPush.ZONE_PREFIX + standing.zone().id().toString().replace("-", ""), priority,
                        geometry.centre(), geometry.half(), geometry.radius(), gravity, density, temperature, wind, rain,
                        wet), geometry.approximated()));
            }
        }
        air.forEach(zone -> wanted.add(new Wanted(zone, false)));
        int overLimit = envelope(level, wanted);
        // La pluie et le mouillé du monde entier, qu'AxionEngine ne sait dire que par zone : appliquée avant toutes les
        // autres, et hors du plafond.
        if (SpaceConfig.AXION_PUSH.at(whole) && (!Double.isNaN(around.rain()) || !Double.isNaN(around.wet()))) {
            wanted.add(new Wanted(new EnvironmentPush.Zone(EnvironmentPush.ZONE_PREFIX + "world", Integer.MIN_VALUE,
                    Vec3d.ZERO, Vec3d.ZERO, -1, Double.NaN, Double.NaN, Double.NaN, null, around.rain(), around.wet()),
                    false));
        }
        Map<String, EnvironmentPush.Zone> before = zones.getOrDefault(dimension, Map.of());
        Map<String, EnvironmentPush.Zone> now = new LinkedHashMap<>();
        double threshold = SpaceConfig.AXION_MOVE_THRESHOLD.get();
        for (Wanted each : wanted) {
            EnvironmentPush.Zone old = before.get(each.zone().id());
            boolean kept = old != null && (onlyMoved(old, each.zone(), threshold) || nearlySameAir(old, each.zone()));
            now.put(each.zone().id(), kept ? old : each.zone());
        }
        // Comparé à chaque passage à ce qu'AxionEngine porte, même sans rien vouloir : une zone orpheline est retirée.
        EnvironmentPush.Synced synced = AxionBridge.environmentZones(level, dimension, List.copyOf(now.values()),
                SpaceConfig.AXION_ZONE_CHANGES.get(),
                waiting.computeIfAbsent(dimension, ignored -> new LinkedHashSet<>()));
        if (now.isEmpty()) {
            zones.remove(dimension);
        } else {
            zones.put(dimension, now);
        }
        tell(dimension, new EnvironmentPush.Status(synced.pushed(), overLimit, synced.refused(), hidden,
                (int) wanted.stream().filter(Wanted::approximated).count(), synced.pending()));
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

    /** Les priorités différentes de ces zones, 0 compris, dans l'ordre. */
    private static List<Integer> ranks(List<ZoneServiceImpl.Standing> standings) {
        TreeSet<Integer> ranks = new TreeSet<>(List.of(0));
        standings.forEach(standing -> ranks.add(standing.zone().priority()));
        return List.copyOf(ranks);
    }

    /** Le rang d'une priorité autour de 0 ; au-delà de {@link #RANKS} d'un côté, les rangs se confondent. */
    private static int rank(List<Integer> ranks, int priority) {
        return Math.max(-RANKS, Math.min(RANKS, ranks.indexOf(priority) - ranks.indexOf(0)));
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
                old.density(), old.temperature(), old.wind(), old.rain(), old.wet()).equals(now)
                && old.centre().minus(now.centre()).length() < threshold;
    }

    /**
     * Vrai pour une zone d'air d'une case dont la densité a bougé de moins d'un centième : un engin qui monte ne fait pas
     * repousser à chaque passage.
     */
    private static boolean nearlySameAir(EnvironmentPush.Zone old, EnvironmentPush.Zone now) {
        return now.id().startsWith(AtmosphereBrake.PREFIX) && old.centre().equals(now.centre())
                && old.half().equals(now.half()) && Math.abs(old.density() - now.density()) <= 0.01 * old.density()
                && Math.abs(old.temperature() - now.temperature()) <= 2;
    }

    /**
     * La sphère et la boîte droite sont exactes. Une boîte tournée devient sa boîte droite, une forme d'un mod la sphère de
     * son rayon.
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
        } catch (RuntimeException e) {
            // Une forme qui se dit d'un type du moteur sans en avoir les paramètres : sa sphère.
            EriniumSpace.LOGGER.debug("Shape of zone {} read as a sphere", standing.zone().id(), e);
        }
        double radius = Math.max(0.01, ModCalls.ask("size of zone " + standing.zone().id(), 0.0,
                shape::boundingRadius));
        return new Geometry(centre, Vec3d.ZERO, radius, !shape.type().equals(ZoneShapes.SPHERE));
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
    private void pull(int ticks) {
        Universe universe = space.universe().universe();
        if (!SpaceConfig.AXION_PUSH.anywhere(universe, Boolean::booleanValue)
                || !SpaceConfig.AXION_RADIAL_GRAVITY.anywhere(universe, Boolean::booleanValue)
                || !SpaceConfig.APPLY_GRAVITY.anywhere(universe, mode -> mode != ApplyMode.OFF)
                || !AxionBridge.environmentSupported()) {
            radial.clear();
            return;
        }
        Set<UUID> seen = new HashSet<>();
        // Ce qui a déjà reçu sa force ce tick : deux engins amarrés traînent le même.
        Set<UUID> pulled = new HashSet<>();
        for (FleetVessel vessel : space.vessels().flying()) {
            if (vessel.state() instanceof VesselState.Flying state && space.flights().isZone(state.at().dimension())
                    && !space.passages().passing(vessel.id())) {
                SpaceServer.guard("radial gravity of vessel " + vessel.id(),
                        () -> pull(vessel.id(), state.at().dimension(), ticks, seen, pulled));
            }
        }
        radial.keySet().retainAll(seen);
    }

    /**
     * {@return l'accélération d'un tick qui rend à un engin reparti ce qu'un arrêt lui a pris, ou zéro} Devant un chunk
     * pas prêt, AxionEngine arrête un engin qui a de la vitesse ; reparti, il lui manque de la pesanteur (mesuré : un pas
     * sur la vitesse de l'arrêt, et le pas de la reprise), et son orbite changerait de forme à chaque arrêt. Un engin dont
     * la course est chargée ({@code flight.trajectoryLoading}) n'en a pas besoin : tenu, il garde sa vitesse entière.
     *
     * @param gravity l'accélération de l'astre sur lui à ce tick
     */
    @Temporary(until = "AxionEngine D20 (un engin arrêté par un chunk repart avec sa vitesse)",
            reason = "the speed a stop takes from a craft is given back as a push of one tick")
    private Vec3d givenBack(UUID vessel, PilotableBody body, Vec3d gravity, int ticks) {
        Vec3d at = body.location().position();
        Vec3d velocity = body.velocity();
        Place before = places.get(vessel);
        Vec3d stopped = before == null || before.tick() != ticks - 1 ? null : before.stopped();
        if (before != null && before.tick() == ticks - 1 && at.minus(before.at()).length() < 1e-9
                && velocity.length() >= MOVING) {
            places.put(vessel, new Place(ticks, at, stopped == null ? velocity : stopped));
            return Vec3d.ZERO;
        }
        places.put(vessel, new Place(ticks, at, null));
        if (stopped == null) {
            return Vec3d.ZERO;
        }
        // La vitesse qu'un seul pas de vol aurait donnée depuis l'arrêt.
        Vec3d missing = stopped.plus(gravity.scale(TICK_SECONDS)).minus(velocity);
        // Au-delà de quelques pas de pesanteur, c'est autre chose qui a changé sa vitesse : un choc, un mod.
        return missing.length() <= 3 * gravity.length() * TICK_SECONDS ? missing.scale(1 / TICK_SECONDS) : Vec3d.ZERO;
    }

    private void pull(UUID vessel, Id dimension, int ticks, Set<UUID> seen, Set<UUID> pulled) {
        PilotableBody body = space.vessels().pilotable(vessel).orElse(null);
        // Le moins cher d'abord : un corps qui n'est pas un engin d'AxionEngine, ou que rien ne peut bouger, ne coûte rien.
        if (body == null || !AxionBridge.pullable(body)) {
            return;
        }
        Radial known = radial.get(vessel);
        if (known == null || !known.dimension().equals(dimension)
                || ticks - known.computed() >= SpaceConfig.AXION_RADIAL_SAMPLE_TICKS.get()) {
            known = new Radial(ticks, dimension, decide(vessel, dimension, body), null);
        }
        seen.add(vessel);
        EnvironmentPush.Radial pull = known.attraction() == null ? null
                : aim(vessel, known.attraction(), body.velocity());
        radial.put(vessel, new Radial(known.computed(), dimension, known.attraction(), pull));
        if (pull != null) {
            Vec3d back = givenBack(vessel, body, pull.acceleration(), ticks);
            AxionBridge.pull(body, pull.acceleration().plus(back), pulled);
        }
    }

    /**
     * {@return l'accélération vers l'astre, visée de là où l'engin sera dans {@code radialLeadTicks} ticks} La physique
     * avance un engin par petits pas pendant que la force d'un tick reste celle donnée : visée d'où il est, elle retarde
     * toujours, et une orbite monte à chaque tour.
     */
    @Nullable
    private EnvironmentPush.Radial aim(UUID vessel, Attraction attraction, Vec3d velocity) {
        MotionContext context = space.places().context(space.simulation().clock().time());
        Pose craft = context.poseOf(Ref.vessel(vessel)).orElse(null);
        Pose centre = context.poseOf(Ref.body(attraction.body())).orElse(null);
        if (craft == null || centre == null) {
            return null;
        }
        Vec3d toward = centre.position().relativeTo(craft.position())
                .minus(velocity.scale(SpaceConfig.AXION_RADIAL_LEAD_TICKS.get() * TICK_SECONDS));
        double distance = toward.length();
        if (!(distance > 0) || !Double.isFinite(distance)) {
            return null;
        }
        double ratio = attraction.falloff() ? attraction.distance() / distance : 1;
        return new EnvironmentPush.Radial(attraction.body(),
                toward.scale(attraction.gravity() * ratio * ratio / distance));
    }

    /** {@return vers quel astre tirer cet engin et de combien, ou {@code null}} */
    @Nullable
    private Attraction decide(UUID vessel, Id dimension, PilotableBody body) {
        pullComputations++;
        double time = space.simulation().clock().time();
        MotionContext context = space.places().context(time);
        Universe universe = space.universe().universe();
        Pose pose = context.poseOf(Ref.vessel(vessel)).orElse(null);
        Body around = pose == null ? null : universe.dominantBodyAt(pose.position(), time).orElse(null);
        ServerLevel level = Convert.level(space.server(), dimension);
        if (around == null || level == null) {
            return null;
        }
        // Ce que l'astre et les fournisseurs disent en ce point ; les zones et les mondes sont déjà chez AxionEngine.
        SettingPlace spot = new SettingPlace(dimension, around);
        if (!SpaceConfig.AXION_PUSH.at(spot) || !SpaceConfig.AXION_RADIAL_GRAVITY.at(spot)
                // La pesanteur locale compte déjà l'astre.
                || SpaceConfig.AXION_LOCAL_GRAVITY.at(spot)) {
            return null;
        }
        Reading here = space.environment().open(pose);
        double gravity = here.environment().gravity();
        // Négative, elle repousse : la même force, dans l'autre sens.
        if (!here.applies(SpaceConfig.APPLY_GRAVITY.at(spot), Contribution.GRAVITY) || gravity == 0
                || Double.isNaN(gravity)) {
            return null;
        }
        // La part que les règles des mods laissent à cet engin-ci.
        gravity *= share(vessel, around);
        if (gravity == 0 || !Double.isFinite(gravity)) {
            return null;
        }
        Vec3d toward = context.poseOf(Ref.body(around.id())).orElseThrow().position().relativeTo(pose.position());
        double distance = toward.length();
        Vec3d at = body.location().position();
        if (!(distance > 0) || said(linked(vessel), dimension, at, pose)
                || AxionBridge.gravityAt(level, at) > WEIGHTLESS) {
            return null;
        }
        return new Attraction(around.id(), gravity, distance, SpaceConfig.GRAVITY_FALLOFF.at(spot));
    }

    // La pesanteur locale

    /**
     * Là où le réglage le demande, chaque engin d'AxionEngine reçoit la pesanteur que le moteur dit là où il est : la
     * différence avec celle qu'AxionEngine y applique est poussée à chaque tick.
     */
    private void local(int ticks) {
        Universe universe = space.universe().universe();
        if (!SpaceConfig.AXION_PUSH.anywhere(universe, Boolean::booleanValue)
                || !SpaceConfig.AXION_LOCAL_GRAVITY.anywhere(universe, Boolean::booleanValue)
                || !SpaceConfig.APPLY_GRAVITY.anywhere(universe, mode -> mode != ApplyMode.OFF)
                || !AxionBridge.environmentSupported()) {
            local.clear();
            return;
        }
        Set<UUID> seen = new HashSet<>();
        for (ServerLevel level : space.server().getAllLevels()) {
            SpaceServer.guard("local gravity of " + Convert.dimension(level), () -> {
                for (EnvironmentPush.Craft craft : AxionBridge.bodies(level)) {
                    Local known = local.get(craft.id());
                    if (known == null || ticks - known.computed() >= SpaceConfig.AXION_RADIAL_SAMPLE_TICKS.get()) {
                        known = decide(ticks, level, craft);
                        local.put(craft.id(), known);
                    }
                    seen.add(craft.id());
                    Vec3d push = known.attraction() == null ? known.push() : aimed(craft.vessel(), known, ticks);
                    if (push != null) {
                        AxionBridge.push(craft.id(), push);
                    }
                }
            });
        }
        local.keySet().retainAll(seen);
    }

    /** {@return ce qu'il faut ajouter à un véhicule tiré vers un astre, à ce tick, ou {@code null}} */
    @Nullable
    private Vec3d aimed(UUID vessel, Local known, int ticks) {
        PilotableBody body = space.vessels().pilotable(vessel).orElse(null);
        EnvironmentPush.Radial now = body == null ? null : aim(vessel, known.attraction(), body.velocity());
        if (now == null) {
            return null;
        }
        Vec3d back = givenBack(vessel, body, now.acceleration(), ticks);
        Vec3d push = difference(now.acceleration(), known.axion());
        return push == null ? (back.length() > 0 ? back : null) : push.plus(back);
    }

    /** {@return ce qui manque à AxionEngine pour appliquer {@code target}, ou {@code null} si presque rien} */
    @Nullable
    private static Vec3d difference(Vec3d target, Vec3d axion) {
        Vec3d push = new Vec3d(target.x() - axion.x(), target.y() - axion.y(), target.z() - axion.z());
        return push.length() > WEIGHTLESS && Double.isFinite(push.length()) ? push : null;
    }

    /** {@return ce que la pesanteur locale donne à cet engin jusqu'à la prochaine lecture} */
    private Local decide(int ticks, ServerLevel level, EnvironmentPush.Craft craft) {
        Local nothing = new Local(ticks, null, null, null);
        Id dimension = Convert.dimension(level);
        Vec3d at = craft.at();
        SettingPlace spot = space.environment().place(level, BlockPos.containing(at.x(), at.y(), at.z()));
        if (!SpaceConfig.AXION_PUSH.at(spot) || !SpaceConfig.AXION_LOCAL_GRAVITY.at(spot)) {
            return nothing;
        }
        Set<Ref> own = craft.vessel() == null ? Set.of() : linked(craft.vessel());
        Reading here = space.environment().craft(level, at, own::contains);
        double gravity = here.environment().gravity();
        if (!here.applies(SpaceConfig.APPLY_GRAVITY.at(spot), Contribution.GRAVITY) || !Double.isFinite(gravity)) {
            return nothing;
        }
        Vec3d target = new Vec3d(0, -gravity, 0);
        if (space.flights().isZone(dimension)) {
            // En vol, ce que ni zone ni région ne dit tire vers l'astre qui domine, comme la pesanteur radiale.
            double time = space.simulation().clock().time();
            MotionContext context = space.places().context(time);
            Pose pose = (craft.vessel() == null ? space.flights().poseAt(dimension, BlockPos.containing(at.x(), at.y(),
                    at.z())) : context.poseOf(Ref.vessel(craft.vessel()))).orElse(null);
            if (pose == null) {
                return nothing;
            }
            if (!said(own, dimension, at, pose)) {
                Body around = space.universe().universe().dominantBodyAt(pose.position(), time).orElse(null);
                if (around == null || !SpaceConfig.AXION_RADIAL_GRAVITY.at(spot)) {
                    return nothing;
                }
                Vec3d toward = context.poseOf(Ref.body(around.id())).orElseThrow().position()
                        .relativeTo(pose.position());
                double distance = toward.length();
                if (!(distance > 0)) {
                    return nothing;
                }
                double share = craft.vessel() == null ? 1 : share(craft.vessel(), around);
                if (craft.vessel() != null) {
                    // Un véhicule suit son astre tick par tick ; le reste garde ce qui vient d'être lu.
                    return new Local(ticks, null, new Attraction(around.id(), gravity * share, distance,
                            SpaceConfig.GRAVITY_FALLOFF.at(spot)), AxionBridge.gravityVector(level, at));
                }
                target = toward.scale(gravity * share / distance);
            }
        }
        return new Local(ticks, difference(target, AxionBridge.gravityVector(level, at)), null, null);
    }

    /** {@return le produit des facteurs des règles de pesanteur radiale pour cet engin} */
    private double share(UUID vessel, Body around) {
        Vessel craft = space.vessels().get(vessel).orElse(null);
        return craft == null ? 1 : factors(EriniumSpace.registrations().radialGravityRules.all(), RadialGravityRule::id,
                rule -> rule.factor(craft, around), failedRules, "radial gravity");
    }

    /**
     * {@return le produit des facteurs que ces règles de mods donnent} Un facteur négatif compte pour 0 ; ce qui n'est
     * pas un nombre fini, ou une panne, pour 1.
     *
     * @param failed les règles dont la panne a déjà été dite
     */
    static <R> double factors(Iterable<R> rules, Function<R, Id> id, ToDoubleFunction<R> factor, Set<Id> failed,
            String what) {
        double share = 1;
        for (R rule : rules) {
            try {
                double said = factor.applyAsDouble(rule);
                if (Double.isFinite(said)) {
                    share *= Math.max(0, said);
                }
            } catch (RuntimeException | LinkageError error) {
                if (failed.add(id.apply(rule))) {
                    EriniumSpace.LOGGER.error("The {} ignores {}, which failed; said once", what, id.apply(rule), error);
                }
            }
        }
        return share;
    }

    /**
     * Vrai si une zone ou une région dit la pesanteur en ce point, « 0 » compris : l'astre ne la contredit pas,
     * qu'AxionEngine l'ait reçue ou non. Les zones de l'engin et de ceux qui lui sont amarrés valent pour leur intérieur,
     * pas pour leur course.
     */
    private boolean said(Set<Ref> own, Id dimension, Vec3d at, Pose pose) {
        return space.environment().zonesSayGravity(dimension, at, pose, own::contains)
                || space.environment().regionsSayGravity(dimension, at);
    }

    /** {@return ce véhicule et ceux qui lui sont attachés, de proche en proche} */
    private Set<Ref> linked(UUID vessel) {
        List<UUID> found = new ArrayList<>(List.of(vessel));
        for (int i = 0; i < found.size(); i++) {
            space.vessels().pilotable(found.get(i)).ifPresent(body -> body.links().forEach(link -> link.otherVessel()
                    .filter(other -> !found.contains(other)).ifPresent(found::add)));
        }
        Set<Ref> refs = new HashSet<>();
        found.forEach(one -> refs.add(Ref.vessel(one)));
        return refs;
    }
}
