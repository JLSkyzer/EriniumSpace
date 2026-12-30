package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LowOrbit;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Optional;
import java.util.Set;
import java.util.function.DoubleFunction;
import java.util.function.ToDoubleBiFunction;

/** Où est un véhicule, et les calculs de route que le moteur fournit. */
public final class Flight {
    private Flight() {
    }

    /** La pose à un instant d'un trajet : c'est le planificateur qui la dit. */
    @FunctionalInterface
    public interface Legs {
        Optional<Pose> position(VesselState.Travelling leg, double time, MotionContext context);
    }

    /** La pose à l'instant du contexte, vide quand le lieu n'existe plus ou n'est pas lisible. */
    public static Optional<Pose> pose(FleetVessel vessel, MotionContext context, Motions motions, Legs legs) {
        VesselState state = vessel.state();
        if (state instanceof VesselState.Parked parked) {
            return vessel.unreadable(parked.at()) ? Optional.empty() : context.poseOf(parked.at());
        }
        if (state instanceof VesselState.Landed landed) {
            return context.poseOf(Ref.body(landed.body()));
        }
        if (state instanceof VesselState.Travelling leg) {
            return vessel.unreadable(leg.to()) ? Optional.empty() : legs.position(leg, context.time(), context);
        }
        if (state instanceof VesselState.Free free) {
            return Optional.ofNullable(motions.at(free.anchor(), context));
        }
        if (state instanceof VesselState.Custom custom) {
            return Optional.ofNullable(motions.at(custom.anchor(), context));
        }
        if (state instanceof VesselState.Flying flying) {
            // La vitesse de vol est en secondes réelles : la pose, en secondes d'univers, garde celle de ce qu'on suit.
            return context.poseOf(flying.around()).map(around -> new Pose(around.position().plus(flying.offset()),
                    flying.orientation(), around.velocity(), Vec3d.ZERO));
        }
        return Optional.of(((VesselState.Driven) state).pose());
    }

    /** Vrai si ce véhicule tient à cet astre : arrêt, route, monde ou dérive. */
    public static boolean refersTo(FleetVessel vessel, Id body) {
        return bodiesOf(vessel).contains(body);
    }

    /** L'astre auquel ce véhicule tient : arrêt, route, monde ou dérive ; aucun s'il erre dans l'espace d'un système. */
    public static Set<Id> bodiesOf(FleetVessel vessel) {
        VesselState state = vessel.state();
        if (state instanceof VesselState.Parked parked) {
            return bodiesOf(parked.at());
        }
        if (state instanceof VesselState.Travelling leg) {
            return bodiesOf(leg.to());
        }
        if (state instanceof VesselState.Landed landed) {
            return Set.of(landed.body());
        }
        if (state instanceof VesselState.Flying flying) {
            return bodyOf(flying.around());
        }
        if (state instanceof VesselState.Custom custom) {
            return bodyOf(custom.anchor().around());
        }
        return state instanceof VesselState.Free free ? bodyOf(free.anchor().around()) : Set.of();
    }

    private static Set<Id> bodyOf(Ref ref) {
        if (!ref.kind().equals(Ref.BODY)) {
            return Set.of();
        }
        return Set.of(Id.parse(ref.key()));
    }

    private static Set<Id> bodiesOf(Destination destination) {
        if (destination.type().equals(Destination.ORBIT)) {
            try {
                return Set.of(Id.parse(destination.key()));
            } catch (IllegalArgumentException e) {
                return Set.of();
            }
        }
        return destination.asSurface().map(point -> Set.of(point.body())).orElse(Set.of());
    }

    /** L'orbite basse d'un astre, celle des destinations « orbite » : {@link LowOrbit}. */
    public static Anchor lowOrbit(Body body) {
        return new Anchor(Ref.body(body.id()), Motion.kepler(LowOrbit.of(body).elements(body.radius())));
    }

    /**
     * La place où reste ce qu'on abandonne là : accrochée à l'astre dans la sphère duquel on se trouve, sinon au
     * système.
     */
    public static Anchor drift(Universe universe, SpacePos at, double time) {
        Ref around = universe.dominantBodyAt(at, time).map(body -> Ref.body(body.id()))
                .orElseGet(() -> Ref.system(at.system()));
        SpacePos origin = universe.poseOf(around, time).map(Pose::position)
                .orElseGet(() -> SpacePos.origin(at.system()));
        Vec3d offset = at.relativeTo(origin);
        return new Anchor(around, Motion.fixed(offset.x(), offset.y(), offset.z()));
    }

    /**
     * La durée d'un trajet en ligne droite vers une cible qui bouge : elle dépend du point de rencontre, qui dépend
     * d'elle.
     *
     * @param target   où sera la cible à un instant, vide si on ne sait pas
     * @param distance en mètres
     */
    public static double duration(SpacePos from, DoubleFunction<Optional<SpacePos>> target,
            ToDoubleBiFunction<SpacePos, SpacePos> distance, double time, double speed, double minimum) {
        double duration = minimum;
        for (int i = 0; i < 16; i++) {
            Optional<SpacePos> end = target.apply(time + duration);
            if (end.isEmpty()) {
                break;
            }
            duration = Math.max(minimum, distance.applyAsDouble(from, end.get()) / speed);
        }
        return duration;
    }

    /** Vrai si cette place est dans le monde et la boîte de la surface. */
    public static boolean holds(Surface surface, WorldPos at) {
        Vec3d p = at.position();
        return surface.dimension().equals(at.dimension()) && surface.box()
                .contains((int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z()));
    }
}
