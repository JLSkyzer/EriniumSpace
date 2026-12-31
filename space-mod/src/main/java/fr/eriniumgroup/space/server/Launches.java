package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Flight;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.OrbitFit;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.UUID;
import java.util.concurrent.Executor;
import javax.annotation.Nullable;

/**
 * Ce qui met une chose sur une autre route : une vitesse, un accrochage, la fin d'un trajet. Chaque question répond faux,
 * et dit pourquoi au journal de mise au point, quand la chose ne peut pas. Fil du serveur seulement.
 */
final class Launches {
    private final SpaceServer space;
    private final Paths paths;

    Launches(SpaceServer space, Paths paths) {
        this.space = space;
        this.paths = paths;
    }

    /**
     * D'où part une nouvelle route.
     *
     * @param place où est la chose
     * @param time  à cette heure d'univers
     * @param since l'heure d'où elle prend cette route, à la même place par rapport à l'astre qui domine
     */
    record From(SpacePos place, double time, double since) {
    }

    private double now() {
        return space.simulation().clock().time();
    }

    private static boolean refused(Ref ref, String why) {
        EriniumSpace.LOGGER.debug("{} is left on its way: {}", ref, why);
        return false;
    }

    /** {@return où est cette chose maintenant, {@code null} si elle n'a pas de place} */
    @Nullable
    Pose pose(Ref ref) {
        return space.feeder().asking(() -> space.places().context(now()).poseOf(ref).orElse(null));
    }

    /** L'univers d'où part une route : celui de cette heure, si l'astre qui y dominait existe encore. */
    private Universe universe(From from) {
        Universe now = space.universe().universe();
        Universe then = paths.universe(from.time(), false);
        return then == now || then.dominantBodyAt(from.place(), from.time())
                .filter(body -> now.body(body.id()).isEmpty()).isPresent() ? now : then;
    }

    /** Vrai si c'est un véhicule en vol : son corps va où il va, et sa route ne fait que le suivre. */
    boolean flying(Ref ref) {
        return ref.kind().equals(Ref.VESSEL) && Places.uuid(ref).flatMap(id -> space.vessels().record(id))
                .filter(vessel -> vessel.state() instanceof VesselState.Flying).isPresent();
    }

    /** Vrai si un choc peut la faire bouger ; faux pour ce qui reste où il est, quelle que soit sa masse. */
    boolean movable(Ref ref) {
        UUID id = Places.uuid(ref).orElse(null);
        if (id == null || !ref.kind().equals(Ref.VESSEL)) {
            return id != null && ref.kind().equals(Ref.OBJECT);
        }
        VesselState state = space.vessels().record(id).map(FleetVessel::state).orElse(null);
        if (state == null || space.passages().passing(id)) {
            return false;
        }
        if (state instanceof VesselState.Flying) {
            return space.vessels().pilotable(id).isPresent() && space.simulation().clock().rate() > 0;
        }
        return !space.vessels().selfPlaced(id)
                && (state instanceof VesselState.Free || state instanceof VesselState.Travelling);
    }

    /** La vitesse que demande un mod, d'où est la chose. */
    boolean setVelocity(Ref ref, Vec3d velocity) {
        Pose at = pose(ref);
        if (at == null) {
            return refused(ref, "it does not exist, or has no place now");
        }
        try {
            return launch(ref, new From(at.position(), now(), now()), velocity, false, Runnable::run);
        } catch (SpaceRefusedException e) {
            return refused(ref, e.getMessage());
        }
    }

    /**
     * Une route libre avec cette vitesse : l'orbite de l'astre qui domine là, ou une ligne droite.
     *
     * @param velocity dans les axes du système, en mètres par seconde d'univers
     */
    private Anchor route(From from, Vec3d velocity) {
        Universe universe = universe(from);
        Body body = universe.dominantBodyAt(from.place(), from.time()).orElse(null);
        Ref frame = body == null ? Ref.system(from.place().system()) : Ref.body(body.id());
        Pose centre = universe.poseOf(frame, from.time())
                .orElseGet(() -> Pose.at(SpacePos.origin(from.place().system())));
        Vec3d offset = Sweep.between(centre.position(), from.place());
        Vec3d moving = velocity.minus(centre.velocity()).minus(centre.angularVelocity().cross(offset));
        Quat back = centre.orientation().conjugate();
        double pull = body == null ? 0 : body.gravity() * body.radius() * body.radius();
        return new Anchor(frame, OrbitFit.of(back.rotate(offset), back.rotate(moving), pull, from.since()));
    }

