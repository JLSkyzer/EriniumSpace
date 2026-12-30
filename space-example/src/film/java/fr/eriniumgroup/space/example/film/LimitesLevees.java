package fr.eriniumgroup.space.example.film;

import static fr.eriniumgroup.space.example.film.Environnement.await;
import static fr.eriniumgroup.space.example.film.Environnement.film;
import static fr.eriniumgroup.space.example.film.Environnement.hidden;
import static fr.eriniumgroup.space.example.film.Environnement.live;
import static fr.eriniumgroup.space.example.film.Environnement.onServer;
import static fr.eriniumgroup.space.example.film.Environnement.server;
import static fr.eriniumgroup.space.example.film.Environnement.text;
import static fr.eriniumgroup.space.example.film.Environnement.tidy;
import static fr.eriniumgroup.space.example.film.Environnement.untilMorning;
import static fr.eriniumgroup.space.example.film.Environnement.view;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.spaceevents.ScenarioProgress;
import fr.eriniumgroup.space.api.spaceevents.ScenarioStart;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Air;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Quaternionf;

/**
 * Le film des limites levées : ce qu'un mod peut faire maintenant et que le moteur lui refusait. Chaque scène a son
 * coin du monde et ne dépend d'aucune autre : {@code limites} les filme toutes, {@code limites-<scène>} une seule.
 */
final class LimitesLevees {
    private static final Id TERRA = new Id("minecraft", "overworld");
    private static final Id LUNA = Ids.id("moon");

    private static volatile UUID buggy;
    private static volatile UUID winch;
    private static volatile Assembly load;
    private static volatile int moonY;
    private static volatile int roomY;
    private static volatile UUID zone;
    private static volatile Zone room;
    private static volatile UUID meteor;
    private static volatile UUID second;

    private LimitesLevees() {
    }

    static List<Shot> shots(String name) {
        return Scenarios.flat(opening(), switch (name) {
            case "limites" -> Scenarios.flat(convoy(), meteors(), gravity(), weather(), protection(), sealed(),
                    scenarios(), commands());
            case "limites-convoi" -> convoy();
            case "limites-meteores" -> meteors();
            case "limites-pesanteur" -> gravity();
            case "limites-meteo" -> weather();
            case "limites-protection" -> protection();
            case "limites-piece" -> sealed();
            case "limites-scenarios" -> scenarios();
            case "limites-commandes" -> commands();
            default -> throw new IllegalArgumentException("unknown film scenario " + name);
        });
    }

    // Outils

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static void send(String command) {
        mc().player.connection.sendCommand(command);
    }

    private static SpaceService space(MinecraftServer server) {
        return SpaceApi.require(server);
    }

    /** Un repère dans le journal : le montage sait où commence chaque scène. */
    private static Shot scene(String name) {
        return hidden(() -> EriniumSpaceExample.LOGGER.info("[film] scene {}", name), 0);
    }

    /** La caméra libre à cette place, tournée vers ce point. */
    private static List<Shot> camera(double x, double y, double z, double tx, double ty, double tz) {
        return List.of(hidden("gamemode spectator", 0.2),
                hidden("tp @s " + x + " " + y + " " + z + " facing " + tx + " " + ty + " " + tz, 1));
    }

    /** Attend, sans filmer, que le serveur dise oui. */
    private static Shot until(BiFunction<MinecraftServer, ServerPlayer, Boolean> check, double atMost) {
        AtomicBoolean done = new AtomicBoolean();
        AtomicBoolean pending = new AtomicBoolean();
        return await(() -> {
            if (!done.get() && pending.compareAndSet(false, true)) {
                server((server, player) -> {
                    try {
                        done.set(check.apply(server, player));
                    } finally {
                        pending.set(false);
                    }
                });
            }
            return done.get();
        }, atMost);
    }

    /** Un geste fait une fois, à tant de secondes du début du plan. */
    private static DoubleConsumer at(double seconds, Runnable gesture) {
        AtomicBoolean done = new AtomicBoolean();
        return time -> {
            if (time >= seconds && done.compareAndSet(false, true)) {
                gesture.run();
            }
        };
    }

    private static DoubleConsumer each(DoubleConsumer... gestures) {
        return time -> {
            for (DoubleConsumer gesture : gestures) {
                gesture.accept(time);
            }
        };
    }

    private static Shot shot(double settle, double seconds, String caption) {
        return film(settle, seconds, null, caption);
    }

    /** Montre ou cache l'interface du jeu (les compteurs d'un engin gêneraient les sous-titres). */
    private static Shot gui(boolean shown) {
        return hidden(() -> mc().options.hideGui = !shown, 0.2);
    }

