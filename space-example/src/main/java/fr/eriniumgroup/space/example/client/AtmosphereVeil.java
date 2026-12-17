package fr.eriniumgroup.space.example.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import fr.eriniumgroup.space.api.client.PassageVeil;
import fr.eriniumgroup.space.api.client.RegisterSpaceClientEvent;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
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
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * L'entrée d'atmosphère et le départ d'un astre : la cabine tremble, les hublots rougeoient ou le souffle des moteurs
 * monte du sol, tout devient blanc, puis le blanc se dissipe. Rien d'autre que l'effet : le changement de monde est
 * l'affaire du moteur. Le voile est peint sous l'interface du jeu, qui reste lisible.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT)
public final class AtmosphereVeil implements PassageVeil {
    private static final double RISE = 2.0;
    private static final double WHITE_FROM = 1.3;
    private static final double FADE = 1.2;
    private static final double ABORT_FADE = 0.6;
    /** Au départ, le blanc se dissipe plus lentement : on voit les hublots filer avant que l'effet cesse. */
    private static final double ASCENT_FADE = 2.0;
    /** Derrière l'interface du jeu (la barre d'objets est dessinée à -90). */
    private static final float BEHIND_HUD = -200;

    private static final AtmosphereVeil ENTRY = new AtmosphereVeil(false);
    private static final AtmosphereVeil ASCENT = new AtmosphereVeil(true);
    /** Celui des deux qui joue, s'il y en a un. */
    private static AtmosphereVeil current;
    /** Vrai quand le voile de cette image a été peint sous l'interface. */
    private static boolean drawn;

    private final boolean ascent;
    /** Vrai si l'astre quitté a de l'air : sans lui, ni plasma ni rougeoiement, seulement le souffle. */
    private boolean air = true;
    private boolean arrived;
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

    private AtmosphereVeil(boolean ascent) {
        this.ascent = ascent;
    }

    @Override
    public void begin(Minecraft mc, CompoundTag data) {
        active = true;
        run++;
        origin = mc.level;
        time = 0;
        fadeStart = -1;
        abortAt = -1;
        arrived = false;
        air = !ascent || data.getBoolean("air");
        current = this;
        findWindows(mc);
        mc.getSoundManager().play(new Rumble(this));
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
        arrived = true;
        // Au départ, les hublots de la cabine d'arrivée montrent le sol qui file.
        if (ascent) {
            origin = mc.level;
        }
        // Dans un même monde le premier grondement joue encore : le nouveau numéro le fait taire.
        run++;
        mc.getSoundManager().play(new Rumble(this));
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
        if (abortAt >= 0 && time - abortAt >= ABORT_FADE || fadeStart >= 0 && time - fadeStart >= fade()) {
            return false;
        }
        // Sans interface à cette image (F1, image du changement de monde), le voile se peint par-dessus le monde.
        if (!drawn && !(mc.screen instanceof PauseScreen)) {
            drawOverWorld(mc);
        }
        drawn = false;
        return true;
    }

    @Override
    public void stop() {
        active = false;
        origin = null;
        windows.clear();
        if (current == this) {
            current = null;
        }
    }

