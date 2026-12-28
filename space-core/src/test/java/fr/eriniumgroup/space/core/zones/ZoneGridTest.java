package fr.eriniumgroup.space.core.zones;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ZoneGridTest {
    private static final Id HERE = new Id("test", "here");
    private static final Id ELSEWHERE = new Id("test", "elsewhere");

    private record Ball(double x, double z, double radius) {
        boolean covers(double px, double pz) {
            return Math.hypot(px - x, pz - z) <= radius;
        }
    }

    /** Quoi qu'on range, rien de ce qui contient le point n'est manqué, et rien n'est rendu deux fois. */
    @Test
    void nothingThatCoversAPointIsMissed() {
        Random random = new Random(42);
        ZoneGrid<Ball> grid = new ZoneGrid<>();
        List<Ball> balls = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            Ball ball = new Ball(random.nextInt(600) - 300 + random.nextDouble(),
                    random.nextInt(600) - 300 + random.nextDouble(), i % 50 == 0 ? 500 : random.nextDouble() * 40);
            balls.add(ball);
            grid.add(HERE, ball.x(), ball.z(), ball.radius(), ball);
        }
        for (int i = 0; i < 4000; i++) {
            double x = random.nextInt(700) - 350 + (i % 2 == 0 ? 0.5 : random.nextDouble());
            double z = random.nextInt(700) - 350 + (i % 2 == 0 ? 0.5 : random.nextDouble());
            List<Ball> near = grid.near(HERE, x, z);
            for (Ball ball : balls) {
                assertTrue(!ball.covers(x, z) || near.contains(ball), () -> ball + " missed at " + x + " " + z);
            }
            assertEquals(near.stream().distinct().count(), near.size());
        }
    }

    @Test
    void theEdgeOfAColumnIsReached() {
        ZoneGrid<String> grid = new ZoneGrid<>();
        grid.add(HERE, -8, 8, 8, "zone");
        assertEquals(List.of("zone"), grid.near(HERE, -16, 8));
        assertEquals(List.of("zone"), grid.near(HERE, 0, 8));
        assertEquals(List.of(), grid.near(HERE, -40, 8));
    }

    @Test
    void onlyItsWorldSeesAZone() {
        ZoneGrid<String> grid = new ZoneGrid<>();
        grid.add(HERE, 0, 0, 3, "near");
        grid.everywhere(HERE, "roaming");
        grid.add(HERE, 0, 0, Double.POSITIVE_INFINITY, "endless");
        assertEquals(List.of("near", "roaming", "endless"), grid.near(HERE, 1, 1));
        assertEquals(List.of("roaming", "endless"), grid.near(HERE, 1_000_000, 1));
        assertEquals(List.of(), grid.near(ELSEWHERE, 1, 1));
    }
}
