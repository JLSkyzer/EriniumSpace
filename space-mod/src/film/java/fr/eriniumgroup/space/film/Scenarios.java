package fr.eriniumgroup.space.film;

import fr.eriniumgroup.space.client.ClientUniverse;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.view.SkyView;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** Les scénarios, par nom (propriété {@code eriniumspace.film}). */
final class Scenarios {
    private Scenarios() {
    }

    static List<Shot> named(String name) {
        return switch (name) {
            case "sky" -> sky();
            case "voyage" -> voyage();
            default -> throw new IllegalArgumentException("unknown film scenario " + name);
        };
    }

    /** La direction d'un astre vu du lieu courant, un peu au-dessus de l'horizon du pont si possible. */
    static Supplier<Vec3> toward(String body) {
        Id id = Id.parse("eriniumspace:" + body);
        return () -> {
            double time = ClientUniverse.time();
            for (SkyView.Apparent seen : SkyView.of(ClientUniverse.universe(),
                    ClientUniverse.observer(time).orElseThrow(), time)) {
                if (seen.body().id().equals(id)) {
                    Vec3d d = seen.direction();
                    return new Vec3(d.x(), d.y(), d.z());
                }
            }
            throw new IllegalStateException("not visible: " + id);
        };
    }

    private static Supplier<Vec3> look(double x, double y, double z) {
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
            Body home = ClientUniverse.universe().body(Id.parse("eriniumspace:" + ground)).orElseThrow();
            double turn = 2 * Math.PI * (ClientUniverse.time() / home.rotationPeriod() % 1);
            Vec3 d = fixed.get();
            return new Vec3(d.x * Math.cos(turn) - d.y * Math.sin(turn),
                    d.x * Math.sin(turn) + d.y * Math.cos(turn), Math.max(0.08, d.z)).normalize();
        };
    }

    private static Shot setup(String command) {
        return new Shot(command, 0.4, 0, null, "");
    }

    private static Shot act(Runnable action, double settle, double seconds, Supplier<Vec3> look, String caption) {
        return new Shot(null, action, settle, seconds, look, caption);
    }

    /** Lots 5 et 6 : du pas de tir à la lune, une station fondée là-bas, et le retour. */
    private static List<Shot> voyage() {
        Supplier<Vec3> north = look(0, -0.15, -1);
        Supplier<Vec3> down = look(0, -1, -0.35);
        Supplier<Vec3> up = look(0, 1, -0.3);
        return List.of(
                setup("gamerule sendCommandFeedback false"),
                setup("gamerule doDaylightCycle false"),
                setup("time set day"),
                new Shot("setblock ~ ~ ~3 eriniumspace:launch_pad", 1, 4, at(SpaceContent.LAUNCH_PAD),
                        "Le pas de tir : un clic pour embarquer dans sa navette"),
                act(Actions.use(SpaceContent.LAUNCH_PAD.get()), 3, 4, north,
                        "La cabine de la navette, en orbite autour de Terra"),
                new Shot(null, 0, 3, down, "Le plancher vitré"),
                new Shot(null, 0, 3, up, "La verrière"),
                act(Actions.use(SpaceContent.NAV_CONSOLE.get()), 1, 5, at(SpaceContent.NAV_CONSOLE),
                        "La console ouvre la carte : destinations et durée de chaque trajet"),
                act(Actions.click("Luna"), 0.5, 5, up, "Cap sur Luna : le voyage se déroule dans l'univers"),
                new Shot("space time rate 3", 0.3, 11, down, "Le trajet continue même si l'on se déconnecte"),
                new Shot("space time rate 1", 0.5, 3, north, "Navette arrivée en orbite de Luna"),
                act(Actions.use(SpaceContent.AIRLOCK.get()), 5, 4, look(-1, -0.1, 0.2),
                        "Le sas : on se pose sur Luna, à son propre pas de tir"),
                new Shot(null, 0, 5, inSkyOf("moon", "home"), "Le ciel de Luna"),
                act(Actions.use(SpaceContent.LAUNCH_PAD.get()), 3, 2, north, "On rembarque"),
                new Shot("give @s eriniumspace:station_core", 0.5, 3, north, "Le noyau de station"),
                act(Actions.useHeld(), 1, 5, down, "Utilisé à bord, il fonde une station à laquelle la navette s'amarre"),
                act(Actions.use(SpaceContent.AIRLOCK.get()), 4, 4, look(1, -0.3, 0.2), "Le quai de la station"),
                new Shot("fill ~4 ~-1 ~-3 ~9 ~-1 ~3 minecraft:iron_block", 1, 4, look(1, -0.4, 0),
                        "Autour du quai, on construit avec ses propres blocs"),
                new Shot(null, 0, 4, look(0, -0.3, -1), "Le quai, lui, reste protégé"),
                act(Actions.use(SpaceContent.LAUNCH_PAD.get()), 3, 2, north, "Retour à bord"),
                act(Actions.use(SpaceContent.NAV_CONSOLE.get()), 1, 4, at(SpaceContent.NAV_CONSOLE),
                        "La station est maintenant sur la carte"),
                act(Actions.click("Terra"), 0.5, 4, up, "Retour vers Terra"),
                new Shot("space time rate 3", 0.3, 11, down, "Retour vers Terra"),
                new Shot("space time rate 1", 0.5, 2, north, "En orbite autour de Terra"),
                act(Actions.use(SpaceContent.AIRLOCK.get()), 4, 5, look(0, -0.4, 1),
                        "Le sas ramène au pas de tir du départ"));
    }

    private static List<Shot> sky() {
        return List.of(
                new Shot("space goto eriniumspace:home", 3, 6, toward("home"),
                        "En orbite autour de Terra : 25 km du centre, pour 10 km de rayon"),
                new Shot(null, 0, 5, toward("sun"), "Hélios, l'étoile : sa direction éclaire tous les astres"),
                new Shot(null, 0, 5, toward("moon"), "Luna, à 120 km"),
                new Shot("space time rate 40", 0.5, 12, toward("home"),
                        "Temps accéléré ×40 : l'orbite tourne, le jour et la nuit défilent"),
                new Shot("space goto eriniumspace:moon", 2, 6, toward("moon"), "En orbite autour de Luna"),
                new Shot(null, 0, 6, toward("home"), "Terra vue depuis Luna"),
                new Shot("space goto eriniumspace:cinder", 2, 6, toward("cinder"), "Cinder et son atmosphère"),
                new Shot("space time rate 1", 0.5, 2, toward("cinder"), "Cinder et son atmosphère"));
    }
}