    private static Shot chat(boolean shown) {
        return hidden(() -> {
            mc().gui.getChat().clearMessages(false);
            mc().options.chatVisibility().set(shown ? ChatVisiblity.FULL : ChatVisiblity.HIDDEN);
        }, 0.3);
    }

    /**
     * Le joueur debout à cette place, en créatif et sans interface : un spectateur ne fait ni pousser l'herbe ni tomber la
     * foudre autour de lui.
     */
    private static List<Shot> stand(double x, double y, double z, double tx, double ty, double tz) {
        return List.of(hidden("gamemode creative", 0.2), gui(false),
                hidden("tp @s " + x + " " + y + " " + z + " facing " + tx + " " + ty + " " + tz, 1));
    }

    private static List<Shot> opening() {
        return Scenarios.flat(
                hidden("gamerule sendCommandFeedback false", 0.3), hidden("gamerule doDaylightCycle false", 0.3),
                hidden("gamerule doWeatherCycle false", 0.3), hidden("gamerule doMobSpawning false", 0.3),
                hidden("gamerule announceAdvancements false", 0.3), hidden("gamerule showDeathMessages false", 0.3),
                hidden("gamerule keepInventory true", 0.3), hidden("weather clear", 0.3),
                hidden("gamerule doMobLoot false", 0.3), hidden("gamerule randomTickSpeed 0", 0.3),
                hidden("clear @s", 0.2),
                hidden("time set noon", 0.3), hidden("tp @s 0 -60 0", 3), tidy());
    }

    // 1. Ce qui est amarré ou attelé suit, d'un bloc

