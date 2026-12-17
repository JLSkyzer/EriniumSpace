package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.SeatListener;
import fr.eriniumgroup.space.EriniumSpace;
import javax.annotation.Nullable;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** Porte les sièges d'AxionEngine aux règles du moteur. Fil du serveur. */
final class AxionSeats implements SeatListener {
    static final AxionSeats INSTANCE = new AxionSeats();

    /** Les règles du serveur en cours. */
    @Nullable
    SeatRules rules;

    @Override
    public String allowEnter(Assembly assembly, String seat, Entity passenger) {
        return server(passenger) ? rules.mayEnter(assembly.id(), seat, passenger) : null;
    }

    @Override
    public String allowExit(Assembly assembly, String seat, Entity passenger) {
        return server(passenger) ? rules.mayExit(assembly.id(), seat, passenger) : null;
    }

    @Override
    public void entered(Assembly assembly, String seat, Entity passenger) {
        if (server(passenger) && !rules.entered(assembly.id(), seat, passenger)) {
            // Pas pendant qu'AxionEngine est en train de l'asseoir : au tick suivant.
            ServerLevel level = (ServerLevel) passenger.level();
            level.getServer().tell(new TickTask(level.getServer().getTickCount(), () -> {
                if (assembly.isValid() && assembly.occupant(seat).orElse(null) == passenger) {
                    assembly.eject(seat);
                } else {
                    EriniumSpace.LOGGER.debug("{} left the seat by itself", passenger.getUUID());
                }
            }));
        }
    }

    @Override
    public void exited(Assembly assembly, String seat, Entity passenger, String cause) {
        if (server(passenger)) {
            rules.exited(assembly.id(), seat, passenger);
        }
    }

    private boolean server(Entity passenger) {
        return rules != null && passenger.level() instanceof ServerLevel;
    }
}
