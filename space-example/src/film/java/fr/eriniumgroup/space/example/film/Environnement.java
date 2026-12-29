package fr.eriniumgroup.space.example.film;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.SeatResult;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.server.Stations;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Le film du lot 4, l'environnement : air, jour et nuit, pesanteur, radiations, orage, météorites, nébuleuse,
 * frein de l'air, pesanteur radiale, loi de hauteur, poussière, vaisseaux lointains et ceinture inclinée. Les relevés
 * affichés viennent du serveur.
 */
final class Environnement {
    private static final Id HOME = Ids.id("home");
    private static final CameraType INSIDE = CameraType.FIRST_PERSON;
    private static final CameraType BEHIND = CameraType.THIRD_PERSON_BACK;
    private static final String HELMET = "item replace entity @s armor.head with eriniumspace_example:space_helmet";
    private static final String NO_HELMET = "item replace entity @s armor.head with minecraft:air";

    /** Les engins du convoi, le temps d'une comparaison. */
    private static final UUID[] CONVOY = new UUID[3];
    /** Vrai quand la mise en place attendue est faite côté serveur. */
    private static volatile boolean ready;
    private static volatile Assembly skiff;
    private static volatile UUID meteor;
    private static volatile Vec3 aimed;
    private static Vec3 impact;
    private static Anchor rock;
    private static double groundY;
    private static double highest;
    private static double climbFrom;
    private static final List<UUID> small = new ArrayList<>();
    private static volatile int thrown;
    private static double nextNudge;
    private static double rockHeight;

    private Environnement() {
    }

    static List<Shot> shots() {
        return Scenarios.flat(
                opening(), dayAndNight(), air(), gravity(), radiation(), storm(), meteors(), nebula(),
                drag(), radial(), altitude(), deepSpace(), belt(), closing());
    }

    // Outils

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static void server(BiConsumer<MinecraftServer, ServerPlayer> work) {
        MinecraftServer server = mc().getSingleplayerServer();
        UUID me = mc().player.getUUID();
        server.execute(() -> {
            try {
                work.accept(server, server.getPlayerList().getPlayer(me));
            } catch (Exception e) {
                EriniumSpaceExample.LOGGER.error("[film] server step failed", e);
            }
        });
    }

    /** Un relevé lu sur le fil du serveur, affiché avec une image de retard. */
    private static Supplier<String> live(BiFunction<MinecraftServer, ServerPlayer, String> read) {
        AtomicReference<String> last = new AtomicReference<>("");
        AtomicBoolean pending = new AtomicBoolean();
        return () -> {
            if (pending.compareAndSet(false, true)) {
                server((server, player) -> {
                    try {
                        last.set(read.apply(server, player));
                    } finally {
                        pending.set(false);
                    }
                });
            }
            return last.get();
        };
    }

    private static String text(String format, Object... values) {
        return String.format(Locale.FRANCE, format, values);
    }

    private static Environment here(MinecraftServer server, ServerPlayer player) {
        return SpaceApi.require(server).environment().at(player.serverLevel(),
                BlockPos.containing(player.getEyePosition()));
    }

    /** Une commande, sans rien filmer. */
    private static Shot hidden(String command, double settle) {
        return new Shot(command, settle, 0, null, "").speed(0);
    }

    private static Shot hidden(Runnable action, double settle) {
        return new Shot(null, action, settle, 0, null, "").speed(0);
    }

    private static Shot onServer(BiConsumer<MinecraftServer, ServerPlayer> work, double settle) {
        return hidden(() -> server(work), settle);
    }

    /** Attend, sans filmer, que la condition soit vraie. */
    private static Shot await(BooleanSupplier condition, double atMost) {
        return new Shot(null, null, 0, atMost, null, "").until(condition).speed(0);
    }

    private static Shot film(double settle, double seconds, Supplier<Vec3> look, String caption) {
        return new Shot(null, null, settle, seconds, look, caption);
    }

    /** Prend cette vue avant de filmer : F5, autant de fois qu'il faut. */
    private static Shot view(CameraType camera) {
        return new Shot(null, null, 2.2, 0, null, "").camera(camera).speed(0);
    }

    /** Termine les événements en cours et vide la discussion : chaque scène part d'un écran propre. */
    private static Shot tidy() {
        return hidden(() -> {
            mc().gui.getChat().clearMessages(false);
            server(Environnement::endEvents);
        }, 0.5);
    }

    /** Vers un monde, posé sur son sol. */
    private static List<Shot> travel(String dimension, int x, int z) {
        return List.of(
                hidden("gamemode creative", 0.2),
                hidden("execute in " + dimension + " run tp @s " + x + " 200 " + z, 3),
                hidden("spreadplayers " + x + " " + z + " 1 8 false @s", 3),
                tidy());
    }

