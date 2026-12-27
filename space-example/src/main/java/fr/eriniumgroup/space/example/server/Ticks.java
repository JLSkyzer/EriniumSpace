package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.example.common.Ids;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Ce que l'exemple surveille au fil du temps : passagers, chutes dans le vide, droits retirés, lieux oubliés. */
public final class Ticks {
    private static final int FALL = 48;

    private int ticks;

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || Game.running().isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        ticks++;
        Sites.settle(server);
        if (ticks % 10 == 0) {
            keepInside(server);
            Deck.tick(server);
        }
        if (ticks % 20 == 0) {
            Shuttles.tick(server);
            Events.warnRadiation(server);
        }
        if (ticks % 1200 == 0) {
            Sites.forgetExpired(server);
        }
    }

    private static void keepInside(MinecraftServer server) {
        ServerLevel level = Game.spaceLevel(server);
        if (level == null) {
            return;
        }
        for (ServerPlayer player : java.util.List.copyOf(level.players())) {
            boolean free = player.isSpectator() || player.isCreative() && player.hasPermissions(2);
            if (free) {
                continue;
            }
            Region here = Game.space(server).regions().allAt(level, player.blockPosition()).stream().findFirst()
                    .orElse(null);
            if (here == null) {
                continue;
            }
            Id type = here.type();
            if (type.equals(Ids.CABIN)) {
                Shuttles.keepAboard(player, here);
            } else if (type.equals(Ids.STATION) && !Stations.mayVisit(server, here, player.getUUID())) {
                Shuttles.evict(player);
            } else if (player.getBlockY() < Ids.FLOOR_Y - FALL) {
                // Tombé dans le vide : retour au plancher, ou au pas de tir d'un lieu.
                if (type.equals(Ids.SITE)) {
                    BlockPos pad = BlockPos.of(here.data().getLong("Pad"));
                    player.teleportTo(level, pad.getX() + 0.5, pad.getY() + 1, pad.getZ() + 0.5, player.getYRot(),
                            player.getXRot());
                    player.resetFallDistance();
                } else if (type.equals(Ids.STATION) || type.equals(Ids.DECK)) {
                    Stations.sendTo(player, here);
                }
            }
        }
    }

    /** Ce qui se bâtit s'arrête avec le serveur : le moteur défera ce qui était écrit au prochain démarrage. */
    @SubscribeEvent
    public void stopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        Sites.reset();
        Commands.forget();
    }

    @SubscribeEvent
    public void left(PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity());
    }

    /** Mourir détache le joueur : rien ne doit le ramener d'où il vient. */
    @SubscribeEvent
    public void respawned(PlayerEvent.PlayerRespawnEvent event) {
        forget(event.getEntity());
    }

    private static void forget(Player player) {
        if (player instanceof ServerPlayer online) {
            Deck.forget(online);
        }
        Events.forget(player.getUUID());
    }
}
