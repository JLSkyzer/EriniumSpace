package fr.eriniumgroup.space.core.flight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FlightGroupsTest {
    private static final FlightZone ZONE = new FlightZone(new Id("test", "zone"), new Id("test", "system"), 16384, 128,
            20, 2000, 4000);
    private static final FlightGroups.Limits LIMITS = new FlightGroups.Limits(4096, 128, 1000, 1500);
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);

    private static Vec3d origin(int x, int z) {
        return new Vec3d(x * 16384.0, 128, z * 16384.0);
    }

    private static FlightGroups.Unit unit(UUID id, Vec3d at, Vec3d space, boolean movable, int crew) {
        return new FlightGroups.Unit(id, at, space, movable, crew);
    }

    private static Map<UUID, Vec3d> arrange(FlightGroups.Unit... units) {
        return FlightGroups.arrange(ZONE, List.of(units), LIMITS);
    }

    private static Vec3d after(Map<UUID, Vec3d> moves, FlightGroups.Unit unit) {
        return moves.getOrDefault(unit.id(), unit.at());
    }

    private static void near(Vec3d expected, Vec3d actual) {
        assertTrue(expected.minus(actual).length() < 1e-6, "expected " + expected + " but was " + actual);
    }

    @Test
    void twoCraftCloseInSpaceAreSetApartAsInSpace() {
        FlightGroups.Unit manned = unit(A, origin(0, 0), Vec3d.ZERO, true, 1);
        FlightGroups.Unit other = unit(B, origin(1, 0), new Vec3d(300, -40, 50), true, 0);
        Map<UUID, Vec3d> moves = arrange(manned, other);
        near(new Vec3d(300, -40, 50), after(moves, other).minus(after(moves, manned)));
        // Celui qui a le plus d'équipage reste.
        near(manned.at(), after(moves, manned));
    }

    @Test
    void betweenJoiningAndSplittingNothingMoves() {
        Vec3d apart = new Vec3d(1200, 0, 0);
        assertEquals(Map.of(), arrange(unit(A, origin(0, 0), Vec3d.ZERO, true, 1),
                unit(B, origin(1, 0), apart, true, 1)));
        assertEquals(Map.of(), arrange(unit(A, origin(0, 0), Vec3d.ZERO, true, 1),
                unit(B, origin(0, 0).plus(apart), apart, true, 1)));
    }

    @Test
    void aCraftOfACellWhoseBlocksNoLongerMatchItsMetresIsPutBack() {
        // Déplacé dans l'espace par un mod : en blocs il est resté à 500, en mètres il est à 1 300.
        FlightGroups.Unit manned = unit(A, origin(0, 0), Vec3d.ZERO, true, 1);
        FlightGroups.Unit other = unit(B, origin(0, 0).plus(new Vec3d(500, 0, 0)), new Vec3d(1300, 0, 0), true, 0);
        Map<UUID, Vec3d> moves = arrange(manned, other);
        near(manned.at(), after(moves, manned));
        near(manned.at().plus(new Vec3d(1300, 0, 0)), after(moves, other));
    }

    @Test
    void farApartInOneCellOneLeavesForAFreeCell() {
        Vec3d apart = new Vec3d(1600, 0, 0);
        FlightGroups.Unit manned = unit(A, origin(0, 0), Vec3d.ZERO, true, 2);
        FlightGroups.Unit leaving = unit(B, origin(0, 0).plus(apart), apart, true, 1);
        FlightGroups.Unit elsewhere = unit(C, origin(1, 0), new Vec3d(0, 0, 90_000), true, 1);
        Map<UUID, Vec3d> moves = arrange(manned, leaving, elsewhere);
        near(manned.at(), after(moves, manned));
        near(elsewhere.at(), after(moves, elsewhere));
        FlightGrid.Cell cell = FlightGrid.at(ZONE, after(moves, leaving));
        assertTrue(!cell.equals(new FlightGrid.Cell(0, 0)) && !cell.equals(new FlightGrid.Cell(1, 0)),
                "left for " + cell);
        near(FlightGrid.origin(ZONE, cell).position(), after(moves, leaving));
    }

    @Test
    void theOneThatCannotBeMovedKeepsTheCell() {
        Vec3d apart = new Vec3d(1600, 0, 0);
        FlightGroups.Unit unloaded = unit(B, origin(0, 0).plus(apart), apart, false, 0);
        FlightGroups.Unit manned = unit(A, origin(0, 0), Vec3d.ZERO, true, 3);
        Map<UUID, Vec3d> moves = arrange(manned, unloaded);
        near(unloaded.at(), after(moves, unloaded));
        assertTrue(!FlightGrid.at(ZONE, after(moves, manned)).equals(FlightGrid.at(ZONE, unloaded.at())));
    }

    @Test
    void anApproachingCraftJoinsTheOneThatCannotBeMoved() {
        FlightGroups.Unit unloaded = unit(A, origin(0, 0), Vec3d.ZERO, false, 0);
        FlightGroups.Unit arriving = unit(B, origin(1, 0), new Vec3d(0, 0, 700), true, 3);
        Map<UUID, Vec3d> moves = arrange(unloaded, arriving);
        near(unloaded.at().plus(new Vec3d(0, 0, 700)), after(moves, arriving));
        near(unloaded.at(), after(moves, unloaded));
    }

    @Test
    void aGroupTooFarFromItsOriginComesBackAsOneBlock() {
        Vec3d far = new Vec3d(4500, 0, 0);
        FlightGroups.Unit one = unit(A, origin(1, 0).plus(far), Vec3d.ZERO, true, 1);
        FlightGroups.Unit two = unit(B, origin(1, 0).plus(far).plus(new Vec3d(200, 30, 0)), new Vec3d(200, 30, 0), true,
                1);
        Map<UUID, Vec3d> moves = arrange(one, two);
        near(new Vec3d(200, 30, 0), after(moves, two).minus(after(moves, one)));
        near(origin(1, 0).plus(new Vec3d(-100, 0, 0)), after(moves, one));
    }

    @Test
    void aDivingCraftIsBroughtUpBeforeTheVoid() {
        Vec3d below = new Vec3d(10, 128 - 129, 0);
        FlightGroups.Unit diving = unit(A, below, Vec3d.ZERO, true, 1);
        Map<UUID, Vec3d> moves = arrange(diving);
        near(new Vec3d(10, 128, 0), after(moves, diving));
        // Un peu plus haut que la limite, rien ne bouge.
        assertEquals(Map.of(), arrange(unit(A, new Vec3d(10, 0.5, 0), Vec3d.ZERO, true, 1)));
    }

    @Test
    void theLowestCraftOfAGroupEndsAtTheHeightOfTheCell() {
        Vec3d deep = new Vec3d(0, -600, 0);
        FlightGroups.Unit high = unit(A, origin(0, 0), Vec3d.ZERO, true, 1);
        FlightGroups.Unit low = unit(B, origin(0, 0).plus(deep), deep, true, 1);
        Map<UUID, Vec3d> moves = arrange(high, low);
        assertEquals(128, after(moves, low).y(), 1e-6);
        assertEquals(728, after(moves, high).y(), 1e-6);
        // Une fois placé, le groupe ne bouge plus.
        assertEquals(Map.of(), arrange(unit(A, after(moves, high), Vec3d.ZERO, true, 1),
                unit(B, after(moves, low), deep, true, 1)));
    }

    @Test
    void aGroupWithACraftThatCannotBeMovedIsNotRecentred() {
        Vec3d far = new Vec3d(4500, 0, 0);
        assertEquals(Map.of(), arrange(unit(A, far, Vec3d.ZERO, true, 1),
                unit(B, far.plus(new Vec3d(10, 0, 0)), new Vec3d(10, 0, 0), false, 0)));
    }

    @Test
    void onlyTheHeightMovesWhenOnlyTheHeightIsExceeded() {
        FlightGroups.Unit high = unit(A, origin(1, 0).plus(new Vec3d(700, 300, -200)), Vec3d.ZERO, true, 1);
        near(origin(1, 0).plus(new Vec3d(700, 0, -200)), after(arrange(high), high));
    }

    @Test
    void theHeightIsCorrectedBeforeTheDistanceAcross() {
        // La hauteur d'abord : dans la même colonne, ses chunks tournent déjà et rien ne la retarde.
        FlightGroups.Unit both = unit(A, origin(0, 0).plus(new Vec3d(5000, -200, 0)), Vec3d.ZERO, true, 1);
        Vec3d first = after(arrange(both), both);
        near(origin(0, 0).plus(new Vec3d(5000, 0, 0)), first);
        FlightGroups.Unit raised = unit(A, first, Vec3d.ZERO, true, 1);
        near(origin(0, 0), after(arrange(raised), raised));
    }

    @Test
    void aHeightCorrectionIsNotDelayedByASplit() {
        Vec3d apart = new Vec3d(1600, 0, 0);
        FlightGroups.Unit manned = unit(A, origin(0, 0).plus(new Vec3d(0, -200, 0)), Vec3d.ZERO, true, 2);
        FlightGroups.Unit leaving = unit(B, origin(0, 0).plus(new Vec3d(1600, -200, 0)), apart, true, 1);
        Map<UUID, Vec3d> moves = arrange(manned, leaving);
        near(origin(0, 0), after(moves, manned));
        near(origin(0, 0).plus(apart), after(moves, leaving));
    }

    @Test
    void aHeightCorrectionIsNotDelayedByAJoin() {
        FlightGroups.Unit diving = unit(A, origin(0, 0).plus(new Vec3d(0, -200, 0)), Vec3d.ZERO, true, 1);
        FlightGroups.Unit other = unit(B, origin(1, 0), new Vec3d(300, 0, 0), true, 2);
        Map<UUID, Vec3d> moves = arrange(diving, other);
        near(origin(0, 0), after(moves, diving));
        near(other.at(), after(moves, other));
    }

    @Test
    void aChainOfCraftEndsInOneCell() {
        FlightGroups.Unit one = unit(A, origin(0, 0), Vec3d.ZERO, true, 1);
        FlightGroups.Unit two = unit(B, origin(1, 0), new Vec3d(900, 0, 0), true, 1);
        FlightGroups.Unit three = unit(C, origin(0, 1), new Vec3d(1800, 0, 0), true, 1);
        Map<UUID, Vec3d> moves = arrange(one, two, three);
        near(new Vec3d(900, 0, 0), after(moves, two).minus(after(moves, one)));
        near(new Vec3d(900, 0, 0), after(moves, three).minus(after(moves, two)));
        assertEquals(FlightGrid.at(ZONE, after(moves, one)), FlightGrid.at(ZONE, after(moves, three)));
    }
}