    /** Une dalle plane et dégagée autour du joueur. */
    private static List<Shot> clearing() {
        return List.of(
                hidden("fill ~-7 ~ ~-8 ~7 ~15 ~8 minecraft:air", 0.3),
                hidden("fill ~-7 ~-1 ~-8 ~7 ~-1 ~8 minecraft:smooth_stone", 0.5),
                tidy());
    }

    private static List<Shot> opening() {
        return Scenarios.flat(
                hidden("gamerule sendCommandFeedback false", 0.3), hidden("gamerule doDaylightCycle false", 0.3),
                hidden("gamerule doWeatherCycle false", 0.3), hidden("gamerule doMobSpawning false", 0.3),
                hidden("gamerule keepInventory true", 0.3), hidden("weather clear", 0.3),
                hidden("time set noon", 0.3), hidden("tp @s 0 -60 0", 3),
                film(0, 5, Scenarios.look(0.3, 0.25, 1),
                        "Erinium Space, lot 4 : l'environnement. Le moteur calcule, chaque mod décide"));
    }

    // Jour et nuit, température

    private static Supplier<String> temperature(String place) {
        return live((server, player) -> text("%s\nTempérature : %.0f °C\nPression : %.0f kPa", place,
                here(server, player).temperature() - 273.15, here(server, player).pressure()));
    }

    private static boolean morning() {
        long time = mc().level.getDayTime() % 24000;
        return time > 1000 && time < 5000;
    }

    /** Laisse filer le temps jusqu'au matin du monde courant, sans filmer. */
    private static List<Shot> untilMorning() {
        return List.of(hidden("space time rate 300", 0.3), await(Environnement::morning, 40),
                hidden("space time rate 1", 0.5), tidy());
    }

    private static List<Shot> dayAndNight() {
        return Scenarios.flat(
                film(0.5, 3.5, Scenarios.look(1, 0.35, 0), "Sur Terra, l'air garde la chaleur : à midi...")
                        .readout(temperature("Terra, midi")),
                hidden("time set midnight", 1),
                film(0, 3.5, Scenarios.look(1, 0.35, 0), "...et à minuit, l'écart reste modéré")
                        .readout(temperature("Terra, minuit")),
                hidden("time set noon", 0.3),
                travel("eriniumspace_example:moon", 0, 0),
                untilMorning(),
                hidden("space time rate 200", 0.3),
                film(0, 13, Scenarios.look(1, 0.45, 0),
                        "Luna, sans air, a son propre jour : la température suit son soleil (temps x200)")
                        .readout(temperature("Luna")),
                hidden("space time rate 1", 0.3),
                untilMorning());
    }

    // L'air

    private static Supplier<String> breath() {
        return live((server, player) -> text("Pression : %.0f kPa\nSouffle : %d %%", here(server, player).pressure(),
                Math.max(0, player.getAirSupply()) * 100 / player.getMaxAirSupply()));
    }

    private static List<Shot> air() {
        Supplier<Vec3> ahead = Scenarios.look(0.2, 0.05, 1);
        Supplier<Vec3> window = Scenarios.look(1, -0.05, 0.05);
        return Scenarios.flat(
                clearing(),
                hidden(NO_HELMET, 0.2),
                hidden("gamemode survival", 1),
                film(0, 9, ahead, "Luna, sans casque : pas d'air, le souffle s'épuise (les bulles)")
                        .readout(breath()),
                new Shot(HELMET, 0.1, 5, ahead,
                        "Avec le casque de l'exemple, on respire : c'est le mod qui dit ce qui protège")
                        .readout(breath()),
                new Shot("space habitat", 1, 3, window, "Autre façon : une pièce étanche, que le moteur pressurise")
                        .readout(breath()),
                new Shot(NO_HELMET, 0.2, 4, window, "À l'intérieur, on retire le casque")
                        .readout(breath()),
                new Shot("setblock ~2 ~1 ~ minecraft:air", 0.2, 5, window, "Une vitre cassée : l'air s'en va")
                        .readout(breath()),
                new Shot("setblock ~2 ~1 ~ minecraft:glass", 0.2, 5, window, "Réparée : l'air revient")
                        .readout(breath()),
                hidden(HELMET, 0.3),
                hidden("gamemode creative", 0.3));
    }

    // La pesanteur

    private static DoubleConsumer hop() {
        return time -> {
            mc().options.keyJump.setDown(mc().player.onGround() && time > 0.6);
            highest = Math.max(highest, mc().player.getY() - groundY);
        };
    }

    private static Supplier<String> weight(String place) {
        AtomicReference<String> gravity = new AtomicReference<>("");
        Supplier<String> read = live((server, player) -> {
            gravity.set(text("%.2f", here(server, player).gravity()));
            return gravity.get();
        });
        return () -> text("%s\nPesanteur : %s m/s²\nSaut : %.1f blocs", place, read.get(), highest);
    }

