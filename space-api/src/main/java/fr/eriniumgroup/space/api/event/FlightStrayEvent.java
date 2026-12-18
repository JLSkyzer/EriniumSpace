package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Un joueur est resté dans une zone de vol sans être assis ni porté par un véhicule ({@code flight.recallSeconds}), et
 * le moteur va le reprendre : rassis dans son véhicule en vol, sinon renvoyé à son point de réapparition. Annulé, il
 * reste où il est : c'est à ce qu'un mod en fait (sortie en combinaison, réacteur dorsal). Redemandé après le même
 * délai tant qu'il y est. Les joueurs en créatif ou spectateurs ne sont jamais repris.
 */
@Cancelable
public class FlightStrayEvent extends Event {

    private final ServerPlayer player;
    private final Vessel vessel;

    /**
     * Construit par le moteur.
     *
     * @param player le joueur
     * @param vessel son véhicule, {@code null} s'il n'est d'aucun équipage
     */
    public FlightStrayEvent(ServerPlayer player, @Nullable Vessel vessel) {
        this.player = Objects.requireNonNull(player, "player");
        this.vessel = vessel;
    }

    /** {@return le joueur} */
    public ServerPlayer player() {
        return player;
    }

    /** {@return le véhicule de son équipage, vide s'il n'est d'aucun} */
    public Optional<Vessel> vessel() {
        return Optional.ofNullable(vessel);
    }
}
