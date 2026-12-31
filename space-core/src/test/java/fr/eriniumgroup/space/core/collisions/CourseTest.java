package fr.eriniumgroup.space.core.collisions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.collisions.Course.Spot;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CourseTest {
    private final Course<String> course = new Course<>(Double.NEGATIVE_INFINITY, "a");

    private static List<Double> turns(Course<?> course, double after, double until) {
        List<Double> turns = new ArrayList<>();
        course.turns(after, until, turns::add);
        return turns;
    }

    /** Une écriture est un saut : avant, l'ancienne place ; après, la nouvelle ; aucun chemin entre les deux. */
    @Test
    void aWriteIsAJump() {
        assertTrue(course.write(10, "b"));
        assertEquals(new Spot<>("a", null, 0), course.at(9, false));
        assertEquals(new Spot<>("a", null, 0), course.at(10, true));
        assertEquals(new Spot<>("b", null, 0), course.at(10, false));
        assertEquals(new Spot<>("b", null, 0), course.at(11, true));
        assertEquals(List.of(10.0), turns(course, 5, 20));
        assertEquals(List.of(), turns(course, 10, 20));
        assertEquals("b", course.last());
    }

    @Test
    void theSamePlaceAgainIsNothing() {
        assertFalse(course.write(10, "a"));
        assertEquals(1, course.size());
    }

    /** Un lot abandonné rend l'ancienne place au même instant : rien ne s'est passé. */
    @Test
    void aWriteUndoneInTheSameInstantLeavesNoTrace() {
        course.write(10, "b");
        course.write(10, "c");
        assertEquals(2, course.size());
        assertEquals(new Spot<>("a", null, 0), course.at(10, true));
        assertFalse(course.write(10, "a"));
        assertEquals(1, course.size());
        assertEquals(List.of(), turns(course, 0, 20));
    }

    /** Un chemin parcouru pendant un tick : à mi-tick, à mi-chemin. */
    @Test
    void aGlideIsAWay() {
        course.glide(9, 10, "b");
        assertEquals(new Spot<>("a", null, 0), course.at(8, false));
        assertEquals(new Spot<>("a", "b", 0.5), course.at(9.5, false));
        assertEquals(new Spot<>("a", "b", 1), course.at(10, true));
        assertEquals(new Spot<>("b", null, 0), course.at(10, false));
        course.glide(10, 11, "c");
        assertEquals(new Spot<>("b", "c", 0.25), course.at(10.25, false));
        assertEquals(new Spot<>("a", "b", 0.5), course.at(9.5, true));
        assertEquals(List.of(9.0, 10.0, 11.0), turns(course, 0, 20));
    }

    /** Déplacé par un mod pendant le tick, puis écrit par son vol : le saut n'est pas un chemin. */
    @Test
    void aGlideAfterAJumpInTheSameTickIsNoWay() {
        course.glide(9, 10, "b");
        course.write(11, "far");
        course.glide(10, 11, "farther");
        assertEquals(new Spot<>("b", null, 0), course.at(10.5, false));
        assertEquals(new Spot<>("farther", null, 0), course.at(11, false));
    }

    /** Ce qui a glissé puis est remis à sa place du début du même tick a tout de même glissé. */
    @Test
    void aWriteAfterAGlideKeepsTheWay() {
        course.glide(9, 10, "b");
        assertTrue(course.write(10, "c"));
        assertEquals(new Spot<>("a", "b", 1), course.at(10, true));
        assertFalse(course.write(10, "b"));
        assertEquals(new Spot<>("b", null, 0), course.at(10, false));
        assertEquals(new Spot<>("a", "b", 0.5), course.at(9.5, false));
    }

    /** Le temps arrêté : rien ne se parcourt, tout est un saut. */
    @Test
    void aGlideOfNoTimeIsAWrite() {
        course.glide(10, 10, "b");
        assertEquals(new Spot<>("a", null, 0), course.at(10, true));
        assertEquals(new Spot<>("b", null, 0), course.at(10, false));
    }

    @Test
    void whatNobodyWillAskAnyMoreIsForgotten() {
        for (int tick = 1; tick <= 100; tick++) {
            course.glide(tick - 1, tick, "p" + tick);
            course.forget(tick - 5);
            assertTrue(course.size() <= 7, "after tick " + tick + ": " + course.size());
        }
        assertEquals(new Spot<>("p95", "p96", 0.5), course.at(95.5, false));
        course.forget(1000);
        assertEquals(1, course.size());
        assertEquals("p100", course.last());
    }

    @Test
    void whatIsBornHasNoPast() {
        Course<String> born = new Course<>(10, "x");
        assertEquals(10, born.birth());
        born.write(10, "y");
        assertEquals(new Spot<>("y", null, 0), born.at(10, true), "written again while it is made");
    }

    @Test
    void jumpsAreToldFromWays() {
        course.glide(9, 10, "b");
        assertEquals(Double.NEGATIVE_INFINITY, course.jumped());
        assertEquals(Double.POSITIVE_INFINITY, course.jump(0));
        course.write(12, "c");
        course.glide(12, 13, "d");
        course.write(15, "e");
        assertEquals(15, course.jumped());
        assertEquals(12, course.jump(0));
        assertEquals(15, course.jump(12));
    }

    /** Un rebond appris à la fin du tick a eu lieu au milieu : la nouvelle route part de là. */
    @Test
    void aPlaceCanCountFromAnEarlierMoment() {
        course.write(10, "b");
        assertTrue(course.redate(10, 9.25));
        assertEquals(new Spot<>("a", null, 0), course.at(9.25, true));
        assertEquals(new Spot<>("b", null, 0), course.at(9.25, false));
        course.write(10, "c");
        assertTrue(course.redate(10, 9.25), "twice at the same moment");
        assertEquals(new Spot<>("c", null, 0), course.at(9.25, false));
        course.write(11, "d");
        assertFalse(course.redate(11, 9), "it went somewhere in between");
        assertFalse(course.redate(12, 11.5), "nothing was written then");
        assertFalse(new Course<>(5, "x").redate(5, 4), "it was not there before");
        assertEquals(new Spot<>("c", null, 0), course.at(10.5, false));
    }

    /** Un choc au milieu d'un chemin : il s'arrête là, et ce qui en a été fait ne change pas. */
    @Test
    void aWayCanEndBeforeItsEnd() {
        course.glide(9, 10, "b");
        assertTrue(course.glided());
        assertFalse(course.redate(10, 9.5), "its end is not another place");
        course.write(10, "c");
        assertTrue(course.redate(10, 9.5));
        assertEquals(new Spot<>("a", "b", 0.25), course.at(9.25, false));
        assertEquals(new Spot<>("a", "b", 0.5), course.at(9.5, true));
        assertEquals(new Spot<>("c", null, 0), course.at(9.5, false));
        assertEquals(9.5, course.jump(9));
        course.forget(9.6);
        assertFalse(course.glided());
    }
}
