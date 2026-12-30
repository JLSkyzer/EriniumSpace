package fr.eriniumgroup.space.example.film;

import fr.eriniumgroup.space.example.EriniumSpaceExample;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Joue un scénario et le filme, sans personne au clavier : crée un monde (ou rejoint le serveur nommé par
 * {@code eriniumspace.film.server}), enchaîne les plans, écrit {@code done.txt} puis ferme le jeu. N'agit que si la
 * propriété {@code eriniumspace.film} est posée.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT)
public final class FilmDriver {
    private static final String SCENARIO = System.getProperty("eriniumspace.film");
    private static final String SERVER = System.getProperty("eriniumspace.film.server");
    private static final double PAN_SECONDS = 1.6;

    private enum Phase {
        TITLE, LOADING, FILMING, DONE
    }

    private static Phase phase = Phase.TITLE;
    private static List<Shot> shots;
    private static Film film;
    private static int current = -1;
    private static long shotStart;
    private static long filmStart;
    private static float fromYaw;
    private static float fromPitch;
    private static boolean busy;
    private static boolean recording;
    private static long lastReport;
    private static long lastToggle;
    private static long lastFrame;

    private FilmDriver() {
    }

    @SubscribeEvent
    public static void render(TickEvent.RenderTickEvent event) {
        if (SCENARIO == null || event.phase != TickEvent.Phase.END || busy || phase == Phase.DONE) {
            return;
        }
        // Créer un monde rend des images avant de rendre la main : on ignore ces rappels.
        busy = true;
        try {
            step(Minecraft.getInstance());
        } catch (Exception e) {
            EriniumSpaceExample.LOGGER.error("[film] failed", e);
            end(Minecraft.getInstance(), "failed: " + e);
        } finally {
            busy = false;
        }
    }

