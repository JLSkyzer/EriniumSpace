package fr.eriniumgroup.space.example.film;

import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.SkyFrame;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.content.ExampleContent;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Les scénarios, par nom (propriété {@code eriniumspace.film}). Ce qu'ils voient vient de l'API cliente. */
final class Scenarios {
    private Scenarios() {
    }

    static List<Shot> named(String name) {
        return switch (name) {
            case "sky" -> sky();
            case "ciel" -> ciel();
            case "voyage" -> voyage();
            case "exploration" -> exploration();
            case "transit", "transit-mesure" -> transit();
            case "serveur" -> server();
            case "skiff" -> skiff();
            case "mondes", "mondes-mesure" -> mondes();
            case "environnement" -> Environnement.shots();
            case "vitesse-mesure", "vitesse-vide-mesure", "vitesse-arret-mesure", "vitesse-bail-mesure",
                    "vitesse-avance-mesure" -> Vitesse.shots(name);
            default -> {
                if (name.startsWith("limites")) {
                    yield LimitesLevees.shots(name);
                }
                if (name.startsWith("orbite")) {
                    yield Orbite.shots(name);
                }
                throw new IllegalArgumentException("unknown film scenario " + name);
            }
        };
    }

    static ClientSpace space() {
        return SpaceClientApi.get().orElseThrow(() -> new IllegalStateException("no space client"));
    }

    static Vec3 from(SpacePos at) {
        SpacePos observer = space().viewpoint().map(Pose::position)
                .orElseThrow(() -> new IllegalStateException("no viewpoint"));
        Vec3d offset = at.relativeTo(observer);
        return new Vec3(offset.x(), offset.y(), offset.z()).normalize();
    }

    /** La direction d'un astre vu du lieu courant. */
    static Supplier<Vec3> toward(String body) {
        Id id = Ids.id(body);
        return () -> {
            ClientSpace space = space();
            return from(space.universe().poseOf(Ref.body(id), space.time()).orElseThrow().position());
        };
    }

    static Supplier<Vec3> look(double x, double y, double z) {
        Vec3 direction = new Vec3(x, y, z).normalize();
        return () -> direction;
    }

    /** Vers le bloc de ce type le plus proche. */
    private static Supplier<Vec3> at(Supplier<? extends Block> block) {
        return () -> Vec3.atCenterOf(Actions.nearest(block.get()))
                .subtract(Minecraft.getInstance().player.getEyePosition()).normalize();
    }

    /** Depuis le sol d'un astre, dont la rotation fait défiler le ciel. Sous l'horizon, on regarde son azimut. */
    private static Supplier<Vec3> inSkyOf(String ground, String body) {
        Supplier<Vec3> fixed = toward(body);
        return () -> {
            Body home = space().universe().body(Ids.id(ground)).orElseThrow();
            double turn = 2 * Math.PI * (space().time() / home.rotationPeriod() % 1);
            Vec3 d = fixed.get();
            // L'axe vertical du jeu est y : sous l'horizon, on le relève pour regarder l'azimut de l'astre.
            return new Vec3(d.x * Math.cos(turn) - d.y * Math.sin(turn),
                    Math.max(0.12, d.x * Math.sin(turn) + d.y * Math.cos(turn)), d.z).normalize();
        };
    }

    /** Accélère le temps pour que le trajet en cours s'achève en {@code seconds} secondes. */
    private static Runnable arriveIn(double seconds) {
        return () -> {
            double remaining = space().vessels().stream().flatMap(vessel -> vessel.state().stream())
                    .filter(VesselState.Travelling.class::isInstance)
                    .mapToDouble(state -> ((VesselState.Travelling) state).arrival() - space().time())
                    .max().orElseThrow(() -> new IllegalStateException("no shuttle in flight"));
            int rate = (int) Math.max(1, Math.ceil(remaining / seconds));
            Minecraft.getInstance().player.connection.sendCommand("space time rate " + rate);
        };
    }

    static Shot setup(String command) {
        return new Shot(command, 0.4, 0, null, "");
    }

    static Shot act(Runnable action, double settle, double seconds, Supplier<Vec3> look, String caption) {
        return new Shot(null, action, settle, seconds, look, caption);
    }

