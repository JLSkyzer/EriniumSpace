package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.example.skiff.SkiffFlight;
import fr.eriniumgroup.space.example.skiff.SkiffFlight.Command;
import fr.eriniumgroup.space.example.skiff.SkiffFlight.Reading;
import org.junit.jupiter.api.Test;

/** The skiff's flight rules, without a game: what the controller asks for, given what it reads. */
class SkiffFlightTest {
    private static final double[] EARTH = {0, -9.81, 0};
    private static final double[] NONE = {0, 0, 0};

    /** A craft of 160 kg, in the air, with a charged battery and no input; the test changes what it checks. */
    private static Reading air(double[] gravity, double[] velocity, double[] spin) {
        return new Reading(160, gravity, velocity, spin, false, 1, 0, 0, 0, 0, 0, 0);
    }

    private static Reading with(Reading r, double throttle, double brake, double steer, double pitch, double roll,
            double yaw) {
        return new Reading(r.mass(), r.gravity(), r.velocity(), r.angularVelocity(), r.onGround(), r.battery(),
                throttle, brake, steer, pitch, roll, yaw);
    }

    @Test
    void inGasTheDragNeverTakesMoreThanTheThrusterCanFight() {
        // The air of a planet at 3 km, at the speed the autopilot flies: the skiff (4,000 N) must still climb out.
        Command fast = SkiffFlight.command(new Reading(160, NONE, new double[] {0, 350, 0}, NONE, false, 1, 0, 0, 0, 0,
                0, 0, 0.86));
        assertEquals(-160 * 10, fast.force()[1], 1e-6);
        // Slowly, it is the gas that says: ½ρv²·4 m².
        Command slow = SkiffFlight.command(new Reading(160, NONE, new double[] {0, 20, 0}, NONE, false, 1, 0, 0, 0, 0,
                0, 0, 0.86));
        assertEquals(-0.5 * 0.86 * 20 * 20 * 4, slow.force()[1], 1e-6);
    }

    @Test
    void underGravityTheAirborneCraftHoversByItself() {
        Command command = SkiffFlight.command(air(EARTH, NONE, NONE));
        assertEquals(160 * 9.81, command.force()[1], 1e-6);
        assertEquals(0, command.force()[0], 1e-9);
        assertEquals(0, command.force()[2], 1e-9);
    }

    @Test
    void onTheGroundGravityIsLeftAlone() {
        Reading r = air(EARTH, NONE, NONE);
        Command command = SkiffFlight.command(new Reading(r.mass(), r.gravity(), r.velocity(), r.angularVelocity(),
                true, 1, 0, 0, 0, 0, 0, 0));
        assertEquals(0, command.force()[1], 1e-9);
    }

    @Test
    void onTheGroundTheWeightIsCarriedOnceThePilotAsksForThrustOrPitch() {
        Reading r = air(EARTH, NONE, NONE);
        Command thrust = SkiffFlight.command(new Reading(r.mass(), r.gravity(), r.velocity(), r.angularVelocity(),
                true, 1, 1, 0, 0, 0, 0, 0));
        assertEquals(160 * 9.81, thrust.force()[1], 1e-6);
        Command pitch = SkiffFlight.command(new Reading(r.mass(), r.gravity(), r.velocity(), r.angularVelocity(),
                true, 1, 0, 0, 0, 1, 0, 0));
        assertEquals(160 * 9.81, pitch.force()[1], 1e-6);
    }

    @Test
    void aFlatBatteryTakesTheAssistsAway() {
        Reading r = air(EARTH, new double[] {5, 2, 0}, new double[] {0.5, 0, 0});
        Command command = SkiffFlight.command(new Reading(r.mass(), r.gravity(), r.velocity(), r.angularVelocity(),
                false, 0, 0, 1, 0, 1, 0, 0));
        for (int axis = 0; axis < 3; axis++) {
            assertEquals(0, command.force()[axis], 1e-9);
            assertEquals(0, command.torque()[axis], 1e-9);
        }
    }

    @Test
    void whenIdleTheClimbIsDampedSoTheCraftHoldsItsAltitude() {
        Command command = SkiffFlight.command(air(EARTH, new double[] {0, 6, 0}, NONE));
        assertTrue(command.force()[1] < 160 * 9.81, "a climbing craft is pulled back: " + command.force()[1]);
        Command sinking = SkiffFlight.command(air(EARTH, new double[] {0, -6, 0}, NONE));
        assertTrue(sinking.force()[1] > 160 * 9.81, "a sinking craft is held up: " + sinking.force()[1]);
    }

    @Test
    void withThrottleTheClimbIsNotDamped() {
        Command command = SkiffFlight.command(with(air(EARTH, new double[] {0, 6, 0}, NONE), 1, 0, 0, 0, 0, 0));
        // The weight carried, less the assist near the ground (2 % of the speed a second).
        assertEquals(160 * (9.81 - 0.02 * 6), command.force()[1], 1e-6);
    }

