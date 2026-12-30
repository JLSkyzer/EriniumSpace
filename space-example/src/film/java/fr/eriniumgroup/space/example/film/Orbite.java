package fr.eriniumgroup.space.example.film;

import static fr.eriniumgroup.space.example.film.Environnement.await;
import static fr.eriniumgroup.space.example.film.Environnement.hidden;
import static fr.eriniumgroup.space.example.film.Environnement.onServer;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.Looks;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Le film des orbites : le skiff, sans poussée, autour de Terra privée de son air. {@code orbite} filme toutes les
 * scènes, {@code orbite-<scène>} une seule, {@code orbite-<scène>+<scène>} plusieurs, dans l'ordre du film. L'image est coupée en deux : à gauche une carte dessinée d'après les places
 * que le serveur relève tick par tick (la trace est le chemin réellement fait), à droite la vue du jeu, caméra au-dessus
 * de l'engin, la planète en dessous. Vitesse, altitude, carburant et poussée sont lus sur le serveur.
 */
final class Orbite {
    private static final Id HOME = Ids.id("home");
    private static final Id HELD = new Id(EriniumSpaceExample.ID, "film_hold");
    private static final double RADIUS = 10_000;
    /** La pesanteur de Terra au sol fois le carré de son rayon. */
    private static final double MU = 9.81 * RADIUS * RADIUS;
    /** Un point de la trace toutes les dix secondes de vol. */
    private static final int DOT_TICKS = 200;

    private static final Orbite FILM = new Orbite();

    /** Une phrase, et quand elle cède la place : après tant de tours, ou de secondes de vidéo. */
    private record Line(String text, double turns, double seconds) {
    }

    /**
     * Une scène.
     *
     * @param start     rayon de départ, m
     * @param speed     vitesse donnée au départ, m/s, à angle droit du rayon
     * @param rate      accélération de la vidéo
     * @param scale     pixels par kilomètre sur la carte
     * @param centreX   centre de la carte, km, le long de la vitesse de départ
     * @param centreY   centre de la carte, km, vers le point de départ
     * @param reference rayon d'un cercle repère en pointillé, ou 0
     */
    private record Scene(String key, String title, double start, double speed, double rate, double scale,
            double centreX, double centreY, double reference, String referenceName, List<Line> lines) {
    }

    private static double circle(double radius) {
        return Math.sqrt(MU / radius);
    }

    private static final List<Scene> SCENES = List.of(
            new Scene("ronde", "Orbite ronde", 13_000, circle(13_000), 11, 11.5, 0, 0, 0, "", List.of(
                    new Line("Un engin peut-il tourner autour de la planète sans moteur, s'il va assez vite ?", 0.2, 0),
                    new Line("Moteurs coupés. Pour ce film, la planète n'a pas d'air : rien ne le freine.", 0.55, 0),
                    new Line("Il tombe sans arrêt, mais il avance si vite qu'il rate toujours la planète.", 0.97, 0),
                    new Line("Un tour complet, et il repart sur le même chemin.", 1.15, 0))),
            new Scene("haute", "Plus haut", 19_000, circle(19_000), 30, 11.5, 0, 0, 13_000, "1re orbite", List.of(
                    new Line("Plus haut, la planète tire moins fort : il faut aller moins vite.", 0.5, 0),
                    new Line("Et le tour dure plus longtemps : presque 9 minutes au lieu de 5.", 1.0, 0))),
            new Scene("allongee", "Orbite allongée", 13_000, Math.sqrt(MU * 2 * 26_000 / (13_000.0 * 39_000)), 27,
                    11.5, 0, -6.5, 13_000, "orbite ronde", List.of(
                    new Line("Même départ, un peu plus vite : l'orbite s'allonge.", 0.22, 0),
                    new Line("En s'éloignant, il ralentit : les points se resserrent.", 0.6, 0),
                    new Line("Puis il redescend, reprend de la vitesse et revient à son point de départ.", 1.02, 0))),
            new Scene("lente", "Trop lent", 19_000, 0.6 * circle(19_000), 8, 11.5, 0, 0, 19_000, "orbite ronde", List.of(
                    new Line("Trop lent : il ne rate plus la planète, il retombe vers elle.", 9, 0))),
            new Scene("rapide", "Trop rapide", 13_000, 440, 12, 7.0, 27, 0, 13_000, "orbite ronde", List.of(
                    new Line("Trop rapide : la planète ne peut plus le retenir, il s'en va pour de bon.", 0, 9),
                    new Line("Comme dans KSP : c'est la vitesse qui décide, pas le moteur.", 0, 14),
                    new Line("Une limite reste : au-delà de 1000 m/s, il marque des arrêts, le temps que le décor charge.",
                            0, 20.5))));

