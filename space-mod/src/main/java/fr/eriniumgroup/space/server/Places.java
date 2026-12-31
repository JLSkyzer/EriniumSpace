package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Optional;
import java.util.UUID;

/** Où sont les véhicules, les objets, les régions, les zones et les lieux : ce qu'il faut pour placer n'importe quoi. */
final class Places implements SpaceContext.Places {
    private final SpaceServer space;

    Places(SpaceServer space) {
        this.space = space;
    }

    SpaceContext context(double time) {
        return new SpaceContext(space.universe().universe(), time, this);
    }

    @Override
    public Optional<Pose> ref(Ref ref, MotionContext context) {
        if (ref.kind().equals(Ref.VESSEL)) {
            return uuid(ref).flatMap(id -> space.vessels().pose(id, context));
        }
        if (ref.kind().equals(Ref.REGION)) {
            return uuid(ref).flatMap(id -> space.regions().pose(id, context));
        }
        if (ref.kind().equals(Ref.OBJECT)) {
            return uuid(ref).flatMap(id -> space.objects().pose(id, context));
        }
        if (ref.kind().equals(Ref.ZONE)) {
            return uuid(ref).flatMap(id -> space.zones().pose(id, context));
        }
        return Optional.empty();
    }

    /** L'identifiant d'un véhicule, d'un objet, d'une région ou d'une zone ; vide si la clé n'en est pas un. */
    static Optional<UUID> uuid(Ref ref) {
        try {
            return Optional.of(UUID.fromString(ref.key()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** L'identifiant d'un astre ou d'un système ; vide si la clé n'en est pas un. */
    static Optional<Id> id(Ref ref) {
        try {
            return Optional.of(Id.parse(ref.key()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<Pose> destination(Destination destination, MotionContext context) {
        DestinationType type = EriniumSpace.registrations().destinationTypes.get(destination.type()).orElse(null);
        if (type == null) {
            return Optional.empty();
        }
        return ModCalls.askOften("destination " + destination.type(), Optional.empty(),
                () -> type.anchor(destination.key(), context)
                        .map(anchor -> EriniumSpace.registrations().motions().at(anchor, context)));
    }

    /** La pose pendant un trajet, dite par son planificateur ; sans lui, ou paramètres illisibles, on ne sait pas. */
    Optional<Pose> leg(VesselState.Travelling leg, double time, MotionContext context) {
        TrajectoryPlanner planner = EriniumSpace.registrations().planners.get(leg.planner()).orElse(null);
        if (planner == null || planner.version() != leg.version()) {
            return Optional.empty();
        }
        Id id = leg.planner();
        return ModCalls.askOften("planner " + id, Optional.empty(),
                () -> Optional.ofNullable(planner.position(leg, time, context)));
    }
}
