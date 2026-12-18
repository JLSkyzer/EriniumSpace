package fr.eriniumgroup.space.server;

import net.minecraft.nbt.CompoundTag;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.event.AtmosphereEntryEvent;
import fr.eriniumgroup.space.api.event.AtmosphereExitEvent;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Flight;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;
import java.util.Optional;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.flight.FlightGrid;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.EriniumSpace;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Les entrées et sorties d'atmosphère. La position d'arrivée est celle de la surface, ou celle qu'un mod donne : elle
 * n'est jamais corrigée selon le terrain.
 */
final class Atmospheres {
    private static final int ARRIVAL_RADIUS = 2;

    private final SpaceServer space;
    /** Les véhicules dont le passage d'entrée est en cours. */
    private final Set<UUID> entering = new HashSet<>();
    /** Ce qui est au-dessus de l'altitude de sortie et l'a déjà signalé. */
    private final Set<UUID> above = new HashSet<>();
    /** Les véhicules en vol sous le seuil d'entrée d'un astre qu'on a déjà fait entrer, ou qu'un mod a retenus. */
    private final Set<UUID> near = new HashSet<>();

    Atmospheres(SpaceServer space) {
        this.space = space;
    }

    boolean entering(UUID vessel) {
        return entering.contains(vessel);
    }

    private VesselServiceImpl vessels() {
        return space.vessels();
    }

    /** Un trajet vers une surface se termine. */
    void enter(Vessel vessel, VesselState.Travelling leg) {
        Destination to = leg.to();
        VesselState waiting = new VesselState.Parked(to);
        Destination.SurfacePoint point = to.asSurface().orElseThrow();
        Body body = space.universe().universe().body(point.body()).orElse(null);
        Surface surface = body == null ? null : body.surface(point.surface()).orElse(null);
        ServerLevel world = surface == null ? null : Convert.level(space.server(), surface.dimension());
        // Un pavé rétréci depuis le départ : personne n'est envoyé dehors.
        if (world == null || !surface.box().containsColumn(point.x().orElse(surface.arrivalX()),
                point.z().orElse(surface.arrivalZ()))) {
            vessels().arrived(vessel.id(), waiting, to);
            return;
        }
        BlockPos proposed = new BlockPos(point.x().orElse(surface.arrivalX()), surface.entryY(),
                point.z().orElse(surface.arrivalZ()));
        List<Entity> crew = crew(vessel);
        AtmosphereEntryEvent event = new AtmosphereEntryEvent(body, surface, vessel,
                crew.isEmpty() ? null : crew.get(0), world.dimension(), proposed);
        ServerLevel level = ModCalls.accepted(event) ? space.server().getLevel(event.level()) : null;
        if (level == null) {
            vessels().arrived(vessel.id(), waiting, to);
            return;
        }
        BlockPos at = event.arrival();
        VesselState landed = new VesselState.Landed(body.id(), surface.id(), new WorldPos(Convert.dimension(level),
                new Vec3d(at.getX() + 0.5, at.getY(), at.getZ() + 0.5), leg.start().orientation()));
        if (crew.isEmpty()) {
            vessels().arrived(vessel.id(), landed, to);
            return;
        }
        // Un passage part d'un seul monde : celui du pilote. Les autres suivent au même instant, sans voile.
        List<Entity> together = crew.stream().filter(e -> e.level() == crew.get(0).level()).toList();
        List<Entity> apart = crew.stream().filter(e -> e.level() != crew.get(0).level()).toList();
        if (together.stream().anyMatch(e -> space.transits().pending(e.getUUID()))) {
            return;
        }
        entering.add(vessel.id());
        space.transits().request(level, at).passengers(together).preload(ARRIVAL_RADIUS)
                .effect(TransitService.ATMOSPHERE, veil(body, false))
                .validIf(entity -> entity.isAlive() && vessels().stillOn(vessel.id(), leg) && vessels()
                        .vesselOf(entity.getUUID()).map(aboard -> aboard.id().equals(vessel.id())).orElse(false))
                .mover(moved -> {
                    moved.forEach(entity -> Transits.teleport(entity, level, at));
                    apart.stream().filter(entity -> !entity.isRemoved())
                            .forEach(entity -> Transits.teleport(entity, level, at));
                })
                .start().whenComplete((moved, error) -> {
                    entering.remove(vessel.id());
                    // Parti ailleurs entre-temps : rien à terminer.
                    if (vessels().stillOn(vessel.id(), leg)) {
                        vessels().arrived(vessel.id(), moved == null || moved.isEmpty() ? waiting : landed, to);
                    }
                });
    }