    // Ce que le serveur relève, lu par le fil de rendu.
    private static volatile UUID vessel;
    private static volatile boolean ready;
    private static volatile boolean running;
    private static volatile Scene scene;
    private static volatile Vec3d sun = new Vec3d(1, 0, 0);
    private static volatile Vec3d up = new Vec3d(0, 1, 0);
    private static volatile Vec3d ahead = new Vec3d(0, 0, 1);
    private static volatile double turns;
    private static volatile double radius;
    private static volatile double speed;
    private static volatile double thrust;
    private static volatile double burnt;
    private static volatile int ticks;
    private static final List<double[]> trail = new ArrayList<>();

    private double lastAngle;
    private double fuelAtStart;
    private double lowest;
    private double highest;

    // Le client.
    private static Marker eye;
    private static volatile boolean chase;
    private static float yaw;
    private static float pitch;
    private static float roll;
    private static long lineStart;

    private Orbite() {
    }

    static List<Shot> shots(String name) {
        List<Object> shots = new ArrayList<>(List.of(
                hidden("gamerule sendCommandFeedback false", 0.3), hidden("gamerule doMobSpawning false", 0.3),
                hidden("gamerule doDaylightCycle false", 0.3), hidden("gamerule announceAdvancements false", 0.3),
                hidden("gamemode spectator", 0.5),
                hidden(() -> {
                    mc().options.hideGui = true;
                    MinecraftForge.EVENT_BUS.register(FILM);
                    Film.overlay = Orbite::painter;
                }, 0.2),
                onServer(Orbite::noAir, 3)));
        List<String> wanted = name.startsWith("orbite-") ? List.of(name.substring(7).split("\\+")) : List.of();
        for (Scene one : SCENES) {
            if (name.equals("orbite") || wanted.contains(one.key())) {
                shots.add(flight(one));
            }
        }
        if (shots.size() == 7) {
            throw new IllegalArgumentException("unknown film scenario " + name);
        }
        return Scenarios.flat(shots.toArray());
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static List<Shot> flight(Scene one) {
        List<Shot> shots = new ArrayList<>(List.of(
                hidden(() -> {
                    chase = false;
                    ready = false;
                    running = false;
                    scene = null;
                    mc().setCameraEntity(mc().player);
                }, 0.3),
                hidden("gamemode spectator", 0.5),
                onServer((server, player) -> FILM.prepare(server, player, one), 6),
                onServer(FILM::sit, 3),
                await(() -> ready, 30),
                hidden(() -> chase = true, 2),
                onServer((server, player) -> FILM.launch(server, one), 0.2)));
        for (Line line : one.lines()) {
            // La fin d'une phrase : tant de tours faits, ou tant de secondes de vidéo depuis le départ.
            shots.add(new Shot(null, () -> lineStart = System.nanoTime(), 0, 400, null, line.text()).speed(one.rate())
                    .until(() -> over(one, line)));
        }
        shots.add(onServer((server, player) -> FILM.finish(server, one), 0.5));
        return shots;
    }

    private static boolean over(Scene one, Line line) {
        if (line.seconds() > 0) {
            return ticks / 20.0 / one.rate() >= line.seconds();
        }
        // « Trop lent » : on s'arrête au bord du passage dans le monde de la planète (1,2 fois son rayon).
        if (one.key().equals("lente")) {
            return radius > 0 && radius <= 1.21 * RADIUS;
        }
        return turns >= line.turns();
    }

    // Serveur

    /** Terra perd son air (et le halo que l'exemple lui dessine) : sans cela, à 3 km d'altitude, l'engin serait freiné. */
    private static void noAir(MinecraftServer server, ServerPlayer player) {
        SpaceService space = SpaceApi.require(server);
        Body home = space.universe().body(HOME).orElseThrow();
        var builder = home.toBuilder().withoutComponent(Looks.ATMOSPHERE.id());
        space.bodies().put(BodyEnvironment.KEY.set(builder, BodyEnvironment.builder().build()).build());
        EriniumSpaceExample.LOGGER.info("[orbite] Terra has no air for this film");
    }

    private static PilotableBody body(SpaceService space) {
        return space.vessels().bodyOf(vessel).filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast)
                .orElse(null);
    }