    /** Une règle de couleurs devant le joueur, puis des sauts. */
    private static List<Shot> jumps(String place, String caption) {
        List<Shot> shots = new ArrayList<>(List.of(
                hidden("fill ~-4 ~ ~5 ~4 ~13 ~5 minecraft:white_concrete", 0.3)));
        for (int height = 1; height <= 13; height += 2) {
            shots.add(hidden("fill ~-4 ~" + height + " ~5 ~4 ~" + height + " ~5 minecraft:red_concrete", 0.1));
        }
        shots.add(hidden("tp @s ~ ~ ~ 0 0", 1));
        shots.add(hidden("gamemode survival", 0.5));
        shots.add(tidy());
        shots.add(hidden(() -> {
            groundY = mc().player.getY();
            highest = 0;
        }, 0.2));
        shots.add(view(BEHIND));
        shots.add(film(0, 8.5, Scenarios.look(0, 0.02, 1), caption).each(hop()).readout(weight(place)));
        shots.add(view(INSIDE));
        return shots;
    }

    private static List<Shot> gravity() {
        return Scenarios.flat(
                travel("minecraft:overworld", 120, 120), clearing(),
                jumps("Terra", "La pesanteur du lieu : un saut sur Terra..."),
                travel("eriniumspace_example:moon", 80, 80), clearing(),
                hidden(HELMET, 0.2),
                jumps("Luna", "...sur Luna (6 fois moins de pesanteur)..."),
                travel("eriniumspace_example:cinder", 64, 64), clearing(),
                jumps("Cinder, zone « cheminées »",
                        "...et dans une zone posée par le mod sur Cinder, encore plus légère"));
    }

    // Les radiations

    private static Supplier<String> dose() {
        return live((server, player) -> text("Rayonnement du lieu : %.2f Sv/h\nDose reçue : %.1f mSv",
                here(server, player).radiation(),
                SpaceApi.require(server).environment().dose(player.getUUID()) * 1000));
    }

    private static void resetDose(MinecraftServer server, ServerPlayer player) {
        SpaceApi.require(server).environment().setDose(player.getUUID(), 0);
    }

    private static List<Shot> radiation() {
        Supplier<Vec3> planet = Scenarios.toward("cinder");
        return Scenarios.flat(
                hidden("gamemode survival", 0.3),
                hidden(NO_HELMET, 0.3),
                tidy(),
                onServer((server, player) -> {
                    SpaceService space = SpaceApi.require(server);
                    Region post = space.regions().request(Ids.DECK).inSpace(Ids.SPACE, 1, 1)
                            .name(Label.literal("Poste de la ceinture"))
                            .anchor(new Anchor(Ref.body(Ids.id("cinder")), Motion.fixed(0, 3000, 11600)))
                            .data(new CompoundTag()).create();
                    Stations.sendTo(player, post);
                }, 6),
                onServer(Environnement::resetDose, 0.3),
                film(0, 8, planet, "Une zone : la ceinture de radiations autour de Cinder. Sans casque, la dose monte")
                        .readout(dose()),
                hidden(HELMET, 0.3),
                onServer(Environnement::resetDose, 0.3),
                film(0, 8, planet, "Avec le casque : dix fois moins (facteur choisi par le mod)")
                        .readout(dose()),
                hidden("gamemode creative", 0.3));
    }

    // L'orage solaire

    private static Supplier<String> rays(String place) {
        return live((server, player) -> text("%s\nRayonnement : %.3f Sv/h", place, here(server, player).radiation()));
    }

    private static void endEvents(MinecraftServer server, ServerPlayer player) {
        SpaceService space = SpaceApi.require(server);
        List.copyOf(space.events().active()).forEach(event -> space.events().end(event.id()));
    }

    private static List<Shot> storm() {
        Supplier<Vec3> sky = Scenarios.look(1, 0.3, 0);
        return Scenarios.flat(
                travel("minecraft:overworld", 0, 0),
                hidden("time set noon", 0.5),
                film(0, 3.5, sky, "Par beau temps solaire, au sol de Terra : presque aucun rayonnement")
                        .readout(rays("Terra, sol")),
                new Shot("space event start eriniumspace_example:solar_storm", 1, 5, sky,
                        "Un orage solaire : le champ magnétique de Terra arrête 99 % de ce qu'il ajoute")
                        .readout(rays("Terra, sol, orage")),
                travel("eriniumspace_example:moon", 0, 0),
                hidden(HELMET, 0.3),
                hidden("gamemode survival", 0.5),
                film(0.5, 6, sky, "Le même orage sur Luna, sans bouclier : tout arrive au sol")
                        .readout(rays("Luna, sol, orage")),
                onServer(Environnement::endEvents, 0.5),
                hidden("gamemode creative", 0.3),
                // Le surcroît d'activité de l'étoile dure aussi longtemps que l'orage annoncé : on laisse passer.
                hidden("space time rate 400", 1.2),
                hidden("space time rate 1", 0.5));
    }

