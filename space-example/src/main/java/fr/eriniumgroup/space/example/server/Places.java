package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SiteKey;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Ce que les types de destination demandent au serveur. */
public final class Places {
    private Places() {
    }

    /** Le nom d'un lieu ; hors du serveur, son nom générique. */
    public static Label name(SiteKey key) {
        return Game.running()
                .map(space -> Sites.name(ServerLifecycleHooks.getCurrentServer(), key))
                .orElseGet(() -> Label.translatable("destination." + EriniumSpaceExample.ID + ".place"));
    }

    public static boolean genuine(MinecraftServer server, String key) {
        return Sites.genuine(server, key);
    }

    /** Les destinations d'une navette ; vide pour tout autre véhicule. */
    public static List<Destination> chart(Vessel vessel) {
        if (!vessel.type().equals(Ids.SHUTTLE) || Game.running().isEmpty()) {
            return List.of();
        }
        return Shuttles.destinations(ServerLifecycleHooks.getCurrentServer(), vessel);
    }
}
