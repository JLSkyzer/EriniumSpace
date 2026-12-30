package fr.eriniumgroup.space.example.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.EventView;
import fr.eriniumgroup.space.api.client.RegionView;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.Orbits;
import fr.eriniumgroup.space.example.ExampleClientConfig;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.Looks;
import fr.eriniumgroup.space.example.common.Motes;
import fr.eriniumgroup.space.example.common.SkyFrame;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

/**
 * Ce qui se dessine au ciel, de l'espace comme d'un sol : étoiles, puis les astres et les stations du plus lointain au
 * plus proche, sur une sphère.
 */
final class ExampleSky {
    /** Rayon de la sphère sur laquelle tout est projeté, quelle que soit la vraie distance. */
    private static final float SHELL = 100;
    /** En dessous, un astre reste visible comme un point. */
    private static final double SMALLEST = 0.0022;
    /** En dessous de cette visibilité, rien n'est dessiné. */
    private static final float FAINTEST = 0.004f;
    private static final int STARS = 2200;
    /** Les astéroïdes dessinés : les plus proches, jusqu'à cette distance. */
    private static final int ASTEROIDS = 24;
    private static final double ASTEROID_RANGE = 250_000;

    private static final Map<Id, BodyMesh> meshes = new HashMap<>();
    private static VertexBuffer stars;
    private static List<Rock> rocks = List.of();
    private static long rocksAt;

    private ExampleSky() {
    }

    static void forget() {
        meshes.clear();
        rocks = List.of();
        rocksAt = 0;
    }

    /** En dessous, un astre reste visible comme un point ; l'étoile vue d'un sol se voit comme un soleil. */
    private static final double SUN_FROM_GROUND = 0.045;

    static void render(PoseStack pose, Matrix4f projection) {
        begin();
        renderStars(pose.last().pose(), projection);
        ClientSpace space = SpaceClientApi.get().orElse(null);
        SpacePos observer = space == null ? null : space.viewpoint().map(Pose::position).orElse(null);
        if (observer != null) {
            renderFar(pose.last().pose(), space, observer, null, new Seen(1, 1, 1, 1, true, 0), SMALLEST);
            renderVessels(pose.last().pose(), space, observer);
            if (flying() && ExampleClientConfig.DUST.get()) {
                renderDust(pose.last().pose(), observer);
            }
        }
        end();
    }

    /**
     * Ce qui reste visible du ciel d'un sol, de 0 à 1.
     *
     * @param worlds    les planètes et les lunes
     * @param objects   les astéroïdes, comètes, épaves et stations
     * @param stars     les étoiles du fond
     * @param sun       l'étoile du système
     * @param drawStar  faux quand le soleil du jeu la représente
     * @param timeOfDay la part de jour écoulée depuis midi, celle que suit la lumière du monde
     */
    record Seen(float worlds, float objects, float stars, float sun, boolean drawStar, float timeOfDay) {
    }