    // Les météorites

    private static boolean showering() {
        return Scenarios.space().events().stream().anyMatch(event -> event.type().equals(Ids.METEOR_SHOWER));
    }

    private static Vec3 ground(ServerLevel level, double x, double z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
        return new Vec3(x, y, z);
    }

    private static Supplier<Vec3> aim() {
        return () -> aimed == null ? new Vec3(0, -0.3, 1)
                : aimed.subtract(mc().player.getEyePosition()).normalize();
    }

    /**
     * Une météorite demandée par un mod : elle doit arriver {@code ahead} blocs devant le joueur et {@code side} de côté,
     * après {@code seconds} secondes, à cette vitesse.
     */
    private static void throwOne(double side, double ahead, Vec3 velocity, double seconds, double mass, double radius,
            String block, String particle, Id crater) {
        server((server, player) -> {
            ServerLevel level = player.serverLevel();
            Vec3 target = ground(level, player.getX() + side, player.getZ() + ahead);
            impact = target;
            aimed = target.add(0, 2, 0);
            Vec3 entry = target.subtract(velocity.scale(seconds));
            Meteor spawned = SpaceApi.require(server).meteors().spawn(level, MeteorSpec
                    .builder(Ids.METEOR, new Vec3d(entry.x, entry.y, entry.z),
                            new Vec3d(velocity.x, velocity.y, velocity.z), mass, radius)
                    .block(block).particle(particle, 20).resource("minecraft:gold_ore", 6).crater(crater).seed(7L)
                    .build());
            meteor = spawned.id();
        });
    }

    /** La caméra suit la météorite tant qu'elle vole, puis le point visé ; le relevé dit son état. */
    private static Supplier<String> follow(String what) {
        return live((server, player) -> Optional.ofNullable(meteor)
                .flatMap(id -> SpaceApi.require(server).meteors().get(id)).map(one -> {
            Vec3d at = one.position();
            boolean flying = one.state() == Meteor.State.FALLING || one.state() == Meteor.State.ENTERING;
            aimed = flying ? new Vec3(at.x(), at.y(), at.z()) : impact.add(0, 2, 0);
            String state = switch (one.state()) {
                case ENTERING, FALLING -> "en vol";
                case IMPACTED -> "impact";
                case BURNED -> "consumée par l'air";
                case ABANDONED -> "abandonnée";
                case CANCELLED -> "annulée";
            };
            return text("%s\nMasse : %.0f kg\nÉtat : %s", what, one.mass(), state);
        }).orElse(what));
    }

    private static List<Shot> meteors() {
        DoubleConsumer down = time -> mc().player.setXRot(12);
        return Scenarios.flat(
                travel("eriniumspace_example:moon", -200, -200),
                hidden(HELMET, 0.3),
                untilMorning(),
                hidden("fill ~-2 ~ ~-2 ~2 ~9 ~2 minecraft:smooth_stone", 0.5),
                hidden("tp @s ~ ~10.2 ~ 0 20", 1.5),
                onServer((server, player) -> ExampleConfig.SHOWER_METEORS.set(14), 0.3),
                new Shot("space event start eriniumspace_example:meteor_alert", 0.2, 3.5,
                        Scenarios.look(0, 0.1, 1), "Un événement : l'alerte aux météorites prévient une minute avant"),
                hidden("space time rate 20", 0.1),
                new Shot(null, null, 0, 10, null, "...temps accéléré...").until(Environnement::showering),
                hidden("space time rate 1", 0),
                new Shot(null, null, 0, 5, null, "La pluie de météorites : traînées, impacts, cratères et minerai")
                        .orbit(18).each(down),
                new Shot("space event start eriniumspace_example:solar_storm", 0, 5, null,
                        "Pendant la pluie, l'orage est refusé : un danger à la fois (règle de ce mod)")
                        .orbit(18).each(down),
                hidden(() -> mc().gui.getChat().clearMessages(false), 0),
                new Shot(null, null, 0, 4, null, "Les cratères se creusent, sauf dans les zones protégées")
                        .orbit(18).each(down),
                hidden(() -> throwOne(0, 34, new Vec3(22, -38, 0), 3.2, 30000, 3, "minecraft:blue_ice",
                        "minecraft:soul_fire_flame", MeteorSpec.BOWL), 0.3),
                film(0, 7, aim(), "Un mod peut en lancer une à la demande : ici 30 tonnes")
                        .readout(follow("Grosse météorite")),
                hidden(() -> throwOne(-28, 24, new Vec3(18, -36, 0), 3, 30000, 2, "minecraft:magma_block",
                        "minecraft:flame", MeteorSpec.NO_CRATER), 0.3),
                film(0, 6, aim(), "Ou choisir qu'elle frappe sans creuser")
                        .readout(follow("Météorite sans cratère")),
                travel("minecraft:overworld", -200, -200),
                hidden("time set noon", 0.5),
                hidden(() -> {
                    thrown = 0;
                    small.clear();
                }, 0.2),
                film(0.3, 6, Scenarios.look(0, 0.75, 1),
                        "Sur Terra, l'air épais consume les petites avant le sol")
                        .each(Environnement::sprinkle).readout(burnt()));
    }

