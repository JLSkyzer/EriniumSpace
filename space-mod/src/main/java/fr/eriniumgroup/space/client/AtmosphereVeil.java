package fr.eriniumgroup.space.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.client.PassageVeil;
import fr.eriniumgroup.space.api.client.RegisterSpaceClientEvent;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.AbstractGlassBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * L'entrée d'atmosphère : la cabine tremble, les hublots rougeoient, le plasma monte, tout devient blanc, puis le
 * blanc se dissipe. Rien d'autre que l'effet : le changement de monde est l'affaire de {@link WorldPassage}.
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
public final class AtmosphereVeil implements PassageVeil {
    private static final double RISE = 2.0;
    private static final double WHITE_FROM = 1.3;
    private static final double FADE = 1.2;
    private static final double ABORT_FADE = 0.6;

    private static final AtmosphereVeil VEIL = new AtmosphereVeil();

    private boolean active;
    /** Numéro du passage : le grondement d'un passage précédent se tait. */
    private int run;
    private ClientLevel origin;
    private double time;
    private double fadeStart;
    private double abortAt;
    private float abortWhite;
    private float abortHeat;
    private BlockPos center;
    private final List<BlockPos> windows = new ArrayList<>();

    private AtmosphereVeil() {
    }

    @Override
    public void begin(Minecraft mc, CompoundTag data) {
        active = true;
        run++;
        origin = mc.level;
        time = 0;
        fadeStart = -1;
        abortAt = -1;
        findWindows(mc);
        mc.getSoundManager().play(new Rumble());
    }

    @Override
    public void cover() {
        abortAt = -1;
        // Même si le serveur a été en avance, le blanc doit être complet.
        time = Math.max(time, RISE);
    }

    @Override
    public void arrived(Minecraft mc) {
        windows.clear();
        mc.getSoundManager().play(new Rumble());
    }

    @Override
    public void reveal() {
        fadeStart = Math.max(time, RISE);
    }

    @Override
    public void abort() {
        abortWhite = white();
        abortHeat = heat();
        abortAt = time;
    }

    @Override
    public boolean render(Minecraft mc, double seconds) {
        time += seconds;
        if (abortAt >= 0 && time - abortAt >= ABORT_FADE || fadeStart >= 0 && time - fadeStart >= FADE) {
            return false;
        }
        if (!(mc.screen instanceof PauseScreen)) {
            drawVeil(mc);
        }
        return true;
    }

    @Override
    public void stop() {
        active = false;
        origin = null;
        windows.clear();
    }