    private static void step(Minecraft mc) throws Exception {
        if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) {
            mc.setScreen(null);
        }
        mc.getToasts().clear();
        if (phase == Phase.TITLE) {
            if (mc.getOverlay() == null && mc.level == null && mc.screen != null) {
                shots = Scenarios.named(SCENARIO);
                film = new Film(new File(mc.gameDirectory, "frames"));
                mc.options.pauseOnLostFocus = false;
                mc.getTutorial().setStep(TutorialSteps.NONE);
                mc.options.tutorialStep = TutorialSteps.NONE;
                mc.options.renderDistance().set(8);
                if (SERVER == null) {
                    createWorld(mc);
                } else {
                    filmStart = System.nanoTime();
                    ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString(SERVER),
                            new ServerData("film", SERVER, false), false);
                }
                phase = Phase.LOADING;
                shotStart = System.nanoTime();
            }
        } else if (phase == Phase.LOADING) {
            boolean ready = SERVER != null
                    || mc.getSingleplayerServer() != null && mc.getSingleplayerServer().isReady();
            if (mc.level != null && mc.player != null && ready && mc.screen == null) {
                if (elapsed(shotStart) > 6) {
                    // Hors des films du ciel, on garde l'interface : les messages font partie de ce qu'on montre.
                    mc.options.hideGui = SCENARIO.equals("sky") || SCENARIO.equals("ciel");
                    phase = Phase.FILMING;
                    next(mc);
                }
            } else {
                shotStart = System.nanoTime();
                if (elapsed(filmStart) > 300) {
                    throw new IllegalStateException("the world did not load");
                }
            }
        } else if (phase == Phase.FILMING) {
            play(mc);
        }
    }

    private static void createWorld(Minecraft mc) {
        filmStart = System.nanoTime();
        LevelSettings settings = new LevelSettings("film", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel("film", settings, new WorldOptions(1234L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
    }

    private static void next(Minecraft mc) throws InterruptedException {
        current++;
        if (current >= shots.size()) {
            int frames = film.finish();
            end(mc, "ok: " + frames + " frames");
            return;
        }
        Shot shot = shots.get(current);
        EriniumSpaceExample.LOGGER.info("[film] shot {} at frame {}: {}", current, film.frames(), shot.caption());
        film.pause();
        recording = false;
        mc.options.keyJump.setDown(false);
        if (shot.command() != null) {
            mc.player.connection.sendCommand(shot.command());
        }
        if (shot.action() != null) {
            shot.action().run();
        }
        shotStart = System.nanoTime();
    }

    private static void play(Minecraft mc) throws InterruptedException {
        Shot shot = shots.get(current);
        double time = elapsed(shotStart) - shot.settle();
        // Dans un engin d'AxionEngine, la vue appartient au siège : seule la touche F5 la change, comme pour un joueur.
        if (shot.camera() != null && mc.options.getCameraType() != shot.camera() && elapsed(lastToggle) > 0.7) {
            lastToggle = System.nanoTime();
            net.minecraft.client.KeyMapping.click(mc.options.keyTogglePerspective.getKey());
        }
        if (time < 0) {
            return;
        }
        if (!recording) {
            recording = true;
            film.resume();
            fromYaw = mc.player.getYRot();
            fromPitch = mc.player.getXRot();
        }
        if (shot.speed() > 0) {
            mc.player.getAbilities().flying = false;
        }
        if (shot.each() != null) {
            shot.each().accept(time);
        }
        if (elapsed(lastReport) >= 10) {
            lastReport = System.nanoTime();
            EriniumSpaceExample.LOGGER.info("[film] shot {} t={}s in {} at {} {} {} (camera {}, {} frames)", current,
                    (int) time, mc.level.dimension().location(), (int) mc.player.getX(), (int) mc.player.getY(),
                    (int) mc.player.getZ(), mc.options.getCameraType(), film.frames());
        }
        if (shot.look() != null) {
            aim(mc, shot.look().get(), Math.min(1, time / PAN_SECONDS));
        }
        long frameAt = System.nanoTime();
        if (shot.orbit() != 0 && lastFrame > 0) {
            float yaw = mc.player.getYRot() + (float) (shot.orbit() * Math.min(frameAt - lastFrame, 100_000_000L) / 1e9);
            mc.player.setYRot(yaw);
            mc.player.yRotO = yaw;
        }
        lastFrame = frameAt;
        if (shot.camera() == net.minecraft.client.CameraType.THIRD_PERSON_BACK && shot.look() == null) {
            // La poursuite regarde un peu d'en haut.
            mc.player.setXRot(12);
            mc.player.xRotO = 12;
        }
        // « -mesure » : mêmes gestes sans prise d'images, qui fausserait les durées mesurées.
        if (!SCENARIO.endsWith("-mesure") && shot.speed() > 0) {
            film.capture(shot.caption(), shot.readout() == null ? "" : shot.readout().get(), shot.speed());
        }
        if (shot.until() != null && time > 0.2 && shot.until().getAsBoolean()) {
            next(mc);
        } else if (time >= shot.seconds()) {
            if (shot.until() != null) {
                EriniumSpaceExample.LOGGER.warn("[film] shot {} gave up waiting after {} s: {}", current,
                        shot.seconds(), shot.caption());
            }
            next(mc);
        }
    }

    private static void aim(Minecraft mc, Vec3 direction, double progress) {
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float) -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, direction.y))));
        float eased = (float) (progress * progress * (3 - 2 * progress));
        float newYaw = fromYaw + net.minecraft.util.Mth.wrapDegrees(yaw - fromYaw) * eased;
        float newPitch = fromPitch + (pitch - fromPitch) * eased;
        mc.player.setYRot(newYaw);
        mc.player.setXRot(newPitch);
        mc.player.yRotO = newYaw;
        mc.player.xRotO = newPitch;
    }

    private static double elapsed(long since) {
        return (System.nanoTime() - since) / 1e9;
    }

    private static void end(Minecraft mc, String result) {
        phase = Phase.DONE;
        EriniumSpaceExample.LOGGER.info("[film] {}", result);
        try {
            Files.writeString(new File(mc.gameDirectory, "done.txt").toPath(), result);
        } catch (IOException e) {
            EriniumSpaceExample.LOGGER.error("[film] cannot write done.txt", e);
        }
        mc.stop();
    }
}