    private static Vec3d place(SpaceService space) {
        return space.poseOf(Ref.vessel(vessel)).orElseThrow().position()
                .relativeTo(space.poseOf(Ref.body(HOME)).orElseThrow().position());
    }

    private void prepare(MinecraftServer server, ServerPlayer player, Scene one) {
        SpaceService space = SpaceApi.require(server);
        if (vessel != null && space.vessels().get(vessel).isPresent()) {
            space.vessels().remove(vessel);
        }
        // Le plan de l'orbite fait face à l'étoile : la planète reste éclairée à moitié, on la voit tout du long.
        Vec3d home = space.poseOf(Ref.body(HOME)).orElseThrow().position()
                .relativeTo(space.poseOf(Ref.body(Ids.id("sun"))).orElseThrow().position());
        sun = unit(home.scale(-1));
        up = unit(new Vec3d(0, 1, 0).minus(sun.scale(sun.y())));
        ahead = unit(cross(sun, up));
        vessel = space.vessels().request(Ids.SKIFF).owner(Owner.player(player.getUUID()))
                .at(Destination.orbit(HOME)).create().id();
        space.vessels().fly(vessel, Ref.body(HOME), up.scale(one.start()));
        VesselState.Flying state = (VesselState.Flying) space.vessels().get(vessel).orElseThrow().state();
        ServerLevel level = server.getLevel(Ids.level(state.at().dimension()));
        Vec3d at = state.at().position();
        player.teleportTo(level, at.x(), at.y() + 3, at.z(), 180, 10);
    }

    private void sit(MinecraftServer server, ServerPlayer player) {
        SpaceService space = SpaceApi.require(server);
        player.setGameMode(GameType.CREATIVE);
        PilotableBody craft = body(space);
        if (craft == null || !craft.ready()) {
            EriniumSpaceExample.LOGGER.error("[orbite] no craft to sit in");
            return;
        }
        craft.hold(HELD);
        ready = craft.sit("pilot", player);
        EriniumSpaceExample.LOGGER.info("[orbite] seated: {}", ready);
    }

    private void launch(MinecraftServer server, Scene one) {
        SpaceService space = SpaceApi.require(server);
        PilotableBody craft = body(space);
        craft.unhold(HELD);
        craft.setMotion(ahead.scale(one.speed()), Vec3d.ZERO);
        synchronized (trail) {
            trail.clear();
        }
        ticks = 0;
        turns = 0;
        radius = 0;
        speed = one.speed();
        thrust = 0;
        burnt = 0;
        fuelAtStart = fuel(craft);
        lowest = Double.MAX_VALUE;
        highest = 0;
        Vec3d at = place(space);
        lastAngle = Math.atan2(dot(at, up), dot(at, ahead));
        scene = one;
        running = true;
        EriniumSpaceExample.LOGGER.info(String.format(Locale.ROOT, "[orbite] %s: launched at %.0f m from the centre,"
                + " %.1f m/s, fuel %.3f", one.key(), at.length(), one.speed(), fuelAtStart));
    }

