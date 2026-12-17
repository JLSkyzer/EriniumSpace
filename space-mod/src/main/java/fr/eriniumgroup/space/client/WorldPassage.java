package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.client.PassageVeil;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.network.SpaceNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Le changement de monde sans écran de chargement, côté client, sans rien d'audible ni de visible : cela revient au
 * {@link PassageVeil}. Les deux écrans de chargement du jeu ne sont retenus que pour le changement de monde que le
 * serveur vient d'annoncer. Le passage se termine toujours : terrain prêt, délai dépassé, abandon, mort, autre
 * changement de monde ou déconnexion.
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
public final class WorldPassage {
    /** Après la section du joueur compilée, le temps que ses voisines suivent. */
    private static final double SETTLE = 0.35;
    private static final double GIVE_UP = 35;
    private static final long TERRAIN_GIVE_UP_NANOS = 8_000_000_000L;
    private static final long HARD_LIMIT_NANOS = 60_000_000_000L;

    /** Celui du passage en cours. Sans voile, le changement de monde reste celui du jeu. */
    private static PassageVeil veil;
    private static boolean active;
    private static boolean armed;
    private static boolean swapped;
    private static boolean leaving;
    private static ClientLevel origin;
    private static ClientLevel arrival;
    private static ResourceLocation target;
    private static double clock;
    private static double compiledAt;
    private static long startNanos;
    private static long lastFrame;
    private static long respawnNanos;
    private static long longestFrame;
    private static long terrainNanos;

    private WorldPassage() {
    }

    public static void receive(byte stage, ResourceLocation dimension, @Nullable ResourceLocation effect,
            CompoundTag data) {
        Minecraft mc = Minecraft.getInstance();
        PassageVeil chosen = effect == null ? null
                : PassageVeils.INSTANCE.get(new Id(effect.getNamespace(), effect.getPath())).orElse(null);
        if (chosen == null || mc.level == null || mc.player == null) {
            return;
        }
        if (stage == SpaceNetwork.TRANSIT_START) {
            start(mc, dimension, chosen, data);
        } else if (stage == SpaceNetwork.TRANSIT_SWAP) {
            if (!active) {
                start(mc, dimension, chosen, data);
            }
            armed = true;
            leaving = false;
            target = dimension;
            veil.cover();
            if (mc.screen != null && !(mc.screen instanceof PauseScreen)) {
                mc.setScreen(null);
            }
        } else if (stage == SpaceNetwork.TRANSIT_ARRIVED) {
            // Passage sans changement de monde : le paquet de position est déjà appliqué, il précède celui-ci.
            if (active && armed && !swapped) {
                armed = false;
                respawnNanos = System.nanoTime();
                arrive(mc);
            }
        } else if (active && !swapped) {
            giveUp();
        }
    }

    private static void arrive(Minecraft mc) {
        swapped = true;
        arrival = mc.level;
        veil.arrived(mc);
    }

    private static void start(Minecraft mc, ResourceLocation dimension, PassageVeil chosen, CompoundTag data) {
        if (active) {
            veil.stop();
        }
        veil = chosen;
        active = true;
        armed = false;
        swapped = false;
        leaving = false;
        origin = mc.level;
        arrival = null;
        target = dimension;
        clock = 0;
        compiledAt = -1;
        startNanos = System.nanoTime();
        lastFrame = startNanos;
        respawnNanos = 0;
        longestFrame = 0;
        terrainNanos = 0;
        veil.begin(mc, data);
    }

    private static void giveUp() {
        armed = false;
        if (!leaving) {
            leaving = true;
            veil.abort();
        }
    }

    private static void end() {
        if (active) {
            veil.stop();
        }
        active = false;
        armed = false;
        origin = null;
        arrival = null;
    }

    /** À chaque image rendue, y compris celle que le jeu force au milieu du changement de monde. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void frame(TickEvent.RenderTickEvent event) {
        if (!active || event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.isDeadOrDying()) {
            end();
            return;
        }
        long now = System.nanoTime();
        long gap = now - lastFrame;
        lastFrame = now;
        if (armed || swapped) {
            longestFrame = Math.max(longestFrame, gap);
        }
        // Une image très longue n'avance pas le voile d'autant ; en pause, rien n'avance.
        double seconds = mc.isPaused() ? 0 : Math.min(gap / 1e9, 0.1);
        clock += seconds;
        if (!swapped && mc.level != origin) {
            if (mc.level.dimension().location().equals(target) && respawnNanos != 0) {
                arrive(mc);
            } else {
                // Un changement de monde qui n'est pas le nôtre : on ne le masque pas.
                end();
                return;
            }
        } else if (swapped && mc.level != arrival) {
            end();
            return;
        }
        if (swapped && !leaving) {
            waitForTerrain(mc, now);
        } else if (!swapped && !leaving && clock > GIVE_UP) {
            giveUp();
        }
        if (now - startNanos > HARD_LIMIT_NANOS) {
            end();
            return;
        }
        if (!veil.render(mc, seconds)) {
            if (swapped) {
                EriniumSpace.LOGGER.info("[transit] longest frame around the swap: {} ms, respawn to terrain "
                        + "compiled: {} ms, passage lasted {} ms", longestFrame / 1_000_000,
                        terrainNanos / 1_000_000, (now - startNanos) / 1_000_000);
            }
            end();
        }
    }

    private static void waitForTerrain(Minecraft mc, long now) {
        BlockPos at = mc.player.blockPosition();
        boolean compiled = mc.level.isOutsideBuildHeight(at.getY()) || mc.player.isSpectator()
                || mc.level.getChunkSource().hasChunk(at.getX() >> 4, at.getZ() >> 4)
                && mc.levelRenderer.isChunkCompiled(at);
        if (compiled && compiledAt < 0) {
            compiledAt = clock;
            terrainNanos = now - respawnNanos;
        }
        boolean late = now - respawnNanos > TERRAIN_GIVE_UP_NANOS;
        if (late && compiledAt < 0) {
            EriniumSpace.LOGGER.warn("[transit] terrain still not compiled, showing the world anyway");
            terrainNanos = now - respawnNanos;
        }
        if (late || compiledAt >= 0 && clock - compiledAt >= SETTLE) {
            leaving = true;
            veil.reveal();
        }
    }

    /** Retient les deux écrans de chargement du changement de monde annoncé, et eux seuls. */
    @SubscribeEvent
    public static void screen(ScreenEvent.Opening event) {
        if (!armed) {
            return;
        }
        if (event.getNewScreen() instanceof ProgressScreen) {
            respawnNanos = System.nanoTime();
            event.setCanceled(true);
        } else if (event.getNewScreen() instanceof ReceivingLevelScreen) {
            armed = false;
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        end();
    }
}
