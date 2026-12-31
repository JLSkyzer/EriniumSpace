package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Ce que le moteur retient pour les chocs, essayé dans son paquet : ce qu'aucun essai par l'API ne peut réunir. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class CollisionInternalsGameTests {
    private CollisionInternalsGameTests() {
    }

    /**
     * Un astre mesuré, puis changé, sur un serveur où personne ne guettait encore : quand quelqu'un s'y met, il est vu tel
     * qu'il est. Le serveur d'essai a des profils déclarés, et suit donc tout depuis toujours : seul un suivi neuf a manqué
     * ce changement.
     */
    @GameTest(template = "empty", batch = "collisionWaking")
    public static void whatChangedBeforeAnyoneWatchedIsMeasuredAgain(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Id system = new Id(EriniumSpace.ID, "collision_waking");
        Id changed = new Id(EriniumSpace.ID, "collision_waking_changed");
        Id same = new Id(EriniumSpace.ID, "collision_waking_same");
        space.bodies().putSystems(List.of(StarSystem.builder(system).build()));
        try {
            space.bodies().put(ball(changed, system, 0, 1000));
            space.bodies().put(ball(same, system, 5000, 1000));
            double before = space.spatial().distance(Ref.body(changed), Ref.body(same)).orElseThrow();
            space.bodies().put(ball(changed, system, 0, 10));
            Paths paths = new Paths(SpaceServer.get());
            List<Ref> outdated = new ArrayList<>();
            paths.wake(outdated::add);
            double now = paths.known(paths.track(Ref.body(changed))).radius;
            double other = paths.known(paths.track(Ref.body(same))).radius;
            helper.assertTrue(before == 3000, "distance between them, at first: " + before);
            helper.assertTrue(now == 10 && other == 1000,
                    "radius of the one that changed: " + now + ", of the other: " + other);
            helper.assertTrue(outdated.contains(Ref.body(changed)) && !outdated.contains(Ref.body(same)),
                    "to be read again: " + outdated);
        } finally {
            space.bodies().remove(changed, RemovalPolicy.REFUSE);
            space.bodies().remove(same, RemovalPolicy.REFUSE);
            space.bodies().removeSystem(system);
        }
        helper.succeed();
    }

    private static Body ball(Id id, Id system, double x, double radius) {
        return Body.builder(id).system(system).radius(radius).motion(Motion.fixed(x, 0, 0)).build();
    }
}
