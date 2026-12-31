package fr.eriniumgroup.space.api.sectors;

import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/**
 * A filled sector has gone from one state to another, on the server. Posted at the end of the tick, once everything is in
 * place: the view may already say more than {@link #to}. Sectors where nothing was ever put make no event, there may be
 * thousands of them around each player.
 */
public class SectorStateEvent extends Event {

    private final SectorView sector;
    private final SectorState from;
    private final SectorState to;

    /**
     * Made by the engine.
     *
     * @param sector the sector now
     * @param from   its state before
     * @param to     its state after
     */
    public SectorStateEvent(SectorView sector, SectorState from, SectorState to) {
        this.sector = Objects.requireNonNull(sector, "sector");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
    }

    /** {@return the sector now} */
    public SectorView sector() {
        return sector;
    }

    /** {@return its state before} */
    public SectorState from() {
        return from;
    }

    /** {@return its state after} */
    public SectorState to() {
        return to;
    }
}
