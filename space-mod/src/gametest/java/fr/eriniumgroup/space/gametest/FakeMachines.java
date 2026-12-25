package fr.eriniumgroup.space.gametest;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.PacketListener;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraftforge.common.util.FakePlayer;

/**
 * Les faux joueurs des essais, la « machine » d'un autre mod, et ce qu'il faut leur reprendre.
 *
 * <p>Un {@code FakePlayer} est un {@code ServerPlayer} qui ne se déconnecte jamais, donc que rien ne défait à la fin. Il
 * laisse trois choses qui le tiennent, lui et son monde, tant qu'on ne les rend pas (relevé par AxionEngine, ADR-226, et
 * vérifié ici : {@code FakePlayerRetentionGameTests}) :
 * <ul>
 * <li>ses succès écoutent des déclencheurs de vanilla, statiques : {@code PlayerAdvancements.stopListening()} ;
 * <li>le {@code PlayerList} garde ses succès et ses statistiques par UUID ;
 * <li>la connexion factice de Forge ({@code FakePlayer$FakePlayerNetHandler.DUMMY_CONNECTION}) est statique et son écouteur
 * est celui du dernier faux joueur construit.
 * </ul>
 * Le moteur ne construit aucun faux joueur : il n'a rien à rendre. C'est au mod de machines, ici à l'essai.
 */
final class FakeMachines {
    private FakeMachines() {
    }

    /** Un faux joueur de ce monde, comme un mod de machines en construit un. */
    static FakePlayer machine(ServerLevel level, UUID id, String name) {
        return new FakePlayer(level, new GameProfile(id, name));
    }

    /**
     * Rend ce qu'un faux joueur de cet UUID a laissé. Ne prend que l'UUID : un essai qui garde le faux joueur lui-même
     * retiendrait son monde par ce seul fait.
     */
    static void forget(MinecraftServer server, UUID id) {
        PlayerList players = server.getPlayerList();
        for (Field field : PlayerList.class.getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(field.getType())) {
                continue;
            }
            try {
                field.setAccessible(true);
                Map<?, ?> map = (Map<?, ?>) field.get(players);
                Object entry = map.get(id);
                if (entry instanceof net.minecraft.server.PlayerAdvancements advancements) {
                    advancements.stopListening();
                }
                if (!(entry instanceof ServerPlayer)) {
                    map.remove(id);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new IllegalStateException("the player list could not be read: " + field.getName(), e);
            }
        }
        try {
            Field dummy = Class.forName("net.minecraftforge.common.util.FakePlayer$FakePlayerNetHandler")
                    .getDeclaredField("DUMMY_CONNECTION");
            dummy.setAccessible(true);
            Object connection = dummy.get(null);
            for (Field field : connection.getClass().getDeclaredFields()) {
                if (PacketListener.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    field.set(connection, null);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("the dummy connection of Forge could not be read", e);
        }
    }
}
