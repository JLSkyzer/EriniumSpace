package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.damage.DamageReport.Status;
import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les points des choses, essayés dans leur paquet : le serveur d'essai a des mods qui en donnent, un autre n'en a pas. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class IntegrityInternalsGameTests {
    private IntegrityInternalsGameTests() {
    }

    /** Le moteur tourne, mais aucun mod ne donne de points à rien : aucune chose n'est regardée, même frappée. */
    @GameTest(template = "empty", batch = "integrityUndeclared")
    public static void nothingDeclaredNothingHurt(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Id system = new Id(EriniumSpace.ID, "integrity_undeclared");
        Id body = new Id(EriniumSpace.ID, "integrity_undeclared_body");
        Ref ref = Ref.body(body);
        space.bodies().putSystems(List.of(StarSystem.builder(system).build()));
        try {
            space.bodies().put(Body.builder(body).system(system).radius(10).motion(Motion.fixed(0, 0, 0)).build());
            IntegrityServiceImpl integrity = new IntegrityServiceImpl(SpaceServer.get(), new Registrations());
            Status status = integrity.damage(DamageRequest.builder(ref, new Id(EriniumSpace.ID, "test_blast")).points(5)
                    .build()).status();
            helper.assertTrue(status == Status.NO_INTEGRITY, "a hit: " + status);
            helper.assertTrue(integrity.of(ref).isEmpty() && integrity.shown(ref).isEmpty()
                    && integrity.repair(ref, "hull", 5) == 0 && !integrity.set(ref, "hull", 5) && !integrity.reset(ref),
                    "it has points");
            helper.assertTrue(integrity.work() == 0, integrity.work() + " things looked at for their points");
        } finally {
            space.bodies().remove(body, RemovalPolicy.REFUSE);
            space.bodies().removeSystem(system);
        }
        helper.succeed();
    }
}
