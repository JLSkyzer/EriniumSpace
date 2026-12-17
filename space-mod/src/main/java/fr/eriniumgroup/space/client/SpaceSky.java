package fr.eriniumgroup.space.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Anchor;
import fr.eriniumgroup.space.core.bodies.BodyType;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.view.BodyMesh;
import fr.eriniumgroup.space.core.view.SkyView;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

/** Le ciel de l'espace : étoiles, puis les astres du plus lointain au plus proche, sur une sphère proche. */
final class SpaceSky {
    /** Rayon de la sphère sur laquelle tout est projeté, quelle que soit la vraie distance. */
    private static final float SHELL = 100;
    /** En dessous, un astre reste visible comme un point. */
    private static final double SMALLEST = 0.0022;
    private static final int STARS = 2200;

    private static final Map<Id, BodyMesh> meshes = new HashMap<>();
    private static VertexBuffer stars;

    private SpaceSky() {
    }

    static void forget() {
        meshes.clear();
    }

    static void render(PoseStack pose, Matrix4f projection) {
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        renderStars(pose.last().pose(), projection);
        Anchor anchor = ClientUniverse.viewpoint();
        if (anchor != null && ClientUniverse.universe().body(anchor.body()).isPresent()) {
            double time = ClientUniverse.time();
            for (SkyView.Apparent seen : SkyView.of(ClientUniverse.universe(),
                    anchor.position(ClientUniverse.universe(), time), time)) {
                renderBody(pose.last().pose(), seen);
            }
        }
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    private static void renderStars(Matrix4f matrix, Matrix4f projection) {
        if (stars == null) {
            stars = buildStars();
        }
        stars.bind();
        stars.drawWithShader(matrix, projection, GameRenderer.getPositionColorShader());
        VertexBuffer.unbind();
    }

    private static VertexBuffer buildStars() {
        Random random = new Random(20261217L);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < STARS; i++) {
            Vec3d direction;
            do {
                direction = new Vec3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
            } while (direction.length() < 1e-3);
            direction = direction.scale(1 / direction.length());
            float bright = 0.35f + 0.65f * (float) Math.pow(random.nextDouble(), 3);
            float warm = (float) random.nextDouble();
            float size = 0.07f + 0.16f * (float) Math.pow(random.nextDouble(), 4);
            Vec3d u = perpendicular(direction);
            Vec3d v = cross(direction, u);
            Vec3d center = direction.scale(SHELL);
            float r = bright;
            float g = bright * (0.9f + 0.1f * warm);
            float b = bright * (0.8f + 0.2f * (1 - warm));
            for (Vec3d corner : new Vec3d[] {u, v, u.scale(-1), u.scale(-1), v.scale(-1), u}) {
                Vec3d p = center.plus(corner.scale(size));
                buffer.vertex(p.x(), p.y(), p.z()).color(r, g, b, 1).endVertex();
            }
        }
        VertexBuffer result = new VertexBuffer(VertexBuffer.Usage.STATIC);
        result.bind();
        result.upload(buffer.end());
        VertexBuffer.unbind();
        return result;
    }

    private static void renderBody(Matrix4f matrix, SkyView.Apparent seen) {
        double angle = Math.max(seen.angularRadius(), SMALLEST);
        double distance = SHELL * 0.9;
        float radius = (float) (distance * Math.sin(Math.min(angle, 1.45)));
        Vec3d center = seen.direction().scale(distance);
        if (seen.body().type() == BodyType.STAR) {
            glow(matrix, seen.direction(), center, radius, radius * 6, seen.body().color(), 0.55f);
        } else if (seen.body().atmosphere() != null && seen.body().atmosphere().height() > 0) {
            glow(matrix, seen.direction(), center, radius * 0.98f, radius * 1.13f, seen.body().atmosphere().color(),
                    0.75f);
        }
        sphere(matrix, seen, center, radius);
    }

    private static void sphere(Matrix4f matrix, SkyView.Apparent seen, Vec3d center, float radius) {
        boolean star = seen.body().type() == BodyType.STAR;
        BodyMesh mesh = meshes.computeIfAbsent(seen.body().id(), id -> BodyMesh.of(seen.body(), 5));
        Vec3d light = seen.towardStar();
        Vec3d view = seen.direction();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        // Une sphère est convexe : ne garder que les faces tournées vers nous suffit, sans tampon de profondeur.
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        float[] p = mesh.positions;
        float[] c = mesh.colors;
        for (int i = 0; i < mesh.triangles.length; i += 3) {
            int first = mesh.triangles[i] * 3;
            if (p[first] * view.x() + p[first + 1] * view.y() + p[first + 2] * view.z() > 0.08) {
                continue;
            }
            for (int k = 0; k < 3; k++) {
                int at = mesh.triangles[i + k] * 3;
                float lit = 1;
                if (!star) {
                    double facing = p[at] * light.x() + p[at + 1] * light.y() + p[at + 2] * light.z();
                    lit = (float) (0.05 + 0.95 * Math.max(0, Math.min(1, facing * 1.6 + 0.12)));
                }
                float r = star ? 0.55f + 0.45f * c[at] : c[at] * lit;
                float g = star ? 0.55f + 0.45f * c[at + 1] : c[at + 1] * lit;
                float b = star ? 0.55f + 0.45f * c[at + 2] : c[at + 2] * lit;
                buffer.vertex(matrix, (float) center.x() + p[at] * radius, (float) center.y() + p[at + 1] * radius,
                        (float) center.z() + p[at + 2] * radius).color(r, g, b, 1).endVertex();
            }
        }
        RenderSystem.disableCull();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.enableCull();
    }

    /** Couronne face à l'observateur, opaque au bord intérieur et nulle au bord extérieur. */
    private static void glow(Matrix4f matrix, Vec3d direction, Vec3d center, float inner, float outer, int color,
            float strength) {
        Vec3d u = perpendicular(direction);
        Vec3d v = cross(direction, u);
        float r = (color >> 16 & 0xff) / 255f;
        float g = (color >> 8 & 0xff) / 255f;
        float b = (color & 0xff) / 255f;
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        int steps = 72;
        for (int i = 0; i < steps; i++) {
            double a = Math.PI * 2 * i / steps;
            double next = Math.PI * 2 * (i + 1) / steps;
            Vec3d from = u.scale(Math.cos(a)).plus(v.scale(Math.sin(a)));
            Vec3d to = u.scale(Math.cos(next)).plus(v.scale(Math.sin(next)));
            vertex(buffer, matrix, center.plus(from.scale(inner)), r, g, b, strength);
            vertex(buffer, matrix, center.plus(from.scale(outer)), r, g, b, 0);
            vertex(buffer, matrix, center.plus(to.scale(outer)), r, g, b, 0);
            vertex(buffer, matrix, center.plus(from.scale(inner)), r, g, b, strength);
            vertex(buffer, matrix, center.plus(to.scale(outer)), r, g, b, 0);
            vertex(buffer, matrix, center.plus(to.scale(inner)), r, g, b, strength);
        }
        RenderSystem.disableCull();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.enableCull();
    }

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, Vec3d p, float r, float g, float b, float a) {
        buffer.vertex(matrix, (float) p.x(), (float) p.y(), (float) p.z()).color(r, g, b, a).endVertex();
    }

    private static Vec3d perpendicular(Vec3d direction) {
        Vec3d other = Math.abs(direction.y()) < 0.9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
        Vec3d result = cross(direction, other);
        return result.scale(1 / result.length());
    }

    private static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x());
    }
}
