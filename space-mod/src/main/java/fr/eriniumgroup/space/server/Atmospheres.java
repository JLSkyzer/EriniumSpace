package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.bodies.AtmosphereEntry;
import fr.eriniumgroup.space.api.transit.TransitRequest;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.event.AtmosphereEntryEvent;
import fr.eriniumgroup.space.api.event.AtmosphereExitEvent;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.Optional;
import java.util.OptionalDouble;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Les entrées et sorties d'atmosphère. La position d'arrivée est celle de la surface, ou celle qu'un mod donne : elle
 * n'est jamais corrigée selon le terrain.
 */
final class Atmospheres {
    private static final int ARRIVAL_RADIUS = 2;

    /** Les astres dont le composant d'entrée ne se lit pas, déjà dits au journal. */
    private static final Set<Id> UNREADABLE = new HashSet<>();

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

    /** La zone de vol de chaque astre, le temps d'un passage de {@link #tick}. */
    private final Map<Id, Optional<FlightZone>> zones = new HashMap<>();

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
        AtmosphereEntry written = settings(body);
        AtmosphereEntryEvent event = new AtmosphereEntryEvent(body, surface, vessel,
                crew.isEmpty() ? null : crew.get(0), world.dimension(), proposed);
        // À la fin d'un trajet l'assiette du départ est gardée, sauf si l'astre écrit de remettre à plat.
        propose(event, written, written.level().orElse(false), written.speed());
        ServerLevel level = ModCalls.accepted(event) ? space.server().getLevel(event.level()) : null;
        if (level == null) {
            // La surface qu'un mod a choisie se prépare : le trajet est repris au tour suivant.
            if (!preparing(body, event)) {
                vessels().arrived(vessel.id(), waiting, to);
            }
            return;
        }
        BlockPos at = event.arrival();
        VesselState landed = new VesselState.Landed(body.id(), event.surface().id(), new WorldPos(
                Convert.dimension(level), new Vec3d(at.getX() + 0.5, at.getY(), at.getZ() + 0.5),
                oriented(event, leg.start().orientation())));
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
        TransitRequest request = space.transits().request(level, at);
        event.minimumTicks().ifPresent(request::minimumTicks);
        request.passengers(together).preload(ARRIVAL_RADIUS)
                .effect(event.effect(), event.effectData())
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
        Descent outcome = descend(vessel, body, surface, point.x().orElse(surface.arrivalX()),
                point.z().orElse(surface.arrivalZ()), record -> record.state().equals(leg),
                () -> vessels().landedFrom(vessel.id(), to));
        // Occupé (un équipier déjà en transit, un passage en cours) : le trajet est repris au tour suivant.
        if (outcome == Descent.REFUSED) {
            vessels().arrived(vessel.id(), new VesselState.Parked(to), to);
        }
    }

    /** Ce que devient une descente demandée. */
    enum Descent {
        /** Le passage est parti. */
        STARTED,
        /** Rien ne l'empêche pour toujours, mais pas maintenant : on redemande, sans interroger les mods de nouveau. */
        BUSY,
        /** Un mod s'y oppose, ou la surface n'a pas de monde : inutile de redemander. */
        REFUSED
    }

    /**
     * Fait descendre un engin d'une zone de vol sur une surface, à la hauteur d'entrée, jamais au sol. Occupé tant que
     * le passage ne peut pas partir : l'événement n'est alors pas publié, il le sera à la vraie tentative.
     */
    private Descent descend(Vessel vessel, Body body, Surface surface, int x, int z, Predicate<FleetVessel> wanted,
            Runnable arrived) {
        ServerLevel world = Convert.level(space.server(), surface.dimension());
        PilotableBody craft = vessels().pilotable(vessel.id()).orElse(null);
        if (world == null) {
            return Descent.REFUSED;
        }
        if (craft == null || !space.passages().ready(vessel.id())) {
            return Descent.BUSY;
        }
        List<Entity> crew = crew(vessel);
        AtmosphereEntry written = settings(body);
        AtmosphereEntryEvent event = new AtmosphereEntryEvent(body, surface, vessel,
                crew.isEmpty() ? null : crew.get(0), world.dimension(), new BlockPos(x, surface.entryY(), z));
        // Vers le bas, et sans dépasser la vitesse d'entrée.
        propose(event, written, written.level().orElseGet(SpaceConfig.LEVEL_ON_ENTRY::get),
                OptionalDouble.of(written.speed().orElseGet(SpaceConfig.ENTRY_SPEED::get)));
        UnaryOperator<Vec3d> proposed = event.velocity();
        ServerLevel level = ModCalls.accepted(event) ? space.server().getLevel(event.level()) : null;
        if (level == null) {
            return preparing(body, event) ? Descent.BUSY : Descent.REFUSED;
        }
        BlockPos place = event.arrival();
        // Le cap est relu au moment de la copie : le voile dure, et l'engin tourne pendant ce temps.
        WorldPos at = new WorldPos(Convert.dimension(level),
                new Vec3d(place.getX() + 0.5, place.getY(), place.getZ() + 0.5), craft.location().orientation());
        Id landing = event.surface().id();
        Passages.Veil veil = new Passages.Veil(event.effect(), event.effectData(), event.minimumTicks().orElse(-1));
        // Une vitesse que l'astre ou un mod a choisie est redite jusqu'à ce que l'engin la prenne.
        boolean chosen = written.speed().isPresent() || event.velocity() != proposed;
        Vec3d[] taken = new Vec3d[1];
        boolean started = space.passages().start(new Passages.Order(vessel.id(), level, at, vessel.state(),
                (moving, there) -> new VesselState.Landed(body.id(), landing, there),
                moving -> taken[0] = speed(event, moving.velocity()), heading -> oriented(event, heading), true, wanted,
                veil, () -> {
                    if (chosen && taken[0] != null) {
                        space.passages().insist(vessel.id(), taken[0]);
                    }
                    arrived.run();
                }, () -> near.remove(vessel.id())));
        return started ? Descent.STARTED : Descent.BUSY;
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
                            || pose.position().relativeTo(centre.position()).length() >= body.radius() * factor(body)) {
                        continue;
                    }
                    if (!near.contains(id) && enterFromFlight(record, body) == Descent.BUSY) {
                        // Pas maintenant : la même descente est redemandée au prochain tour, sans nouvel événement.
                        return;
                    }
                    under.add(id);
                    return;
                }
            });
        }
        near.clear();
        near.addAll(under);
    }

    private Descent enterFromFlight(FleetVessel record, Body body) {
        Surface wanted = settings(body).surface().flatMap(body::surface).orElse(null);
        // La surface que l'astre nomme : on l'attend si le moteur sait la faire.
        if (wanted != null && Convert.level(space.server(), wanted.dimension()) == null
                && space.surfaces().awaiting(body.id(), wanted.id())) {
            return Descent.BUSY;
        }
        Surface surface = Optional.ofNullable(wanted).or(() -> body.surface(Surface.MAIN))
                .filter(main -> Convert.level(space.server(), main.dimension()) != null)
                .orElseGet(() -> body.surfaces().stream()
                        .filter(other -> Convert.level(space.server(), other.dimension()) != null).findFirst()
                        .orElse(null));
        if (surface == null) {
            // Un monde que le moteur sait faire se prépare : la descente est redemandée tant qu'il vient.
            return space.surfaces().awaitingMain(body) ? Descent.BUSY : Descent.REFUSED;
        }
        return descend(vessels().view(record), body, surface, surface.arrivalX(), surface.arrivalZ(),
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

    /**
     * Le voile du départ d'un trajet depuis une surface : celui que l'astre quitté écrit, sinon celui du moteur.
     */
    Passages.Veil departureVeil(VesselState left, boolean exit) {
        Body body = left instanceof VesselState.Landed landed
                ? space.universe().universe().body(landed.body()).orElse(null) : null;
        AtmosphereEntry written = body == null ? AtmosphereEntry.DEFAULT : settings(body);
        if (written.effect().isEmpty() && written.veilTicks().isEmpty()) {
            return Passages.Veil.atmosphere(exit);
        }
        CompoundTag data = new CompoundTag();
        data.putBoolean("exit", exit);
        data.putString("body", body.id().toString());
        return new Passages.Veil(written.effect().orElse(TransitService.ATMOSPHERE), data,
                written.veilTicks().orElse(-1));
    }

    /** Ce que l'astre écrit de ses entrées ; ce qui ne se lit pas laisse les réglages du serveur, dit une fois. */
    static AtmosphereEntry settings(Body body) {
        try {
            return AtmosphereEntry.KEY.read(body).orElse(AtmosphereEntry.DEFAULT);
        } catch (IllegalArgumentException e) {
            if (UNREADABLE.add(body.id())) {
                EriniumSpace.LOGGER.error("Body {}: {}", body.id(), e.getMessage());
            }
            return AtmosphereEntry.DEFAULT;
        }
    }

    private static double factor(Body body) {
        return settings(body).factor().orElseGet(SpaceConfig.ENTRY_FACTOR::get);
    }

    /** Remplit l'événement de ce que l'astre et le serveur proposent, que les mods peuvent changer. */
    private static void propose(AtmosphereEntryEvent event, AtmosphereEntry written, boolean flat,
            OptionalDouble fastest) {
        if (flat) {
            event.setOrientation(Atmospheres::level);
        }
        fastest.ifPresent(most -> event.setVelocity(
                velocity -> new Vec3d(0, -Math.min(velocity.length(), most), 0)));
        written.effect().ifPresent(event::setEffect);
        written.veilTicks().ifPresent(event::setMinimumTicks);
        event.effectData().putBoolean("exit", false);
        event.effectData().putString("body", event.body().id().toString());
    }

    /** Vrai si la surface choisie n'a pas encore de monde mais que le moteur est en train de le faire. */
    private boolean preparing(Body body, AtmosphereEntryEvent event) {
        return !event.isCanceled() && space.surfaces().awaiting(body.id(), event.surface().id());
    }

    private static Quat oriented(AtmosphereEntryEvent event, Quat from) {
        return ModCalls.ask("arrival orientation on " + event.body().id(), from,
                () -> Objects.requireNonNull(event.orientation().apply(from)));
    }

    private static Vec3d speed(AtmosphereEntryEvent event, Vec3d from) {
        Vec3d chosen = ModCalls.ask("arrival velocity on " + event.body().id(), Vec3d.ZERO,
                () -> event.velocity().apply(from));
        return chosen != null && chosen.isFinite() ? chosen : Vec3d.ZERO;
    }

    private static boolean above(Surface surface, double x, double y, double z) {
        return y > surface.exitY() && x >= surface.box().minX() && x < surface.box().maxX() + 1
                && z >= surface.box().minZ() && z < surface.box().maxZ() + 1;
    }

    /** Publie une sortie par franchissement, à la montée, et fait entrer les engins en vol. */
    void tick() {
        zones.clear();
        entries();
        // Les mondes chargés d'abord, puis les astres qui y ont une surface : le coût suit le nombre de mondes, pas celui des astres
        // de l'univers (des milliers avec un univers procédural), à chaque tick.
        for (ServerLevel level : space.server().getAllLevels()) {
            Id dimension = Convert.dimension(level);
            for (Body body : space.universe().universe().bodiesIn(dimension)) {
                for (Surface surface : body.surfaces()) {
                    if (surface.dimension().equals(dimension)) {
                        SpaceServer.guard("atmosphere exit of " + body.id(), () -> scan(body, surface, level));
                    }
                }
            }
        }
    }

    private void scan(Body body, Surface surface, ServerLevel level) {
        for (Vessel vessel : vessels().all()) {
            // Un corps qui dure ne quitte pas son monde sans zone de vol où aller.
            UUID id = vessel.id();
            // Seuls ceux posés sur cette surface comptent : les autres ne coûtent ni zone ni contexte.
            if (!(vessel.state() instanceof VesselState.Landed landed) || !landed.body().equals(body.id())
                    || !landed.surface().equals(surface.id())
                    || space.passages().passing(id) || space.passages().blocked(id)
                    || vessels().keepsBody(id) && zoneFor(body, vessels().pilotable(id)).isEmpty()) {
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
        // Une seule fois par astre et par passage : le contexte et la zone ne changent pas dans un même tick.
        return zones.computeIfAbsent(body.id(), unused -> space.places()
                .context(space.simulation().clock().time()).poseOf(Ref.body(body.id()))
                .flatMap(pose -> space.flights().zoneOf(pose.position().system())));
    }

    /** Sortie d'un engin : il passe dans une case libre et vole autour de l'astre, à la place dite. */
    private void exit(Vessel vessel, Body body, AtmosphereExitEvent event, FlightZone zone) {
        UUID id = vessel.id();
        Anchor anchor = event.anchor();
        Passages.Veil veil = new Passages.Veil(event.effect(), event.effectData(), event.minimumTicks().orElse(-1));
        PilotableBody craft = vessels().pilotable(id).orElseThrow();
        ServerLevel to = Convert.level(space.server(), zone.dimension());
        WorldPos free = FlightGrid.origin(zone, space.flights().freeCell(zone));
        // L'orientation de départ n'est qu'un point de départ : elle est relue à la copie, après le voile.
        WorldPos at = new WorldPos(free.dimension(), free.position(), craft.location().orientation());
        boolean started = to != null && space.passages().start(new Passages.Order(id, to, at, vessel.state(),
                (moving, there) -> flying(id, body, anchor, moving, there), PilotableBody::velocity,
                heading -> heading, true, current -> current.state() instanceof VesselState.Landed, veil,
                () -> {
                }, () -> above.remove(id)));
        if (started) {
            // Au-delà du seuil d'entrée : il n'y rentre pas aussitôt.
            near.add(id);
        } else {
            // Rien ne le laisse partir : l'événement a été publié, il ne l'est pas de nouveau à chaque tour.
            EriniumSpace.LOGGER.warn("[atmosphere] vessel {} cannot leave {} now", id, body.id());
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
        double floor = body.radius() * factor(body) * 1.05;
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
        if (above.contains(key)) {
            return;
        }
        // Un engin qui ne peut pas partir (un équipier déjà en transit, son corps pas encore chargé) n'est pas encore
        // « sorti » : l'événement n'est publié que quand le passage peut vraiment avoir lieu.
        if (vessel != null && vessels().pilotable(vessel.id()).isPresent()
                && !space.passages().ready(vessel.id())) {
            return;
        }
        above.add(key);
        AtmosphereExitEvent event =
                new AtmosphereExitEvent(body, surface, vessel, entity, Flight.lowOrbit(body));
        AtmosphereEntry written = settings(body);
        written.effect().ifPresent(event::setEffect);
        written.veilTicks().ifPresent(event::setMinimumTicks);
        event.effectData().putBoolean("exit", true);
        event.effectData().putString("body", body.id().toString());
        if (!ModCalls.accepted(event) || !event.leaving()) {
            return;
        }
        // Un engin pilotable passe dans la zone de vol avec son équipage, sauf si un mod envoie celui-ci ailleurs.
        Optional<FlightZone> zone = vessel == null ? Optional.empty()
                : zoneFor(body, vessels().pilotable(vessel.id()));
        if (zone.isPresent() && (event.destination().isEmpty() || vessels().keepsBody(vessel.id()))) {
            exit(vessel, body, event, zone.get());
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
                TransitRequest request = space.transits().request(to, at);
                event.minimumTicks().ifPresent(request::minimumTicks);
                request.passengers(together).preload(ARRIVAL_RADIUS).effect(event.effect(), event.effectData())
                        .start();
            }
        }
    }
}
