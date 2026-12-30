package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceClientConfig;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
public final class ClientEvents {
    /** Ce que ce client a demandé à ce serveur pour la pression. */
    private static boolean asked;
    private static boolean askedEnvironment;

    private ClientEvents() {
    }

    /**
     * La pression n'est demandée que si le réglage la veut ou qu'un mod a une règle de son, les conditions que si un mod les regarde, et redemandées
     * quand l'un change.
     */
    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Minecraft.getInstance().player != null
                && Minecraft.getInstance().getConnection() != null) {
            boolean wanted = SpaceClientConfig.VACUUM_SOUND.get() || !PassageVeils.INSTANCE.vacuumSounds().isEmpty();
            boolean environment = ClientView.INSTANCE.watchingEnvironment();
            if (wanted != asked || environment != askedEnvironment) {
                asked = wanted;
                askedEnvironment = environment;
                SpaceNetwork.sendListen(wanted, environment);
            }
        }
    }

    /** Ce que le client voit de son monde, pour {@code ClientSpace.localSky()}. */
    static Optional<ClientView.Observation> observe() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) {
            return Optional.empty();
        }
        float partial = client.getFrameTime();
        return Optional.of(new ClientView.Observation(client.player.getPosition(partial).y,
                client.level.getTimeOfDay(partial), client.level.getRainLevel(partial),
                SpaceClientConfig.SKY_WORLD_FLOOR.get(), SpaceClientConfig.SKY_OBJECT_FLOOR.get()));
    }

    @SubscribeEvent
    public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        asked = false;
        askedEnvironment = false;
        ClientClock.reset();
        ClientView.INSTANCE.reset();
        SpaceNetwork.forgetParts();
    }
}