    /**
     * Quatre petites météorites à la suite, devant le joueur. Légères et pas trop rapides : plus vite ou plus lourdes,
     * elles brûlent en deux ticks et on ne voit rien.
     */
    private static void sprinkle(double time) {
        if (thrown < 4 && time >= 0.5 + 1.2 * thrown) {
            double side = new double[] {14, -18, 4, -6}[thrown];
            thrown++;
            server((server, player) -> {
                ServerLevel level = player.serverLevel();
                Vec3 velocity = new Vec3(small.size() % 2 == 0 ? 60 : -60, -240, 0);
                Vec3 low = ground(level, player.getX() + side, player.getZ() + 80).add(0, 45, 0);
                Vec3 entry = low.subtract(velocity.normalize().scale(150));
                small.add(SpaceApi.require(server).meteors().spawn(level, MeteorSpec
                        .builder(Ids.METEOR, new Vec3d(entry.x, entry.y, entry.z),
                                new Vec3d(velocity.x, velocity.y, velocity.z), 1.6, 0.05)
                        .block("minecraft:magma_block").particle("minecraft:flame", 20).crater(MeteorSpec.NO_CRATER)
                        .seed(7L + small.size()).build()).id());
            });
        }
    }

    private static Supplier<String> burnt() {
        return live((server, player) -> {
            int burned = 0;
            int landed = 0;
            for (UUID id : small) {
                Meteor.State state = SpaceApi.require(server).meteors().get(id).map(Meteor::state).orElse(null);
                burned += state == Meteor.State.BURNED ? 1 : 0;
                landed += state == Meteor.State.IMPACTED ? 1 : 0;
            }
            return text("Petites météorites de 1,6 kg : %d\nConsumées par l'air : %d\nArrivées au sol : %d",
                    small.size(), burned, landed);
        });
    }

    // La nébuleuse

    private static Supplier<String> skiffSpeed() {
        return live((server, player) -> {
            Assembly craft = skiff;
            if (craft == null || !craft.isValid()) {
                return "";
            }
            boolean inside = player.position().distanceTo(new Vec3(-900, 128, -900)) < 250;
            return text("Vitesse : %.0f m/s\n%s", craft.linearVelocity().length(),
                    inside ? "Dans la nébuleuse (4 kPa d'hydrogène)" : "Dans le vide");
        });
    }

    private static List<Shot> nebula() {
        Supplier<Vec3> forward = Scenarios.look(0, -0.05, -1);
        return Scenarios.flat(
                hidden("gamemode spectator", 0.3),
                hidden("execute in eriniumspace_example:flight run tp @s -900 131 -630 180 0", 4),
                onServer((server, player) -> {
                    ready = false;
                    skiff = AxionApi.get().assemblies().spawn(player.serverLevel(),
                            new DefinitionRef(ResourceLocation.fromNamespaceAndPath(EriniumSpaceExample.ID, "skiff")),
                            new Vec3(-900, 128, -630), new Quaternionf());
                }, 4),
                onServer((server, player) -> {
                    player.setGameMode(GameType.CREATIVE);
                    ready = skiff.seat("pilot", player).status() == SeatResult.Status.SEATED;
                    EriniumSpaceExample.LOGGER.info("[film] seated in the nebula skiff: {}", ready);
                }, 3),
                view(BEHIND),
                hidden(() -> server((server, player) -> skiff.setLinearVelocity(new Vec3(0, 0, -100))), 0),
                film(0, 10, forward, "Une zone dans l'espace : une nébuleuse, un gaz mince qui freine le skiff")
                        .readout(skiffSpeed()),
                view(INSIDE),
                film(0, 3, forward, "Vue du siège").readout(skiffSpeed()),
                onServer((server, player) -> {
                    player.stopRiding();
                    skiff.remove();
                }, 0.5));
    }

    // Les convois : la même situation pour trois engins qui ne diffèrent que par la règle

    private static void rules(SpaceService space, int index, double radial, double drag) {
        CompoundTag data = space.vessels().get(CONVOY[index]).orElseThrow().data().copy();
        data.putDouble(FilmRules.RADIAL, radial);
        data.putDouble(FilmRules.DRAG, drag);
        space.vessels().setData(CONVOY[index], data);
    }