    private static double fuel(PilotableBody craft) {
        return craft.energy().stream().flatMap(energy -> energy.stores().stream())
                .filter(store -> store.name().equals("fuel")).mapToDouble(EnergyReading.Store::amount).findFirst()
                .orElse(Double.NaN);
    }

    @SubscribeEvent
    public void server(TickEvent.ServerTickEvent event) {
        Scene one = scene;
        if (!running || one == null || event.phase != TickEvent.Phase.END) {
            return;
        }
        SpaceService space = SpaceApi.require(event.getServer());
        PilotableBody craft = body(space);
        if (craft == null
                || !(space.vessels().get(vessel).orElseThrow().state() instanceof VesselState.Flying)) {
            return;
        }
        Vec3d at = place(space);
        double x = dot(at, ahead);
        double y = dot(at, up);
        double angle = Math.atan2(y, x);
        turns += Math.abs(Math.IEEEremainder(angle - lastAngle, 2 * Math.PI)) / (2 * Math.PI);
        lastAngle = angle;
        radius = at.length();
        speed = craft.velocity().length();
        burnt = fuelAtStart - fuel(craft);
        Assembly assembly = craft.key().flatMap(key -> AxionApi.get().assemblies().byId(key)).orElse(null);
        if (assembly != null && assembly.vehicle().isPresent()) {
            thrust = assembly.vehicle().get().state().source("thruster.nozzle.ratio");
        }
        lowest = Math.min(lowest, radius);
        highest = Math.max(highest, radius);
        synchronized (trail) {
            trail.add(new double[] {x, y});
        }
        ticks++;
        if (ticks % 400 == 0) {
            report(one);
        }
    }

    private void report(Scene one) {
        EriniumSpaceExample.LOGGER.info(String.format(Locale.ROOT, "[orbite] %s: t %.0f s, %.3f turns, r %.0f m"
                        + " (%.0f to %.0f), %.1f m/s, thrust %.3f, fuel burnt %.4f", one.key(), ticks / 20.0, turns,
                radius, lowest, highest, speed, thrust, burnt));
    }

    private void finish(MinecraftServer server, Scene one) {
        running = false;
        report(one);
    }

    // Client