    /** Un trajet vers une surface se termine pour un engin qui attend dans une zone de vol : il y descend. */
    void land(Vessel vessel, VesselState.Travelling leg) {
        Destination to = leg.to();
        Destination.SurfacePoint point = to.asSurface().orElseThrow();
        Body body = space.universe().universe().body(point.body()).orElse(null);
        Surface surface = body == null ? null : body.surface(point.surface()).orElse(null);
        if (surface == null || !surface.box().containsColumn(point.x().orElse(surface.arrivalX()),
                point.z().orElse(surface.arrivalZ()))) {
            vessels().arrived(vessel.id(), new VesselState.Parked(to), to);
            return;
        }
        if (!descend(vessel, body, surface, point.x().orElse(surface.arrivalX()),
                point.z().orElse(surface.arrivalZ()), record -> record.state().equals(leg),
                () -> vessels().landedFrom(vessel.id(), to))) {
            vessels().arrived(vessel.id(), new VesselState.Parked(to), to);
        }
    }

    /**
     * Fait descendre un engin d'une zone de vol sur une surface, à la hauteur d'entrée, jamais au sol. Faux si un mod s'y
     * oppose ou si la surface n'a pas de monde.
     */
    private boolean descend(Vessel vessel, Body body, Surface surface, int x, int z, Predicate<FleetVessel> wanted,
            Runnable arrived) {
        ServerLevel world = Convert.level(space.server(), surface.dimension());
        PilotableBody craft = vessels().pilotable(vessel.id()).orElse(null);
        if (world == null || craft == null) {
            return false;
        }
        List<Entity> crew = crew(vessel);
        AtmosphereEntryEvent event = new AtmosphereEntryEvent(body, surface, vessel,
                crew.isEmpty() ? null : crew.get(0), world.dimension(), new BlockPos(x, surface.entryY(), z));
        ServerLevel level = ModCalls.accepted(event) ? space.server().getLevel(event.level()) : null;
        if (level == null) {
            return false;
        }
        BlockPos place = event.arrival();
        Quat heading = craft.location().orientation();
        if (SpaceConfig.LEVEL_ON_ENTRY.get()) {
            heading = level(heading);
        }
        WorldPos at = new WorldPos(Convert.dimension(level),
                new Vec3d(place.getX() + 0.5, place.getY(), place.getZ() + 0.5), heading);
        VesselState landed = new VesselState.Landed(body.id(), surface.id(), at);
        double fastest = SpaceConfig.ENTRY_SPEED.get();
        // Vers le bas, et sans dépasser la vitesse d'entrée.
        space.passages().start(new Passages.Order(vessel.id(), level, at, moving -> landed,
                moving -> new Vec3d(0, -Math.min(moving.velocity().length(), fastest), 0), wanted, false, body.id(),
                arrived, () -> near.remove(vessel.id())));
        return true;
    }

    /** La même orientation, remise à plat : seul le cap reste. */
    private static Quat level(Quat q) {
        double x = 2 * (q.x() * q.z() + q.w() * q.y());
        double z = 1 - 2 * (q.x() * q.x() + q.y() * q.y());
        double half = Math.atan2(x, z) / 2;
        return new Quat(0, Math.sin(half), 0, Math.cos(half));
    }

    /** Les engins en vol passés sous le seuil d'entrée d'un astre à surface. */
    private void entries() {
        double factor = SpaceConfig.ENTRY_FACTOR.get();
        MotionContext context = space.places().context(space.simulation().clock().time());
        Set<UUID> under = new HashSet<>();
        for (FleetVessel record : vessels().flying()) {
            UUID id = record.id();
            if (space.passages().passing(id) || space.passages().blocked(id) || vessels().pilotable(id).isEmpty()) {
                if (near.contains(id)) {
                    under.add(id);
                }
                continue;
            }
            SpaceServer.guard("atmosphere entry of vessel " + id, () -> {
                Pose pose = context.poseOf(Ref.vessel(id)).orElse(null);
                if (pose == null) {
                    return;
                }
                for (Body body : space.universe().universe().bodies()) {
                    if (body.surfaces().isEmpty()) {
                        continue;
                    }
                    Pose centre = context.poseOf(Ref.body(body.id())).orElse(null);
                    if (centre == null || !centre.position().system().equals(pose.position().system())
                            || pose.position().relativeTo(centre.position()).length() >= body.radius() * factor) {
                        continue;
                    }
                    under.add(id);
                    if (!near.contains(id)) {
                        enterFromFlight(record, body);
                    }
                    return;
                }
            });
        }
        near.clear();
        near.addAll(under);
    }