    private static UUID craft(SpaceService space, ServerPlayer player, Id type, Vec3d offset) {
        Vessel vessel = space.vessels().request(type).owner(Owner.player(player.getUUID()))
                .name(Label.literal("Film")).at(Destination.orbit(HOME)).create();
        space.vessels().fly(vessel.id(), Ref.body(HOME), offset);
        return vessel.id();
    }

    private static PilotableBody body(SpaceService space, int index) {
        return space.vessels().bodyOf(CONVOY[index]).filter(PilotableBody.class::isInstance)
                .map(PilotableBody.class::cast).orElse(null);
    }

    /**
     * Trois luges côte à côte à cette place relative à Terra, immobiles, le joueur dans celle du milieu (la dernière).
     *
     * @param count combien d'engins (le dernier porte le joueur)
     */
    private static List<Shot> convoy(Vec3d place, int count) {
        double[] side = count == 1 ? new double[] {0} : new double[] {-4, 4, 0};
        int mine = count - 1;
        return List.of(
                hidden("gamemode spectator", 0.3),
                onServer((server, player) -> {
                    ready = false;
                    SpaceService space = SpaceApi.require(server);
                    for (int i = 0; i < count; i++) {
                        CONVOY[i] = craft(space, player, FilmRules.SLED, place.plus(new Vec3d(side[i], 0, 0)));
                        rules(space, i, 0, 0);
                    }
                    if (space.vessels().get(CONVOY[mine]).orElseThrow().state() instanceof VesselState.Flying state) {
                        ServerLevel flight = server.getLevel(Ids.level(state.at().dimension()));
                        Vec3d at = state.at().position();
                        player.teleportTo(flight, at.x(), at.y() + 3, at.z(), 0, 0);
                    }
                }, 7),
                onServer((server, player) -> {
                    SpaceService space = SpaceApi.require(server);
                    player.setGameMode(GameType.CREATIVE);
                    boolean bodies = true;
                    for (int i = 0; i < count; i++) {
                        bodies &= body(space, i) != null;
                    }
                    ready = bodies && body(space, mine).sit("pilote", player);
                    EriniumSpaceExample.LOGGER.info("[film] convoy at {} seated: {}", place, ready);
                }, 3));
    }

    private static void launch(double speed, double[] radial, double[] drag) {
        server((server, player) -> {
            SpaceService space = SpaceApi.require(server);
            for (int i = 0; i < radial.length; i++) {
                rules(space, i, radial[i], drag[i]);
                // Assis dans la luge, on regarde vers -z : c'est par là qu'elle part.
                body(space, i).setMotion(new Vec3d(0, 0, -speed), Vec3d.ZERO);
            }
        });
    }

    private static void leaveConvoy(MinecraftServer server, ServerPlayer player) {
        SpaceService space = SpaceApi.require(server);
        PilotableBody mine = space.vessels().vesselOf(player.getUUID())
                .flatMap(vessel -> space.vessels().bodyOf(vessel.id())).filter(PilotableBody.class::isInstance)
                .map(PilotableBody.class::cast).orElse(null);
        if (mine != null) {
            mine.unseat(player);
        }
        player.stopRiding();
    }

    private static Supplier<String> speeds(String title, String[] names, boolean falling) {
        return live((server, player) -> {
            SpaceService space = SpaceApi.require(server);
            StringBuilder lines = new StringBuilder(title);
            for (int i = 0; i < names.length; i++) {
                PilotableBody one = body(space, i);
                double speed = one == null ? 0 : falling ? Math.max(0, -one.velocity().y()) : one.velocity().length();
                lines.append('\n').append(text("%s : %.0f m/s", names[i], speed));
            }
            return lines.toString();
        });
    }

    private static List<Shot> drag() {
        Supplier<Vec3> forward = Scenarios.look(0, -0.42, 1);
        String[] names = {"Gauche, sans frein (0)", "Droite, normal (1)", "La nôtre, parachute (3)"};
        double[] radial = {0, 0, 0};
        double[] brakes = {0, 1, 3};
        return Scenarios.flat(
                convoy(new Vec3d(0, 13_000, 0), 3),
                view(BEHIND),
                film(0.5, 3, forward, "Nouveau : l'air des planètes freine les engins. Trois luges, même départ").readout(speeds("À 3 km au-dessus de Terra", names, false)),
                hidden(() -> launch(45, radial, brakes), 0),
                film(0, 6, forward, "Sous le plafond de l'atmosphère, on ralentit, plus ou moins selon la règle").readout(speeds("À 3 km au-dessus de Terra", names, false)),
                onServer(Environnement::leaveConvoy, 0.5),
                convoy(new Vec3d(0, 56_000, 0), 3),
                hidden(() -> launch(45, radial, brakes), 0),
                film(0, 6, forward, "Au-dessus du plafond (40 km), plus d'air : les trois gardent la même vitesse").readout(speeds("À 46 km au-dessus de Terra", names, false)),
                onServer(Environnement::leaveConvoy, 0.5));
    }