    /** La caméra au-dessus et un peu en arrière de l'engin, qui est au milieu ; la planète reste en bas. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void frame(TickEvent.RenderTickEvent event) {
        Minecraft game = mc();
        if (event.phase != TickEvent.Phase.START || !chase || game.player == null || game.level == null
                || game.player.getVehicle() == null) {
            return;
        }
        // À la fermeture du jeu le joueur est encore là, mais plus le client spatial.
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (space == null) {
            return;
        }
        Vec3d observer = space.viewpoint().map(Pose::position)
                .map(at -> at.relativeTo(space.universe().poseOf(Ref.body(HOME), space.time()).orElseThrow()
                        .position()))
                .orElse(null);
        if (observer == null || observer.length() < RADIUS) {
            return;
        }
        Vec3d out = unit(observer);
        Vec3d nadir = out.scale(-1);
        Vec3d forward = unit(cross(sun, out));
        // Plus la planète paraît grande, plus on regarde loin devant : son horizon reste dans l'image. Toujours un peu
        // devant, même de loin : la planète reste sous l'engin, jamais au-dessus.
        double apparent = Math.toDegrees(Math.asin(RADIUS / observer.length()));
        double tilt = Math.toRadians(Mth.clamp(1.35 * apparent - 31.5, 14, 38));
        Vec3d straight = nadir.scale(Math.cos(tilt)).plus(forward.scale(Math.sin(tilt)));
        Vec3d top = nadir.scale(-Math.sin(tilt)).plus(forward.scale(Math.cos(tilt)));
        // AxionEngine éclaire les engins depuis le haut du monde : sur la moitié du tour on voit celui-ci par dessous,
        // presque noir. La caméra se tourne donc vers l'étoile tant que la planète reste derrière l'engin : il se détache
        // sur sa face de jour.
        double ratio = Math.cos(tilt) / Math.cos(Math.toRadians(Math.max(0, apparent - 6)));
        double aside = Math.min(0.6, Math.sqrt(Math.max(0, ratio * ratio - 1)));
        Vec3d look = unit(straight.plus(sun.scale(aside)));
        yaw = (float) Math.toDegrees(Math.atan2(-look.x(), look.z()));
        pitch = (float) -Math.toDegrees(Math.asin(Mth.clamp(look.y(), -1, 1)));
        double sin = Math.sin(Math.toRadians(yaw));
        double cos = Math.cos(Math.toRadians(yaw));
        Vec3d right = new Vec3d(-cos, 0, -sin);
        Vec3d level = cross(right, look);
        roll = (float) Math.toDegrees(Math.atan2(dot(top, right), dot(top, level)));
        Vec3 craft = game.player.getPosition(event.renderTickTime).add(0, 0.5, 0);
        Vec3 at = craft.subtract(look.x() * 8.5, look.y() * 8.5, look.z() * 8.5);
        if (eye == null || eye.level() != game.level) {
            eye = new Marker(EntityType.MARKER, game.level);
        }
        eye.setPos(at.x, at.y, at.z);
        eye.xo = eye.xOld = at.x;
        eye.yo = eye.yOld = at.y;
        eye.zo = eye.zOld = at.z;
        eye.setYRot(yaw);
        eye.setXRot(pitch);
        eye.yRotO = yaw;
        eye.xRotO = pitch;
        if (game.getCameraEntity() != eye) {
            game.setCameraEntity(eye);
        }
        game.options.setCameraType(CameraType.FIRST_PERSON);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void angles(ViewportEvent.ComputeCameraAngles event) {
        if (chase && eye != null && event.getCamera().getEntity() == eye) {
            event.setYaw(yaw);
            event.setPitch(pitch);
            event.setRoll(roll);
        }
    }

    // L'image

    /** {@return de quoi composer l'image courante, figé ici sur le fil de rendu} */
    private static UnaryOperator<BufferedImage> painter() {
        Scene one = scene;
        if (one == null) {
            return null;
        }
        List<double[]> path;
        synchronized (trail) {
            path = new ArrayList<>(trail);
        }
        Telemetry now = new Telemetry(speed, radius, thrust, burnt, turns, ticks / 20.0);
        return game -> compose(game, one, path, now);
    }

    private record Telemetry(double speed, double radius, double thrust, double burnt, double turns, double seconds) {
    }

    /** La carte à gauche, le milieu de l'image du jeu à droite. */
    private static BufferedImage compose(BufferedImage game, Scene one, List<double[]> path, Telemetry now) {
        int width = game.getWidth();
        int height = game.getHeight();
        int half = width / 2;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(game, half, 0, width, height, half / 2, 0, half / 2 + half, height, null);
        // La caméra vise l'engin : un cercle de la couleur de son point sur la carte, au milieu de la vue.
        g.setStroke(new BasicStroke(3));
        g.setColor(new Color(110, 245, 255, 150));
        g.draw(new Ellipse2D.Double(half + half / 2.0 - 135, height / 2.0 - 135, 270, 270));
        map((Graphics2D) g.create(0, 0, half, height), one, path, now, half, height);
        g.setColor(new Color(120, 130, 160));
        g.fillRect(half - 1, 0, 3, height);
        readout(g, one, now, half, width);
        g.dispose();
        return image;
    }