    private double fade() {
        return ascent ? ASCENT_FADE : FADE;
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
            return 1 - ramp((time - fadeStart) / fade());
        }
        return ramp((time - WHITE_FROM) / (RISE - WHITE_FROM));
    }

    private float heat() {
        if (abortAt >= 0) {
            return abortHeat * (1 - ramp((time - abortAt) / ABORT_FADE));
        }
        if (fadeStart >= 0) {
            return 1 - ramp((time - fadeStart) / (fade() * (ascent ? 1 : 0.7)));
        }
        return ramp(time / RISE);
    }

    // Voile à l'écran

    /** Avant l'interface du jeu : le voile teinte le monde, pas la barre d'objets ni le chat. */
    @SubscribeEvent
    public static void underHud(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (current == null || !current.active || mc.screen instanceof PauseScreen) {
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, BEHIND_HUD);
        current.paint(graphics, mc);
        graphics.pose().popPose();
        drawn = true;
    }

    private void drawOverWorld(Minecraft mc) {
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

        paint(new GuiGraphics(mc, mc.renderBuffers().bufferSource()), mc);

        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }

    private void paint(GuiGraphics graphics, Minecraft mc) {
        float width = mc.getWindow().getGuiScaledWidth();
        float height = mc.getWindow().getGuiScaledHeight();
        float heat = heat();
        float flicker = 0.85f + 0.15f * (float) (Math.sin(time * 31) * Math.sin(time * 17.3));
        Matrix4f matrix = graphics.pose().last().pose();
        // Le plasma rougeoie sur les bords et monte du bas ; au départ, le souffle vient d'en dessous.
        if (air) {
            vignette(matrix, width, height, heat * (ascent ? 0.35f : 0.6f) * flicker);
        }
        float alpha = heat * (ascent ? 0.8f : 0.65f) * flicker;
        if (air) {
            glowFromBelow(matrix, width, height, height * 0.55f * heat, alpha, 255, 120, 30);
        } else {
            glowFromBelow(matrix, width, height, height * 0.45f * heat, alpha * 0.7f, 190, 215, 255);
        }
        int white = argb(white(), 255, 250, 242);
        if (white >>> 24 != 0) {
            graphics.fill(0, 0, (int) width + 1, (int) height + 1, white);
        }
        graphics.flush();
    }

    private static int argb(float alpha, int red, int green, int blue) {
        return (int) (Mth.clamp(alpha, 0, 1) * 255) << 24 | red << 16 | green << 8 | blue;
    }

    private static BufferBuilder screenQuads() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        return buffer;
    }

    private static void endScreenQuads() {
        Tesselator.getInstance().end();
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /**
     * Une lueur qui s'épaissit vers les bords, en ellipses : des anneaux à l'opacité adoucie, sans bord droit qui
     * dessinerait un rectangle pendant que le blanc se dissipe.
     */
    private static void vignette(Matrix4f matrix, float width, float height, float alpha) {
        if (alpha <= 0.01f) {
            return;
        }
        int segments = 48;
        int rings = 8;
        float inner = 0.55f;
        float outer = 1.45f;
        BufferBuilder buffer = screenQuads();
        for (int ring = 0; ring < rings; ring++) {
            float from = ring / (float) rings;
            float to = (ring + 1) / (float) rings;
            for (int i = 0; i < segments; i++) {
                double a = 2 * Math.PI * i / segments;
                double b = 2 * Math.PI * (i + 1) / segments;
                rim(buffer, matrix, width, height, a, inner + (outer - inner) * from, alpha * ramp(from));
                rim(buffer, matrix, width, height, a, inner + (outer - inner) * to, alpha * ramp(to));
                rim(buffer, matrix, width, height, b, inner + (outer - inner) * to, alpha * ramp(to));
                rim(buffer, matrix, width, height, b, inner + (outer - inner) * from, alpha * ramp(from));
            }
        }
        endScreenQuads();
    }

    private static void rim(BufferBuilder buffer, Matrix4f matrix, float width, float height, double angle,
            float radius, float alpha) {
        buffer.vertex(matrix, width / 2 * (1 + radius * (float) Math.cos(angle)),
                height / 2 * (1 + radius * (float) Math.sin(angle)), 0)
                .color(255, 100, 20, (int) (Mth.clamp(alpha, 0, 1) * 255)).endVertex();
    }

    /** Un dégradé qui monte du bas, d'opacité nulle et sans rupture à son sommet. */
    private static void glowFromBelow(Matrix4f matrix, float width, float height, float reach, float alpha, int red,
            int green, int blue) {
        if (alpha <= 0.01f || reach < 1) {
            return;
        }
        int bands = 12;
        BufferBuilder buffer = screenQuads();
        for (int i = 0; i < bands; i++) {
            float from = i / (float) bands;
            float to = (i + 1) / (float) bands;
            float top = height - reach * (1 - from);
            float bottom = height - reach * (1 - to);
            int a = (int) (Mth.clamp(alpha * from * from, 0, 1) * 255);
            int b = (int) (Mth.clamp(alpha * to * to, 0, 1) * 255);
            buffer.vertex(matrix, 0, top, 0).color(red, green, blue, a).endVertex();
            buffer.vertex(matrix, 0, bottom, 0).color(red, green, blue, b).endVertex();
            buffer.vertex(matrix, width, bottom, 0).color(red, green, blue, b).endVertex();
            buffer.vertex(matrix, width, top, 0).color(red, green, blue, a).endVertex();
        }
        endScreenQuads();
    }

    // Les hublots et le plasma, dans le monde.

    @SubscribeEvent
    public static void windows(RenderLevelStageEvent event) {
        AtmosphereVeil veil = current;
        Minecraft mc = Minecraft.getInstance();
        if (veil == null || !veil.active || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                || mc.level != veil.origin) {
            return;
        }
        boolean pad = veil.ascent && !veil.arrived;
        // La cabine n'est connue qu'une fois son terrain reçu : on cherche ses hublots jusqu'à les trouver.
        if (veil.ascent && veil.arrived && veil.windows.isEmpty()) {
            veil.findWindows(mc);
        }
        if (veil.windows.isEmpty() && !pad) {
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
        if (pad) {
            exhaust(buffer, matrix, veil.center, heat, time, veil.air);
        }
        for (BlockPos window : veil.windows) {
            if (veil.ascent && !pad) {
                // Sous la navette et autour, des traînées filent vers le bas : on monte.
                Direction side = veil.outward(window);
                long seed = window.asLong() * 0x9E3779B97F4A7C15L;
                if (side.getAxis().isHorizontal()) {
                    for (int i = 0; i < 4; i++) {
                        streak(buffer, matrix, window, side, seed * (i + 3) + i * 0x5851F42DL, heat, -time);
                    }
                }
                continue;
            }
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

    /** Le souffle des moteurs : des jets qui descendent tout autour du pas de tir et une nappe au sol. */
    private static void exhaust(BufferBuilder buffer, Matrix4f matrix, BlockPos center, float heat, double time,
            boolean air) {
        double x = center.getX() + 0.5;
        double z = center.getZ() + 0.5;
        double ground = center.getY() + 0.2;
        int green = air ? 140 : 215;
        int blue = air ? 40 : 255;
        for (int i = 0; i < 60; i++) {
            long seed = (i + 1) * 0x9E3779B97F4A7C15L;
            float a = (seed >>> 8 & 1023) / 1023f;
            float b = (seed >>> 20 & 1023) / 1023f;
            float c = (seed >>> 33 & 1023) / 1023f;
            double angle = 2 * Math.PI * i / 60 + a * 0.3;
            double radius = 1.3 + 1.8 * b;
            double fall = (c * 4 + time * (3 + 5 * a)) % 4;
            double head = ground + 3.6 - fall;
            double length = (0.4 + 1.2 * a) * heat;
            double px = x + Math.cos(angle) * radius;
            double pz = z + Math.sin(angle) * radius;
            double sx = -Math.sin(angle) * (0.03 + 0.07 * b);
            double sz = Math.cos(angle) * (0.03 + 0.07 * b);
            int alpha = (int) (Mth.clamp(heat * 0.85f, 0, 1) * 255);
            double tail = Math.max(ground, head - length);
            buffer.vertex(matrix, (float) (px - sx), (float) (head + length), (float) (pz - sz))
                    .color(255, green, blue, 0).endVertex();
            buffer.vertex(matrix, (float) (px + sx), (float) (head + length), (float) (pz + sz))
                    .color(255, green, blue, 0).endVertex();
            buffer.vertex(matrix, (float) (px + sx), (float) tail, (float) (pz + sz)).color(255, green, blue, alpha)
                    .endVertex();
            buffer.vertex(matrix, (float) (px - sx), (float) tail, (float) (pz - sz)).color(255, green, blue, alpha)
                    .endVertex();
        }
        // La nappe au sol, brillante au centre et fondue au bord.
        int glow = (int) (Mth.clamp(heat * 0.6f, 0, 1) * 255);
        for (int i = 0; i < 32; i++) {
            double a = 2 * Math.PI * i / 32;
            double b = 2 * Math.PI * (i + 1) / 32;
            double reach = 1.5 + 3 * heat;
            buffer.vertex(matrix, (float) x, (float) ground, (float) z).color(255, green, blue, glow).endVertex();
            buffer.vertex(matrix, (float) x, (float) ground, (float) z).color(255, green, blue, glow).endVertex();
            buffer.vertex(matrix, (float) (x + Math.cos(b) * reach), (float) ground, (float) (z + Math.sin(b) * reach))
                    .color(255, green, blue, 0).endVertex();
            buffer.vertex(matrix, (float) (x + Math.cos(a) * reach), (float) ground, (float) (z + Math.sin(a) * reach))
                    .color(255, green, blue, 0).endVertex();
        }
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
        double rise = Math.floorMod((long) ((c * 7 + time * (5 + 7 * d * heat)) * 1000), 7000L) / 1000.0;
        double length = 0.6 + 1.6 * b * heat;
        Vec3 head = Vec3.atCenterOf(window).add(normal.scale(0.65 + 1.1 * a)).add(along.scale(d - 0.5))
                .add(0, rise - 3, 0);
        Vec3 side = along.scale(0.04 + 0.09 * a);
        // La queue est derrière la tête : au-dessus quand la traînée descend.
        Vec3 tail = head.add(0, time < 0 ? length : -length, 0);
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
        if (current == null || !current.active) {
            return;
        }
        float heat = current.heat();
        float amplitude = 1.3f * heat * heat;
        double t = current.time;
        event.setPitch(event.getPitch() + amplitude * (float) (Math.sin(t * 47) * 0.6 + Math.sin(t * 29.3) * 0.4));
        event.setYaw(event.getYaw() + amplitude * (float) (Math.sin(t * 39.1) * 0.5 + Math.sin(t * 23) * 0.3));
        event.setRoll(event.getRoll() + amplitude * (float) Math.sin(t * 33.7));
    }

    /** Le grondement ; il suit la chaleur et s'arrête avec l'effet. */
    private static final class Rumble extends AbstractTickableSoundInstance {
        private final AtmosphereVeil veil;
        private final int run;

        private Rumble(AtmosphereVeil veil) {
            super(SoundEvents.ELYTRA_FLYING, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = Attenuation.NONE;
            pitch = 0.6f;
            volume = 0.02f;
            this.veil = veil;
            run = veil.run;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (!veil.active || veil.run != run) {
                stop();
                return;
            }
            volume = Math.max(0.02f, veil.heat());
        }
    }

    @Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    static final class Registration {
        @SubscribeEvent
        static void veils(RegisterSpaceClientEvent event) {
            event.passage(TransitService.ATMOSPHERE, ENTRY);
            event.passage(Ids.ASCENT, ASCENT);
        }
    }
}
