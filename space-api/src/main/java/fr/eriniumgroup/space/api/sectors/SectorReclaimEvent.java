package fr.eriniumgroup.space.api.sectors;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import java.util.List;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * The engine is about to take back a sector: one question for the whole of it. Cancelled, everything stays; otherwise all
 * these objects go together, and each is then told by {@link fr.eriniumgroup.space.api.event.ObjectRemovedEvent}, where a
 * mod drops what it keeps about them. {@link fr.eriniumgroup.space.api.event.ObjectRemoveEvent} is not sent for them.
 *
 * <p>Only with {@code sectors.reclaimUntouchedHours}, and only once nothing else keeps the sector: nobody touched it, nothing
 * holds on to it, and its fillers agreed ({@link SectorFiller#mayReclaim}). Any mod may answer, for what it knows of these
 * objects and the engine does not. A cancelled sector is asked about again at the next search, every
 * {@code sectors.reclaimCheckSeconds}. A listener that throws keeps it too.
 */
@Cancelable
public class SectorReclaimEvent extends Event {

    private final SectorView sector;
    private final List<SpaceObject> objects;

    /**
     * Made by the engine.
     *
     * @param sector  the sector now
     * @param objects what would go: what its fillers put there and that still exists, wherever it is now
     */
    public SectorReclaimEvent(SectorView sector, List<SpaceObject> objects) {
        this.sector = Objects.requireNonNull(sector, "sector");
        this.objects = List.copyOf(objects);
    }

    /** {@return the sector now} */
    public SectorView sector() {
        return sector;
    }

    /** {@return what would go, wherever it is now; empty if nothing of what was put there is left} */
    public List<SpaceObject> objects() {
        return objects;
    }
}