    @Test
    void inSpaceNothingPushesAnIdleCraft() {
        Command command = SkiffFlight.command(air(NONE, new double[] {300, 0, -50}, NONE));
        for (int axis = 0; axis < 3; axis++) {
            assertEquals(0, command.force()[axis], 1e-9);
        }
    }

    @Test
    void aGasInOpenSpaceSlowsTheCraftAndNotUnderGravity() {
        Reading cloud = new Reading(160, NONE, new double[] {100, 0, 0}, NONE, false, 1, 0, 0, 0, 0, 0, 0, 0.05);
        // 0.5 * 0.05 kg/m3 * (100 m/s)^2 * 4 m2 = 1000 N against the velocity, with or without a battery.
        assertEquals(-1000, SkiffFlight.command(cloud).force()[0], 1e-6);
        Reading flat = new Reading(160, NONE, new double[] {100, 0, 0}, NONE, false, 0, 0, 0, 0, 0, 0, 0, 0.05);
        assertEquals(-1000, SkiffFlight.command(flat).force()[0], 1e-6);
        Reading near = new Reading(160, EARTH, NONE, NONE, false, 1, 0, 0, 0, 0, 0, 0, 1.2);
        assertEquals(0, SkiffFlight.command(near).force()[0], 1e-9);
    }

    @Test
    void inSpaceTheBrakePushesAgainstTheVelocity() {
        Command command = SkiffFlight.command(with(air(NONE, new double[] {300, 0, -50}, NONE), 0, 1, 0, 0, 0, 0));
        assertTrue(command.force()[0] < 0 && command.force()[2] > 0, "against the velocity: " + command.force()[0]);
        assertTrue(Math.abs(command.force()[0]) <= 160 * 30 + 1e-6, "a brake has a limit");
    }

    @Test
    void underGravityTheBrakeSettlesOnAGentleDescent() {
        Command fast = SkiffFlight.command(with(air(EARTH, new double[] {10, -20, 0}, NONE), 0, 1, 0, 0, 0, 0));
        assertTrue(fast.force()[0] < 0, "the sideways speed is taken off");
        assertTrue(fast.force()[1] > 160 * 9.81, "a fast fall is slowed: " + fast.force()[1]);
        Command settled = SkiffFlight.command(with(air(EARTH, new double[] {0, -3, 0}, NONE), 0, 1, 0, 0, 0, 0));
        assertEquals(160 * (9.81 + 0.02 * 3), settled.force()[1], 1e-6);
    }

    @Test
    void aboveTheCruiseSpeedTheGovernorPushesBack() {
        Command command = SkiffFlight.command(air(NONE, new double[] {0, 0, -900}, NONE));
        assertTrue(command.force()[2] > 0, "pushed back: " + command.force()[2]);
        Command below = SkiffFlight.command(air(NONE, new double[] {0, 0, -500}, NONE));
        assertEquals(0, below.force()[2], 1e-9);
    }

    @Test
    void theStickAsksForTurnsInTheCraftFrame() {
        Reading still = air(NONE, NONE, NONE);
        Command nose = SkiffFlight.command(with(still, 0, 0, 0, 1, 0, 0));
        assertTrue(nose.torque()[0] > 0, "pitch up is a turn about +X: " + nose.torque()[0]);
        Command roll = SkiffFlight.command(with(still, 0, 0, 0, 0, 1, 0));
        assertTrue(roll.torque()[2] < 0, "roll right is a turn about -Z: " + roll.torque()[2]);
        Command yaw = SkiffFlight.command(with(still, 0, 0, 0, 0, 0, 1));
        assertTrue(yaw.torque()[1] < 0, "yaw right is a turn about -Y: " + yaw.torque()[1]);
        Command steer = SkiffFlight.command(with(still, 0, 0, 1, 0, 0, 0));
        assertEquals(yaw.torque()[1], steer.torque()[1], 1e-9);
    }

    @Test
    void withNoInputTheSpinIsDamped() {
        Command command = SkiffFlight.command(air(NONE, NONE, new double[] {0.8, -0.4, 0.2}));
        assertTrue(command.torque()[0] < 0 && command.torque()[1] > 0 && command.torque()[2] < 0,
                "against the spin: " + java.util.Arrays.toString(command.torque()));
    }

    @Test
    void atTheAskedRateNoTorqueIsNeeded() {
        Reading r = air(NONE, NONE, new double[] {1.2, 0, 0});
        Command command = SkiffFlight.command(with(r, 0, 0, 0, 1, 0, 0));
        assertEquals(0, command.torque()[0], 1e-9);
    }

    @Test
    void theTorqueHasALimit() {
        Command command = SkiffFlight.command(air(NONE, NONE, new double[] {50, 0, 0}));
        double inertia = 160 * 0.8;
        assertTrue(Math.abs(command.torque()[0]) <= inertia * 8 + 1e-6, "limited: " + command.torque()[0]);
    }
}
