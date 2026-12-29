package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Ce que le mode automatique retient des astres, essayé dans son paquet. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentInternalsGameTests {
    private EnvironmentInternalsGameTests() {
    }

    /**
     * Autour d'une planète ou d'une lune, seul ce qu'elle déclare elle-même compte ; entre elles et loin de tout, un
     * astre du système qui déclare suffit : l'espace y est au système.
     */
    @GameTest(template = "empty", batch = "environmentInternals")
    public static void autoJudgesEachBodyOnItsOwn(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        EnvironmentServiceImpl environment = SpaceServer.get().environment();
        Id home = new Id(EriniumSpace.ID, "home");
        Pose nearHome = around(space, home, 30_000);
        Pose nearMoon = around(space, new Id(EriniumSpace.ID, "moon"), 3000);
        Pose nowhere = Pose.at(SpacePos.origin(nearHome.position().system()).plus(new Vec3d(5e9, 0, 0)));
        // Loin des planètes, l'étoile domine.
        Pose between = around(space, new Id(EriniumSpace.ID, "sun"), 500_000);
        List<String> wrong = new ArrayList<>();
        check(wrong, environment.open(nowhere).declared().isEmpty(), "nobody declares, yet deep space is applied");
        space.bodies().put(BodyEnvironment.KEY.set(space.universe().body(home).orElseThrow().toBuilder(),
                BodyEnvironment.builder().build()).build());
        try {
            check(wrong, environment.open(nearHome).declared().contains(Contribution.GRAVITY), "not around home");
            check(wrong, environment.open(nearMoon).declared().isEmpty(), "around the moon, which declares nothing: "
                    + environment.open(nearMoon).declared());
            check(wrong, environment.open(between).declared().contains(Contribution.GRAVITY), "not between planets");
            check(wrong, environment.open(nowhere).declared().contains(Contribution.GRAVITY), "not in deep space");
        } finally {
            space.bodies().reset(home);
        }
        helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
        helper.succeed();
    }

    private static Pose around(SpaceService space, Id body, double fromCentre) {
        SpacePos centre = space.poseOf(Ref.body(body)).orElseThrow().position();
        return Pose.at(centre.plus(new Vec3d(0, fromCentre, 0)));
    }

    private static void check(List<String> wrong, boolean right, String said) {
        if (!right) {
            wrong.add(said);
        }
    }
}