    /**
     * Donne une vitesse à une chose.
     *
     * @param stopping vrai si un véhicule en trajet l'arrête pour cela
     * @param after    ce qui touche à un monde, et non à la sauvegarde : à faire une fois tout le reste acquis
     */
    boolean launch(Ref ref, From from, Vec3d velocity, boolean stopping, Executor after) {
        UUID id = Places.uuid(ref).orElse(null);
        if (id == null || !ref.kind().equals(Ref.VESSEL) && !ref.kind().equals(Ref.OBJECT)) {
            return refused(ref, "it does not move by itself");
        }
        if (ref.kind().equals(Ref.OBJECT)) {
            if (space.objects().record(id).isEmpty()) {
                return refused(ref, "it does not exist");
            }
            space.objects().move(id, route(from, velocity));
            return true;
        }
        FleetVessel vessel = space.vessels().record(id).orElse(null);
        if (vessel == null) {
            return refused(ref, "it does not exist");
        }
        if (vessel.state() instanceof VesselState.Flying flying) {
            return fly(ref, id, flying, velocity, after);
        }
        return stopping || !(vessel.state() instanceof VesselState.Travelling)
                ? release(ref, vessel, route(from, velocity)) : refused(ref, "it is on a trip");
    }

    /** Laisse suivre cette route à un véhicule libre, ou en trajet et qui s'arrête là. */
    private boolean release(Ref ref, FleetVessel vessel, Anchor route) {
        UUID id = vessel.id();
        if (space.vessels().selfPlaced(id)) {
            return refused(ref, "the body a mod gave it says where it is");
        }
        if (space.passages().passing(id)) {
            return refused(ref, "it is changing world");
        }
        VesselState.Free free = new VesselState.Free(route);
        if (vessel.state() instanceof VesselState.Travelling) {
            space.vessels().interrupt(id, free);
            return true;
        }
        if (!(vessel.state() instanceof VesselState.Free)) {
            return refused(ref, "its state is " + vessel.state().getClass().getSimpleName());
        }
        space.vessels().setState(id, free);
        return true;
    }

    /** {@return cette vitesse dans le monde de ce vol, en secondes réelles, {@code null} si elle n'y existe pas} */
    @Nullable
    private Vec3d inWorld(VesselState.Flying flying, Vec3d velocity) {
        double rate = space.simulation().clock().rate();
        Pose frame = rate > 0 ? pose(flying.around()) : null;
        Vec3d real = frame == null ? null : velocity.minus(frame.velocity()).scale(rate);
        return real != null && real.isFinite() ? real : null;
    }

    private boolean fly(Ref ref, UUID id, VesselState.Flying flying, Vec3d velocity, Executor after) {
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        if (body == null || space.passages().passing(id)) {
            return refused(ref, "its body is not loaded");
        }
        Vec3d real = inWorld(flying, velocity);
        if (real == null) {
            return refused(ref, "the time of the universe is stopped, or this speed does not exist in its world");
        }
        after.execute(() -> {
            ModCalls.tell("velocity of a flying vessel", () -> body.setMotion(real, body.angularVelocity()));
            // Un engin tenu immobile la reçoit quand on le relâche.
            space.vessels().record(id).map(FleetVessel::state).filter(VesselState.Flying.class::isInstance)
                    .map(VesselState.Flying.class::cast).ifPresent(now -> space.vessels().flightState(id,
                            new VesselState.Flying(now.around(), now.offset(), now.orientation(), real, now.at())));
            paths.pushed(ref);
        });
        return true;
    }

