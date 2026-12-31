package fr.eriniumgroup.space.core.collisions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.collisions.PairWatch.Change;
import fr.eriniumgroup.space.core.collisions.PairWatch.Pair;
import fr.eriniumgroup.space.core.collisions.PairWatch.State;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.spatial.Sweep;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PairWatchTest {
    private static final Id SYSTEM = Id.parse("t:s");
    private static final SpaceShape BALL = SpaceShapes.sphere(1);
    private static final double SKIN = 1e-3;
    private static final double APART = 1e-2;
    private static final Pair<String> PAIR = new Pair<>("a", "b", null);

    private final PairWatch<String> watch = new PairWatch<>();
    private final List<Change> changes = new ArrayList<>();
    /** Combien d'écarts ont été mesurés. */
    private int measured;

    private static Pose at(double x) {
        return Pose.at(SpacePos.origin(SYSTEM).plus(new Vec3d(x, 0, 0)));
    }

    /** Une boule qui va de {@code from} à {@code to} devant une boule qui reste à l'origine. */
    private PairWatch.Way way(double from, double to) {
        return way(BALL, from, to);
    }

    private PairWatch.Way way(SpaceShape still, double from, double to) {
        return new PairWatch.Way() {
            @Override
            public boolean apart(double reach) {
                double nearest = from * to <= 0 ? 0 : Math.min(Math.abs(from), Math.abs(to));
                return nearest - 1 - still.radius() > reach;
            }

            @Override
            public double length() {
                return Math.abs(to - from);
            }

            @Override
            public boolean convex() {
                return still.parts().size() == 1;
            }

            private Pose there(double part) {
                return at(from + (to - from) * part);
            }

            @Override
            public double gap(double part) {
                measured++;
                return Sweep.distance(BALL, there(part), still, at(0));
            }

            @Override
            public Optional<Sweep.Contact> first(double after, double reach) {
                return Sweep.first(BALL, there(after), at(to), still, at(0), at(0), reach)
                        .map(contact -> new Sweep.Contact(after + (1 - after) * contact.fraction(), contact.point(),
                                contact.normal(), contact.converged()));
            }
        };
    }

    /** Des plaques de deux mètres d'épaisseur, face au chemin, à ces places. */
    private static SpaceShape plates(double... places) {
        SpaceShape.Convex plate = SpaceShapes.box(new Vec3d(1, 50, 50)).parts().get(0).convex();
        return SpaceShapes.compound(java.util.Arrays.stream(places)
                .mapToObj(x -> new SpaceShape.Part(new Vec3d(x, 0, 0), Quat.IDENTITY, plate)).toList());
    }

    /** Une suite de places, une par seconde. */
    private void walk(State state, double start, double enter, double leave, double... places) {
        for (int i = 1; i < places.length; i++) {
            state.pass(1, start + i - 1, start + i, enter, leave, way(places[i - 1], places[i]), changes::add);
        }
    }

    private List<Change> met() {
        return changes.stream().filter(change -> change.contact() != null).toList();
    }

    @Test
    void aPairIsAnnouncedOnceUntilItSeparates() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, SKIN, APART, 10, 5, 1, 0.5, 1.5, 2, 2.005, 1);
        assertEquals(1, met().size(), changes.toString());
        Change first = met().get(0);
        assertEquals(1.75, first.time(), 1e-3, "at three quarters of the second step");
        assertTrue(state.in());
        walk(state, 7, SKIN, APART, 1, 2.1, 5);
        assertFalse(state.in(), "apart again");
        walk(state, 9, SKIN, APART, 5, -5);
        assertEquals(2, met().size(), "a second meeting: " + changes);
        assertFalse(state.in(), "gone through in one step");
        assertEquals(10, state.until());
    }

    @Test
    void bornTouchingIsSilent() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, SKIN, APART, 1, 1.5, 1);
        assertTrue(state.in());
        assertEquals(List.of(), met());
        assertEquals(1, changes.size(), "only found so");
        assertEquals(0, changes.get(0).time());
        walk(state, 2, SKIN, APART, 1, 3, 1);
        assertEquals(1, met().size(), "once apart, it counts again");
    }

    /** Téléportée d'un côté à l'autre, ou droit dedans : ni chemin, ni choc. */
    @Test
    void aJumpIsNoWay() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, SKIN, APART, 10, 9);
        walk(state, 1, SKIN, APART, -9, -10);
        assertEquals(List.of(), changes);
        walk(state, 2, SKIN, APART, 0.5, 0.4);
        assertTrue(state.in());
        assertEquals(List.of(), met());
        walk(state, 3, SKIN, APART, 50, 60);
        assertFalse(state.in());
    }

    @Test
    void exitNeedsTheMargin() {
        double radius = 100;
        double leave = radius * 1.05;
        State state = watch.open(PAIR, 0);
        walk(state, 0, radius, leave, 200, 101, 103, 106.9, 101, 106.9);
        assertEquals(List.of(true), changes.stream().map(Change::entering).toList(), changes.toString());
        assertEquals(98.0 / 99, changes.get(0).time(), 1e-3, "their surfaces are at 100 metres");
        walk(state, 5, radius, leave, 106.9, 107.1);
        assertEquals(List.of(true, false), changes.stream().map(Change::entering).toList());
        assertEquals(leave, changes.get(1).gap(), 1e-3);
        walk(state, 6, radius, leave, 107.1, 103, 101.9);
        assertEquals(3, changes.size(), "in again");
    }

    /** Traversé d'un seul pas : entré, puis sorti. */
    @Test
    void aFastPassEntersAndLeaves() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, 10, 11, 1e6, -1e6);
        assertEquals(List.of(true, false), changes.stream().map(Change::entering).toList());
        assertFalse(state.in());
    }

    /** Elle rebondit sur une paroi d'une caisse creuse et atteint l'autre dans le même pas, puis la traverse. */
    @Test
    void theFarWallOfAHollowShapeIsMetInTheSameStep() {
        SpaceShape hollow = plates(-101, 101);
        State state = watch.open(PAIR, 0);
        state.pass(1, 0, 1, SKIN, APART, way(hollow, 0, -99.5), changes::add);
        assertEquals(1, met().size());
        double touch = met().get(0).time();
        double wall = 99 - SKIN;
        assertEquals(wall / 99.5, touch, 1e-6);
        watch.rewind("a", touch);
        assertTrue(state.in(), "it touches the wall it leaves");
        state.pass(1, touch, touch + 1, SKIN, APART, way(hollow, -wall, 250), changes::add);
        assertEquals(2, met().size(), "the other wall: " + changes);
        assertEquals(touch + 2 * wall / (250 + wall), met().get(1).time(), 1e-5);
        assertEquals(List.of(true, false, true, false), changes.stream().map(Change::entering).toList());
        assertFalse(met().get(1).coarse());
        assertFalse(state.in(), "beyond it");
    }

    /** Un peigne : on en dit autant qu'on s'est donné, et que la suite n'a pas été cherchée. */
    @Test
    void aShapeMetTooOftenInOneStepSaysSo() {
        double[] places = IntStream.range(0, 40).mapToDouble(i -> 10 * i).toArray();
        State state = watch.open(PAIR, 0);
        state.pass(1, 0, 1, SKIN, APART, way(plates(places), -20, 500), changes::add);
        assertEquals(PairWatch.MEETINGS, met().size());
        assertEquals(List.of(PairWatch.MEETINGS - 1), IntStream.range(0, met().size())
                .filter(i -> met().get(i).coarse()).boxed().toList(), "only the last says so");
        assertFalse(state.in(), "it is beyond them all");
        assertEquals(1, state.until());
    }

    /** Ce qui reste dedans tout un pas, d'un astre ou d'une forme creuse, ne coûte que quelques mesures. */
    @Test
    void stayingInsideCostsLittle() {
        SpaceShape planet = SpaceShapes.sphere(1e6);
        State state = watch.open(PAIR, 0);
        state.pass(1, 0, 1, SKIN, APART, way(planet, 0, 10), changes::add);
        assertTrue(state.in());
        measured = 0;
        state.pass(2, 1, 2, SKIN, APART, way(planet, 10, 5e5), changes::add);
        assertTrue(state.in());
        assertTrue(measured <= 3, measured + " gaps measured in a planet");
        SpaceShape thick = SpaceShapes.compound(List.of(planet.parts().get(0), planet.parts().get(0)));
        measured = 0;
        state.pass(3, 2, 3, SKIN, APART, way(thick, 10, 5e5), changes::add);
        assertTrue(state.in());
        assertTrue(measured <= 60, measured + " gaps measured in a shape that may be hollow");
    }

    /** La sortie se dit à son heure, pas à la fin du pas. */
    @Test
    void leavingIsToldAtItsMoment() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, SKIN, APART, -10, 10);
        assertEquals(List.of(true, false), changes.stream().map(Change::entering).toList());
        assertEquals((12 + APART) / 20, changes.get(1).time(), 1e-4);
        assertEquals(APART, changes.get(1).gap(), 1e-3);
        assertTrue(changes.get(1).gap() > APART);
    }

    /** Un choc a changé la route de l'une : ce qu'on avait vu après lui n'a pas eu lieu. */
    @Test
    void rewindingForgetsWhatCameAfter() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, SKIN, APART, 10, 9, 1);
        assertTrue(state.in());
        watch.rewind("a", 1.2);
        assertFalse(state.in(), "it met later than that");
        assertEquals(1.2, state.until());
        walk(state, 2, SKIN, APART, 9, 1);
        watch.rewind("b", 2.95);
        assertTrue(state.in(), "it had met by then");
        watch.rewind("someone else", 0);
        assertEquals(2.95, state.until());
        watch.rewind("a", 50);
        assertEquals(2.95, state.until(), "never forward");
    }

    @Test
    void pairsAreFoundByEitherEnd() {
        Object asked = new Object();
        watch.open(PAIR, 3);
        watch.open(new Pair<>("a", "c", null), 3);
        watch.open(new Pair<>("a", "b", asked), 3);
        assertEquals(3, watch.of("a").size());
        assertEquals(2, watch.of("b").size());
        assertEquals("a", watch.of("c").stream().map(Pair::first).collect(Collectors.joining()));
        assertNotNull(watch.get(PAIR));
        assertEquals(3, watch.open(PAIR, 8).until(), "the one there is");
        watch.close(PAIR);
        assertNull(watch.get(PAIR));
        assertEquals(1, watch.of("b").size());
        assertEquals(2, watch.size());
        assertEquals(List.of(), watch.of("nobody"));
    }

    /** Entendu à chaque tick pendant qu'elles se touchent : un choc, puis un autre après un silence. */
    @Test
    void aContactHeardAtEachTickIsOneMeeting() {
        State state = watch.open(PAIR, 0);
        assertTrue(state.hear(100, 10));
        for (int tick = 101; tick < 130; tick++) {
            assertFalse(state.hear(tick, 10), "tick " + tick);
        }
        state.brush(135, 10);
        assertFalse(state.hear(145, 10), "a graze keeps it going");
        assertTrue(state.hear(156, 10), "eleven ticks of silence");
        state.brush(180, 10);
        assertTrue(state.hear(181, 10), "a graze alone starts nothing");
        assertTrue(state.hear(182, 0), "zero: each one counts");
    }

    /** Annoncée par nous, puis tenue par une physique qui la voit aussi : la même rencontre, dite une fois. */
    @Test
    void aMeetingChangingHandsIsToldOnce() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, SKIN, APART, 10, 1);
        assertEquals(1, met().size());
        state.tell();
        assertFalse(state.hear(50, 10), "long after, still the same: they never parted");
        state.skip(51, 5, APART, way(1, 1.5));
        assertFalse(state.hear(70, 10));
        state.skip(71, 6, APART, way(2, 3));
        assertFalse(state.hear(75, 10), "apart, but heard five ticks ago");
        assertTrue(state.hear(90, 10));
        assertEquals(6, state.until());
    }

    @Test
    void aTimeJumpKeepsWhatTouches() {
        State state = watch.open(PAIR, 0);
        walk(state, 0, SKIN, APART, 10, 1);
        watch.restart(1000);
        assertEquals(1000, state.until());
        assertTrue(state.in());
        watch.rewind("a", 999);
        assertTrue(state.in(), "nothing of before can be undone");
    }
}
