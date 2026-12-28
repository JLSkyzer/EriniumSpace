package fr.eriniumgroup.space.example.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.LocalSky;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.example.ExampleClientConfig;
import fr.eriniumgroup.space.example.common.Looks;
import java.util.Optional;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Le ciel vu du sol d'un astre. Sur les dimensions de l'exemple (l'Overworld compris, où Terra se tient), le ciel du jeu
 * est redessiné sans son soleil ni sa lune : l'étoile et les lunes de l'univers les remplacent, à l'heure du monde. Hors
 * d'un astre connu, ou avec le réglage {@code sky.replaceSunAndMoon} coupé, le jeu dessine le sien.
 */
final class SurfaceSky extends DimensionSpecialEffects.OverworldEffects {
    private static VertexBuffer top;
    private static VertexBuffer bottom;

    private final boolean air;
    private boolean drawn;

    /** @param air faux sur un astre sans air : ni lueur du couchant ni nuages */
    SurfaceSky(boolean air) {
        this.air = air;
    }

    /** {@return si ce ciel a été dessiné pour l'image en cours} Se remet à zéro. */
    boolean takeDrawn() {
        boolean was = drawn;
        drawn = false;
        return was;
    }

    @Override
    public float[] getSunriseColor(float timeOfDay, float partialTick) {
        return air ? super.getSunriseColor(timeOfDay, partialTick) : null;
    }

    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partialTick, PoseStack pose, double x, double y,
            double z, Matrix4f projection) {
        return !air;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, PoseStack pose, Camera camera,
            Matrix4f projection, boolean isFoggy, Runnable setupFog) {
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (!ExampleClientConfig.REPLACE_SUN_AND_MOON.get() || space == null
                || ground(space, level).filter(body -> hasStar(space, body)).isEmpty()) {
            return false;
        }
        drawn = true;
        replace(level, partialTick, pose, camera, projection, isFoggy, setupFog);
        return true;
    }

    /** Ce que fait le ciel du jeu (1.20.1), moins son soleil, sa lune et ses étoiles. */
    private void replace(ClientLevel level, float partialTick, PoseStack pose, Camera camera, Matrix4f projection,
            boolean isFoggy, Runnable setupFog) {
        setupFog.run();
        FogType inside = camera.getFluidInCamera();
        if (isFoggy || inside == FogType.POWDER_SNOW || inside == FogType.LAVA
                || camera.getEntity() instanceof LivingEntity living
                        && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) {
            return;
        }
        if (top == null) {
            top = disc(16);
            bottom = disc(-16);
        }
        Vec3 color = level.getSkyColor(camera.getPosition(), partialTick);
        FogRenderer.levelFogColor();
        RenderSystem.depthMask(false);
        RenderSystem.setShaderColor((float) color.x, (float) color.y, (float) color.z, 1);
        draw(top, pose, projection);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        sunrise(level, partialTick, pose);
        draw(level, partialTick, pose, projection, camera.getPosition().y, true);
        // Sous l'horizon du monde, le vide est noir et cache ce qui est couché.
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && client.player.getEyePosition(partialTick).y
                < level.getLevelData().getHorizonHeight(level)) {
            RenderSystem.depthMask(false);
            RenderSystem.setShaderColor(0, 0, 0, 1);
            pose.pushPose();
            pose.translate(0, 12, 0);
            draw(bottom, pose, projection);
            pose.popPose();
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.depthMask(true);
    }

    private static void draw(VertexBuffer buffer, PoseStack pose, Matrix4f projection) {
        buffer.bind();
        buffer.drawWithShader(pose.last().pose(), projection, GameRenderer.getPositionShader());
        VertexBuffer.unbind();
    }

    /** Le disque du ciel du jeu : le brouillard le fond à l'horizon. */
    private static VertexBuffer disc(float y) {
        float radius = Math.signum(y) * 512;
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionShader);
        buffer.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION);
        buffer.vertex(0, y, 0).endVertex();
        for (int degrees = -180; degrees <= 180; degrees += 45) {
            buffer.vertex(radius * Mth.cos(degrees * Mth.DEG_TO_RAD), y, 512 * Mth.sin(degrees * Mth.DEG_TO_RAD))
                    .endVertex();
        }
        VertexBuffer result = new VertexBuffer(VertexBuffer.Usage.STATIC);
        result.bind();
        result.upload(buffer.end());
        VertexBuffer.unbind();
        return result;
    }

    /** La lueur du levant et du couchant, du côté du soleil. */
    private void sunrise(ClientLevel level, float partialTick, PoseStack pose) {
        float[] glow = getSunriseColor(level.getTimeOfDay(partialTick), partialTick);
        if (glow == null) {
            return;
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(level.getSunAngle(partialTick)) < 0 ? 180 : 0));
        pose.mulPose(Axis.ZP.rotationDegrees(90));
        Matrix4f matrix = pose.last().pose();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        buffer.vertex(matrix, 0, 100, 0).color(glow[0], glow[1], glow[2], glow[3]).endVertex();
        for (int i = 0; i <= 16; i++) {
            float angle = i * Mth.TWO_PI / 16;
            float sin = Mth.sin(angle);
            float cos = Mth.cos(angle);
            buffer.vertex(matrix, sin * 120, cos * 120, -cos * 40 * glow[3]).color(glow[0], glow[1], glow[2], 0)
                    .endVertex();
        }
        BufferUploader.drawWithShader(buffer.end());
        pose.popPose();
        RenderSystem.disableBlend();
    }

    /** {@return l'astre dont ce monde est la surface, s'il est connu du client} */
    static Optional<Body> ground(ClientSpace space, ClientLevel level) {
        ResourceLocation dimension = level.dimension().location();
        return space.universe().bodyByDimension(new Id(dimension.getNamespace(), dimension.getPath()));
    }

    private static boolean hasStar(ClientSpace space, Body home) {
        return !home.type().equals(Body.STAR) && space.universe().bodies().stream()
                .anyMatch(body -> body.type().equals(Body.STAR) && body.system().equals(home.system()));
    }

    /**
     * Ce que le mod ajoute au ciel d'un sol : le voile de l'altitude, les étoiles, les astres et les objets tournés avec
     * le jour, et l'astre sous les pieds vu d'en haut.
     *
     * @param ownStar vrai quand le soleil du jeu n'est pas dessiné : l'étoile de l'univers l'est à sa place
     */
    static void draw(ClientLevel level, float partialTick, PoseStack pose, Matrix4f projection, double cameraY,
            boolean ownStar) {
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (space == null) {
            return;
        }
        Optional<AltitudeSky.View> high = AltitudeSky.at(cameraY);
        high.ifPresent(view -> ExampleSky.renderVeil(pose, view));
        if (!ownStar) {
            // Le voile couvre le soleil du jeu : il est redit par-dessus.
            high.ifPresent(view -> ExampleSky.renderSunSpeck(pose, view,
                    level.getTimeOfDay(partialTick) * Math.PI * 2));
        }
        ground(space, level).ifPresent(body -> {
            boolean hasAir = Looks.hasAir(body);
            // Un ciel noirci par l'altitude ne cache plus rien.
            float dark = hasAir ? high.map(AltitudeSky.View::darkness).orElse(0f) : 0;
            Optional<LocalSky> sky = space.localSky().filter(local -> local.body().equals(body.id()));
            float rain = level.getRainLevel(partialTick);
            float worlds = Math.max(dark, sky.map(local -> (float) local.worldVisibility()).orElse(1f));
            float objects = Math.max(dark, sky.map(local -> (float) local.objectVisibility()).orElse(1f));
            float stars;
            if (!ownStar) {
                // Le jeu a ses étoiles : les nôtres n'y sont que là où il n'y a pas d'air, comme avant.
                stars = hasAir ? dark : 1;
            } else if (sky.isPresent()) {
                stars = objects;
            } else {
                // Un astre qui ne dit rien de son environnement : la nuit du jeu.
                stars = hasAir ? Math.max(dark, level.getStarBrightness(partialTick) * (1 - rain)) : 1;
            }
            ExampleSky.renderSurface(pose, projection, body, new ExampleSky.Seen(worlds, objects, stars, 1 - rain,
                    ownStar, level.getTimeOfDay(partialTick)));
        });
        high.ifPresent(view -> ExampleSky.renderGround(pose, view));
    }
}