    /**
     * Pousse l'engin d'un véhicule en vol que rien n'arrête dans son monde : ce qu'il heurte n'y a pas de corps.
     *
     * @param change ce que change sa vitesse, en mètres par seconde d'univers
     * @param mass   sa masse, telle qu'elle a compté dans le choc
     * @param arm    de sa place au point touché
     */
    @Temporary(until = "AxionEngine CAP-115 (forme de collision sans assembly)",
            reason = "un engin ne bute pas sur une forme déclarée par un mod")
    boolean push(Ref ref, Vec3d change, double mass, Vec3d arm, Executor after) {
        UUID id = Places.uuid(ref).orElseThrow();
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        double rate = space.simulation().clock().rate();
        if (body == null || space.passages().passing(id) || !(rate > 0)) {
            return refused(ref, "its body is not loaded, or the time of the universe is stopped");
        }
        after.execute(() -> {
            ModCalls.tell("impulse of a flying vessel", () -> {
                WorldPos at = body.location();
                Vec3d impulse = change.scale(rate * body.mass().orElse(mass));
                body.applyImpulse(impulse, at.position().plus(arm.scale(1 / body.distanceFactor())));
            });
            paths.pushed(ref);
        });
        return true;
    }

    /** Accroche une chose à une autre, là où elle est par rapport à elle. */
    boolean attach(Ref ref, Ref to, From from) {
        Pose holder = ref.equals(to) ? null
                : space.feeder().asking(() -> space.places().context(from.time()).poseOf(to).orElse(null));
        if (holder == null || !holder.position().system().equals(from.place().system())) {
            return refused(ref, to + " has no place in the same system");
        }
        return attach(ref, to, holder, from.place());
    }

    /** Le même, avec la pose de ce qui porte telle qu'elle était. */
    boolean attach(Ref ref, Ref to, Pose holder, SpacePos place) {
        Vec3d offset = holder.orientation().conjugate().rotate(Sweep.between(holder.position(), place));
        Anchor held = new Anchor(to, Motion.fixed(offset.x(), offset.y(), offset.z()));
        UUID id = Places.uuid(ref).orElse(null);
        if (ref.kind().equals(Ref.OBJECT) && id != null && space.objects().record(id).isPresent()) {
            space.objects().move(id, held);
        } else {
            FleetVessel vessel = ref.kind().equals(Ref.VESSEL) && id != null
                    ? space.vessels().record(id).orElse(null) : null;
            if (vessel == null || !release(ref, vessel, held)) {
                return refused(ref, "it cannot be attached");
            }
        }
        if (pose(ref) == null) {
            // Chacune serait accrochée à l'autre : le lot de cette réponse défait celle-ci.
            throw new Loop(ref + " would hold itself through " + to);
        }
        return true;
    }

    /** Deux choses accrochées l'une à l'autre n'ont plus de place. */
    static final class Loop extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private Loop(String message) {
            super(message, null, false, false);
        }
    }

    /** Arrête un trajet : le véhicule reste où il est par rapport à l'astre qui domine là. */
    boolean interrupt(Ref ref, From from) {
        FleetVessel vessel = ref.kind().equals(Ref.VESSEL)
                ? Places.uuid(ref).flatMap(id -> space.vessels().record(id)).orElse(null) : null;
        if (vessel == null || !(vessel.state() instanceof VesselState.Travelling)) {
            return refused(ref, "it is not on a trip");
        }
        space.vessels().interrupt(vessel.id(),
                new VesselState.Free(Flight.drift(universe(from), from.place(), from.time())));
        return true;
    }

    /** Retire une chose, comme le ferait un mod. */
    boolean remove(Ref ref) {
        UUID id = Places.uuid(ref).orElse(null);
        if (id == null || ref.kind().equals(Ref.BODY) || !space.feeder().exists(ref)) {
            return refused(ref, "it cannot be removed, or is gone already");
        }
        if (ref.kind().equals(Ref.VESSEL)) {
            space.vessels().remove(id);
        } else if (ref.kind().equals(Ref.OBJECT)) {
            space.objects().remove(id);
        } else if (ref.kind().equals(Ref.REGION)) {
            space.regions().remove(id);
        } else {
            space.zones().remove(id);
        }
        return true;
    }
}