    private static void map(Graphics2D g, Scene one, List<double[]> path, Telemetry now, int width, int height) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(9, 13, 28));
        g.fillRect(0, 0, width, height);
        double scale = one.scale() / 1000;
        double originX = width / 2.0 - one.centreX() * one.scale();
        double originY = 345 + one.centreY() * one.scale();

        // La planète.
        double planet = RADIUS * scale;
        g.setPaint(new GradientPaint((float) (originX - planet), (float) (originY - planet), new Color(92, 160, 220),
                (float) (originX + planet), (float) (originY + planet), new Color(34, 78, 140)));
        Ellipse2D disc = new Ellipse2D.Double(originX - planet, originY - planet, 2 * planet, 2 * planet);
        g.fill(disc);
        Graphics2D land = (Graphics2D) g.create();
        land.clip(disc);
        land.setColor(new Color(79, 143, 69));
        for (double[] spot : new double[][] {{-0.45, -0.35, 0.42, 0.28}, {0.25, -0.05, 0.3, 0.46},
                {-0.15, 0.55, 0.38, 0.2}, {0.62, -0.55, 0.3, 0.2}, {-0.75, 0.2, 0.2, 0.3}}) {
            land.fill(new Ellipse2D.Double(originX + (spot[0] - spot[2] / 2) * planet,
                    originY + (spot[1] - spot[3] / 2) * planet, spot[2] * planet, spot[3] * planet));
        }
        land.dispose();
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.setColor(Color.WHITE);
        centred(g, "Terra", originX, originY + 8);

        // Le repère en pointillé.
        if (one.reference() > 0) {
            double ring = one.reference() * scale;
            Graphics2D dashed = (Graphics2D) g.create();
            dashed.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1,
                    new float[] {7, 9}, 0));
            dashed.setColor(new Color(190, 200, 220, 170));
            dashed.draw(new Ellipse2D.Double(originX - ring, originY - ring, 2 * ring, 2 * ring));
            dashed.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 17));
            centred(dashed, one.referenceName(), originX, originY + ring + 22);
            dashed.dispose();
        }

        // La trace, et ses points à intervalles égaux.
        if (path.size() > 1) {
            Path2D line = new Path2D.Double();
            line.moveTo(originX + path.get(0)[0] * scale, originY - path.get(0)[1] * scale);
            for (int i = 1; i < path.size(); i++) {
                line.lineTo(originX + path.get(i)[0] * scale, originY - path.get(i)[1] * scale);
            }
            g.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(255, 190, 60, 210));
            g.draw(line);
            g.setColor(new Color(255, 236, 170));
            for (int i = DOT_TICKS - 1; i < path.size(); i += DOT_TICKS) {
                g.fill(new Ellipse2D.Double(originX + path.get(i)[0] * scale - 5,
                        originY - path.get(i)[1] * scale - 5, 10, 10));
            }
        }

        // Le départ.
        double startY = originY - one.start() * scale;
        g.setStroke(new BasicStroke(2));
        g.setColor(Color.WHITE);
        g.draw(new Ellipse2D.Double(originX - 8, startY - 8, 16, 16));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 17));
        g.drawString("départ", (float) originX - 62, (float) startY - 8);

        // L'engin, et la flèche de sa vitesse.
        if (path.size() > 1) {
            double[] here = path.get(path.size() - 1);
            double[] before = path.get(Math.max(0, path.size() - 5));
            double x = originX + here[0] * scale;
            double y = originY - here[1] * scale;
            double dx = here[0] - before[0];
            double dy = before[1] - here[1];
            double length = Math.hypot(dx, dy);
            if (length > 0.01) {
                arrow(g, x, y, dx / length, dy / length, now.speed() / 4);
            }
            g.setColor(new Color(110, 245, 255));
            g.fill(new Ellipse2D.Double(x - 9, y - 9, 18, 18));
            g.setColor(Color.BLACK);
            g.setStroke(new BasicStroke(2));
            g.draw(new Ellipse2D.Double(x - 9, y - 9, 18, 18));
        }

        // Titre, légende, échelle.
        g.setColor(new Color(9, 13, 28, 220));
        g.fillRect(0, 0, width, 58);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
        g.drawString(one.title(), 20, 40);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 19));
        g.setColor(new Color(170, 184, 215));
        String count = "tour " + String.format(Locale.FRANCE, "%.2f", now.turns());
        if (!one.key().equals("lente") && !one.key().equals("rapide")) {
            g.drawString(count, width - 24 - g.getFontMetrics().stringWidth(count), 39);
        }
        g.drawString("vue de loin · un point toutes les 10 s", 20, 82);
        double bar = 10 * one.scale();
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(3));
        g.drawLine(20, height - 96, (int) (20 + bar), height - 96);
        g.drawLine(20, height - 102, 20, height - 90);
        g.drawLine((int) (20 + bar), height - 102, (int) (20 + bar), height - 90);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        g.drawString("10 km", 20, height - 108);
        g.dispose();
    }

    private static void arrow(Graphics2D g, double x, double y, double dx, double dy, double length) {
        double tipX = x + dx * length;
        double tipY = y + dy * length;
        g.setColor(new Color(110, 245, 255));
        g.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine((int) x, (int) y, (int) tipX, (int) tipY);
        Path2D head = new Path2D.Double();
        head.moveTo(tipX + dx * 10, tipY + dy * 10);
        head.lineTo(tipX - dy * 8, tipY + dx * 8);
        head.lineTo(tipX + dy * 8, tipY - dx * 8);
        head.closePath();
        g.fill(head);
    }

    private static void centred(Graphics2D g, String text, double x, double y) {
        g.drawString(text, (float) (x - g.getFontMetrics().stringWidth(text) / 2.0), (float) y);
    }

    /** Vitesse, altitude et moteurs, en haut de la vue du jeu. */
    private static void readout(Graphics2D g, Scene one, Telemetry now, int left, int width) {
        Graphics2D box = (Graphics2D) g.create();
        box.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.72f));
        box.setColor(Color.BLACK);
        box.fillRoundRect(left + 16, 14, width - left - 32, 132, 18, 18);
        box.dispose();
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 46));
        String speedText = String.format(Locale.FRANCE, "%.0f m/s", now.speed());
        g.drawString(speedText, left + 34, 62);
        int after = left + 34 + g.getFontMetrics().stringWidth(speedText) + 22;
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 25));
        double altitude = now.radius() > 0 ? now.radius() - RADIUS : one.start() - RADIUS;
        g.drawString(String.format(Locale.FRANCE, "à %.1f km du sol", altitude / 1000), after, 60);
        boolean off = Math.abs(now.thrust()) < 0.001 && Math.abs(now.burnt()) < 0.001;
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 27));
        g.setColor(off ? new Color(120, 255, 150) : new Color(255, 110, 90));
        g.drawString(off ? "MOTEURS COUPÉS" : "MOTEURS ALLUMÉS", left + 34, 101);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 19));
        g.setColor(new Color(215, 222, 240));
        g.drawString(String.format(Locale.FRANCE, "carburant utilisé : %.1f L", Math.max(0, now.burnt())),
                left + 320, 100);
        int seconds = (int) now.seconds();
        g.drawString(String.format(Locale.FRANCE, "temps de vol %d min %02d s   ·   vidéo accélérée %.0f fois",
                seconds / 60, seconds % 60, one.rate()), left + 34, 132);
    }

    private static double dot(Vec3d a, Vec3d b) {
        return a.x() * b.x() + a.y() * b.y() + a.z() * b.z();
    }

    private static Vec3d unit(Vec3d a) {
        return a.scale(1 / a.length());
    }

    private static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x());
    }
}