    private static PilotableBody body(SpaceService space, UUID vessel) {
        return space.vessels().bodyOf(vessel).filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast)
                .orElse(null);
    }

    private static Assembly assembly(SpaceService space, UUID vessel) {
        PilotableBody body = body(space, vessel);
        return body == null ? null
                : body.key().flatMap(key -> AxionApi.get().assemblies().byId(key)).orElse(null);
    }

    private static boolean simulated(Assembly assembly) {
        return assembly != null && assembly.isValid() && assembly.massProperties().isPresent();
    }

    private static UUID craft(SpaceService space, ServerPlayer player, Id type, double x, double z) {
        return space.vessels().request(type).owner(Owner.player(player.getUUID())).name(Label.literal("Film"))
                .landed(Ids.id("home"), Surface.MAIN, new WorldPos(TERRA, new Vec3d(x, -59.5, z), Quat.IDENTITY))
                .create().id();
    }

    private static void place(double x, double z) {
        server((server, player) -> space(server).vessels().land(buggy, Ids.id("home"), Surface.MAIN,
                new WorldPos(TERRA, new Vec3d(x, -59.5, z), Quat.IDENTITY)));
    }

    /** Une dalle lisse sur la Lune, gardée chargée ; {@return la hauteur de son bloc}. */
    private static int platform(ServerLevel level, int cx, int cz, int half) {
        level.getChunk(cx >> 4, cz >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, cx, cz);
        for (int x = cx - half; x <= cx + half; x++) {
            for (int z = cz - half; z <= cz + half; z++) {
                level.setBlock(new BlockPos(x, y - 1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
                level.setBlock(new BlockPos(x, y, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
                for (int up = 1; up <= 12; up++) {
                    level.setBlock(new BlockPos(x, y + up, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        for (int x = (cx - half) >> 4; x <= (cx + half) >> 4; x++) {
            for (int z = (cz - half) >> 4; z <= (cz + half) >> 4; z++) {
                level.setChunkForced(x, z, true);
            }
        }
        return y;
    }

    private static List<Shot> convoy() {
        return Scenarios.flat(
                scene("convoi"),
                camera(10, -56, -4, 0, -59.5, -4),
                onServer((server, player) -> {
                    buggy = craft(space(server), player, LimitesRules.BUGGY, 0.5, 0.5);
                    winch = craft(space(server), player, LimitesRules.WINCH, 0.5, 4.5);
                }, 1),
                until((server, player) -> simulated(assembly(space(server), buggy))
                        && simulated(assembly(space(server), winch)), 20),
                onServer((server, player) -> EriniumSpaceExample.LOGGER.info("[film] docked: {}",
                        space(server).vessels().dock(buggy, "attelage", winch, "sortie_cable")), 2),
                tidy(),
                shot(0.5, 6, "Erinium Space, limites levées. D'abord : un buggy amarré à un treuil"),
                shot(0, 6, "Le mod pose le buggy ailleurs : ce qui est amarré suit, d'un seul bloc")
                        .each(at(1.5, () -> place(0.5, -11.5))),
                hidden(() -> LimitesRules.leaveBehind = true, 0.2),
                shot(0, 6, "Ou le mod décide de laisser le treuil sur place : le buggy part seul")
                        .each(at(1.5, () -> place(-4.5, -2.5))),
                onServer((server, player) -> {
                    LimitesRules.leaveBehind = false;
                    space(server).vessels().remove(buggy);
                    space(server).vessels().remove(winch);
                }, 1),
                // Une charge qui n'est pas un véhicule, un pilote à bord, et la Lune.
                hidden("execute in eriniumspace_example:moon run tp @s 0 160 0", 4),
                onServer((server, player) -> moonY = platform(player.serverLevel(), 0, 0, 16), 2),
                hidden("execute in minecraft:overworld run tp @s 30 -55 10", 4),
                onServer((server, player) -> {
                    buggy = craft(space(server), player, LimitesRules.BUGGY, 30.5, 0.5);
                    load = AxionApi.get().assemblies().spawn(player.serverLevel(),
                            new DefinitionRef(ResourceLocation.fromNamespaceAndPath("axion", "example/winch_rope")),
                            new net.minecraft.world.phys.Vec3(30.5, -59.5, 4.5), new Quaternionf());
                }, 1),
                until((server, player) -> simulated(assembly(space(server), buggy)) && simulated(load), 20),
                onServer((server, player) -> {
                    EriniumSpaceExample.LOGGER.info("[film] load tied: {}", assembly(space(server), buggy).attachments()
                            .attach("attelage", load, "sortie_cable", "rope").attached());
                    player.setGameMode(GameType.CREATIVE);
                    EriniumSpaceExample.LOGGER.info("[film] seated: {}",
                            body(space(server), buggy).sit("conducteur", player));
                }, 3),
                view(CameraType.THIRD_PERSON_BACK),
                gui(false),
                tidy(),
                shot(0.5, 6, "Autre cas : une simple charge attachée (pas un véhicule), et un pilote à bord")
                        .orbit(9),
                onServer((server, player) -> space(server).vessels().land(buggy, Ids.id("moon"), Surface.MAIN,
                        new WorldPos(LUNA, new Vec3d(0.5, moonY + 1.5, 0.5), Quat.IDENTITY)), 1),
                await(() -> mc().level != null && mc().level.dimension().location().getPath().equals("moon"), 40),
                hidden(() -> { }, 4),
                untilMorning(),
                view(CameraType.THIRD_PERSON_BACK),
                shot(1, 8, "Tout est passé sur la Lune d'un coup : l'engin, la charge et le pilote").orbit(12),
                onServer((server, player) -> {
                    body(space(server), buggy).unseat(player);
                    player.stopRiding();
                    space(server).vessels().remove(buggy);
                    load.remove();
                }, 1),
                view(CameraType.FIRST_PERSON),
                gui(true),
                hidden("gamemode spectator", 0.3),
                hidden("execute in minecraft:overworld run tp @s 0 -40 0", 4));
    }

    // 2. Les météorites

    private static UUID hurl(ServerLevel level, double x, double y, double z, double vx, double vy, double vz,
            double mass, double radius, int particles, Id trajectory, Id crater) {
        MeteorSpec.Builder spec = MeteorSpec
                .builder(Ids.METEOR, new Vec3d(x, y, z), new Vec3d(vx, vy, vz), mass, radius)
                .block("minecraft:magma_block").particle("minecraft:flame", particles).seed(11L);
        if (trajectory != null) {
            spec.trajectory(trajectory);
        }
        if (crater != null) {
            spec.crater(crater);
        }
        return SpaceApi.require(level.getServer()).meteors().spawn(level, spec.build()).id();
    }

    private static String flight(MinecraftServer server, UUID id) {
        return id == null ? "" : space(server).meteors().get(id).map(one -> one.state() == Meteor.State.IMPACTED
                ? "au sol" : text("en vol, %.0f m/s", one.velocity().length())).orElse("au sol");
    }

    private static List<Shot> house(int x) {
        return List.of(
                hidden("fill " + (x - 2) + " -60 -2 " + (x + 2) + " -57 2 minecraft:stone_bricks hollow", 0.3),
                hidden("fill " + (x - 2) + " -56 -2 " + (x + 2) + " -56 2 minecraft:dark_oak_planks", 0.3),
                hidden("fill " + (x - 1) + " -59 2 " + (x + 1) + " -58 2 minecraft:glass", 0.3));
    }

    private static List<Shot> cows(int x) {
        String tags = " {NoAI:1b,PersistenceRequired:1b,Rotation:[0f,0f]}";
        return List.of(
                hidden("kill @e[type=!minecraft:player]", 1.5),
                hidden("summon minecraft:cow " + (x - 2.5) + " -60 0.5" + tags, 0.2),
                hidden("summon minecraft:cow " + (x + 0.5) + " -60 0.5" + tags, 0.2),
                hidden("summon minecraft:cow " + (x + 3.5) + " -60 0.5" + tags, 1),
                tidy());
    }

    /** La même météorite rasante, du même point, vers les vaches. */
    private static Shot graze(int x, String caption) {
        return shot(0.5, 6, caption).each(at(0.8, () -> server((server, player) -> meteor = hurl(player.serverLevel(),
                x - 16, -56.6, 0.5, 9, -1.2, 0, 500, 0.8, 8, LimitesRules.STRAIGHT, null))));
    }

    private static List<Shot> meteors() {
        AtomicBoolean never = new AtomicBoolean();
        return Scenarios.flat(
                scene("meteores"),
                camera(600, -51, 34, 600, -55, 0),
                hidden(() -> { }, 4),
                house(600),
                tidy(),
                // Déviée en vol
                shot(0.5, 9, "Une météorite file sur la maison... en plein vol, le mod la dévie")
                        .each(each(
                                at(0.8, () -> server((server, player) -> meteor = hurl(player.serverLevel(),
                                        572, -33, 0, 14, -13, 0, 1500, 1.5, 25, LimitesRules.STRAIGHT, null))),
                                at(1.8, () -> server((server, player) -> space(server).meteors().get(meteor)
                                        .ifPresent(one -> one.setVelocity(new Vec3d(15, -6, 0)))))))
                        .readout(live((server, player) -> "Météorite : " + flight(server, meteor))),
                // Les animaux
                camera(640, -55, 15, 640, -59, 0),
                hidden(() -> { }, 4),
                cows(640),
                graze(640, "Des vaches sur son chemin : par défaut, elle les traverse et tombe plus loin"),
                cows(640),
                onServer((server, player) -> {
                    space(server).settings().set("meteors.stopAtEntities", true);
                    LimitesRules.hit = LimitesRules.Hit.KILL;
                }, 0.3),
                graze(640, "Avec un réglage, elle s'arrête sur la première (le mod choisit ce qu'elle lui fait)"),
                onServer((server, player) -> {
                    space(server).settings().reset("meteors.stopAtEntities");
                    LimitesRules.hit = LimitesRules.Hit.BURN;
                }, 0.3),
                cows(640),
                graze(640, "Ou bien elle traverse en mettant le feu : le mod répond à chaque rencontre"),
                onServer((server, player) -> LimitesRules.hit = LimitesRules.Hit.NOTHING, 0.2),
                hidden("kill @e[type=!minecraft:player]", 1),
                // Grosse et rapide
                camera(722, -30, 50, 718, -60, 0),
                hidden(() -> { }, 5),
                tidy(),
                shot(0.5, 1.7, "30 tonnes à 300 m/s (au ralenti) : avant, elle se consumait en route...")
                        .each(at(0.4, () -> server((server, player) -> meteor = hurl(player.serverLevel(),
                                665, 68, 0, 118, -275, 0, 30_000, 3, 150, null, null))))
                        .speed(0.3),
                shot(0, 6, "...maintenant elle atteint le sol et creuse son cratère"),
                // Les protections
                camera(830, -46, 30, 830, -57, 0),
                hidden(() -> { }, 4),
                house(820),
                house(840),
                onServer((server, player) -> {
                    for (int x : new int[] {820, 840}) {
                        space(server).regions().request(LimitesRules.HOUSE)
                                .at(TERRA, List.of(new Box(x - 3, -62, -3, x + 3, -50, 3)))
                                .owner(Owner.player(UUID.randomUUID())).name(Label.literal("Film " + x)).create();
                    }
                    meteor = null;
                    second = null;
                }, 0.5),
                tidy(),
                shot(0.5, 8, "Deux maisons protégées. À droite, le mod autorise son cratère à passer outre")
                        .each(at(1.5, () -> server((server, player) -> {
                            meteor = hurl(player.serverLevel(), 820.5, -24, 0.5, 0, -24, 0, 2000, 1.2, 25,
                                    LimitesRules.STRAIGHT, null);
                            second = hurl(player.serverLevel(), 840.5, -24, 0.5, 0, -24, 0, 2000, 1.2, 25,
                                    LimitesRules.STRAIGHT, LimitesRules.PIERCE);
                        }))));
    }

    // 3. La pesanteur

    private static List<Shot> things(String... entries) {
        return java.util.Arrays.stream(entries).map(entry -> hidden("summon " + entry, 0.1)).toList();
    }

    private static String item(String id, double x, double z) {
        return "minecraft:item " + x + " -60 " + z + " {Item:{id:\"minecraft:" + id
                + "\",Count:1b},PickupDelay:32767,Age:-32768}";
    }

    private static void pull(MinecraftServer server, double x, double gravity) {
        CompoundTag data = EnvironmentOverride.data(Environment.builder().gravity(gravity).build());
        zone = space(server).zones().create(EnvironmentOverride.TYPE,
                new Anchor(Ref.level(TERRA), Motion.fixed(x, -60, 0.5)),
                ZoneShapes.box(new Vec3d(-4, -1, -4.5), new Vec3d(4.5, 11, 4.5)), data).id();
    }

    private static Supplier<String> gravities(int inside, int outside) {
        return live((server, player) -> {
            ServerLevel level = player.serverLevel();
            return text("Sur le violet : %.1f m/s²\nSur le gris : %.1f m/s²",
                    space(server).environment().at(level, new BlockPos(inside, -59, 0)).gravity(),
                    space(server).environment().at(level, new BlockPos(outside, -59, 0)).gravity());
        });
    }

    private static List<Shot> floors(int x) {
        return List.of(
                hidden("fill " + (x - 4) + " -61 -4 " + (x + 4) + " -61 4 minecraft:purple_concrete", 0.3),
                hidden("fill " + (x + 7) + " -61 -4 " + (x + 13) + " -61 4 minecraft:light_gray_concrete", 0.3));
    }

    private static List<Shot> gravity() {
        return Scenarios.flat(
                scene("pesanteur"),
                camera(1204, -55, 17, 1204, -57, 0),
                hidden(() -> { }, 4),
                floors(1200),
                things("minecraft:pig 1198 -60 0", "minecraft:pig 1201 -60 -2", "minecraft:sheep 1203 -60 1",
                        "minecraft:boat 1199 -60 2.5", "minecraft:minecart 1201.5 -60 2.5",
                        "minecraft:armor_stand 1197 -60 -1 {ShowArms:1b}", item("apple", 1199.5, 1),
                        item("diamond", 1200.5, 0.5), item("gold_ingot", 1202, -0.5),
                        "minecraft:pig 1209 -60 0", "minecraft:boat 1211 -60 2.5",
                        "minecraft:armor_stand 1208 -60 -1", item("apple", 1210, 1)),
                hidden(() -> { }, 2),
                tidy(),
                shot(0, 11, "Pesanteur négative sur le violet : bêtes, bateau, wagonnet, objets s'envolent")
                        .each(at(2, () -> server((server, player) -> pull(server, 1200.5, -1.5))))
                        .readout(gravities(1200, 1209)),
                hidden("kill @e[type=!minecraft:player]", 0.5),
                hidden("gamemode creative", 0.3),
                gui(false),
                onServer((server, player) -> space(server).zones().remove(zone), 0.5),
                hidden("tp @s 1200.5 -60 0.5 180 30", 2),
                view(CameraType.THIRD_PERSON_BACK),
                tidy(),
                film(0, 8, Scenarios.look(0, -0.65, -1), "Le joueur aussi : la même zone le soulève")
                        .each(at(1.5, () -> server((server, player) -> pull(server, 1200.5, -0.8))))
                        .readout(() -> text("Hauteur : %.0f blocs", Math.max(0, mc().player.getY() + 60))),
                view(CameraType.FIRST_PERSON),
                gui(true),
                onServer((server, player) -> space(server).zones().remove(zone), 0.5),
                // Faible pesanteur
                camera(1256, -54, 19, 1256, -56, 0),
                hidden(() -> { }, 4),
                floors(1252),
                onServer((server, player) -> pull(server, 1252.5, 1.2), 0.5),
                tidy(),
                shot(0, 7, "Faible pesanteur sur le violet : ils tombent au ralenti ; à côté, ils sont déjà au sol")
                        .each(at(1, () -> List.of("boat 1250 -50 1", "minecart 1254 -50 0",
                                "boat 1261 -50 1", "minecart 1265 -50 0").forEach(what -> send(
                                        "summon minecraft:" + what))))
                        .readout(gravities(1252, 1262)),
                onServer((server, player) -> space(server).zones().remove(zone), 0.5),
                hidden("kill @e[type=!minecraft:player]", 0.5));
    }

    // 4. La météo

    private static void weather(ResourceLocation world, Id law, float rain, float thunder) {
        server((server, player) -> {
            CompoundTag params = new CompoundTag();
            params.putFloat("rain", rain);
            params.putFloat("thunder", thunder);
            space(server).dimensions().setWeather(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, world), law, params);
        });
    }

    private static void rain(float rain, float thunder) {
        weather(Level.OVERWORLD.location(), new Id("eriniumspace", "fixed_weather"), rain, thunder);
    }

    private static String sky() {
        float rain = mc().level.getRainLevel(1);
        float thunder = mc().level.getThunderLevel(1);
        return thunder > 0.5f ? text("Pluie : %.0f %%\nOrage : %.0f %%", rain * 100, thunder * 100)
                : text("Pluie : %.0f %%", rain * 100);
    }

    private static List<Shot> weather() {
        return Scenarios.flat(
                scene("meteo"),
                stand(1800.5, -60, 6, 1800.5, -55.5, -14),
                hidden(() -> { }, 4),
                hidden("fill 1776 -60 -14 1824 -51 -14 minecraft:black_concrete", 1),
                tidy(),
                hidden(() -> rain(0.25f, 0), 4),
                shot(0, 5, "Un mod décide de la pluie, force exacte : ici, une bruine").readout(LimitesLevees::sky),
                shot(0, 7, "Puis une averse : la pluie monte jusqu'à la force demandée")
                        .each(at(0.5, () -> rain(1, 0))).readout(LimitesLevees::sky),
                hidden(() -> weather(Level.OVERWORLD.location(), LimitesRules.GUSTS, 0, 0), 2),
                shot(0, 12, "Ou une loi écrite par le mod : des grains qui vont et viennent")
                        .readout(LimitesLevees::sky),
                hidden(() -> rain(1, 1), 7),
                shot(0, 8, "Ou l'orage : le ciel entier s'assombrit").readout(LimitesLevees::sky),
                hidden(() -> weather(Level.OVERWORLD.location(), null, 0, 0), 0.3),
                hidden("weather clear", 0.3),
                // Au-dessus du toit du Nether
                hidden("gamemode spectator", 0.2),
                hidden("execute in minecraft:the_nether run tp @s 0 133 6", 6),
                hidden("fillbiome -16 128 -16 16 143 16 minecraft:plains", 1),
                hidden("fill -16 127 -16 16 127 16 minecraft:glowstone", 1),
                hidden("fill -16 128 -9 16 136 -9 minecraft:quartz_block", 1),
                stand(0.5, 128, 4, 0.5, 131, -9),
                tidy(),
                hidden(() -> weather(Level.NETHER.location(), new Id("eriniumspace", "fixed_weather"), 1, 1), 7),
                shot(0, 8, "Même au-dessus du Nether, qui n'a pas de ciel : il pleut (biome de plaine ajouté)")
                        .readout(LimitesLevees::sky),
                hidden(() -> weather(Level.NETHER.location(), null, 0, 0), 0.3),
                hidden("gamemode spectator", 0.2),
                gui(true),
                hidden("execute in minecraft:overworld run tp @s 1800 -40 0", 4));
    }

    // 5. Les protections

    private static List<Shot> things(int x, String floor) {
        return List.of(
                hidden("fill " + (x - 6) + " -61 -7 " + (x + 6) + " -61 7 minecraft:" + floor, 0.3),
                hidden("summon minecraft:pig " + (x - 3) + " -60 0 {NoAI:1b,PersistenceRequired:1b}", 0.2),
                hidden("summon minecraft:boat " + (x + 3) + " -60 0", 0.2),
                hidden("summon minecraft:armor_stand " + x + " -60 -3 {ShowArms:1b}", 0.2),
                hidden("fill " + x + " -60 3 " + x + " -59 3 minecraft:oak_planks", 0.2),
                hidden("summon minecraft:item_frame " + x + " -59 4 {Facing:3b,Item:{id:\"minecraft:diamond\","
                        + "Count:1b}}", 0.4));
    }

    private static Supplier<String> health() {
        return () -> text("Vie : %.0f / 20", Math.ceil(mc().player.getHealth()));
    }

    private static String zombie(double x, double z) {
        return "summon minecraft:zombie " + x + " -60 " + z
                + " {PersistenceRequired:1b,ArmorItems:[{},{},{},{id:\"minecraft:iron_helmet\",Count:1b}]}";
    }

    private static List<Shot> protection() {
        return Scenarios.flat(
                scene("protection"),
                camera(2400, -50, 19, 2400, -59, -1),
                hidden(() -> { }, 4),
                things(2390, "lime_concrete"),
                things(2410, "red_concrete"),
                onServer((server, player) -> space(server).regions().request(LimitesRules.SAFE)
                        .at(TERRA, List.of(new Box(2383, -63, -8, 2397, -45, 8)))
                        .owner(Owner.player(UUID.randomUUID())).name(Label.literal("Zone sûre")).create(), 0.5),
                tidy(),
                shot(0.5, 9, "La même TNT des deux côtés. En vert, zone sûre : rien n'est blessé ni cassé")
                        .each(at(2, () -> {
                            send("summon minecraft:tnt 2390 -60 0 {Fuse:40}");
                            send("summon minecraft:tnt 2410 -60 0 {Fuse:40}");
                        })),
                // Un zombie
                hidden("kill @e[type=!minecraft:player]", 1),
                hidden("difficulty normal", 0.5),
                hidden("gamemode survival", 0.3),
                gui(false),
                hidden("tp @s 2389.5 -60 -3 180 20", 2),
                view(CameraType.THIRD_PERSON_BACK),
                hidden(zombie(2392.5, -4), 0.2),
                tidy(),
                shot(0, 8, "Un zombie attaque dans la zone sûre : pas un seul dégât").readout(health()),
                hidden("kill @e[type=minecraft:zombie]", 1),
                hidden("tp @s 2429.5 -60 -3 180 20", 3),
                hidden(zombie(2432.5, -4), 0.2),
                tidy(),
                shot(0, 6, "Le même zombie dehors : ça fait mal").readout(health()),
                view(CameraType.FIRST_PERSON),
                hidden("gamemode creative", 0.3),
                hidden("kill @e[type=minecraft:zombie]", 0.5),
                hidden("difficulty peaceful", 0.3),
                // Ce qui pousse tout seul
                hidden("tp @s 2464 -40 14", 4),
                hidden("fill 2461 -61 -11 2479 -61 7 minecraft:dirt", 1),
                // Un cadre de tapis, qui n'arrête pas l'herbe : seule la région le fait.
                hidden("fill 2465 -60 -7 2475 -60 -7 minecraft:white_carpet", 0.2),
                hidden("fill 2465 -60 3 2475 -60 3 minecraft:white_carpet", 0.2),
                hidden("fill 2465 -60 -6 2465 -60 2 minecraft:white_carpet", 0.2),
                hidden("fill 2475 -60 -6 2475 -60 2 minecraft:white_carpet", 0.2),
                onServer((server, player) -> space(server).regions().request(LimitesRules.NATURAL)
                        .at(TERRA, List.of(new Box(2466, -63, -6, 2474, -55, 2)))
                        .owner(Owner.player(UUID.randomUUID())).name(Label.literal("Jardin")).create(), 0.5),
                hidden("fill 2469 -49 13 2471 -49 15 minecraft:glass", 0.3),
                stand(2470, -48, 14, 2470, -61, -3),
                hidden(() -> { }, 4),
                tidy(),
                shot(0, 10, "L'herbe qui pousse toute seule s'arrête au bord d'une région protégée (cadre blanc)")
                        .each(at(1, () -> send("gamerule randomTickSpeed 700"))),
                hidden("gamerule randomTickSpeed 0", 0.3),
                gui(true));
    }

    // 6. Une pièce étanche

    private static String sealedState(MinecraftServer server, ServerPlayer player) {
        if (room == null) {
            return "";
        }
        double pressure = space(server).environment()
                .at(player.serverLevel(), new BlockPos(80, roomY + 1, 80)).pressure();
        return text("Pièce : %s\nPression dedans : %.0f kPa",
                space(server).volumes().leaking(room) ? "percée" : "étanche", pressure);
    }

    private static List<Shot> sealed() {
        return Scenarios.flat(
                scene("piece"),
                hidden("gamemode spectator", 0.2),
                hidden("execute in eriniumspace_example:moon run tp @s 80 170 80", 4),
                onServer((server, player) -> {
                    ServerLevel level = player.serverLevel();
                    roomY = platform(level, 80, 80, 12);
                    for (int x = -3; x <= 3; x++) {
                        for (int z = -3; z <= 3; z++) {
                            for (int y = 0; y <= 4; y++) {
                                BlockPos at = new BlockPos(80 + x, roomY + y, 80 + z);
                                boolean wall = Math.abs(x) == 3 || Math.abs(z) == 3 || y == 4;
                                boolean post = Math.abs(x) == 3 && Math.abs(z) == 3;
                                level.setBlockAndUpdate(at, y == 0 || post ? Blocks.IRON_BLOCK.defaultBlockState()
                                        : wall ? Blocks.GLASS.defaultBlockState() : Blocks.AIR.defaultBlockState());
                            }
                        }
                    }
                }, 2),
                // Hors du mur, un piston tourné vers le bas tient un bloc de fer juste au-dessus de la future brèche.
                onServer((server, player) -> {
                    ServerLevel level = player.serverLevel();
                    level.setBlockAndUpdate(new BlockPos(84, roomY + 4, 80), Blocks.PISTON.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,
                                    net.minecraft.core.Direction.DOWN));
                    level.setBlockAndUpdate(new BlockPos(84, roomY + 3, 80), Blocks.IRON_BLOCK.defaultBlockState());
                }, 1),
                onServer((server, player) -> {
                    ServerLevel level = player.serverLevel();
                    room = space(server).volumes().pressurize(level, new BlockPos(80, roomY + 1, 80),
                            Air.indoors(Environment.builder()).build());
                    player.teleportTo(level, 90, roomY + 4.5, 89, 0, 0);
                }, 2),
                untilMorning(),
                hidden(() -> send("tp @s 89.5 " + (roomY + 5) + " 88.5 facing 82 " + (roomY + 1.5) + " 80"), 1.5),
                tidy(),
                shot(0.5, 11, "Pièce pressurisée sur la Lune : une vitre cède... puis un piston pousse un bloc devant le trou")
                        .each(each(
                                at(2, () -> server((server, player) -> player.serverLevel().destroyBlock(
                                        new BlockPos(83, roomY + 2, 80), false))),
                                at(6, () -> server((server, player) -> player.serverLevel().setBlockAndUpdate(
                                        new BlockPos(84, roomY + 5, 80), Blocks.REDSTONE_BLOCK.defaultBlockState())))))
                        .readout(live(LimitesLevees::sealedState)),
                shot(0, 8, "Ou de la TNT ouvre la pièce : la fuite est vue toute seule, la pression tombe")
                        .each(at(1.5, () -> send("summon minecraft:tnt 80 " + (roomY + 1) + " 84 {Fuse:40}")))
                        .readout(live(LimitesLevees::sealedState)),
                onServer((server, player) -> {
                    space(server).volumes().release(room);
                    room = null;
                }, 0.5),
                hidden("execute in minecraft:overworld run tp @s 0 -40 0", 4));
    }

    // 7. Un scénario, plusieurs fois

    private static void run(String color, double x) {
        server((server, player) -> {
            CompoundTag data = new CompoundTag();
            data.putString("Color", color);
            space(server).events().startScenario(LimitesRules.SHOW, ScenarioStart.named(color)
                    .at(new Anchor(Ref.level(TERRA), Motion.fixed(x, -60, 0.5))).with(data));
        });
    }

    private static Supplier<String> runs() {
        return live((server, player) -> {
            StringBuilder lines = new StringBuilder("Scénarios en cours :");
            for (ScenarioProgress one : space(server).events().scenarios()) {
                lines.append(text("\n%s : étape %d sur %d", one.instance(), one.step() + 1, one.steps()));
            }
            return lines.toString();
        });
    }

    private static List<Shot> scenarios() {
        return Scenarios.flat(
                scene("scenarios"),
                camera(3000.5, -47, 36, 3000.5, -52, 0),
                hidden(() -> { }, 4),
                hidden("fill 2986 -61 -2 2990 -61 2 minecraft:red_concrete", 0.2),
                hidden("fill 2998 -61 -2 3002 -61 2 minecraft:blue_concrete", 0.2),
                hidden("fill 3010 -61 -2 3014 -61 2 minecraft:lime_concrete", 0.2),
                chat(false),
                tidy(),
                shot(0.5, 8, "Le même scénario d'un mod, lancé trois fois : trois endroits, trois couleurs")
                        .each(each(at(0.5, () -> run("rouge", 2988.5)), at(2, () -> run("bleu", 3000.5)),
                                at(3.5, () -> run("vert", 3012.5))))
                        .readout(runs()),
                shot(0, 9, "Étape suivante : chaque météorite retrouve sa place et sa couleur").readout(runs()),
                chat(true));
    }

    // 8. Les commandes en français

    private static List<Shot> commands() {
        return Scenarios.flat(
                scene("commandes"),
                hidden("gamemode spectator", 0.3),
                hidden("tp @s 0 -55 40 180 -8", 3),
                tidy(),
                hidden("gamerule sendCommandFeedback true", 0.5),
                hidden(() -> mc().gui.getChat().clearMessages(false), 0.3),
                shot(0, 8, "Les réponses des commandes se traduisent : le mod d'exemple les met en français")
                        .each(each(at(0.5, () -> send("space time")),
                                at(2, () -> send("space body eriniumspace_example:moon")),
                                at(3.5, () -> send("space meteor list")),
                                at(5, () -> send("space body exemple:inconnu")))),
                hidden("gamerule sendCommandFeedback false", 0.3),
                hidden(() -> mc().gui.getChat().clearMessages(false), 0.3),
                hidden("gamemode spectator", 0.3),
                hidden("tp @s 3000.5 -44 44 facing 3000.5 -50 0", 3),
                shot(0, 6, "Et il y en a d'autres : chaque règle se règle, ou se remplace par un mod"));
    }
}
