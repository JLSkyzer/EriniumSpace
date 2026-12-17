package fr.eriniumgroup.space.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.server.SpaceDimension;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/** Remplace ciel, nuages et pluie de la dimension spatiale. */
final class SpaceEffects extends DimensionSpecialEffects {
    private SpaceEffects() {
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
        SpaceSky.render(pose, projection);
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

    /** Les astres voisins dans le ciel des astres posables. */
    @Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
    static final class Neighbours {
        @SubscribeEvent
        static void afterSky(RenderLevelStageEvent event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || level == null
                    || level.dimension() == SpaceDimension.KEY) {
                return;
            }
            ResourceLocation dimension = level.dimension().location();
            ClientUniverse.universe().bodyByDimension(new Id(dimension.getNamespace(), dimension.getPath()))
                    .ifPresent(body -> SpaceSky.renderNeighbours(event.getPoseStack(), body));
        }
    }

    /** Le vide est noir : sans cela le jeu teinte le fond avec la couleur de ciel du biome. */
    @Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
    static final class Darkness {
        @SubscribeEvent
        static void fog(ViewportEvent.ComputeFogColor event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level != null && level.dimension() == SpaceDimension.KEY) {
                event.setRed(0);
                event.setGreen(0);
                event.setBlue(0);
            }
        }
    }

    @Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    static final class Registration {
        @SubscribeEvent
        static void register(RegisterDimensionSpecialEffectsEvent event) {
            event.register(ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "space"), new SpaceEffects());
        }
    }
}
