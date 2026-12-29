package fr.eriniumgroup.space.example.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.MeteorView;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.client.ZoneView;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.Random;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * Ce qui se dessine autour du joueur, dans son monde : la traînée des météorites, visibles bien au-delà des particules
 * du serveur, et les nuages de gaz fixés au monde de vol.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT)
final class Nearby {
    private static final int PUFFS = 220;

    private Nearby() {
    }

    @SubscribeEvent
    static void afterParticles(RenderLevelStageEvent event) {
        ClientLevel level = Minecraft.getInstance().level;
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || level == null || space == null) {
            return;
        }
        Camera camera = event.getCamera();
        Matrix4f matrix = event.getPoseStack().last().pose();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.disableCull();
        meteors(matrix, space, level, camera.getPosition(), level.getGameTime() + event.getPartialTick());
        if (level.dimension() == Ids.level(Ids.id("flight"))) {
            clouds(matrix, space, level, camera.getPosition());
        }
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    private static void meteors(Matrix4f matrix, ClientSpace space, ClientLevel level, Vec3 eye, double now) {
        String here = level.dimension().location().toString();
        double reach = Minecraft.getInstance().options.getEffectiveRenderDistance() * 16 * 0.9;
        for (MeteorView meteor : space.meteors()) {
            if (!meteor.dimension().toString().equals(here)) {
                continue;
            }
            Vec3d at = meteor.positionAt(now);
            Vec3 head = new Vec3(at.x() - eye.x, at.y() - eye.y, at.z() - eye.z);
            Vec3 velocity = new Vec3(meteor.velocity().x(), meteor.velocity().y(), meteor.velocity().z());
            if (velocity.lengthSqr() < 1e-6) {
                continue;
            }
            Vec3 tail = head.subtract(velocity.normalize().scale(Math.min(60, velocity.length() * 1.2)));
            double width = Math.max(0.6, meteor.radius() * 1.6);
            // Au-delà de ce qui se dessine, on la ramène plus près, à la même taille apparente.
            double distance = head.length();
            if (distance > reach) {
                double nearer = reach / distance;
                head = head.scale(nearer);
                tail = tail.scale(nearer);
                width *= nearer;
            }
            Vec3 side = velocity.cross(head);
            if (side.lengthSqr() < 1e-9) {
                side = velocity.cross(new Vec3(1, 0, 0));
            }
            side = side.normalize().scale(width);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            vertex(buffer, matrix, head.add(side), 1, 0.6f, 0.2f, 0.9f);
            vertex(buffer, matrix, head.subtract(side), 1, 0.6f, 0.2f, 0.9f);
            vertex(buffer, matrix, tail, 1, 0.3f, 0.1f, 0);
            glow(buffer, matrix, head, width * 1.4, 1, 0.9f, 0.6f, 0.95f);
            BufferUploader.drawWithShader(buffer.end());
        }
    }

    /**
     * Les zones sphériques fixées au monde de vol sont les nuages de gaz de l'exemple : la nébuleuse. Leurs volutes sont
     * tirées de l'identifiant de la zone, les mêmes d'une image à l'autre.
     */
    private static void clouds(Matrix4f matrix, ClientSpace space, ClientLevel level, Vec3 eye) {
        String here = level.dimension().location().toString();
        for (ZoneView zone : space.zones()) {
            if (!zone.anchor().around().kind().equals(Ref.LEVEL) || !zone.anchor().around().key().equals(here)
                    || !zone.shapeType().equals(ZoneShapes.SPHERE)) {
                continue;
            }
            JsonObject at = JsonParser.parseString(zone.anchor().motion().params()).getAsJsonObject();
            double radius = JsonParser.parseString(zone.shapeParams()).getAsJsonObject().get("radius").getAsDouble();
            Vec3 centre = new Vec3(number(at, "x"), number(at, "y"), number(at, "z")).subtract(eye);
            Random random = new Random(zone.id().getLeastSignificantBits());
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i < PUFFS; i++) {
                Vec3 offset = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize()
                        .scale(radius * Math.cbrt(random.nextDouble()));
                Vec3 puff = centre.add(offset);
                if (puff.lengthSqr() > 9) {
                    float shade = 0.7f + 0.3f * random.nextFloat();
                    glow(buffer, matrix, puff, 4 + 14 * random.nextDouble(), 0.55f * shade, 0.35f * shade, shade,
                            0.16f);
                }
            }
            BufferUploader.drawWithShader(buffer.end());
        }
    }

    private static double number(JsonObject object, String name) {
        return object.has(name) ? object.get(name).getAsDouble() : 0;
    }

    /** Un halo face à la caméra : opaque au centre, rien au bord. */
    private static void glow(BufferBuilder buffer, Matrix4f matrix, Vec3 centre, double half, float r, float g,
            float b, float alpha) {
        Vec3 forward = centre.normalize();
        Vec3 u = forward.cross(Math.abs(forward.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize()
                .scale(half);
        Vec3 v = forward.cross(u);
        Vec3[] rim = {u, v, u.scale(-1), v.scale(-1)};
        for (int i = 0; i < 4; i++) {
            vertex(buffer, matrix, centre, r, g, b, alpha);
            vertex(buffer, matrix, centre.add(rim[i]), r, g, b, 0);
            vertex(buffer, matrix, centre.add(rim[(i + 1) % 4]), r, g, b, 0);
        }
    }

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, Vec3 p, float r, float g, float b, float a) {
        buffer.vertex(matrix, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).endVertex();
    }
}
