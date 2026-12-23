package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.example.skiff.Guidance;
import org.junit.jupiter.api.Test;

/** How the skiff is pointed: the levers asked for a direction, and the direction to burn toward. */
class GuidanceTest {
    private static final double[] LEVEL = {0, 0, 0, 1};
    private static final double S = Math.sqrt(0.5);
    /** Nose straight up: a quarter turn about +X, the craft's right. */
    private static final double[] NOSE_UP = {S, 0, 0, S};

    @Test
    void aTurnedCraftSeesTheWorldInItsOwnFrame() {
        assertArrayEquals(new double[] {0, 0, -1}, Guidance.toCraft(NOSE_UP, new double[] {0, 1, 0}), 1e-9);
        assertArrayEquals(new double[] {0, 1, 0}, Guidance.toCraft(LEVEL, new double[] {0, 1, 0}), 1e-9);
    }

    @Test
    void onTheGroundTheNoseIsRaisedBeforeTheThrusterOpens() {
        Guidance.Stick stick = Guidance.aim(LEVEL, new double[] {0, 1, 0});
        assertEquals(1, stick.pitch(), 1e-9);
        assertEquals(0, stick.yaw(), 1e-9);
        assertEquals(0, stick.throttle(), 1e-9);
    }

    @Test
    void onceTheNosePointsWhereItShouldTheThrusterOpensAndTheLeversRest() {
        Guidance.Stick stick = Guidance.aim(NOSE_UP, new double[] {0, 5, 0});
        assertEquals(1, stick.throttle(), 1e-9);
        assertEquals(0, stick.pitch(), 1e-9);
        assertEquals(0, stick.yaw(), 1e-9);
    }

    @Test
    void aTargetOnTheRightIsAYawToTheRight() {
        Guidance.Stick stick = Guidance.aim(LEVEL, new double[] {1, 0, -1});
        assertTrue(stick.yaw() > 0 && Math.abs(stick.pitch()) < 1e-9, "right: " + stick);
        Guidance.Stick left = Guidance.aim(LEVEL, new double[] {-1, 0, -1});
        assertTrue(left.yaw() < 0, "left: " + left);
    }

    @Test
    void aTargetBehindIsReachedByPitchingOver() {
        Guidance.Stick stick = Guidance.aim(LEVEL, new double[] {0, 0, 1});
        assertEquals(1, stick.pitch(), 1e-9);
        assertEquals(0, stick.throttle(), 1e-9);
    }

    @Test
    void theBurnTurnsTheVelocityTheCraftHasIntoTheOneItWants() {
        // A target straight ahead on +X, the craft going up at 100 m/s: burn forward and down.
        double[] burn = Guidance.burn(new double[] {50_000, 0, 0}, new double[] {0, 100, 0}, 1500);
        assertTrue(burn[0] > 0.9 && burn[1] < 0, "toward the target, against the climb: " + burn[1]);
        assertEquals(1, Guidance.length(burn), 1e-9);
    }

    @Test
    void atTheWantedVelocityTheBurnPointsAtTheTarget() {
        double[] burn = Guidance.burn(new double[] {0, 0, -9000}, new double[] {0, 0, -1500}, 1500);
        assertArrayEquals(new double[] {0, 0, -1}, burn, 1e-9);
    }
}
