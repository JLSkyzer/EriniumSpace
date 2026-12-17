package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un amarrage va être défait à la demande d'un mod. L'annuler le garde. */
@Cancelable
public class VesselUndockEvent extends VesselEvent {

    private final BodyLink link;
    private final ServerPlayer by;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule qui le demande
     * @param link   ce qui tient à la prise qu'il veut libérer
     * @param by     le joueur qui le demande, {@code null} si c'est un mod de lui-même
     */
    public VesselUndockEvent(Vessel vessel, BodyLink link, @Nullable ServerPlayer by) {
        super(vessel);
        this.link = Objects.requireNonNull(link, "link");
        this.by = by;
    }

    /** {@return ce qui tient à la prise, vu de {@link #vessel()}} */
    public BodyLink link() {
        return link;
    }

    /** {@return le joueur qui le demande, vide si aucun n'a été nommé} */
    public Optional<ServerPlayer> by() {
        return Optional.ofNullable(by);
    }
}
