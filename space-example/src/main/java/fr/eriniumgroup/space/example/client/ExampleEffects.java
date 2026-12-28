package fr.eriniumgroup.space.example.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.Optional;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/** Remplace ciel, nuages et pluie de la dimension spatiale. */
final class ExampleEffects extends DimensionSpecialEffects {
    private ExampleEffects() {
        super(Float.NaN, false, SkyType.NONE, false, false);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return Vec3.ZERO;
    }

    @Override
    public boolean isFoggyAt(int x, int y) {
        return false;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, PoseStack pose, Camera camera,
            Matrix4f projection, boolean isFoggy, Runnable setupFog) {
        ExampleSky.render(pose, projection);
        return true;
    }

    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partialTick, PoseStack pose, double x, double y,
            double z, Matrix4f projection) {
        return true;
    }

    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partialTick, LightTexture light, double x,
            double y, double z) {
        return true;
    }

    /** Le ciel d'un astre sans air : celui du jeu, sans les nuages ni la lueur du couchant, qui sont de l'air. */
    private static final class Airless extends DimensionSpecialEffects.OverworldEffects {
        @Override
        public float[] getSunriseColor(float timeOfDay, float partialTick) {
            return null;
        }

        @Override
        public boolean renderClouds(ClientLevel level, int ticks, float partialTick, PoseStack pose, double x,
                double y, double z, Matrix4f projection) {
            return true;
        }
    }

    /** À la déconnexion, ce qui vient du serveur quitté est oublié. */
    @Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT)
    static final class Leaving {
        @SubscribeEvent
        static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
            ExampleSky.forget();
        }
    }

    /** Les astres voisins dans le ciel des astres posables, et ce ciel qui suit l'altitude. */
    @Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT)
    static final class Neighbours {
        @SubscribeEvent
        static void afterSky(RenderLevelStageEvent event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || level == null
                    || level.dimension() == Ids.SPACE_LEVEL) {
                return;
            }
            ResourceLocation dimension = level.dimension().location();
            Optional<AltitudeSky.View> high = AltitudeSky.at(event.getCamera().getPosition().y);
            high.ifPresent(view -> ExampleSky.renderAltitude(event.getPoseStack(), event.getProjectionMatrix(), view,
                    level.getTimeOfDay(event.getPartialTick()) * Math.PI * 2));
            SpaceClientApi.get().flatMap(space -> space.universe()
                    .bodyByDimension(new Id(dimension.getNamespace(), dimension.getPath())))
                    .ifPresent(body -> ExampleSky.renderNeighbours(event.getPoseStack(), event.getProjectionMatrix(),
                            body));
            high.ifPresent(view -> ExampleSky.renderGround(event.getPoseStack(), view));
        }

        /** La brume suit : elle noircit avec le ciel, puis prend la couleur de l'astre vu d'en haut. */
        @SubscribeEvent
        static void fog(ViewportEvent.ComputeFogColor event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null || level.dimension() == Ids.SPACE_LEVEL || level.effects() instanceof ExampleEffects) {
                return;
            }
            AltitudeSky.at(event.getCamera().getPosition().y).ifPresent(view -> {
                float[] ground = AltitudeSky.ground(view.body());
                float light = 1 - view.darkness();
                float curve = view.curve();
                event.setRed(event.getRed() * light * (1 - curve) + ground[0] * curve);
                event.setGreen(event.getGreen() * light * (1 - curve) + ground[1] * curve);
                event.setBlue(event.getBlue() * light * (1 - curve) + ground[2] * curve);
            });
        }
    }

    /**
     * Le vide est noir : sans cela le jeu teinte le fond avec la couleur de ciel du biome. Vaut pour tout monde qui porte
     * ce ciel, les stations comme la dimension de vol.
     */
    @Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT)
    static final class Darkness {
        @SubscribeEvent
        static void fog(ViewportEvent.ComputeFogColor event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level != null && level.effects() instanceof ExampleEffects) {
                event.setRed(0);
                event.setGreen(0);
                event.setBlue(0);
            }
        }
    }

    @Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    static final class Registration {
        @SubscribeEvent
        static void register(RegisterDimensionSpecialEffectsEvent event) {
            event.register(Ids.SPACE_LEVEL.location(), new ExampleEffects());
            event.register(ResourceLocation.fromNamespaceAndPath(EriniumSpaceExample.ID, "airless"), new Airless());
        }
    }
}
