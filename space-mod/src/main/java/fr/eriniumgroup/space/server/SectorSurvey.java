package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Passage;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/**
 * Ce à quoi quelque chose tient en ce moment dans l'espace, relevé en un seul passage : dire ensuite si un secteur doit
 * rester ne regarde plus que ce qu'il contient. Dans le doute (une loi en panne, un mod absent), il reste.
 *
 * <p>Un objet accroché à un autre est à part : le registre des objets sait dire ceux qui le sont.
 */
final class SectorSurvey {
    private final SpaceServer space;
    private final SectorServiceImpl sectors;
    private final Registrations types = EriniumSpace.registrations();
    private final MotionContext context;
    /** Les objets auxquels tient autre chose qu'un objet. */
    private final Set<Ref> held = new HashSet<>();
    /** Les secteurs où un événement se passe. */
    private final Set<SectorKey> busy = new HashSet<>();
    /** Les systèmes où un événement se passe on ne sait où. */
    private final Set<Id> lost = new HashSet<>();
    /** Ce qui tient à on ne sait quoi, ou se passe on ne sait où : tout reste. {@code null} s'il n'y en a pas. */
    @Nullable
    private String anywhere;
    private int looked;

    /** @param frames les repères d'un système où des secteurs seront examinés */
    SectorSurvey(SpaceServer space, SectorServiceImpl sectors, Function<Id, Collection<Ref>> frames) {
        this.space = space;
        this.sectors = sectors;
        this.context = space.places().context(space.simulation().clock().time()).remembering();
        for (FleetVessel vessel : space.vessels().records()) {
            looked++;
            state(vessel, vessel.state());
        }
        // L'engin d'un passage interrompu peut revenir à l'un ou à l'autre de ces états.
        for (Map.Entry<UUID, Passage> passage : space.vessels().passageNotes().entrySet()) {
            looked++;
            FleetVessel vessel = space.vessels().record(passage.getKey()).orElse(null);
            state(vessel, passage.getValue().departure());
            state(vessel, passage.getValue().arrival());
        }
        for (RegionImpl region : space.regions().records()) {
            looked++;
            region.anchorIfAny().ifPresent(this::anchor);
        }
        for (UUID zone : space.zones().anchored()) {
            looked++;
            space.zones().anchor(zone).ifPresent(this::anchor);
        }
        space.events().anchors().forEach(at -> {
            looked++;
            anchor(at);
        });
        sectors.holding(this::thing);
        space.viewpoints().chosen(this::thing);
        space.collisions().watched().forEach(this::thing);
        for (SpaceEventImpl event : space.events().running()) {
            happening(event, frames);
        }
    }

    /** {@return combien de choses ont été regardées jusqu'ici} */
    int looked() {
        return looked;
    }

    /** {@return ce qui fait que tous les secteurs restent, {@code null} si rien} */
    @Nullable
    String anywhere() {
        return anywhere;
    }

    /**
     * Vrai si ce secteur doit rester : quelque chose tient à ce qu'il contient, s'y passe, le voit, ou on ne peut pas le
     * savoir.
     *
     * @param made ce qu'il contient
     */
    boolean holds(SectorKey sector, List<FreeObject> made) {
        looked++;
        if (anywhere != null || busy.contains(sector) || isLost(sector)) {
            return true;
        }
        Set<UUID> mine = made.stream().map(FreeObject::id).collect(Collectors.toSet());
        for (FreeObject object : made) {
            looked++;
            Ref ref = Ref.object(object.id());
            // Son mod est absent : personne ne peut dire oui à sa place, ni le créer de nouveau.
            if (held.contains(ref) || types.objectTypes.get(object.type()).isEmpty()
                    || !mine.containsAll(space.objects().carriedBy(ref))) {
                return true;
            }
            Pose pose = context.poseOf(ref).orElse(null);
            // Parti de son secteur, il est peut-être près de quelqu'un : il ne disparaît pas sous ses yeux.
            if (pose == null || sectors.inSight(pose.position(), context)) {
                return true;
            }
        }
        return false;
    }

    private boolean isLost(SectorKey sector) {
        if (lost.isEmpty()) {
            return false;
        }
        Optional<Id> frame = Places.id(sector.frame());
        Optional<Id> system = sector.frame().kind().equals(Ref.SYSTEM) ? frame
                : frame.flatMap(space.universe().universe()::body).map(Body::system);
        return system.isEmpty() || lost.contains(system.get());
    }

    private void thing(Ref ref) {
        if (ref.kind().equals(Ref.OBJECT)) {
            held.add(ref);
        }
    }