    private static List<Shot> start(Shot... shots) {
        List<Shot> all = new java.util.ArrayList<>(List.of(setup("gamerule sendCommandFeedback false"),
                setup("gamerule doDaylightCycle false"), setup("time set day")));
        all.addAll(List.of(shots));
        return all;
    }

    private static Supplier<? extends Block> pad() {
        return ExampleContent.LAUNCH_PAD;
    }

    /** Du pas de tir à Luna, une station fondée là-bas, et le retour. */
    private static List<Shot> voyage() {
        Supplier<Vec3> north = look(0, -0.15, -1);
        Supplier<Vec3> down = look(0, -1, -0.35);
        Supplier<Vec3> up = look(0, 1, -0.3);
        return start(
                new Shot("setblock ~ ~ ~3 eriniumspace_example:launch_pad", 1, 4, at(pad()),
                        "Le pas de tir : un clic pour embarquer dans sa navette"),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 3, 4, north,
                        "La cabine de la navette, en orbite autour de Terra"),
                new Shot(null, 0, 3, down, "Le plancher vitré"),
                new Shot(null, 0, 3, up, "La verrière"),
                act(Actions.use(ExampleContent.NAV_CONSOLE.get()), 1, 5, at(ExampleContent.NAV_CONSOLE),
                        "La console ouvre la carte : destinations et durée de chaque trajet"),
                act(Actions.click("Luna"), 0.5, 3, up, "Cap sur Luna : le voyage se déroule dans l'univers"),
                act(arriveIn(9), 0.3, 11, down, "Temps accéléré pour le film"),
                new Shot("space time rate 1", 0.5, 3, north, "Navette arrivée en orbite de Luna"),
                act(Actions.use(ExampleContent.AIRLOCK.get()), 0, 8, null, "Le sas : on se pose sur Luna"),
                new Shot(null, 0, 5, inSkyOf("moon", "home"), "Le ciel de Luna, sans air : les étoiles en plein jour"),
                new Shot(null, 0, 2, at(pad()), ""),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 0, 8, null, "On rembarque"),
                new Shot("give @s eriniumspace_example:station_core", 0.5, 3, north, "Le noyau de station"),
                act(Actions.useHeld(), 1, 5, down, "Utilisé à bord, il fonde une station à laquelle la navette s'amarre"),
                act(Actions.use(ExampleContent.AIRLOCK.get()), 4, 4, look(1, -0.3, 0.2), "Le quai de la station"),
                new Shot("fill ~4 ~-1 ~-3 ~9 ~-1 ~3 minecraft:iron_block", 1, 4, look(1, -0.4, 0),
                        "Autour du quai, on construit avec ses propres blocs"),
                new Shot(null, 0, 4, look(0, -0.3, -1), "Le quai, lui, reste protégé"),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 3, 2, north, "Retour à bord"),
                act(Actions.use(ExampleContent.NAV_CONSOLE.get()), 1, 4, at(ExampleContent.NAV_CONSOLE),
                        "La station est maintenant sur la carte"),
                act(Actions.click("Terra"), 0.5, 3, up, "Retour vers Terra"),
                act(arriveIn(8), 0.3, 10, down, "Retour vers Terra"),
                new Shot("space time rate 1", 0.5, 2, north, "En orbite autour de Terra"),
                act(Actions.use(ExampleContent.AIRLOCK.get()), 4, 5, look(0, -0.4, 1),
                        "Le sas ramène au pas de tir du départ"));
    }

    /** La direction de la comète que le serveur signale ; le nord tant qu'il n'en a pas signalé. */
    private static Supplier<Vec3> comet() {
        return () -> {
            ClientSpace space = space();
            double time = space.time();
            return space.events().stream().filter(event -> event.type().equals(Ids.COMET)).findFirst()
                    .flatMap(event -> event.anchor()).flatMap(anchor -> space.poseOf(anchor, time))
                    .map(pose -> from(pose.position())).orElse(new Vec3(0, 0, -1));
        };
    }

    /** Comète et tempête, une épave et son butin, un astéroïde. */
    private static List<Shot> exploration() {
        Supplier<Vec3> north = look(0, -0.15, -1);
        Supplier<Vec3> down = look(0, -0.8, -0.5);
        Supplier<Vec3> up = look(0, 1, -0.3);
        return start(
                setup("setblock ~ ~ ~3 eriniumspace_example:launch_pad"),
                new Shot("space goto eriniumspace_example:home", 3, 2, north,
                        "Des événements arrivent, avec ou sans joueur"),
                new Shot("space event start eriniumspace_example:comet", 3, 8, comet(),
                        "Une comète, sa queue fuit l'étoile"),
                new Shot("space event start eriniumspace_example:solar_storm", 1, 4, comet(),
                        "Une tempête solaire s'annonce"),
                new Shot("execute in minecraft:overworld run tp @s 0 -60 0", 3, 1, look(0, -0.3, 1), ""),
                new Shot("setblock ~ ~ ~3 eriniumspace_example:launch_pad", 1, 1, at(pad()), ""),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 3, 1, north, ""),
                new Shot("space event start eriniumspace_example:wreck", 1, 4, north,
                        "Une balise de détresse : une épave"),
                act(Actions.use(ExampleContent.NAV_CONSOLE.get()), 1, 5, at(ExampleContent.NAV_CONSOLE),
                        "La carte : l'épave, les astéroïdes proches, les zones à éviter"),
                act(Actions.click("Épave"), 0.5, 3, up, "Cap sur l'épave"),
                act(arriveIn(7), 0.3, 9, down, "Temps accéléré pour le film"),
                new Shot("space time rate 1", 0.5, 2, north, "Arrivée"),
                act(Actions.use(ExampleContent.AIRLOCK.get()), 5, 4, look(0, -0.2, -1), "Le sas donne sur l'épave"),
                new Shot(null, 0, 4, look(1, -0.3, -0.4), "Des pans de coque encore debout"),
                act(Actions.use(Blocks.CHEST), 1.5, 4, look(0, -0.2, -1), "Et une soute à fouiller"),
                act(Actions.close(), 0.5, 1, north, ""),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 3, 1, north, "Retour à bord"),
                act(Actions.use(ExampleContent.NAV_CONSOLE.get()), 1, 3, at(ExampleContent.NAV_CONSOLE),
                        "La ceinture d'astéroïdes, entre Terra et Cinder"),
                act(Actions.click("Belt"), 0.5, 3, up, "Cap sur un astéroïde"),
                act(arriveIn(8), 0.3, 10, down, "Temps accéléré pour le film"),
                new Shot("space time rate 1", 0.5, 2, north, "Arrivée"),
                act(Actions.use(ExampleContent.AIRLOCK.get()), 5, 4, look(1, -0.5, 0.3),
                        "L'astéroïde devient un lieu : on peut y miner et y construire"),
                new Shot(null, 0, 4, look(-1, -0.6, -0.5), "Ses minerais sont les siens, toujours les mêmes"),
                new Shot(null, 0, 4, look(0, -0.7, 1), "Ce qu'on a miné reste pour de bon"));
    }

    /** Entrée d'atmosphère et départ, sans air (Luna) puis avec (Cinder), filmés d'une traite. */
    private static List<Shot> transit() {
        Supplier<Vec3> window = look(0.15, 0.05, -1);
        return start(
                setup("setblock ~ ~ ~3 eriniumspace_example:launch_pad"),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 3, 0.5, window, ""),
                act(Actions.use(ExampleContent.NAV_CONSOLE.get()), 1, 0.5, window, ""),
                act(Actions.click("Luna"), 0.5, 0.5, window, ""),
                act(arriveIn(2), 4, 0.1, window, ""),
                new Shot("space time rate 1", 1, 3, window, "En orbite autour de Luna, avant d'ouvrir le sas"),
                act(Actions.use(ExampleContent.AIRLOCK.get()), 0, 9, null, ""),
                new Shot(null, 0, 3, look(0, -0.1, -1), "Arrivé sur Luna, sans écran de chargement"),
                new Shot(null, 0, 4, inSkyOf("moon", "home"), "Un ciel sans air : les étoiles restent visibles"),
                new Shot(null, 0, 3, look(0.3, 0.7, -0.6), ""),
                new Shot(null, 0, 1.5, at(pad()), "Retour au pas de tir"),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 0, 8, null, "Départ : le souffle des moteurs"),
                new Shot(null, 0, 2, window, "De retour à bord"),
                act(Actions.use(ExampleContent.NAV_CONSOLE.get()), 1, 1, window, ""),
                act(Actions.click("Cinder"), 0.5, 0.5, window, ""),
                act(arriveIn(3), 5, 0.1, window, ""),
                new Shot("space time rate 1", 1, 2, window, "En orbite autour de Cinder"),
                act(Actions.use(ExampleContent.AIRLOCK.get()), 0, 9, null, "Cinder a de l'air : la rentrée s'enflamme"),
                new Shot(null, 0, 2, at(pad()), ""),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 0, 8, null, "Et le départ, à travers son atmosphère"),
                new Shot(null, 0, 3, window, ""));
    }

    /**
     * Sur un serveur dédié, une fois le joueur opérateur : une petite lune, une sonde, une station et un événement, que
     * le redémarrage devra retrouver.
     */
    private static List<Shot> server() {
        Supplier<Vec3> north = look(0, -0.15, -1);
        Supplier<Vec3> down = look(0, -0.8, -0.5);
        return List.of(
                new Shot(null, 12, 0.5, north, ""),
                setup("gamerule sendCommandFeedback false"),
                setup("space moonlet add Pierre"),
                setup("space probe launch"),
                setup("setblock ~ ~ ~3 eriniumspace_example:launch_pad"),
                act(Actions.use(ExampleContent.LAUNCH_PAD.get()), 4, 2, north, "Serveur dédié : à bord de la navette"),
                new Shot(null, 0, 3, toward("moonlet_pierre"), "La lune ajoutée en cours de partie, reçue du serveur"),
                new Shot("give @s eriniumspace_example:station_core", 0.5, 1, north, ""),
                act(Actions.useHeld(), 2, 3, down, "Une station fondée sur le serveur"),
                new Shot("space event start eriniumspace_example:comet", 2, 4, comet(), "Une comète, vue de tous"),
                act(Actions.use(ExampleContent.NAV_CONSOLE.get()), 2, 4, at(ExampleContent.NAV_CONSOLE),
                        "La carte, remplie par le serveur"),
                act(Actions.close(), 1, 1, north, ""));
    }

    private static List<Shot> sky() {
        return List.of(
                new Shot("space goto eriniumspace_example:home", 3, 6, toward("home"),
                        "En orbite autour de Terra : 25 km du centre, pour 10 km de rayon"),
                new Shot(null, 0, 5, toward("sun"), "Hélios, l'étoile : sa direction éclaire tous les astres"),
                new Shot(null, 0, 5, toward("moon"), "Luna, à 120 km"),
                new Shot("space time rate 40", 0.5, 12, toward("home"),
                        "Temps accéléré ×40 : l'orbite tourne, le jour et la nuit défilent"),
                new Shot("space goto eriniumspace_example:moon", 2, 6, toward("moon"), "En orbite autour de Luna"),
                new Shot(null, 0, 6, toward("home"), "Terra vue depuis Luna"),
                new Shot("space goto eriniumspace_example:cinder", 2, 6, toward("cinder"), "Cinder et son atmosphère"),
                new Shot("space time rate 1", 0.5, 2, toward("cinder"), "Cinder et son atmosphère"));
    }

    // Les mondes (lot 3) : jour et météo propres, planète engendrée, plate-forme posée sur un autre monde, monde à la demande.

    /** Où le joueur se tenait sur la planète engendrée, pour y revenir après le déchargement du monde. */
    private static Vec3 onPlanet;

    // Le ciel des planètes (lot 4, tâche 6c) : de jour et de nuit, avec et sans air.

    /** Vers un point de l'univers vu du sol d'un astre, tel que le ciel de l'exemple le dessine à cette heure. */
    private static Supplier<Vec3> fromGround(String ground, Supplier<SpacePos> thing) {
        return () -> {
            ClientSpace space = space();
            SpacePos here = bodyAt(ground);
            SpacePos star = bodyAt("sun");
            Vec3d local = SkyFrame.of(star.relativeTo(here), Minecraft.getInstance().level.getTimeOfDay(1.0f))
                    .local(thing.get().relativeTo(here));
            return new Vec3(local.x(), local.y(), local.z()).normalize();
        };
    }

    private static SpacePos bodyAt(String body) {
        ClientSpace space = space();
        return space.universe().poseOf(Ref.body(Ids.id(body)), space.time()).orElseThrow().position();
    }

    private static SpacePos cometAt() {
        ClientSpace space = space();
        return space.events().stream().filter(event -> event.type().equals(Ids.COMET))
                .flatMap(event -> event.anchor().stream())
                .flatMap(anchor -> space.poseOf(anchor, space.time()).stream())
                .map(Pose::position).findFirst().orElse(bodyAt("sun"));
    }

    /** Écrit au journal ce que le client dit du ciel à cet instant : de quoi lire les images. */
    private static Runnable tellSky(String when) {
        return () -> EriniumSpaceExample.LOGGER.info("[film] sky {}: time of day {}, {}", when,
                Minecraft.getInstance().level.getTimeOfDay(1.0f), space().localSky().map(sky -> "star "
                        + Math.round(Math.toDegrees(sky.starElevation())) + "°, worlds " + sky.worldVisibility()
                        + ", objects " + sky.objectVisibility()).orElse("no local sky"));
    }

    /**
     * Met l'heure de la nuit où cette chose est la plus haute dans le ciel de ce sol, et l'écrit au journal : certaines,
     * près de l'étoile, ne se lèvent jamais la nuit.
     */
    private static Runnable nightShowing(String ground, Supplier<SpacePos> thing) {
        return () -> {
            Minecraft mc = Minecraft.getInstance();
            SpacePos here = bodyAt(ground);
            SpacePos star = bodyAt("sun");
            long best = 18_000;
            double height = -2;
            // De 13 500 à 22 500 : l'étoile à plus de 12° sous l'horizon.
            for (long time = 13_500; time <= 22_500; time += 500) {
                double up = SkyFrame.of(star.relativeTo(here), mc.level.dimensionType().timeOfDay(time))
                        .local(thing.get().relativeTo(here)).y()
                        / thing.get().relativeTo(here).length();
                if (up > height) {
                    height = up;
                    best = time;
                }
            }
            EriniumSpaceExample.LOGGER.info("[film] night time {}, height {}°", best,
                    Math.round(Math.toDegrees(Math.asin(height))));
            say("time set " + best).run();
        };
    }

    /** Écrit au journal la hauteur d'un astre vu du sol d'un autre. */
    private static Runnable tellHeight(String ground, String body) {
        return () -> EriniumSpaceExample.LOGGER.info("[film] {} seen from {}: height {}°", body, ground,
                Math.round(Math.toDegrees(Math.asin(fromGround(ground, () -> bodyAt(body)).get().y))));
    }

    private static List<Shot> ciel() {
        Supplier<Vec3> sun = fromGround("home", () -> bodyAt("sun"));
        Supplier<Vec3> luna = fromGround("home", () -> bodyAt("moon"));
        Supplier<Vec3> terra = fromGround("moon", () -> bodyAt("home"));
        Supplier<Vec3> north = look(0.2, 0.45, -1);
        List<Shot> shots = new java.util.ArrayList<>(flat(
                setup("gamerule sendCommandFeedback false"),
                setup("gamerule doDaylightCycle false"),
                setup("gamerule doWeatherCycle false"),
                setup("weather clear"),
                new Shot("time set 1000", 4, 2, sun, "Terra, le matin : Hélios à la place du soleil du jeu"),
                act(tellSky("terra day"), 1.5, 2, luna, "Terra, le jour : Luna pâle dans le ciel"),
                new Shot("space event start eriniumspace_example:comet", 3, 2,
                        fromGround("home", Scenarios::cometAt), "Terra, le jour : la comète ne se voit pas"),
                act(nightShowing("home", Scenarios::cometAt), 3, 2, fromGround("home", Scenarios::cometAt),
                        "Terra, la nuit : la comète"),
                act(nightShowing("home", () -> bodyAt("moon")), 3, 2, luna, "Terra, la nuit : Luna et les étoiles"),
                act(tellSky("terra night"), 0.5, 2, north, "Terra, la nuit"),
                new Shot("time set 12500", 3, 2, sun, "Terra, le couchant"),
                go("eriniumspace_example:moon"),
                act(tellSky("luna"), 4, 2, fromGround("moon", () -> bodyAt("sun")), "Luna, sans air : Hélios")));
        // Quatre quarts de la journée lunaire (40 minutes, passées à 60 fois la vitesse) : Terra est levée à l'un d'eux.
        for (int quarter = 0; quarter < 4; quarter++) {
            shots.add(act(tellHeight("moon", "home"), 1.5, 2, terra, "Luna, quart " + (quarter + 1) + " : vers Terra, qui n'est pas toujours levée"));
            shots.add(new Shot("space time rate 60", 10, 0, null, ""));
            shots.add(new Shot("space time rate 1", 2, 0, null, ""));
        }
        return shots;
    }

    private static Runnable say(String command) {
        return () -> Minecraft.getInstance().player.connection.sendCommand(command);
    }

    /** Un astre engendré (sa surface nomme un modèle) tel que le client le connaît ; vide tant que le serveur ne l'a pas fait. */
    private static Optional<Body> generated() {
        return space().universe().bodies().stream()
                .filter(body -> body.surfaces().stream().anyMatch(surface -> surface.template().isPresent()))
                .min(java.util.Comparator.comparing(body -> body.id().toString()));
    }

    private static Surface planetSurface() {
        return generated().orElseThrow(() -> new IllegalStateException("no generated planet")).surfaces().get(0);
    }

    private static String planetWorld() {
        return planetSurface().dimension().toString();
    }

    /**
     * Le joueur passe dans ce monde : {@code spreadplayers} reste dans le monde où l'on est (Minecraft 1.20.1), c'est
     * {@code tp} dans un {@code execute in} qui change de monde ; on monte haut, puis on se pose sur le sol.
     */
    static List<Shot> go(String dimension) {
        return List.of(
                new Shot("execute in " + dimension + " run tp @s 0 200 0", 1.5, 0, null, ""),
                new Shot("execute in " + dimension + " run spreadplayers 0 0 1 8 false @s", 1.5, 0, null, ""));
    }

    /** Des plans et des listes de plans, mis bout à bout. */
    static List<Shot> flat(Object... items) {
        List<Shot> all = new java.util.ArrayList<>();
        for (Object item : items) {
            if (item instanceof Shot shot) {
                all.add(shot);
            } else {
                all.addAll((List<Shot>) item);
            }
        }
        return all;
    }

    private static boolean raining() {
        return Minecraft.getInstance().level.getRainLevel(1.0f) > 0.2f;
    }

    /** Tout ce qui se voit du lot 3, d'une traite : le texte de chaque plan dit ce que le serveur fait. */
    private static List<Shot> mondes() {
        Supplier<Vec3> platform = look(0.5, 0.05, 1);
        Supplier<Vec3> ahead = look(0, 0.35, 1);
        Supplier<Vec3> behind = look(0, 0.35, -1);
        Supplier<Vec3> horizon = look(0, 0.02, 1);
        Supplier<Vec3> sky = look(0.3, 0.25, 1);
        Supplier<Vec3> unfocused = look(-1, 0.05, -0.4);
        return flat(
                setup("gamerule sendCommandFeedback false"),
                setup("gamerule doDaylightCycle false"),
                setup("gamerule doWeatherCycle false"),
                setup("time set day"),
                // Une plate-forme de l'Overworld, capturée en plan.
                setup("execute in minecraft:overworld run tp @s 0 -60 0"),
                setup("fill 0 -61 3 6 -61 9 minecraft:quartz_block"),
                setup("setblock 3 -61 6 minecraft:gold_block"),
                setup("setblock 3 -60 6 eriniumspace_example:launch_pad"),
                setup("setblock 0 -60 3 minecraft:sea_lantern"),
                setup("setblock 6 -60 3 minecraft:sea_lantern"),
                setup("setblock 0 -60 9 minecraft:sea_lantern"),
                setup("setblock 6 -60 9 minecraft:sea_lantern"),
                setup("setblock 3 -60 9 minecraft:red_concrete"),
                new Shot(null, 1, 4, platform, "Une plate-forme bâtie dans l'Overworld"),
                new Shot("space base capture pad 0 -61 3 6 -59 9", 0.5, 3, platform,
                        "Le moteur la capture en plan (.bp) : la zone est verrouillée le temps de la lecture"),
                // Luna : son jour.
                go("eriniumspace_example:moon"),
                new Shot(null, 3, 4, horizon, "Luna : un monde qui a son propre jour (l'horloge de sa rotation)"),
                new Shot("space time rate 300", 0.2, 11, horizon, "Temps accéléré x300 : un jour de Luna dure 8 secondes")
                        .speed(1),
                setup("space time rate 1"),
                // Cinder : sa pluie.
                go("eriniumspace_example:cinder"),
                new Shot(null, 3, 3, sky, "Cinder : sa météo à elle, tirée d'un cycle (la loi du moteur)"),
                new Shot("space time rate 120", 0.2, 60, sky, "Temps accéléré x120 : on attend une averse")
                        .until(Scenarios::raining),
                new Shot(null, 0, 6, sky, "Une averse sur Cinder, qui n'est pas celle de l'Overworld"),
                setup("space time rate 1"),
                // Une planète engendrée, et son monde créé à la demande.
                new Shot(null, 0, 30, null, "Le générateur de l'exemple engendre des systèmes autour de Terra")
                        .until(() -> generated().isPresent()),
                act(() -> Minecraft.getInstance().player.connection.sendCommand("space surface prepare "
                        + generated().orElseThrow().id() + " " + planetSurface().id()), 2, 1, null,
                        "/space surface prepare : le monde de la planète n'existait pas, le moteur le crée"),
                act(() -> Minecraft.getInstance().player.connection.sendCommand("execute in " + planetWorld()
                        + " run tp @s 0 200 0"), 4, 0, null, ""),
                act(() -> Minecraft.getInstance().player.connection.sendCommand("execute in " + planetWorld()
                        + " run spreadplayers 0 0 1 8 false @s"), 4, 4, horizon,
                        "Une planète engendrée : son terrain n'est pas celui de Luna"),
                new Shot(null, 0, 4, unfocused, "Sa graine vient de celle de l'univers"),
                // La plate-forme, posée ici à son rythme, puis une autre annulée en route.
                act(() -> onPlanet = Minecraft.getInstance().player.position(), 0, 0.1, null, ""),
                new Shot("space base place pad ~-3 ~5 ~4 6", 0.5, 11, ahead,
                        "La plate-forme de l'Overworld, posée sur cette planète à 6 blocs par seconde"),
                new Shot("space base place pad ~-3 ~5 ~-12 2", 0.5, 5, behind,
                        "Une seconde pose, plus lente..."),
                new Shot("space base cancel", 0.2, 5, behind,
                        "Annulée en route : tout est défait, rien ne reste en l'air"),
                // Le monde se décharge, puis revient avec ce qu'on y a posé.
                go("eriniumspace_example:moon"),
                act(() -> Minecraft.getInstance().player.connection.sendCommand("space surface unload "
                        + generated().orElseThrow().id() + " " + planetSurface().id()), 3, 2, horizon,
                        "Plus personne sur la planète : son monde se décharge et se sauve"),
                act(() -> Minecraft.getInstance().player.connection.sendCommand("space surface prepare "
                        + generated().orElseThrow().id() + " " + planetSurface().id()), 3, 1, horizon,
                        "Le moteur le rouvre à la demande..."),
                act(() -> Minecraft.getInstance().player.connection.sendCommand("execute in " + planetWorld()
                        + " run tp @s " + onPlanet.x + " " + onPlanet.y + " " + onPlanet.z), 4, 7, ahead,
                        "...et la plate-forme posée est toujours là"));
    }

    // Le skiff : décollage d'un pas de tir, zone de vol, croisière, approche et pose sur la Lune, par le pilote automatique.

    /** Hauteur du joueur au départ, retenue par le plan du pas de tir. */
    private static double groundY;

    static String dimension() {
        return Minecraft.getInstance().level.dimension().location().getPath();
    }

    /** Le skiff où se trouve le joueur, tel que le client le connaît. */
    private static Optional<VesselView> aboard() {
        Minecraft mc = Minecraft.getInstance();
        return SpaceClientApi.get().flatMap(space -> space.vessels().stream()
                .filter(vessel -> vessel.type().equals(Ids.SKIFF))
                .filter(vessel -> vessel.crew().stream().anyMatch(member -> member.entity().equals(mc.player.getUUID())))
                .findFirst());
    }

    /** Distance du joueur au centre d'un astre, en mètres (infinie tant que le client ne la sait pas). */
    private static double metresTo(String body) {
        ClientSpace space = space();
        return space.viewpoint().map(Pose::position).flatMap(from -> space.poseOf(Ref.body(Ids.id(body)))
                .map(pose -> pose.position().distanceTo(from))).orElse(Double.POSITIVE_INFINITY);
    }

    private static BooleanSupplier closerThan(String body, double kilometres) {
        return () -> metresTo(body) < kilometres * 1000;
    }

    private static boolean landedOnMoon() {
        return dimension().equals("moon") && aboard().flatMap(VesselView::state)
                .filter(state -> state instanceof VesselState.Landed).isPresent();
    }

    private static Shot skiffShot(String command, double settle, double seconds, CameraType view, String caption) {
        return new Shot(command, settle, seconds, null, caption).camera(view);
    }

    /**
     * Du pas de tir à la Lune, par le pilote automatique, vu du siège passager puis de dehors (la vue de poursuite
     * d'AxionEngine, que F5 appelle). Le trajet entier dure plus de cinq minutes : la croisière est accélérée (la légende
     * le dit), le décollage est au ralenti et la descente en temps réel.
     */
    private static List<Shot> skiff() {
        CameraType inside = CameraType.FIRST_PERSON;
        CameraType behind = CameraType.THIRD_PERSON_BACK;
        return start(
                new Shot("setblock ~ ~ ~3 eriniumspace_example:launch_pad",
                        () -> groundY = Minecraft.getInstance().player.getY(), 1, 3, at(pad()), "Le pas de tir")
                        .camera(inside),
                skiffShot("space skiff spawn", 3, 6, inside, "/space skiff spawn : le skiff se pose sur le pas de tir"),
                new Shot("space skiff board passenger", 0.5, 20, null,
                        "/space skiff board passenger : on prend le siège passager").until(() -> aboard().isPresent()),
                new Shot(null, 0, 4, null, "L'affichage : carburant, batterie, distance à l'astre"),
                skiffShot(null, 0, 8, behind, "F5 : la vue de poursuite, de dehors").orbit(25),
                skiffShot("space skiff goto eriniumspace_example:moon", 0.5, 40, behind,
                        "/space skiff goto : le pilote automatique vise la Lune. Décollage au ralenti x0,5")
                        .speed(0.5).until(() -> Minecraft.getInstance().player.getY() > groundY + 40),
                skiffShot(null, 0, 120, behind, "La montée vers l'espace (accélérée x2)").speed(2)
                        .until(() -> dimension().equals("flight")),
                skiffShot(null, 0, 8, behind, "La zone de vol : plus d'air, plus de pesanteur").orbit(20),
                skiffShot(null, 0, 200, behind, "Croisière vers la Lune, accélérée x12").speed(12).orbit(1.5)
                        .until(closerThan("moon", 70)),
                skiffShot(null, 0, 200, inside, "Croisière vue du siège, accélérée x12").speed(12)
                        .until(closerThan("moon", 45)),
                skiffShot(null, 0, 200, behind, "Croisière, accélérée x12").speed(12).orbit(1.5)
                        .until(closerThan("moon", 20)),
                skiffShot(null, 0, 120, behind, "L'approche de la Lune, accélérée x4").speed(4).orbit(3)
                        .until(closerThan("moon", 9)),
                skiffShot(null, 0, 120, behind, "Le freinage et la descente").orbit(2)
                        .until(Scenarios::landedOnMoon),
                skiffShot(null, 0, 12, behind, "Posé sur la Lune").orbit(30),
                skiffShot(null, 0, 5, inside, "Posé sur la Lune, vu du siège"));
    }
}