    private void enterFromFlight(FleetVessel record, Body body) {
        Surface surface = body.surface(Surface.MAIN)
                .filter(main -> Convert.level(space.server(), main.dimension()) != null)
                .orElseGet(() -> body.surfaces().stream()
                        .filter(other -> Convert.level(space.server(), other.dimension()) != null).findFirst()
                        .orElse(null));
        if (surface == null) {
            return;
        }
        descend(vessels().view(record), body, surface, surface.arrivalX(), surface.arrivalZ(),
                current -> current.state() instanceof VesselState.Flying, () -> {
                });
    }

    /** L'équipage présent, pilotes d'abord. */
    private List<Entity> crew(Vessel vessel) {
        return vessel.crew().stream()
                .sorted(Comparator.comparing((CrewMember m) -> !m.role().equals(CrewMember.PILOT)))
                .map(member -> Convert.entity(space.server(), member.entity())).filter(Objects::nonNull)
                .filter(Entity::isAlive).toList();
    }

    /** Les données de l'effet annoncé aux clients, décrites par {@link TransitService#ATMOSPHERE}. */
    private static CompoundTag veil(Body body, boolean exit) {
        CompoundTag data = new CompoundTag();
        data.putBoolean("exit", exit);
        data.putString("body", body.id().toString());
        return data;
    }

    private static boolean above(Surface surface, double x, double y, double z) {
        return y > surface.exitY() && x >= surface.box().minX() && x < surface.box().maxX() + 1
                && z >= surface.box().minZ() && z < surface.box().maxZ() + 1;
    }

    /** Publie une sortie par franchissement, à la montée, et fait entrer les engins en vol. */
    void tick() {
        entries();
        for (Body body : space.universe().universe().bodies()) {
            for (Surface surface : body.surfaces()) {
                ServerLevel level = Convert.level(space.server(), surface.dimension());
                if (level != null) {
                    SpaceServer.guard("atmosphere exit of " + body.id(), () -> scan(body, surface, level));
                }
            }
        }
    }

