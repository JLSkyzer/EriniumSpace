package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Cancelable;

/** Deux véhicules vont s'amarrer. {@link #vessel()} est celui qui le demande. */
@Cancelable
public class VesselDockEvent extends VesselEvent {

    private final String socket;
    private final Vessel other;
    private final String otherSocket;
    private final ServerPlayer by;

    /**
     * Construit par le moteur.
     *
     * @param vessel      le véhicule qui demande
     * @param socket      sa prise
     * @param other       l'autre véhicule
     * @param otherSocket la prise de l'autre
     * @param by          le joueur qui le demande, {@code null} si c'est un mod de lui-même
     */
    public VesselDockEvent(Vessel vessel, String socket, Vessel other, String otherSocket, @Nullable ServerPlayer by) {
        super(vessel);
        this.socket = Objects.requireNonNull(socket, "socket");
        this.other = Objects.requireNonNull(other, "other");
        this.otherSocket = Objects.requireNonNull(otherSocket, "otherSocket");
        this.by = by;
    }

    /** {@return la prise de {@link #vessel()}} */
    public String socket() {
        return socket;
    }

    /** {@return l'autre véhicule} */
    public Vessel other() {
        return other;
    }

    /** {@return la prise de l'autre véhicule} */
    public String otherSocket() {
        return otherSocket;
    }

    /** {@return le joueur qui le demande, vide si aucun n'a été nommé} */
    public Optional<ServerPlayer> by() {
        return Optional.ofNullable(by);
    }
}