    private void anchor(Anchor at) {
        thing(at.around());
    }

    private void state(@Nullable FleetVessel vessel, VesselState state) {
        if (state instanceof VesselState.Free free) {
            anchor(free.anchor());
        } else if (state instanceof VesselState.Custom custom) {
            anchor(custom.anchor());
        } else if (state instanceof VesselState.Flying flying) {
            thing(flying.around());
        } else if (state instanceof VesselState.Parked parked) {
            place(vessel, parked.at());
        } else if (state instanceof VesselState.Travelling leg) {
            place(vessel, leg.to());
            leg.from().ifPresent(from -> place(vessel, from));
        }
    }

    /** @param vessel celui qui s'y tient, en vient ou y va : lui seul sait si la clé de ce lieu se lit */
    private void place(@Nullable FleetVessel vessel, Destination place) {
        boolean readable = vessel == null || !vessel.unreadable(place);
        if (readable && place.type().equals(Destination.OBJECT)) {
            thing(new Ref(Ref.OBJECT, place.key()));
            return;
        }
        DestinationType type = readable ? types.destinationTypes.get(place.type()).orElse(null) : null;
        Optional<Anchor> at = type == null ? null : ModCalls.askOften("destination " + place.type(), null,
                () -> type.anchor(place.key(), context));
        if (at == null) {
            anywhere = "destination " + place.type() + " " + place.key();
        } else {
            at.ifPresent(this::anchor);
        }
    }

    private void happening(SpaceEventImpl event, Function<Id, Collection<Ref>> frames) {
        looked++;
        Anchor at = event.anchor();
        // Partout, ou dans un monde : dans aucun secteur en particulier.
        if (at == null || at.around().kind().equals(Ref.LEVEL)) {
            return;
        }
        Pose pose = ModCalls.askOften("law of a space event", null, () -> types.motions().at(at, context));
        if (pose != null) {
            for (Ref frame : frames.apply(pose.position().system())) {
                looked++;
                SectorKey sector = sectors.grid(frame, pose.position(), context);
                if (sector != null) {
                    busy.add(sector);
                }
            }
            return;
        }
        Pose around = context.poseOf(at.around()).orElse(null);
        if (around != null) {
            lost.add(around.position().system());
        } else if (!nowhere(at.around())) {
            anywhere = "event " + event.id() + " of type " + event.type();
        }
    }

    /**
     * Vrai si l'on sait que cette chose n'a pas de place dans l'espace : elle, ou ce à quoi elle tient de proche en
     * proche, n'existe plus ou n'est que dans un monde. Faux si elle a une place que personne ne sait dire, ou si l'on ne sait
     * pas lire de quoi il s'agit.
     */
    private boolean nowhere(Ref thing) {
        Set<Ref> seen = new HashSet<>();
        Ref next = thing;
        while (seen.add(next)) {
            if (!legible(next)) {
                return false;
            }
            if (next.kind().equals(Ref.SYSTEM)) {
                return Places.id(next).flatMap(space.universe().universe()::system).isEmpty();
            }
            if (next.kind().equals(Ref.LEVEL) || !space.feeder().exists(next)) {
                return true;
            }
            boolean vessel = next.kind().equals(Ref.VESSEL);
            Anchor at = vessel ? adrift(next) : space.feeder().anchorOf(next);
            if (at == null) {
                // Sans ancrage, une région ou une zone est dans un monde ; à quai ou en route, un véhicule est quelque part.
                return !vessel;
            }
            next = at.around();
        }
        return false;
    }

    /** Vrai si ce repère est d'un genre du moteur et que sa clé se lit ; sinon, on ne sait pas s'il existe encore. */
    private static boolean legible(Ref thing) {
        Id kind = thing.kind();
        if (kind.equals(Ref.SYSTEM) || kind.equals(Ref.BODY) || kind.equals(Ref.LEVEL)) {
            return Places.id(thing).isPresent();
        }
        return (kind.equals(Ref.VESSEL) || kind.equals(Ref.OBJECT) || kind.equals(Ref.REGION) || kind.equals(Ref.ZONE))
                && Places.uuid(thing).isPresent();
    }

    /** {@return ce que suit ce véhicule, {@code null} s'il ne dérive pas} */
    @Nullable
    private Anchor adrift(Ref vessel) {
        VesselState state = Places.uuid(vessel).flatMap(space.vessels()::record).map(FleetVessel::state).orElse(null);
        return state instanceof VesselState.Free free ? free.anchor()
                : state instanceof VesselState.Custom custom ? custom.anchor() : null;
    }
}
