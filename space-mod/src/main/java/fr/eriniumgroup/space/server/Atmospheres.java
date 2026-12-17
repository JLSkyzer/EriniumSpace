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

    /** Publie une sortie par franchissement, à la montée. */
    void tick() {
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
            // Un corps qui dure ne quitte pas son monde tant qu'il n'y a pas de zone de vol.
            if (!(vessel.state() instanceof VesselState.Landed) || vessels().keepsBody(vessel.id())) {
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