    private void findWindows(Minecraft mc) {
        center = mc.player.blockPosition();
        windows.clear();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-5, -2, -5), center.offset(5, 5, 5))) {
            if (mc.level.getBlockState(pos).getBlock() instanceof AbstractGlassBlock) {
                windows.add(pos.immutable());
            }
        }
    }

    private static float ramp(double value) {
        float t = (float) Mth.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private float white() {
        if (abortAt >= 0) {
            return abortWhite * (1 - ramp((time - abortAt) / ABORT_FADE));
        }
        if (fadeStart >= 0) {
            return 1 - ramp((time - fadeStart) / FADE);
        }
        return ramp((time - WHITE_FROM) / (RISE - WHITE_FROM));
    }

    private float heat() {
        if (abortAt >= 0) {
            return abortHeat * (1 - ramp((time - abortAt) / ABORT_FADE));
        }
        if (fadeStart >= 0) {
            return 1 - ramp((time - fadeStart) / (FADE * 0.7));
        }
        return ramp(time / RISE);
    }

    // Voile à l'écran

    private void drawVeil(Minecraft mc) {
        float width = mc.getWindow().getGuiScaledWidth();
        float height = mc.getWindow().getGuiScaledHeight();
        mc.getMainRenderTarget().bindWrite(true);
        RenderSystem.backupProjectionMatrix();
        float far = ForgeHooksClient.getGuiFarPlane();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, width, height, 0, 1000, far),
                VertexSorting.ORTHOGRAPHIC_Z);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        modelView.translate(0, 0, 1000 - far);
        RenderSystem.applyModelViewMatrix();

        float heat = heat();
        float flicker = 0.85f + 0.15f * (float) (Math.sin(time * 31) * Math.sin(time * 17.3));
        GuiGraphics graphics = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
        // Lueur sur les bords, et le plasma qui monte du bas de l'écran.
        vignette(width, height, heat * 0.6f * flicker);
        int top = (int) (height * (1 - 0.55f * heat));
        graphics.fillGradient(0, top, (int) width + 1, (int) height + 1, argb(0, 255, 90, 10),
                argb(heat * 0.65f * flicker, 255, 120, 30));
        int white = argb(white(), 255, 250, 242);
        if (white >>> 24 != 0) {
            graphics.fill(0, 0, (int) width + 1, (int) height + 1, white);
        }
        graphics.flush();

        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }

    private static int argb(float alpha, int red, int green, int blue) {
        return (int) (Mth.clamp(alpha, 0, 1) * 255) << 24 | red << 16 | green << 8 | blue;
    }

    private static void vignette(float width, float height, float alpha) {
        if (alpha <= 0.01f) {
            return;
        }
        float inX = width * 0.28f;
        float inY = height * 0.28f;
        float[][] outer = {{0, 0}, {0, height}, {width, height}, {width, 0}};
        float[][] inner = {{inX, inY}, {inX, height - inY}, {width - inX, height - inY}, {width - inX, inY}};
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int a = (int) (Mth.clamp(alpha, 0, 1) * 255);
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            buffer.vertex(outer[i][0], outer[i][1], 0).color(255, 90, 15, a).endVertex();
            buffer.vertex(outer[j][0], outer[j][1], 0).color(255, 90, 15, a).endVertex();
            buffer.vertex(inner[j][0], inner[j][1], 0).color(255, 150, 40, 0).endVertex();
            buffer.vertex(inner[i][0], inner[i][1], 0).color(255, 150, 40, 0).endVertex();
        }
        Tesselator.getInstance().end();
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    // Les hublots et le plasma, dans le monde.

    @SubscribeEvent
    public static void windows(RenderLevelStageEvent event) {
        AtmosphereVeil veil = VEIL;
        if (!veil.active || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                || Minecraft.getInstance().level != veil.origin || veil.windows.isEmpty()) {
            return;
        }
        float heat = veil.heat();
        if (heat <= 0.01f) {
            return;
        }
        double time = veil.time;
        ClientLevel level = veil.origin;
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f matrix = pose.last().pose();
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (BlockPos window : veil.windows) {
            Direction out = veil.outward(window);
            long seed = window.asLong() * 0x9E3779B97F4A7C15L;
            float flicker = 0.8f + 0.2f * (float) Math.sin(time * 23 + (seed >>> 40) % 7);
            // La vitre elle-même rougeoie, sur ses faces libres.
            for (Direction side : Direction.values()) {
                if (level.getBlockState(window.relative(side)).isAir()) {
                    face(buffer, matrix, window, side, 0.004, 0, 255, 95, 20, heat * 0.45f * flicker);
                }
            }
            // Derrière, le ciel s'embrase.
            face(buffer, matrix, window, out, 0.7, 0.5, 255, 70, 8, heat * heat * 0.5f * flicker);
            if (out.getAxis().isHorizontal()) {
                for (int i = 0; i < 6; i++) {
                    streak(buffer, matrix, window, out, seed * (i + 3) + i * 0x5851F42DL, heat, time);
                }
            }
        }
        Tesselator.getInstance().end();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        pose.popPose();
    }

    private Direction outward(BlockPos window) {
        if (window.getY() < center.getY()) {
            return Direction.DOWN;
        }
        if (window.getY() >= center.getY() + 3) {
            return Direction.UP;
        }
        return Direction.getNearest(window.getX() - center.getX(), 0, window.getZ() - center.getZ());
    }

    /** Un carré parallèle à une face du bloc, à {@code distance} d'elle, débordant de {@code margin}. */
    private static void face(BufferBuilder buffer, Matrix4f matrix, BlockPos pos, Direction side, double distance,
            double margin, int red, int green, int blue, float alpha) {
        Vec3 normal = Vec3.atLowerCornerOf(side.getNormal());
        Vec3 middle = Vec3.atCenterOf(pos).add(normal.scale(0.5 + distance));
        Vec3 u = side.getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 v = normal.cross(u);
        double half = 0.5 + margin;
        u = u.scale(half);
        v = v.scale(half);
        int a = (int) (Mth.clamp(alpha, 0, 1) * 255);
        for (Vec3 corner : new Vec3[] {middle.add(u).add(v), middle.add(u).subtract(v),
                middle.subtract(u).subtract(v), middle.subtract(u).add(v)}) {
            buffer.vertex(matrix, (float) corner.x, (float) corner.y, (float) corner.z).color(red, green, blue, a)
                    .endVertex();
        }
    }

    /** Une langue de plasma qui monte le long de l'extérieur d'un hublot, tête en haut. */
    private static void streak(BufferBuilder buffer, Matrix4f matrix, BlockPos window, Direction out, long seed,
            float heat, double time) {
        float a = (seed >>> 8 & 1023) / 1023f;
        float b = (seed >>> 20 & 1023) / 1023f;
        float c = (seed >>> 33 & 1023) / 1023f;
        float d = (seed >>> 46 & 1023) / 1023f;
        Vec3 normal = Vec3.atLowerCornerOf(out.getNormal());
        Vec3 along = Vec3.atLowerCornerOf(out.getClockWise().getNormal());
        double rise = (c * 7 + time * (5 + 7 * d * heat)) % 7;
        double length = 0.6 + 1.6 * b * heat;
        Vec3 head = Vec3.atCenterOf(window).add(normal.scale(0.65 + 1.1 * a)).add(along.scale(d - 0.5))
                .add(0, rise - 3, 0);
        Vec3 side = along.scale(0.04 + 0.09 * a);
        Vec3 tail = head.add(0, -length, 0);
        int alpha = (int) (Mth.clamp(heat * 0.9f, 0, 1) * 255);
        int green = 130 + (int) (90 * b);
        buffer.vertex(matrix, (float) (head.x - side.x), (float) head.y, (float) (head.z - side.z))
                .color(255, green, 60, alpha).endVertex();
        buffer.vertex(matrix, (float) (head.x + side.x), (float) head.y, (float) (head.z + side.z))
                .color(255, green, 60, alpha).endVertex();
        buffer.vertex(matrix, (float) (tail.x + side.x), (float) tail.y, (float) (tail.z + side.z))
                .color(255, 40, 0, 0).endVertex();
        buffer.vertex(matrix, (float) (tail.x - side.x), (float) tail.y, (float) (tail.z - side.z))
                .color(255, 40, 0, 0).endVertex();
    }

    @SubscribeEvent
    public static void shake(ViewportEvent.ComputeCameraAngles event) {
        if (!VEIL.active) {
            return;
        }
        float heat = VEIL.heat();
        float amplitude = 1.3f * heat * heat;
        double t = VEIL.time;
        event.setPitch(event.getPitch() + amplitude * (float) (Math.sin(t * 47) * 0.6 + Math.sin(t * 29.3) * 0.4));
        event.setYaw(event.getYaw() + amplitude * (float) (Math.sin(t * 39.1) * 0.5 + Math.sin(t * 23) * 0.3));
        event.setRoll(event.getRoll() + amplitude * (float) Math.sin(t * 33.7));
    }

    /** Le grondement ; il suit la chaleur et s'arrête avec l'effet. */
    private static final class Rumble extends AbstractTickableSoundInstance {
        private final int run = VEIL.run;

        private Rumble() {
            super(SoundEvents.ELYTRA_FLYING, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = Attenuation.NONE;
            pitch = 0.6f;
            volume = 0.02f;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (!VEIL.active || VEIL.run != run) {
                stop();
                return;
            }
            volume = Math.max(0.02f, VEIL.heat());
        }
    }

    @Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    static final class Registration {
        @SubscribeEvent
        static void veils(RegisterSpaceClientEvent event) {
            event.passage(SpaceNetwork.ATMOSPHERE_VEIL, VEIL);
        }
    }
}
