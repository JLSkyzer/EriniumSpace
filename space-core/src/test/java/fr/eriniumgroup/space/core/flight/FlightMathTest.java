package fr.eriniumgroup.space.core.flight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FlightMathTest {
    private static final Vec3d OFFSET = new Vec3d(100, -50, 7);

    @Test
    void theOffsetAdvancesByTheBlocksTimesTheFactor() {
        assertEquals(new Vec3d(300, -50, 7),
                FlightMath.advance(OFFSET, new Vec3d(5, 128, 5), new Vec3d(15, 128, 5), 20, 64));
        assertEquals(new Vec3d(101, -52, 10),
                FlightMath.advance(OFFSET, new Vec3d(5, 128, 5), new Vec3d(6, 126, 8), 1, 64));
    }

    @Test
    void aFastCraftIsNotTakenForAJump() {
        // 8 000 m/s sous une échelle de 1 : 400 blocs par tick, bien plus que les 64 de maxStep.
        double limit = FlightMath.stepLimit(64, 8_000, 1);
        assertTrue(limit >= 400, "limit " + limit);
        assertEquals(new Vec3d(500, -50, 7), FlightMath.advance(OFFSET, Vec3d.ZERO, new Vec3d(400, 0, 0), 1, limit));
        // Un saut sans rapport avec sa vitesse reste un saut.
        assertEquals(OFFSET, FlightMath.advance(OFFSET, Vec3d.ZERO, new Vec3d(1_500, 0, 0), 1, limit));
        // Un corps qui ne dit rien de sa vitesse, ou la dit absurde : le réglage seul.
        assertEquals(64, FlightMath.stepLimit(64, 0, 1));
        assertEquals(64, FlightMath.stepLimit(64, Double.NaN, 1));
        assertEquals(64, FlightMath.stepLimit(64, 100, 0));
        assertEquals(64, FlightMath.stepLimit(64, Double.POSITIVE_INFINITY, 1));
        // Lent, le réglage l'emporte : un saut de 100 blocs n'est pas du chemin d'un engin à 10 m/s.
        assertEquals(64, FlightMath.stepLimit(64, 10, 1));
    }

    @Test
    void aJumpBeyondTheMaximumStepAddsNothing() {
        assertEquals(OFFSET, FlightMath.advance(OFFSET, Vec3d.ZERO, new Vec3d(64.5, 0, 0), 20, 64));
        // Chaque axe sous le maximum, la longueur au-dessus.
        assertEquals(OFFSET, FlightMath.advance(OFFSET, Vec3d.ZERO, new Vec3d(40, 40, 40), 20, 64));
        assertEquals(new Vec3d(1380, -50, 7), FlightMath.advance(OFFSET, Vec3d.ZERO, new Vec3d(64, 0, 0), 20, 64));
    }

    @Test
    void whatIsNotAFiniteNumberNeverEntersTheOffset() {
        Vec3d block = new Vec3d(1, 0, 0);
        assertEquals(OFFSET, FlightMath.advance(OFFSET, Vec3d.ZERO, new Vec3d(Double.NaN, 0, 0), 20, 64));
        assertEquals(OFFSET, FlightMath.advance(OFFSET, new Vec3d(0, Double.POSITIVE_INFINITY, 0), block, 20, 64));
        assertEquals(OFFSET, FlightMath.advance(OFFSET, Vec3d.ZERO, block, Double.NaN, 64));
        assertEquals(OFFSET, FlightMath.advance(OFFSET, Vec3d.ZERO, block, Double.POSITIVE_INFINITY, 64));
    }

    @Test
    void aGroupIsLeftAloneUpToTheRadius() {
        assertEquals(Optional.empty(), FlightMath.recentre(Vec3d.ZERO, 4096));
        assertEquals(Optional.empty(), FlightMath.recentre(new Vec3d(4096, 0, 0), 4096));
        assertEquals(Optional.empty(), FlightMath.recentre(new Vec3d(2000, -2000, 2000), 4096));
    }

    @Test
    void beyondTheRadiusItComesBackToTheOriginInHeightAndPlan() {
        assertEquals(Optional.of(new Vec3d(-4097, 0, 0)), FlightMath.recentre(new Vec3d(4097, 0, 0), 4096));
        assertEquals(Optional.of(new Vec3d(-3000, 2900, 100)),
                FlightMath.recentre(new Vec3d(3000, -2900, -100), 4096));
    }

    @Test
    void betweenTheTwoDistancesNothingChanges() {
        assertFalse(FlightMath.join(1200, 1000));
        assertFalse(FlightMath.split(1200, 1500));
        assertTrue(FlightMath.join(999, 1000));
        assertFalse(FlightMath.split(999, 1500));
        assertTrue(FlightMath.split(1501, 1500));
        assertFalse(FlightMath.join(1501, 1000));
        assertFalse(FlightMath.join(1000, 1000));
        assertFalse(FlightMath.split(1500, 1500));
    }

    @Test
    void changingCentreKeepsTheAbsolutePlace() {
        Vec3d oldCentre = new Vec3d(149_600_000_000.0, 0, -2_000_000);
        Vec3d newCentre = new Vec3d(149_984_400_000.0, 1_000, -2_500_000);
        Vec3d offset = new Vec3d(384_000_000.25, -12.5, 8);
        Vec3d moved = FlightMath.reanchor(offset, oldCentre, newCentre);
        assertEquals(new Vec3d(-399_999.75, -1_012.5, 500_008), moved);
        assertEquals(oldCentre.plus(offset), newCentre.plus(moved));
    }

    @Test
    void theHeightMarginIsTheSettingOrWhatTheDimensionLeaves() {
        // Un plancher loin sous les cases : la marge réglée.
        assertEquals(1500, FlightMath.margin(1500, 128, -2032));
        // Un monde ordinaire : 192 blocs entre les cases et le plancher, jamais sous le plancher.
        assertEquals(192, FlightMath.margin(1500, 128, -64));
        assertEquals(16, FlightMath.margin(16, 128, -64));
    }

    @Test
    void whatIsShownBetweenTwoStatesNeverGoesPastTheLastOne() {
        Vec3d before = new Vec3d(0, 0, 0);
        Vec3d last = new Vec3d(10, -20, 30);
        assertEquals(before, FlightMath.between(before, last, 0, 2));
        assertEquals(new Vec3d(5, -10, 15), FlightMath.between(before, last, 1, 2));
        assertEquals(last, FlightMath.between(before, last, 2, 2));
        assertEquals(last, FlightMath.between(before, last, 500, 2));
        // Ni en deçà du précédent, quand l'horloge recule, ni de partage quand les deux sont du même instant.
        assertEquals(before, FlightMath.between(before, last, -3, 2));
        assertEquals(last, FlightMath.between(before, last, 1, 0));
    }
}
