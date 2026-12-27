package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.motion.Motion;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * La mesure du plan (tâche 9) : une reconstruction de la couche engendrée avec 1 000 puis 5 000 corps, une valeur chacune,
 * dans le journal (ligne {@code [procedural-measure]}). Ce n'est pas un seuil : la machine fait varier le temps. Essayée dans
 * le paquet du serveur, dont l'univers vivant n'est pas public.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ProceduralInternalsGameTests {
    private ProceduralInternalsGameTests() {
    }

    @GameTest(template = "empty", batch = "procedural_measure", timeoutTicks = 200)
    public static void measureTheUniverseRebuild(GameTestHelper helper) {
        SpaceServer space = SpaceServer.get();
        try {
            for (int total : new int[] {1000, 5000}) {
                List<StarSystem> systems = new ArrayList<>();
                List<Body> bodies = new ArrayList<>();
                int perSystem = 50;
                for (int i = 0; i < total / perSystem; i++) {
                    Id id = new Id("measure", "s" + i);
                    systems.add(StarSystem.builder(id).position(new GalacticPos(i, 0, 0)).build());
                    Id star = new Id("measure", "s" + i + "/star");
                    bodies.add(Body.builder(star).system(id).radius(7e8).build());
                    for (int j = 1; j < perSystem; j++) {
                        bodies.add(Body.builder(new Id("measure", "s" + i + "/b" + j)).system(id).parent(star).radius(1e6)
                                .motion(Motion.fixed(1e9 + j * 1e6, 0, 0)).build());
                    }
                }
                long start = System.nanoTime();
                space.universe().procedural(systems, bodies);
                long took = System.nanoTime() - start;
                helper.assertTrue(space.universe().universe().body(new Id("measure", "s0/b1")).isPresent(),
                        "the bodies are not there");
                EriniumSpace.LOGGER.info("[procedural-measure] universe rebuild with {} generated bodies: {} ms", total,
                        took / 1_000_000.0);
            }
        } finally {
            // La couche engendrée redevient celle des cellules réalisées.
            space.restartProcedural();
        }
        helper.assertTrue(space.universe().universe().body(new Id("measure", "s0/b1")).isEmpty(), "the measure bodies stayed");
        helper.succeed();
    }
}
