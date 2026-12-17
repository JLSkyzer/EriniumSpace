package fr.eriniumgroup.space.client;

import java.util.List;
import java.util.Comparator;
import java.util.ArrayList;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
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
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.legacy.view.BodyMesh;
import fr.eriniumgroup.space.core.legacy.view.SkyView;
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
        double time = ClientUniverse.time();
        Universe universe = ClientUniverse.universe();
        SpacePos observer = ClientUniverse.observer(time).orElse(null);
        if (observer != null) {
            List<Far> far = new ArrayList<>();
            for (SpaceNetwork.StationView station : ClientUniverse.stations()) {
                if (universe.body(station.anchor().body()).isPresent()) {
                    Vec3d offset = station.anchor().position(universe, time).relativeTo(observer);
                    // Celle où l'on se trouve est faite de blocs : on ne la dessine pas dans son propre ciel.
                    if (offset.length() > 1) {
                        far.add(new Far(station, offset));
                    }
                }
            }
            far.sort(Comparator.comparingDouble((Far f) -> f.offset().length()).reversed());
            Vec3d light = starDirection(universe, observer, time);
            int next = 0;
            // Du plus loin au plus près, stations et astres mêlés.
            for (SkyView.Apparent seen : SkyView.of(universe, observer, time)) {
                while (next < far.size() && far.get(next).offset().length() > seen.distance()) {
                    renderStation(pose.last().pose(), far.get(next++), light);
                }
                renderBody(pose.last().pose(), seen);
            }
            while (next < far.size()) {
                renderStation(pose.last().pose(), far.get(next++), light);
            }
            renderObjects(pose.last().pose(), universe, observer, time, light);
        }
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    /** Les petits objets, par-dessus les astres : points, comète avec sa queue, épave. */
    private static void renderObjects(Matrix4f matrix, Universe universe, SpacePos observer, double time,
            Vec3d light) {
        for (SpaceNetwork.SkyObject object : ClientUniverse.sky()) {
            if (universe.body(object.anchor().body()).isEmpty()) {
                continue;
            }
            SpacePos at = object.anchor().position(universe, time);
            Vec3d offset = at.relativeTo(observer);
            double distance = offset.length();
            // Celui sur lequel on se tient est fait de blocs.
            if (distance < 64) {
                continue;
            }
            Vec3d direction = offset.scale(1 / distance);
            if (object.kind() == SpaceNetwork.SkyObject.COMET) {
                comet(matrix, universe, at, direction, time);
            } else if (object.kind() == SpaceNetwork.SkyObject.WRECK) {
                speck(matrix, direction, Math.max(0.0035, 12 / distance), 0.95f, 0.72f, 0.3f);
            } else {
                float lit = (float) (0.55 + 0.25 * Math.max(0,
                        direction.x() * light.x() + direction.y() * light.y() + direction.z() * light.z()));
                speck(matrix, direction, Math.max(0.0016, object.size() / distance), lit, lit * 0.92f, lit * 0.82f);
            }
        }
    }

    /** Un petit losange de taille apparente {@code angle}. */
    private static void speck(Matrix4f matrix, Vec3d direction, double angle, float r, float g, float b) {
        Vec3d u = perpendicular(direction);
        Vec3d v = cross(direction, u);
        double half = SHELL * 0.85 * Math.min(angle, 0.2);
        Vec3d center = direction.scale(SHELL * 0.85);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (Vec3d corner : new Vec3d[] {u, v, u.scale(-1), u.scale(-1), v.scale(-1), u}) {
            vertex(buffer, matrix, center.plus(corner.scale(half)), r, g, b, 1);
        }
        RenderSystem.disableCull();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.enableCull();
    }

    /** Une tête brillante et une queue qui fuit toujours l'étoile. */
    private static void comet(Matrix4f matrix, Universe universe, SpacePos at, Vec3d direction, double time) {
        Vec3d away = new Vec3d(0, 1, 0);
        for (Body body : universe.bodies()) {
            if (body.type() == BodyType.STAR) {
                Vec3d fromStar = at.relativeTo(universe.positionOf(body.id(), time));
                if (fromStar.length() > 0) {
                    away = fromStar.scale(1 / fromStar.length());
                }
            }
        }
        // La queue, ramenée dans le plan du ciel.
        double along = away.x() * direction.x() + away.y() * direction.y() + away.z() * direction.z();
        Vec3d flat = away.plus(direction.scale(-along));
        Vec3d tail = flat.length() < 1e-3 ? perpendicular(direction) : flat.scale(1 / flat.length());
        Vec3d side = cross(direction, tail);
        Vec3d head = direction.scale(SHELL * 0.85);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        vertex(buffer, matrix, head.plus(side.scale(1.3)), 0.75f, 0.88f, 1, 0.75f);
        vertex(buffer, matrix, head.plus(side.scale(-1.3)), 0.75f, 0.88f, 1, 0.75f);
        vertex(buffer, matrix, head.plus(tail.scale(34)), 0.6f, 0.75f, 1, 0);
        RenderSystem.disableCull();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.enableCull();
        speck(matrix, direction, 0.014, 0.92f, 0.97f, 1);
    }

    private record Far(SpaceNetwork.StationView station, Vec3d offset) {
    }

    private static Vec3d starDirection(Universe universe, SpacePos observer, double time) {
        for (SkyView.Apparent seen : SkyView.of(universe, observer, time)) {
            if (seen.body().type() == BodyType.STAR) {
                return seen.direction();
            }
        }
        return new Vec3d(0, 1, 0);
    }

    /** La silhouette si elle est assez grande pour se voir, un point sinon. */
    private static void renderStation(Matrix4f matrix, Far far, Vec3d light) {
        double distance = far.offset().length();
        double scale = SHELL * 0.9 / distance;
        byte[] shape = far.station().silhouette();
        double size = shape.length > 0 ? shape[0] : 4;
        double extent = 0;
        List<Vec3d> cubes = new ArrayList<>();
        for (int i = 1; i + 2 < shape.length; i += 3) {
            Vec3d cube = new Vec3d((shape[i] + 0.5) * size, (shape[i + 1] + 0.5) * size, (shape[i + 2] + 0.5) * size);
            cubes.add(cube);
            extent = Math.max(extent, cube.length());
        }
        Vec3d direction = far.offset().scale(1 / distance);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        if (extent / distance < 0.004) {
            Vec3d u = perpendicular(direction).scale(SHELL * 0.9 * 0.0024);
            Vec3d v = cross(direction, u);
            Vec3d center = direction.scale(SHELL * 0.9);
            for (Vec3d corner : new Vec3d[] {u, v, u.scale(-1), u.scale(-1), v.scale(-1), u}) {
                vertex(buffer, matrix, center.plus(corner), 0.95f, 0.93f, 0.82f, 1);
            }
        } else {
            cubes.sort(Comparator.comparingDouble((Vec3d c) -> far.offset().plus(c).length()).reversed());
            for (Vec3d cube : cubes) {
                cube(buffer, matrix, far.offset().plus(cube), size / 2, scale, light);
            }
        }
        RenderSystem.disableCull();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.enableCull();
    }

    /** Les seules faces tournées vers l'observateur, éclairées par l'étoile. */
    private static void cube(BufferBuilder buffer, Matrix4f matrix, Vec3d center, double half, double scale,
            Vec3d light) {
        for (int axis = 0; axis < 3; axis++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3d normal = new Vec3d(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0);
                Vec3d face = center.plus(normal.scale(half));
                if (face.x() * normal.x() + face.y() * normal.y() + face.z() * normal.z() >= 0) {
                    continue;
                }
                Vec3d u = new Vec3d(axis == 2 ? half : 0, axis == 0 ? half : 0, axis == 1 ? half : 0);
                Vec3d v = new Vec3d(axis == 1 ? half : 0, axis == 2 ? half : 0, axis == 0 ? half : 0);
                double facing = normal.x() * light.x() + normal.y() * light.y() + normal.z() * light.z();
                float lit = (float) (0.18 + 0.72 * Math.max(0, facing));
                Vec3d a = face.minus(u).minus(v).scale(scale);
                Vec3d b = face.plus(u).minus(v).scale(scale);
                Vec3d c = face.plus(u).plus(v).scale(scale);
                Vec3d d = face.minus(u).plus(v).scale(scale);
                for (Vec3d corner : new Vec3d[] {a, b, c, a, c, d}) {
                    vertex(buffer, matrix, corner, lit, lit, lit * 1.04f > 1 ? 1 : lit * 1.04f, 1);
                }
            }
        }
    }

    /**
     * Dans le ciel d'un astre posable : les planètes et lunes voisines. L'étoile n'y est pas redessinée, le soleil
     * du jeu la représente. La rotation de l'astre fait défiler ce ciel.
     */
    static void renderNeighbours(PoseStack pose, Body home) {
        double time = ClientUniverse.time();
        Universe universe = ClientUniverse.universe();
        double turn = 2 * Math.PI * (time / home.rotationPeriod() % 1);
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        for (SkyView.Apparent seen : SkyView.of(universe, universe.positionOf(home.id(), time), time)) {
            if (seen.body().type() != BodyType.STAR && !seen.body().id().equals(home.id())) {
                Vec3d d = seen.direction();
                Vec3d l = seen.towardStar();
                renderBody(pose.last().pose(), new SkyView.Apparent(seen.body(),
                        new Vec3d(d.x() * cos - d.y() * sin, d.x() * sin + d.y() * cos, d.z()), seen.distance(),
                        seen.angularRadius(),
                        new Vec3d(l.x() * cos - l.y() * sin, l.x() * sin + l.y() * cos, l.z())));
            }
        }
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    private static void renderStars(Matrix4f matrix, Matrix4f projection) {
        if (stars == null) {
            stars = buildStars();
        }
        // Les étoiles n'ont pas de dos : sans cela la moitié de leur sens de dessin les ferait disparaître.
        RenderSystem.disableCull();
        stars.bind();
        stars.drawWithShader(matrix, projection, GameRenderer.getPositionColorShader());
        VertexBuffer.unbind();
        RenderSystem.enableCull();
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
            float size = 0.13f + 0.2f * (float) Math.pow(random.nextDouble(), 4);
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
        // Une sphère est convexe : la carte graphique écarte les faces arrière, aucun tampon de profondeur n'est utile.
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        float[] p = mesh.positions;
        float[] c = mesh.colors;
        for (int i = 0; i < mesh.triangles.length; i += 3) {
            int first = mesh.triangles[i] * 3;
            // Tri grossier qui évite d'envoyer l'hémisphère caché ; l'élimination exacte suit.
            if (p[first] * view.x() + p[first + 1] * view.y() + p[first + 2] * view.z() > 0.1) {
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
        BufferUploader.drawWithShader(buffer.end());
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