    private static List<Shot> radial() {
        Supplier<Vec3> below = Scenarios.look(0, -0.55, 1);
        String[] names = {"Gauche, normal (1)", "Droite, double (2)", "La nôtre, aucune (0)"};
        return Scenarios.flat(
                convoy(new Vec3d(600, 13_000, 0), 3),
                view(BEHIND),
                film(0.5, 3, below, "La pesanteur en vol : trois engins au repos au-dessus de Terra...").readout(speeds("Chute", names, true)),
                hidden(() -> launch(0, new double[] {1, 2, 0}, new double[] {0, 0, 0}), 0),
                film(0, 3.6, below, "...chacun selon sa règle : l'un tombe, l'autre plus vite, le nôtre reste").readout(speeds("Chute", names, true)),
                onServer(Environnement::leaveConvoy, 0.5));
    }

    // La loi de hauteur

    private static Supplier<String> height(String planet) {
        return () -> {
            double y = mc().player.getY();
            double metres = Scenarios.space().localAltitude().map(law -> law.metres(y)).orElse(y);
            return text("%s\nHauteur dans le monde : %.0f blocs\nAltitude dans l'univers : %.0f m", planet, y, metres);
        };
    }

    private static List<Shot> altitude() {
        Supplier<Vec3> horizon = Scenarios.look(1, -0.12, 0.2);
        DoubleConsumer climb = time -> {
            double y = climbFrom + Math.min(580, 4 * time * time + 6 * time);
            mc().player.getAbilities().flying = true;
            mc().player.setPos(mc().player.getX(), y, mc().player.getZ());
            mc().player.setDeltaMovement(Vec3.ZERO);
        };
        DoubleConsumer hover = time -> {
            mc().player.getAbilities().flying = true;
            mc().player.setDeltaMovement(Vec3.ZERO);
        };
        return Scenarios.flat(
                travel("minecraft:overworld", 0, 0),
                hidden("time set noon", 0.3),
                hidden("tp @s ~ ~4 ~ -90 5", 1.5),
                hidden(() -> climbFrom = mc().player.getY(), 0.2),
                film(0, 12, horizon, "La loi de hauteur : au-dessus des nuages, chaque bloc compte pour beaucoup plus")
                        .each(climb).readout(height("Terra : loi « exponential_fade »")),
                travel("eriniumspace_example:moon", 0, 0),
                hidden(() -> mc().player.getAbilities().flying = true, 0.2),
                hidden("tp @s ~ 180 ~ -90 45", 2),
                film(0, 4.5, Scenarios.look(1, -0.9, 0.2),
                        "Une autre loi sur Luna : un bloc reste un mètre. Chaque astre choisit la sienne")
                        .each(hover).readout(height("Luna : hauteur telle quelle")));
    }

    // La poussière et les vaisseaux lointains

    /**
     * La poussière et les vaisseaux lointains. Dans la prise du 29/12, la vue fait un demi-tour dans les quatre premières
     * secondes de ce plan (cause probable : {@code forward} appliqué à la vue d'un siège, non vérifiée) ; ces images
     * ont été retirées au montage.
     */
    private static List<Shot> deepSpace() {
        Supplier<Vec3> forward = Scenarios.look(0, 0.02, -1);
        Vec3d place = new Vec3d(0, 60_000, 2000);
        double[][] others = {{-60, 20, -600}, {110, -30, -720}, {80, 80, -860}, {-260, 90, -1050}};
        return Scenarios.flat(
                convoy(place, 1),
                onServer((server, player) -> {
                    SpaceService space = SpaceApi.require(server);
                    for (double[] other : others) {
                        craft(space, player, Ids.SKIFF, place.plus(new Vec3d(other[0], other[1], other[2])));
                    }
                }, 3),
                hidden(() -> launch(40, new double[] {0}, new double[] {1}), 0),
                view(BEHIND),
                // Le temps que les chunks suivent : AxionEngine retient un engin tant que ceux de devant manquent.
                hidden(() -> {
                }, 3),
                hidden(() -> {
                    nextNudge = 0;
                    launch(40, new double[] {0}, new double[] {1});
                    mc().gui.setOverlayMessage(Component.empty(), false);
                }, 0.5),
                film(0, 9, forward, "En vol : la poussière donne la vitesse, les points bleus sont d'autres vaisseaux")
                        .each(Environnement::cruise).readout(Environnement::distantShips),
                onServer(Environnement::leaveConvoy, 0.5),
                view(INSIDE));
    }

