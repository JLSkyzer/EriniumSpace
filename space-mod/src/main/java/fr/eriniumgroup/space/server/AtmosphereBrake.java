package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.vessels.AtmosphereDragRule;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.bridge.axion.EnvironmentPush;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.flight.FlightGrid;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.environment.Reading;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Le frein de l'atmosphère dans un monde de vol. AxionEngine freine un engin avec la densité d'air de l'endroit, comme à
 * une surface : chaque case de la zone de vol où un engin est dans l'air d'un astre reçoit une zone d'environnement, à la
 * densité de l'engin le plus bas dans cet air. La différence des autres (leur altitude, et la part que les règles des
 * mods laissent à chacun) se pose sur leur traînée ; un engin seul dans sa case, sans règle, n'est pas touché.
 */
final class AtmosphereBrake {
    /** Les zones d'air : sous le préfixe des nôtres, pour qu'elles suivent leur sort. */
    static final String PREFIX = EnvironmentPush.ZONE_PREFIX + "air/";
    /** Après la zone de pluie du monde, avant toutes les zones déclarées. */
    private static final int PRIORITY = Integer.MIN_VALUE + 1;
    /** La demi-hauteur d'une case, en blocs : plus que ce qu'un engin peut monter avant d'être recentré. */
    private static final double HALF_HEIGHT = 1.0e5;

    /** Un engin en vol dans un monde de vol, l'air à sa place et la part que les règles lui en laissent. */
    private record Craft(PilotableBody body, double density, double temperature, double share) {
    }

    /** Une case d'une zone de vol. */
    private record Place(Id dimension, FlightGrid.Cell cell) {
    }

    private final SpaceServer space;
    /** Les règles de mods dont la panne a été dite. */
    private final Set<Id> failedRules = new HashSet<>();

    AtmosphereBrake(SpaceServer space) {
        this.space = space;
    }

    /**
     * Met la traînée de chaque engin à ce qu'il lui faut, et la rend à ceux qui ne sont plus dans un air.
     *
     * @return les zones d'air que chaque monde de vol doit avoir
     */
    Map<Id, List<EnvironmentPush.Zone>> apply() {
        boolean on = space.environment() != null;
        Map<Place, List<Craft>> cells = new LinkedHashMap<>();
        for (FleetVessel vessel : List.copyOf(space.vessels().records())) {
            // Un engin en passage change de monde : le passage suivant s'en occupe.
            if (!space.passages().passing(vessel.id())) {
                SpaceServer.guard("atmosphere drag of vessel " + vessel.id(), () -> {
                    PilotableBody body = space.vessels().pilotable(vessel.id()).orElse(null);
                    if (body == null || !AxionBridge.draggable(body)) {
                        return;
                    }
                    if (!(on && vessel.state() instanceof VesselState.Flying state && braked(state.at().dimension())
                            && collect(cells, vessel, state.at().dimension(), body))) {
                        AxionBridge.drag(body, 1);
                    }
                });
            }
        }
        Map<Id, List<EnvironmentPush.Zone>> air = new LinkedHashMap<>();
        cells.forEach((place, craft) -> give(air, place, craft));
        return air;
    }

    /** Vrai si ce monde veut le frein de l'air. */
    private boolean braked(Id dimension) {
        fr.eriniumgroup.space.config.SettingPlace world = space.environment().place(dimension);
        return SpaceConfig.AXION_PUSH.at(world) && SpaceConfig.AXION_ATMOSPHERE_DRAG.at(world);
    }

    /** Le serveur s'arrête : aucun engin ne garde notre part de traînée. */
    void release() {
        for (FleetVessel vessel : List.copyOf(space.vessels().records())) {
            space.vessels().pilotable(vessel.id()).ifPresent(body -> AxionBridge.drag(body, 1));
        }
    }

    /** Range cet engin dans sa case avec ce qu'il y a d'air à sa place ; faux s'il n'est pas dans un monde de vol. */
    private boolean collect(Map<Place, List<Craft>> cells, FleetVessel vessel, Id dimension, PilotableBody body) {
        FlightZone zone = space.flights().zone(dimension);
        if (zone == null) {
            return false;
        }
        double time = space.simulation().clock().time();
        MotionContext context = space.places().context(time);
        Universe universe = space.universe().universe();
        Pose pose = context.poseOf(Ref.vessel(vessel.id())).orElse(null);
        Body around = pose == null ? null : universe.dominantBodyAt(pose.position(), time).orElse(null);
        if (around == null) {
            return false;
        }
        // La même lecture que l'environnement : l'astre, son altitude, les lois et les fournisseurs des mods.
        Reading here = space.environment().open(pose);
        fr.eriniumgroup.space.config.SettingPlace spot = new fr.eriniumgroup.space.config.SettingPlace(dimension, around);
        double density = here.declared().contains(Contribution.PRESSURE)
                ? AxionEnvironments.density(spot, here.environment().pressure()) : 0;
        Vessel craft = space.vessels().get(vessel.id()).orElse(null);
        double share = craft == null ? 1 : AxionEnvironments.factors(
                EriniumSpace.registrations().atmosphereDragRules.all(), AtmosphereDragRule::id,
                rule -> rule.factor(craft, around), failedRules, "atmosphere drag");
        cells.computeIfAbsent(new Place(dimension, FlightGrid.at(zone, body.location().position())),
                        ignored -> new ArrayList<>())
                .add(new Craft(body, density, AxionEnvironments.temperature(spot, here), share));
        return true;
    }

    private void give(Map<Id, List<EnvironmentPush.Zone>> air, Place place, List<Craft> craft) {
        Craft densest = craft.stream().reduce((one, other) -> other.density() > one.density() ? other : one)
                .orElseThrow();
        for (Craft each : craft) {
            double ratio = densest.density() > 0 ? each.share() * each.density() / densest.density() : 1;
            SpaceServer.guard("atmosphere drag in " + place.dimension(), () -> AxionBridge.drag(each.body(),
                    Math.abs(ratio - 1) < 0.005 || !Double.isFinite(ratio) ? 1 : ratio));
        }
        FlightZone zone = space.flights().zone(place.dimension());
        if (densest.density() > 0 && zone != null) {
            Vec3d origin = FlightGrid.origin(zone, place.cell()).position();
            double half = zone.cellSpacing() / 2.0;
            air.computeIfAbsent(place.dimension(), ignored -> new ArrayList<>()).add(new EnvironmentPush.Zone(
                    PREFIX + place.cell().x() + "_" + place.cell().z(), PRIORITY, origin,
                    new Vec3d(half, HALF_HEIGHT, half), 0, Double.NaN, densest.density(), densest.temperature(), null,
                    Double.NaN, Double.NaN));
        }
    }
}