    private void scan(Body body, Surface surface, ServerLevel level) {
        for (Vessel vessel : vessels().all()) {
            // Un corps qui dure ne quitte pas son monde sans zone de vol où aller.
            UUID id = vessel.id();
            if (!(vessel.state() instanceof VesselState.Landed)
                    || vessels().keepsBody(id) && zoneFor(body, vessels().pilotable(id)).isEmpty()
                    || space.passages().passing(id) || space.passages().blocked(id)) {
                continue;
            }
            WorldPos at = vessels().location(vessel).orElse(null);
            boolean embodied = vessels().bodyOf(vessel.id()).isPresent();
            if (embodied) {
                if (at != null && at.dimension().equals(surface.dimension())) {
                    cross(body, surface, vessel.id(),
                            above(surface, at.position().x(), at.position().y(), at.position().z()), vessel, null);
                }
                continue;
            }
            // Sans corps, c'est son équipage qui monte.
            List<Entity> here = crew(vessel).stream().filter(e -> e.level() == level).toList();
            if (!here.isEmpty()) {
                Entity highest = here.stream().max(Comparator.comparingDouble(Entity::getY)).orElseThrow();
                cross(body, surface, vessel.id(),
                        above(surface, highest.getX(), highest.getY(), highest.getZ()), vessel, highest);
            }
        }
        List<Entity> lone = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (above(surface, entity.getX(), entity.getY(), entity.getZ()) || above.contains(entity.getUUID())) {
                lone.add(entity);
            }
        }
        for (Entity entity : lone) {
            // L'engin d'un véhicule le suit, lui : il n'est pas une entité isolée.
            if (vessels().vesselOf(entity.getUUID()).isEmpty() && !vessels().isBody(entity)) {
                cross(body, surface, entity.getUUID(),
                        above(surface, entity.getX(), entity.getY(), entity.getZ()), null, entity);
            }
        }
    }

    /** La zone de vol où peut aller un engin pilotable qui quitte cet astre. */
    private Optional<FlightZone> zoneFor(Body body, Optional<PilotableBody> craft) {
        if (craft.isEmpty()) {
            return Optional.empty();
        }
        return space.places().context(space.simulation().clock().time()).poseOf(Ref.body(body.id()))
                .flatMap(pose -> space.flights().zoneOf(pose.position().system()));
    }

    /** Sortie d'un engin : il passe dans une case libre et vole autour de l'astre, à la place dite. */
    private void exit(Vessel vessel, Body body, Anchor anchor, FlightZone zone) {
        UUID id = vessel.id();
        PilotableBody craft = vessels().pilotable(id).orElseThrow();
        ServerLevel to = Convert.level(space.server(), zone.dimension());
        WorldPos free = FlightGrid.origin(zone, space.flights().freeCell(zone));
        WorldPos at = new WorldPos(free.dimension(), free.position(), craft.location().orientation());
        boolean started = to != null && space.passages().start(new Passages.Order(id, to, at,
                moving -> flying(id, body, anchor, moving, at), PilotableBody::velocity,
                current -> current.state() instanceof VesselState.Landed, true, body.id(), () -> {
                }, () -> above.remove(id)));
        if (!started) {
            above.remove(id);
        } else {
            // Au-delà du seuil d'entrée : il n'y rentre pas aussitôt.
            near.add(id);
        }
    }

    private VesselState.Flying flying(UUID id, Body body, Anchor anchor, PilotableBody craft, WorldPos at) {
        MotionContext context = space.places().context(space.simulation().clock().time());
        FleetVessel record = vessels().record(id).orElseThrow();
        Pose pose = Flight.pose(record.withState(new VesselState.Free(anchor)), context,
                EriniumSpace.registrations().motions(), space.places()::leg)
                .orElseThrow(() -> new IllegalStateException("the anchor " + anchor + " has no pose"));
        Pose centre = context.poseOf(Ref.body(body.id())).orElseThrow();
        Ref around = anchor.around();
        SpacePos position = pose.position();
        Vec3d from = position.relativeTo(centre.position());
        // Une place donnée sous le seuil d'entrée ferait rebondir : on la repousse au-delà.
        double floor = body.radius() * SpaceConfig.ENTRY_FACTOR.get() * 1.05;
        if (from.length() < floor) {
            position = centre.position().plus(from.length() == 0 ? new Vec3d(0, floor, 0)
                    : from.scale(floor / from.length()));
        }
        Pose base = context.poseOf(around).orElse(centre);
        if (context.poseOf(around).isEmpty()) {
            around = Ref.body(body.id());
        }
        return new VesselState.Flying(around, position.relativeTo(base.position()), at.orientation(),
                craft.velocity(), at);
    }

    private void cross(Body body, Surface surface, UUID key, boolean isAbove, @Nullable Vessel vessel,
            @Nullable Entity entity) {
        if (!isAbove) {
            above.remove(key);
            return;
        }
        if (!above.add(key)) {
            return;
        }
        AtmosphereExitEvent event =
                new AtmosphereExitEvent(body, surface, vessel, entity, Flight.lowOrbit(body));
        if (!ModCalls.accepted(event) || !event.leaving()) {
            return;
        }
        // Un engin pilotable passe dans la zone de vol avec son équipage, sauf si un mod envoie celui-ci ailleurs.
        Optional<FlightZone> zone = vessel == null ? Optional.empty()
                : zoneFor(body, vessels().pilotable(vessel.id()));
        if (zone.isPresent() && (event.destination().isEmpty() || vessels().keepsBody(vessel.id()))) {
            exit(vessel, body, event.anchor(), zone.get());
            return;
        }
        List<Entity> moved = vessel != null ? crew(vessel) : List.of(entity);
        if (vessel != null) {
            vessels().leaveWorld(vessel.id(), event.anchor());
        }
        ServerLevel to = event.destinationLevel().map(space.server()::getLevel).orElse(null);
        BlockPos at = event.destination().orElse(null);
        if (to == null || at == null) {
            return;
        }
        for (ServerLevel from : space.server().getAllLevels()) {
            List<Entity> together = moved.stream()
                    .filter(e -> e.level() == from && !space.transits().pending(e.getUUID())).toList();
            if (!together.isEmpty()) {
                space.transits().request(to, at).passengers(together).preload(ARRIVAL_RADIUS)
                        .effect(TransitService.ATMOSPHERE, veil(body, true)).start();
            }
        }
    }
}