    /** Tient la luge droite et à vitesse constante : sans personne aux commandes, elle finit par tourner sur elle-même. */
    private static void cruise(double time) {
        if (time >= nextNudge) {
            nextNudge = time + 0.1;
            launch(40, new double[] {0}, new double[] {1});
        }
    }

    /** Ce que le client connaît des autres skiffs : ceux qu'on dessine en points, et le plus proche. */
    private static String distantShips() {
        ClientSpace space = Scenarios.space();
        SpacePos here = space.viewpoint().map(Pose::position).orElse(null);
        if (here == null) {
            return "";
        }
        int points = 0;
        double nearest = Double.MAX_VALUE;
        for (VesselView vessel : space.vessels()) {
            SpacePos at = space.poseOf(Ref.vessel(vessel.id()), space.time()).map(Pose::position).orElse(null);
            double distance = at == null || !at.system().equals(here.system()) ? 0 : at.relativeTo(here).length();
            // En deçà, on le voit en blocs : le mod d'exemple ne le dessine plus en point.
            if (vessel.type().equals(Ids.SKIFF) && distance >= 96) {
                points++;
                nearest = Math.min(nearest, distance);
            }
        }
        return points == 0 ? "" : text("Vaisseaux au loin : %d\nLe plus proche : %.0f m", points, nearest);
    }

    // La ceinture inclinée

    private static Vec3d away(Ref body, Ref sun, double time) {
        return Scenarios.space().universe().poseOf(body, time).orElseThrow().position()
                .relativeTo(Scenarios.space().universe().poseOf(sun, time).orElseThrow().position());
    }

    /** Choisit le rocher de la ceinture le plus haut au-dessus du plan des planètes, et y pose un poste. */
    private static void pickRock() {
        Id sun = Ids.id("sun");
        double time = Scenarios.space().time();
        AsteroidField field = AsteroidField.of(Scenarios.space().universe().body(sun).orElseThrow()).orElseThrow();
        Vec3d one = away(Ref.body(HOME), Ref.body(sun), time);
        Vec3d two = away(Ref.body(HOME), Ref.body(sun), time + 3600);
        Vec3 normal = new Vec3(one.x(), one.y(), one.z()).cross(new Vec3(two.x(), two.y(), two.z())).normalize();
        double best = -1;
        double above = 0;
        OrbitElements chosen = null;
        for (int i = 0; i < field.count(); i++) {
            OrbitElements orbit = field.asteroid(sun, i).orbit();
            Vec3d at = Scenarios.space().poseOf(new Anchor(Ref.body(sun), Motion.kepler(orbit)), time)
                    .orElseThrow().position()
                    .relativeTo(Scenarios.space().universe().poseOf(Ref.body(sun), time).orElseThrow().position());
            double height = Math.abs(new Vec3(at.x(), at.y(), at.z()).dot(normal));
            if (height > best) {
                best = height;
                above = height;
                chosen = orbit;
            }
        }
        OrbitElements orbit = chosen;
        rock = new Anchor(Ref.body(sun), Motion.kepler(orbit));
        rockHeight = above;
        EriniumSpaceExample.LOGGER.info("[film] highest rock {} km above the plane", above / 1000);
        server((server, player) -> {
            SpaceService space = SpaceApi.require(server);
            OrbitElements beside = new OrbitElements(orbit.semiMajorAxis(), orbit.eccentricity(), orbit.inclination(),
                    orbit.ascendingNode(), orbit.argumentOfPeriapsis(),
                    orbit.meanAnomalyAtEpoch() - 250 / orbit.semiMajorAxis(), orbit.period());
            Region post = space.regions().request(Ids.DECK).inSpace(Ids.SPACE, 1, 1)
                    .name(Label.literal("Poste de la ceinture inclinée"))
                    .anchor(new Anchor(Ref.body(sun), Motion.kepler(beside))).data(new CompoundTag()).create();
            Stations.sendTo(player, post);
        });
    }

    private static List<Shot> belt() {
        Supplier<Vec3> toRock = () -> {
            var space = Scenarios.space();
            var pose = space.poseOf(rock, space.time()).orElseThrow();
            return Scenarios.from(pose.position());
        };
        return Scenarios.flat(
                hidden("gamemode creative", 0.3),
                hidden(Environnement::pickRock, 6),
                film(0, 6, toRock, "La ceinture d'astéroïdes est inclinée : ce rocher vole loin au-dessus des planètes")
                        .readout(() -> text("Ceinture penchée de 34°\nCe rocher : %,.0f km au-dessus du plan",
                                rockHeight / 1000)));
    }

    private static List<Shot> closing() {
        return Scenarios.flat(
                travel("minecraft:overworld", 0, 0),
                hidden("time set noon", 0.5),
                film(0, 5, Scenarios.look(0.3, 0.3, 1),
                        "Tout ce qui est montré se règle ou se remplace : le moteur, lui, n'impose rien"));
    }
}