    /**
     * Dans le ciel d'un astre posable : les planètes et lunes voisines, les objets et les stations, tournés pour que
     * l'étoile soit là où le jeu met son soleil. Tout tourne avec le jour du monde.
     */
    static void renderSurface(PoseStack pose, Matrix4f projection, Body home, Seen seen) {
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (space == null) {
            return;
        }
        double time = space.time();
        Universe universe = space.universe();
        SpacePos here = SkyView.position(universe, home, time);
        if (here == null) {
            return;
        }
        SkyFrame frame = SkyFrame.of(SkyView.unit(SkyView.star(universe, here, time).relativeTo(here)),
                seen.timeOfDay());
        Vec3d x = frame.local(new Vec3d(1, 0, 0));
        Vec3d y = frame.local(new Vec3d(0, 1, 0));
        Vec3d z = frame.local(new Vec3d(0, 0, 1));
        begin();
        pose.pushPose();
        pose.mulPoseMatrix(new Matrix4f((float) x.x(), (float) x.y(), (float) x.z(), 0, (float) y.x(), (float) y.y(),
                (float) y.z(), 0, (float) z.x(), (float) z.y(), (float) z.z(), 0, 0, 0, 0, 1));
        if (seen.stars() > 0) {
            RenderSystem.setShaderColor(1, 1, 1, seen.stars());
            renderStars(pose.last().pose(), projection);
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
        renderFar(pose.last().pose(), space, here, home.id(), seen, SUN_FROM_GROUND);
        pose.popPose();
        end();
    }

    /** Les astres et les stations du plus loin au plus près, puis les petits objets, dans les directions de l'univers. */
    private static void renderFar(Matrix4f matrix, ClientSpace space, SpacePos observer, Id home, Seen visible,
            double starAngle) {
        double time = space.time();
        Universe universe = space.universe();
        List<Far> far = new ArrayList<>();
        for (RegionView station : space.regions()) {
            if (!station.type().equals(Ids.STATION)) {
                continue;
            }
            station.anchor().flatMap(anchor -> space.poseOf(anchor, time)).map(Pose::position)
                    .filter(at -> at.system().equals(observer.system())).ifPresent(at -> {
                        Vec3d offset = at.relativeTo(observer);
                        // Celle où l'on se trouve est faite de blocs : on ne la dessine pas dans son propre ciel.
                        if (offset.length() > 1) {
                            far.add(new Far(station.miniature().orElse(new byte[0]), offset));
                        }
                    });
        }
        far.sort(Comparator.comparingDouble((Far f) -> f.offset().length()).reversed());
        Vec3d light = SkyView.unit(SkyView.star(universe, observer, time).relativeTo(observer));
        int next = 0;
        // Du plus loin au plus près, stations et astres mêlés.
        for (SkyView.Apparent seen : SkyView.of(universe, observer, time)) {
            while (next < far.size() && far.get(next).offset().length() > seen.distance()) {
                renderStation(matrix, far.get(next++), light, visible.objects());
            }
            if (seen.body().type().equals(Body.STAR)) {
                if (visible.drawStar()) {
                    renderBody(matrix, seen, visible.sun(), starAngle);
                }
            } else if (!seen.body().id().equals(home)) {
                renderBody(matrix, seen, visible.worlds(), SMALLEST);
            }
        }
        while (next < far.size()) {
            renderStation(matrix, far.get(next++), light, visible.objects());
        }
        if (visible.objects() >= FAINTEST) {
            RenderSystem.setShaderColor(1, 1, 1, visible.objects());
            renderObjects(matrix, space, observer, time, light);
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
    }

    /** Les petits objets, par-dessus les astres : astéroïdes, comète avec sa queue, épave. */
    private static void renderObjects(Matrix4f matrix, ClientSpace space, SpacePos observer, double time,
            Vec3d light) {
        for (Rock rock : asteroids(space.universe(), observer, time)) {
            SpacePos center = SkyView.position(space.universe(), rock.around(), time);
            if (center == null) {
                continue;
            }
            Vec3d offset = center.plus(Orbits.positionAt(rock.asteroid().orbit(), time)).relativeTo(observer);
            double distance = offset.length();
            // Celui sur lequel on se tient est fait de blocs.
            if (distance >= 64) {
                Vec3d direction = offset.scale(1 / distance);
                float lit = (float) (0.55 + 0.25 * Math.max(0,
                        direction.x() * light.x() + direction.y() * light.y() + direction.z() * light.z()));
                speck(matrix, direction, Math.max(0.0016, rock.asteroid().size() / distance), lit, lit * 0.92f,
                        lit * 0.82f);
            }
        }
        for (EventView event : space.events()) {
            boolean comet = event.type().equals(Ids.COMET);
            if (!comet && !event.type().equals(Ids.WRECK)) {
                continue;
            }
            SpacePos at = event.anchor().flatMap(anchor -> space.poseOf(anchor, time)).map(Pose::position)
                    .orElse(null);
            if (at == null || !at.system().equals(observer.system())) {
                continue;
            }
            Vec3d offset = at.relativeTo(observer);
            double distance = offset.length();
            if (distance < 64) {
                continue;
            }
            Vec3d direction = offset.scale(1 / distance);
            if (comet) {
                comet(matrix, SkyView.unit(at.relativeTo(SkyView.star(space.universe(), observer, time))), direction);
            } else {
                speck(matrix, direction, Math.max(0.0035, 12 / distance), 0.95f, 0.72f, 0.3f);
            }
        }
    }

    /** Les astéroïdes proches ; le tri parcourt tout l'anneau, il n'est refait qu'une fois par seconde. */
    private static List<Rock> asteroids(Universe universe, SpacePos observer, double time) {
        long now = System.nanoTime();
        if (rocksAt != 0 && now - rocksAt < 1_000_000_000L) {
            return rocks;
        }
        rocksAt = now;
        record Near(Rock rock, double distance) {
        }
        List<Near> near = new ArrayList<>();
        for (Body body : universe.bodies()) {
            AsteroidField field = AsteroidField.of(body).orElse(null);
            SpacePos center = field == null ? null : SkyView.position(universe, body, time);
            if (center == null || !center.system().equals(observer.system())) {
                continue;
            }
            for (int i = 0; i < field.count(); i++) {
                AsteroidField.Asteroid asteroid = field.asteroid(body.id(), i);
                double distance = center.plus(Orbits.positionAt(asteroid.orbit(), time)).distanceTo(observer);
                if (distance < ASTEROID_RANGE) {
                    near.add(new Near(new Rock(body, asteroid), distance));
                }
            }
        }
        near.sort(Comparator.comparingDouble(Near::distance));
        rocks = near.stream().limit(ASTEROIDS).map(Near::rock).toList();
        return rocks;
    }

    private static boolean flying() {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && level.dimension() == Ids.level(Ids.id("flight"));
    }

    /** Les autres véhicules, au-delà de ce que le jeu en montre : un point qui grossit en approchant. */
    private static void renderVessels(Matrix4f matrix, ClientSpace space, SpacePos observer) {
        double time = space.time();
        for (VesselView vessel : space.vessels()) {
            SpacePos at = space.poseOf(Ref.vessel(vessel.id()), time).map(Pose::position).orElse(null);
            if (at == null || !at.system().equals(observer.system())) {
                continue;
            }
            Vec3d offset = at.relativeTo(observer);
            double distance = offset.length();
            // Le sien, et ceux qu'on voit en blocs, ne sont pas redessinés.
            if (distance >= 96) {
                speck(matrix, offset.scale(1 / distance), Math.max(0.0022, 8 / distance), 0.55f, 0.95f, 1);
            }
        }
    }

    /** La maille du réseau de poussière, en mètres, et le nombre de mailles de part et d'autre. */
    private static final double MOTE_GRID = 40;
    private static final int MOTE_REACH = 3;

    /**
     * Une poussière fixe dans l'univers, une par maille d'un réseau : on la dépasse en volant, quel que soit le
     * recentrage du monde de vol.
     */
    private static void renderDust(Matrix4f matrix, SpacePos observer) {
        Vec3d here = observer.relativeTo(SpacePos.origin(observer.system()));
        long x = (long) Math.floor(here.x() / MOTE_GRID);
        long y = (long) Math.floor(here.y() / MOTE_GRID);
        long z = (long) Math.floor(here.z() / MOTE_GRID);
        double range = MOTE_GRID * MOTE_REACH;
        for (long i = x - MOTE_REACH; i <= x + MOTE_REACH; i++) {
            for (long j = y - MOTE_REACH; j <= y + MOTE_REACH; j++) {
                for (long k = z - MOTE_REACH; k <= z + MOTE_REACH; k++) {
                    long seed = i * 0x9E3779B97F4A7C15L + j * 0xC2B2AE3D27D4EB4FL + k * 0x165667B19E3779F9L;
                    seed ^= seed >>> 31;
                    Vec3d mote = new Vec3d((i + (seed & 1023) / 1024.0) * MOTE_GRID,
                            (j + (seed >>> 10 & 1023) / 1024.0) * MOTE_GRID,
                            (k + (seed >>> 20 & 1023) / 1024.0) * MOTE_GRID);
                    Vec3d offset = mote.plus(here.scale(-1));
                    double distance = offset.length();
                    if (distance > 4 && distance < range) {
                        float lit = (float) Motes.light(distance, range);
                        speck(matrix, offset.scale(1 / distance), Motes.angle(distance), lit, lit, lit);
                    }
                }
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

    /** Une tête brillante et une queue qui fuit toujours l'étoile ({@code away}, à défaut vers le haut). */
    private static void comet(Matrix4f matrix, Vec3d fromStar, Vec3d direction) {
        Vec3d away = fromStar.length() > 0 ? fromStar : new Vec3d(0, 1, 0);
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

    private record Far(byte[] silhouette, Vec3d offset) {
    }

    private record Rock(Body around, AsteroidField.Asteroid asteroid) {
    }

    /** La silhouette si elle est assez grande pour se voir, un point sinon. */
    private static void renderStation(Matrix4f matrix, Far far, Vec3d light, float visibility) {
        if (visibility < FAINTEST) {
            return;
        }
        double distance = far.offset().length();
        double scale = SHELL * 0.9 / distance;
        byte[] shape = far.silhouette();
        ByteBuffer bytes = ByteBuffer.wrap(shape);
        double size = shape.length > 0 ? 1 << bytes.get() : 4;
        double extent = 0;
        List<Vec3d> cubes = new ArrayList<>();
        while (bytes.remaining() >= 6) {
            Vec3d cube = new Vec3d((bytes.getShort() + 0.5) * size, (bytes.getShort() + 0.5) * size,
                    (bytes.getShort() + 0.5) * size);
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
        RenderSystem.setShaderColor(1, 1, 1, visibility);
        RenderSystem.disableCull();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1, 1, 1, 1);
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

    /** Le ciel qui s'assombrit avec l'altitude : un voile noir, à dessiner après le ciel du jeu et avant les astres. */
    static void renderVeil(PoseStack pose, AltitudeSky.View view) {
        if (view.darkness() <= 0 || !Looks.hasAir(view.body())) {
            return;
        }
        begin();
        band(pose.last().pose(), -Math.PI / 2, Math.PI / 2, new float[] {0, 0, 0}, view.darkness(), view.darkness());
        end();
    }

    /**
     * Le soleil du jeu, redit par-dessus le voile qui le couvre. {@code sun} est l'angle du soleil depuis le zénith, en
     * radians.
     */
    static void renderSunSpeck(PoseStack pose, AltitudeSky.View view, double sun) {
        if (view.darkness() <= 0 || !Looks.hasAir(view.body())) {
            return;
        }
        begin();
        speck(pose.last().pose(), new Vec3d(-Math.sin(sun), Math.cos(sun), 0), 0.05, 1, 0.97f, 0.85f);
        end();
    }

    /** L'astre sous les pieds, dont l'horizon plonge avec l'altitude, cerné de son air ; par-dessus les voisins. */
    static void renderGround(PoseStack pose, AltitudeSky.View view) {
        if (view.curve() <= 0) {
            return;
        }
        begin();
        Matrix4f matrix = pose.last().pose();
        double horizon = -view.dip();
        float curve = view.curve();
        band(matrix, -Math.PI / 2, horizon, AltitudeSky.ground(view.body()), curve, curve);
        Looks.ATMOSPHERE.read(view.body()).ifPresent(atmosphere -> {
            int color = atmosphere.color();
            float[] air = {(color >> 16 & 0xff) / 255f, (color >> 8 & 0xff) / 255f, (color & 0xff) / 255f};
            band(matrix, horizon - 0.03, horizon, air, 0, curve * 0.85f);
            band(matrix, horizon, horizon + 0.07, air, curve * 0.85f, 0);
        });
        end();
    }

    private static void begin() {
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    private static void end() {
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    /** Une bande de sphère entre deux hauteurs sur l'horizon, en radians, fondue de {@code low} à {@code high}. */
    private static void band(Matrix4f matrix, double from, double to, float[] color, float low, float high) {
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        int steps = 72;
        int rings = 8;
        for (int ring = 0; ring < rings; ring++) {
            double lower = from + (to - from) * ring / rings;
            double upper = from + (to - from) * (ring + 1) / rings;
            float under = low + (high - low) * ring / rings;
            float over = low + (high - low) * (ring + 1) / rings;
            for (int i = 0; i < steps; i++) {
                double a = Math.PI * 2 * i / steps;
                double b = Math.PI * 2 * (i + 1) / steps;
                vertex(buffer, matrix, around(a, lower), color[0], color[1], color[2], under);
                vertex(buffer, matrix, around(a, upper), color[0], color[1], color[2], over);
                vertex(buffer, matrix, around(b, upper), color[0], color[1], color[2], over);
                vertex(buffer, matrix, around(a, lower), color[0], color[1], color[2], under);
                vertex(buffer, matrix, around(b, upper), color[0], color[1], color[2], over);
                vertex(buffer, matrix, around(b, lower), color[0], color[1], color[2], under);
            }
        }
        RenderSystem.disableCull();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.enableCull();
    }

    private static Vec3d around(double azimuth, double elevation) {
        double flat = Math.cos(elevation) * SHELL * 0.95;
        return new Vec3d(flat * Math.cos(azimuth), Math.sin(elevation) * SHELL * 0.95, flat * Math.sin(azimuth));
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

    private static void renderBody(Matrix4f matrix, SkyView.Apparent seen, float visibility, double smallest) {
        if (visibility < FAINTEST) {
            return;
        }
        double angle = Math.max(seen.angularRadius(), smallest);
        double distance = SHELL * 0.9;
        float radius = (float) (distance * Math.sin(Math.min(angle, 1.45)));
        Vec3d center = seen.direction().scale(distance);
        if (seen.body().type().equals(Body.STAR)) {
            glow(matrix, seen.direction(), center, radius, radius * 6, Looks.colors(seen.body()).main(),
                    0.55f * visibility);
        } else if (Looks.hasAir(seen.body())) {
            glow(matrix, seen.direction(), center, radius * 0.98f, radius * 1.13f,
                    Looks.ATMOSPHERE.read(seen.body()).orElseThrow().color(), 0.75f * visibility);
        }
        sphere(matrix, seen, center, radius, visibility);
    }

    private static void sphere(Matrix4f matrix, SkyView.Apparent seen, Vec3d center, float radius, float visibility) {
        boolean star = seen.body().type().equals(Body.STAR);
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
                // De jour, la face dans l'ombre d'une planète se perd dans le ciel plus vite que la face éclairée.
                float alpha = star ? visibility : visibility * (lit + visibility * (1 - lit));
                buffer.vertex(matrix, (float) center.x() + p[at] * radius, (float) center.y() + p[at + 1] * radius,
                        (float) center.z() + p[at + 2] * radius).color(r, g, b, alpha).endVertex();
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
