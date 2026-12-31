package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.ObjectRemoveEvent;
import fr.eriniumgroup.space.api.sectors.SectorFiller;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.sectors.SectorView;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.sectors.SectorRecord;
import fr.eriniumgroup.space.core.sectors.WorkBudget.Step;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reprend ce que les mods ont mis dans les secteurs où personne n'est revenu, si le réglage le demande
 * ({@code sectors.reclaimUntouchedHours}). Un secteur n'est repris que tout entier, et seulement si rien n'a été touché,
 * si rien ne tient à ce qu'il contient, et si les mods sont d'accord : un seul « non », et rien n'est retiré.
 */
final class SectorReclaim {
    /** Tous les combien de ticks les secteurs à reprendre sont cherchés. */
    private static final int EVERY = 1200;

    private final SpaceServer space;
    private final SectorServiceImpl sectors;
    private final Registrations types = EriniumSpace.registrations();
    private int next = EVERY;
    private boolean running;

    SectorReclaim(SpaceServer space, SectorServiceImpl sectors) {
        this.space = space;
        this.sectors = sectors;
    }

    void tick(int ticks) {
        if (ticks >= next) {
            start(ticks);
        }
    }

    /** Cherche les secteurs à reprendre ; ils sont examinés un par un, quand il n'y a rien de plus pressé. */
    void start(int ticks) {
        next = ticks + EVERY;
        sectors.keep(limit());
        if (running) {
            return;
        }
        Iterator<SectorKey> left = sectors.untouchedSince(limit()).iterator();
        if (left.hasNext()) {
            running = true;
            space.work().submitSteps(SectorPriority.BACKGROUND, () -> {
                if (!sectors.stopped() && left.hasNext()) {
                    SectorKey sector = left.next();
                    SpaceServer.guard("taking back " + sector, () -> consider(sector));
                }
                running = !sectors.stopped() && left.hasNext();
                return running ? Step.MORE : Step.DONE;
            });
        }
    }

    /** L'heure avant laquelle il faut l'avoir quitté ; aucune ne convient si le réglage vient d'être coupé. */
    private double limit() {
        double hours = SpaceConfig.SECTOR_RECLAIM_HOURS.get();
        return hours > 0 ? space.simulation().clock().time() - hours * 3600 : Double.NEGATIVE_INFINITY;
    }

    private void consider(SectorKey sector) {
        if (!sectors.quietSince(sector, limit())) {
            return;
        }
        sectors.removable(sector);
        // Ce qu'on voit soi-même d'abord : les mods ne sont interrogés que s'il ne reste que leur avis.
        if (held(sector) || !agreed(sector)) {
            return;
        }
        List<FreeObject> made = space.objects().madeIn(sector);
        for (FreeObject object : made) {
            if (!accepted(object)) {
                return;
            }
        }
        // En répondant, un mod a pu tout changer : on regarde de nouveau, et rien ne l'appelle plus ensuite.
        if (!held(sector) && sectors.quietSince(sector, limit()) && space.objects().madeIn(sector).equals(made)) {
            sectors.take(sector, made);
        }
    }

    private boolean agreed(SectorKey sector) {
        SectorView view = sectors.view(sector);
        for (Id id : sectors.record(sector).map(SectorRecord::filledBy).orElse(Set.of())) {
            SectorFiller filler = types.sectorFillers.get(id).orElse(null);
            // Son mod est absent : personne ne peut dire oui à sa place, ni remplir de nouveau.
            if (filler == null
                    || !ModCalls.askOften("mayReclaim of sector filler " + id, false, () -> filler.mayReclaim(view))) {
                return false;
            }
        }
        return true;
    }

    private static boolean accepted(FreeObject object) {
        try {
            return ModCalls.accepted(new ObjectRemoveEvent(new ObjectView(object), false));
        } catch (SpaceRefusedException e) {
            return false;
        }
    }

    // Ce qui retient un secteur

    private boolean held(SectorKey sector) {
        List<FreeObject> made = space.objects().madeIn(sector);
        Set<Ref> things = made.stream().map(object -> Ref.object(object.id())).collect(Collectors.toSet());
        MotionContext context = space.places().context(space.simulation().clock().time()).remembering();
        return hanging(things, context) || happening(sector, context) || inSight(things, context);
    }

    /** Vrai si quelque chose d'autre que le contenu du secteur est accroché à ce contenu. */
    private boolean hanging(Set<Ref> things, MotionContext context) {
        if (things.isEmpty()) {
            return false;
        }
        return space.objects().records().stream().anyMatch(object -> things.contains(object.anchor().around())
                        && !things.contains(Ref.object(object.id())))
                || space.vessels().records().stream().anyMatch(vessel -> hanging(things, vessel.state(), context))
                || space.regions().records().stream().anyMatch(region -> region.anchorIfAny()
                        .filter(anchor -> things.contains(anchor.around())).isPresent())
                || space.zones().anchored().stream().anyMatch(zone -> space.zones().anchor(zone)
                        .filter(anchor -> things.contains(anchor.around())).isPresent())
                || space.events().ahead().stream().anyMatch(event -> event.anchor() != null
                        && things.contains(event.anchor().around()))
                || sectors.holding(things) || space.viewpoints().following(things);
    }

    private boolean hanging(Set<Ref> things, VesselState state, MotionContext context) {
        if (state instanceof VesselState.Free free) {
            return things.contains(free.anchor().around());
        }
        if (state instanceof VesselState.Custom custom) {
            return things.contains(custom.anchor().around());
        }
        if (state instanceof VesselState.Flying flying) {
            return things.contains(flying.around());
        }
        if (state instanceof VesselState.Parked parked) {
            return leadsTo(things, parked.at(), context);
        }
        return state instanceof VesselState.Travelling leg && (leadsTo(things, leg.to(), context)
                || leg.from().filter(from -> leadsTo(things, from, context)).isPresent());
    }

    /** Vrai si ce lieu est accroché à l'une de ces choses, ou si on ne peut pas le savoir. */
    private boolean leadsTo(Set<Ref> things, Destination place, MotionContext context) {
        if (place.type().equals(Destination.OBJECT)) {
            return things.contains(new Ref(Ref.OBJECT, place.key()));
        }
        DestinationType type = types.destinationTypes.get(place.type()).orElse(null);
        return type == null || ModCalls.askOften("destination " + place.type(), true, () -> type
                .anchor(place.key(), context).filter(anchor -> things.contains(anchor.around())).isPresent());
    }

    /** Vrai si un événement se passe en ce moment dans ce secteur. */
    private boolean happening(SectorKey sector, MotionContext context) {
        for (SpaceEventImpl event : space.events().running()) {
            Pose pose = event.anchor() == null ? null : ModCalls.askOften("law of a space event", null,
                    () -> types.motions().at(event.anchor(), context));
            if (pose != null && sector.equals(sectors.grid(sector.frame(), pose.position(), context))) {
                return true;
            }
        }
        return false;
    }

    /** Vrai si l'un de ces objets, parti de son secteur, est maintenant près de quelqu'un : il ne disparaît pas sous ses yeux. */
    private boolean inSight(Set<Ref> things, MotionContext context) {
        return things.stream().anyMatch(thing -> context.poseOf(thing)
                .filter(pose -> sectors.inSight(pose.position(), context)).isPresent());
    }
}
