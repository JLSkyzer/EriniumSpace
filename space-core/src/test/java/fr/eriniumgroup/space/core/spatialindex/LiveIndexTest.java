package fr.eriniumgroup.space.core.spatialindex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.MotionType.DistanceRange;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.universe.MotionCache;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** L'index qui sait quand ce qu'il a rangé ne vaut plus : ce qu'il redemande, et qu'il n'oublie personne. */
class LiveIndexTest {
    private static final Id SOL = Id.parse("t:sol");
    private static final Ref SYSTEM = Ref.system(SOL);
    /** Ce que dure un rangement, en secondes d'univers. */
    private static final double WINDOW = 10;

    /** Une chose qui tourne en rond autour de son repère. */
    private static final class Thing {
        final Ref ref;
        Ref frame = SYSTEM;
        Vec3d centre = Vec3d.ZERO;
        double turn;
        double speed;
        double radius;
        /** Ce qu'elle annonce ; la vraie vitesse par défaut. */
        double said = Double.NaN;

        Thing(int number) {
            ref = Ref.object(new UUID(0, number));
        }

        Vec3d offset(double time) {
            if (turn == 0) {
                return centre;
            }
            double angle = speed / turn * time;
            return centre.plus(new Vec3d(turn * Math.cos(angle), 0, turn * Math.sin(angle)));
        }
    }

    private final Map<Ref, Thing> things = new LinkedHashMap<>();
    private final List<Ref> asked = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private Consumer<Ref> whileAsked = ref -> {
    };
    private double now;
    private double window = WINDOW;
    private LiveIndex index = new LiveIndex(new FrameIndex(), new Source());

    private class Source implements LiveIndex.Source {
        @Override
        public Collection<Ref> all() {
            return List.copyOf(things.keySet());
        }

        @Override
        public Optional<LiveIndex.Place> place(Ref ref) {
            asked.add(ref);
            whileAsked.accept(ref);
            Thing thing = things.get(ref);
            return thing == null ? Optional.empty() : thing.frame == null ? Optional.of(LiveIndex.Place.NOWHERE)
                    : Optional.of(new LiveIndex.Place(thing.frame, thing.offset(now), thing.radius,
                            Double.isNaN(thing.said) ? thing.speed : thing.said));
        }

        @Override
        public void problem(String what, RuntimeException cause) {
            problems.add(what);
        }
    }

    private Thing thing(int number, double x) {
        Thing thing = new Thing(number);
        thing.centre = new Vec3d(x, 0, 0);
        things.put(thing.ref, thing);
        index.changed(thing.ref);
        return thing;
    }

    private Optional<Pose> pose(Ref ref) {
        if (ref.kind().equals(Ref.SYSTEM)) {
            return Optional.of(Pose.at(SpacePos.origin(Id.parse(ref.key()))));
        }
        Thing thing = things.get(ref);
        return thing == null || thing.frame == null ? Optional.empty()
                : pose(thing.frame).map(frame -> Pose.at(frame.position().plus(thing.offset(now))));
    }

    private Set<Ref> near(double x, double radius) {
        return new HashSet<>(index.near(at(x), radius, now, window, this::pose));
    }

    private static SpacePos at(double x) {
        return SpacePos.origin(SOL).plus(new Vec3d(x, 0, 0));
    }

    @Test
    void nothingIsAskedBeforeTheFirstSearch() {
        Thing rock = thing(1, 100);
        index.changed(rock.ref);
        index.stir();
        for (int i = 0; i < 50; i++) {
            index.tick(now += 1, WINDOW, 5);
        }
        assertEquals(List.of(), asked);
        assertEquals(0, index.size());
        assertEquals(Set.of(rock.ref), near(0, 100));
        assertEquals(1, index.size());
        assertEquals(List.of(rock.ref), asked);
    }

    @Test
    void whatDoesNotMoveIsAskedOnce() {
        Thing rock = thing(1, 100);
        near(0, 100);
        for (int i = 0; i < 100; i++) {
            index.tick(now += 1, WINDOW, 5);
            assertEquals(Set.of(rock.ref), near(0, 100));
        }
        assertEquals(1, asked.size());
        rock.centre = new Vec3d(5_000, 0, 0);
        index.changed(rock.ref);
        assertEquals(Set.of(), near(0, 100));
        assertEquals(Set.of(rock.ref), near(5_000, 1));
        things.remove(rock.ref);
        index.changed(rock.ref);
        assertEquals(Set.of(), near(5_000, 1));
        assertEquals(0, index.size());
    }

    @Test
    void aMovingThingIsFoundWhereItIsNowWithoutBeingAsked() {
        Thing moon = thing(1, 0);
        moon.turn = 1_000;
        moon.speed = 100;
        near(0, 0);
        asked.clear();
        for (int i = 0; i < 9; i++) {
            now += 1;
            Vec3d there = moon.offset(now);
            assertEquals(List.of(moon.ref), index.near(SpacePos.origin(SOL).plus(there), 0, now, WINDOW, this::pose));
        }
        assertEquals(List.of(), asked, "its margin holds for the whole window");
        now += 5;
        assertEquals(List.of(moon.ref),
                index.near(SpacePos.origin(SOL).plus(moon.offset(now)), 0, now, WINDOW, this::pose));
        assertEquals(1, asked.size(), "past the window its place is asked again");
    }

    @Test
    void theUpkeepIsSpreadOverTheTicks() {
        for (int i = 0; i < 200; i++) {
            Thing moon = thing(i, 0);
            moon.turn = 1_000 + i;
            moon.speed = 50;
        }
        near(0, 1e9);
        // Dix unités de temps par rangement, une par tick, et un tick de marge.
        double wide = WINDOW + 1;
        window = wide;
        near(0, 1e9);
        for (int i = 0; i < 40; i++) {
            asked.clear();
            index.tick(now += 1, wide, 10);
            assertEquals(20, asked.size());
            assertEquals(200, near(0, 1e9).size());
            assertEquals(20, asked.size(), "the search has nothing left to ask");
        }
    }

    @Test
    void aTimeJumpAsksAgain() {
        Thing moon = thing(1, 0);
        moon.turn = 1_000;
        moon.speed = 100;
        near(0, 0);
        for (double jump : new double[] {3_600, -7_200, -3, 1e9}) {
            now += jump;
            assertEquals(List.of(moon.ref),
                    index.near(SpacePos.origin(SOL).plus(moon.offset(now)), 0, now, WINDOW, this::pose), "after " + jump);
        }
    }

    /** Le temps accéléré, une durée de rangement plus longue vaut pour tous ; ralenti, les anciennes marges tombent. */
    @Test
    void aChangeOfWindowAsksAgain() {
        Thing moon = thing(1, 0);
        moon.turn = 1_000;
        moon.speed = 1;
        near(0, 0);
        window = 1_000;
        near(0, 0);
        assertEquals(2, asked.size());
        now += 900;
        near(0, 0);
        assertEquals(2, asked.size());
        window = 1;
        assertEquals(Set.of(), near(0, 0), "the wide margin is gone");
        assertEquals(3, asked.size());
    }

    @Test
    void withoutAWindowAPlaceHoldsForOneInstant() {
        Thing moon = thing(1, 0);
        moon.turn = 1_000;
        moon.speed = 1;
        window = 0;
        for (int i = 1; i <= 5; i++) {
            index.tick(now += 1, 0, 0);
            near(0, 1_100);
            near(0, 1_100);
            assertEquals(i, asked.size());
        }
        // Le temps arrêté : rien ne bouge, rien n'est redemandé.
        near(0, 1_100);
        assertEquals(5, asked.size());
    }

    @Test
    void anUnknownSpeedIsAskedAtEachInstantAndAfterAnyWrite() {
        Thing wild = thing(1, 0);
        wild.said = Double.POSITIVE_INFINITY;
        Thing rock = thing(2, 1e6);
        assertEquals(Set.of(wild.ref), near(0, 1));
        near(0, 1);
        assertEquals(2, asked.size());
        now += 1;
        wild.centre = new Vec3d(500, 0, 0);
        assertEquals(Set.of(wild.ref), near(500, 1));
        assertEquals(Set.of(), near(0, 1));
        assertEquals(3, asked.size());
        // Le même instant, mais elle suivait peut-être ce qui vient d'être écrit.
        wild.centre = new Vec3d(900, 0, 0);
        index.changed(rock.ref);
        assertEquals(Set.of(wild.ref), near(900, 1));
        wild.centre = new Vec3d(1_300, 0, 0);
        index.stir();
        assertEquals(Set.of(wild.ref), near(1_300, 1));
    }

    /** Le temps de l'univers peut être arrêté : un tick du serveur suffit à faire redemander, et un seul par tick. */
    @Test
    void anUnknownSpeedIsAskedAtEachTickEvenWhileTimeStands() {
        window = 0;
        Thing wild = thing(1, 0);
        wild.said = Double.POSITIVE_INFINITY;
        Thing rock = thing(2, 1e6);
        near(0, 1);
        asked.clear();
        for (int i = 1; i <= 10; i++) {
            index.tick(now, window, 20);
            wild.centre = new Vec3d(i * 1_000, 0, 0);
            assertEquals(Set.of(wild.ref), near(i * 1_000, 1));
            assertEquals(Set.of(rock.ref), near(1e6, 1));
        }
        assertEquals(java.util.Collections.nCopies(10, wild.ref), asked, "once a tick, and nothing else");
        // Personne ne cherche : rien n'est demandé.
        for (int i = 0; i < 10; i++) {
            index.tick(now, window, 20);
        }
        assertEquals(10, asked.size());
    }

    /** Une place qui lève une seule fois : la chose n'est perdue que pour ce tick, même si l'heure n'avance pas. */
    @Test
    void aPlaceThatThrowsOnceIsBackAtTheNextTickWhileTimeStands() {
        window = 0;
        Thing rock = thing(1, 100);
        whileAsked = ref -> {
            whileAsked = same -> {
            };
            throw new IllegalStateException("this place is broken on purpose");
        };
        assertEquals(Set.of(), near(100, 1));
        index.tick(now, window, 20);
        assertEquals(Set.of(rock.ref), near(100, 1));
        index.tick(now, window, 20);
        assertEquals(Set.of(rock.ref), near(100, 1));
        assertEquals(2, asked.size(), "found again, it does not move");
    }

    /** Un corps de mod bouge au milieu d'un tick : lui seul est redemandé, pas tout ce dont on ignore la vitesse. */
    @Test
    void onlyWhatMayHaveMovedIsAskedAgain() {
        Thing craft = thing(1, 0);
        craft.said = Double.POSITIVE_INFINITY;
        for (int i = 2; i < 100; i++) {
            thing(i, 1e6).said = Double.POSITIVE_INFINITY;
        }
        thing(100, 1e6).frame = null;
        near(0, 1);
        asked.clear();
        for (int i = 1; i <= 10; i++) {
            craft.centre = new Vec3d(i * 1_000, 0, 0);
            index.mayHaveMoved(craft.ref);
            assertEquals(Set.of(craft.ref), near(i * 1_000, 1));
            assertEquals(Set.of(), near((i - 1) * 1_000, 1));
        }
        assertEquals(java.util.Collections.nCopies(10, craft.ref), asked, "nothing else can have moved");
        now += 1;
        near(0, 1);
        assertEquals(10 + 100, asked.size(), "at another instant, all of them may have");
    }

    @Test
    void whatHasNoPlaceNowComesBack() {
        Thing lost = thing(1, 100);
        lost.frame = null;
        assertEquals(Set.of(), near(0, Double.POSITIVE_INFINITY));
        lost.frame = SYSTEM;
        now += 1;
        assertEquals(Set.of(lost.ref), near(0, 200));
        lost.frame = null;
        index.changed(lost.ref);
        assertEquals(Set.of(), near(0, 200));
        assertEquals(0, index.size());
    }

    /** Un code de mod qui écrit la chose dont on lui demande la place : la recherche finit, et le défaut est dit. */
    @Test
    void aThingThatWritesItselfWhenAskedDoesNotHang() {
        Thing rock = thing(1, 100);
        whileAsked = ref -> index.changed(ref);
        assertEquals(Set.of(rock.ref), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> near(0, 100)));
        assertEquals(1, problems.size(), problems::toString);
        whileAsked = ref -> {
        };
        assertEquals(Set.of(rock.ref), near(0, 100));
        assertEquals(1, problems.size(), problems::toString);
    }

    /** Deux choses qui se déplacent l'une l'autre sans fin : rangées de travers, elles sont quand même trouvées. */
    @Test
    void whatKeepsChangingIsStillFound() {
        Thing one = thing(1, 100);
        Thing other = thing(2, 200);
        Thing rock = thing(3, 300);
        whileAsked = ref -> {
            Thing moved = ref.equals(one.ref) ? other : one;
            if (!ref.equals(rock.ref)) {
                moved.centre = moved.centre.plus(new Vec3d(0, 1_000, 0));
                index.changed(moved.ref);
            }
        };
        near(300, 1);
        for (Thing thing : List.of(one, other)) {
            SpacePos there = pose(thing.ref).orElseThrow().position();
            // Elles bougent encore pendant cette recherche-ci : c'est la place d'après qui compte.
            Set<Ref> found = new HashSet<>(index.near(there, 0, now, window, this::pose));
            assertTrue(found.containsAll(List.of(one.ref, other.ref)), "lost: " + found);
        }
        assertEquals(1, problems.size(), problems::toString);
        whileAsked = ref -> {
        };
        index.tick(now, window, 5);
        assertEquals(Set.of(rock.ref), near(300, 1), "once they stop, nothing is given without reason");
    }

    /** Ces deux-là portent chacune une chose, qui n'est pas écrite, elle : elle ne manque pas pour autant. */
    @Test
    void whatARestlessThingCarriesIsStillFound() {
        Thing one = thing(1, 100);
        Thing other = thing(2, 200);
        List<Thing> carried = new ArrayList<>();
        for (Thing craft : List.of(one, other)) {
            Thing cargo = thing(3 + carried.size(), 30);
            cargo.frame = craft.ref;
            carried.add(cargo);
        }
        whileAsked = ref -> {
            if (ref.equals(one.ref) || ref.equals(other.ref)) {
                Thing moved = ref.equals(one.ref) ? other : one;
                moved.centre = moved.centre.plus(new Vec3d(0, 1_000, 0));
                index.changed(moved.ref);
            }
        };
        near(0, 1);
        for (int tick = 0; tick < 50; tick++) {
            for (Thing cargo : carried) {
                SpacePos there = pose(cargo.ref).orElseThrow().position();
                List<Ref> found = index.near(there, 0, now, window, this::pose);
                // La place d'après, si la recherche l'a encore déplacée : à l'essai de mesurer, à l'index de proposer.
                assertTrue(found.contains(cargo.ref), "tick " + tick + " lost " + cargo.ref + ": " + found);
            }
            index.tick(now, window, 5);
        }
        assertEquals(1, problems.size(), problems::toString);
    }

    /** Un repère écrit pendant que l'index cherche : ce qu'il porte est trouvé là où il vient d'aller. */
    @Test
    void whatAFrameWrittenDuringTheSearchCarriesIsFound() {
        Thing craft = thing(1, 100);
        Thing cargo = thing(2, 30);
        cargo.frame = craft.ref;
        near(0, 1);
        boolean[] moved = {false};
        List<Ref> found = index.near(at(5_030), 1, now, window, ref -> {
            if (!moved[0]) {
                moved[0] = true;
                craft.centre = new Vec3d(5_000, 0, 0);
                index.changed(craft.ref);
            }
            return pose(ref);
        });
        assertEquals(List.of(cargo.ref), found);
        assertEquals(List.of(), problems);
    }

    /** Tout oublié à la dernière place demandée : l'index n'est pas rempli de nouveau à chaque recherche du tick. */
    @Test
    void whatCannotBeSortedIsNotTriedAgainBeforeTheNextTick() {
        for (boolean forgets : new boolean[] {true, false}) {
            things.clear();
            problems.clear();
            asked.clear();
            index = new LiveIndex(new FrameIndex(), new Source());
            for (int i = 1; i <= 100; i++) {
                thing(i, i * 1_000);
            }
            Ref last = Ref.object(new UUID(0, 100));
            whileAsked = ref -> {
                if (ref.equals(last)) {
                    if (forgets) {
                        index.forget();
                    } else {
                        things.keySet().forEach(index::changed);
                    }
                }
            };
            for (int search = 0; search < 20; search++) {
                List<Ref> found = index.near(at(1_000), 1, now, window, this::pose);
                assertEquals(things.keySet(), new HashSet<>(found), "all of them, for want of better");
                assertTrue(index.whole(found), "nothing is left to look for further");
            }
            assertTrue(asked.size() <= 800, "twenty searches among a hundred things asked " + asked.size() + " places");
            index.tick(now, window, 5);
            near(1_000, 1);
            assertTrue(asked.size() <= 1_600, "one more tick asked " + asked.size() + " places in all");
            assertEquals(1, problems.size(), problems::toString);
            // Ce qui a changé pendant que l'index ne servait pas n'est pas oublié pour autant.
            whileAsked = ref -> {
            };
            things.get(last).centre = new Vec3d(-9_000, 0, 0);
            index.changed(last);
            index.tick(now, window, 5);
            List<Ref> found = index.near(at(-9_000), 1, now, window, this::pose);
            assertEquals(List.of(last), found);
            assertTrue(!index.whole(found), "there is more, further");
            assertEquals(Set.of(), near(100_000, 1));
        }
    }

    /** Une question d'un mod fait tout oublier au milieu du rangement : ce qui change ensuite compte aussi. */
    @Test
    void whatIsForgottenWhileAskedIsAskedAgain() {
        Thing early = thing(1, 100);
        Thing asking = thing(2, 200);
        near(0, 1);
        index.changed(early.ref);
        index.changed(asking.ref);
        whileAsked = ref -> {
            if (ref.equals(asking.ref)) {
                whileAsked = same -> {
                };
                index.forget();
                early.centre = new Vec3d(9_000, 0, 0);
                index.changed(early.ref);
            }
        };
        assertEquals(Set.of(early.ref), near(9_000, 1));
        assertEquals(Set.of(), near(100, 1));
        assertEquals(List.of(), problems);
    }

    /** Oublié à chaque question, l'index ne vaut rien : tout est proposé, la recherche finit, et le défaut est dit. */
    @Test
    void whatIsForgottenEachTimeDoesNotHangNorLie() {
        Thing rock = thing(1, 100);
        Thing far = thing(2, 1e9);
        whileAsked = ref -> index.forget();
        assertEquals(Set.of(rock.ref, far.ref), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> near(0, 100)));
        near(0, 100);
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(asked.size() <= 40, "asked " + asked.size() + " times");
        whileAsked = ref -> {
        };
        index.tick(now, window, 5);
        assertEquals(Set.of(rock.ref), near(0, 100));
        assertEquals(1, problems.size(), problems::toString);
    }

    /** Une place qui lève n'est pas un oubli : la chose est redemandée, les autres sont rangées, et c'est dit une fois. */
    @Test
    void aPlaceThatThrowsIsAskedAgain() {
        List<Ref> rocks = new ArrayList<>();
        for (int i = 1; i <= 50; i++) {
            rocks.add(thing(i, 100).ref);
        }
        whileAsked = ref -> {
            if (!ref.equals(rocks.get(49))) {
                throw new IllegalStateException("this place is broken on purpose");
            }
        };
        assertEquals(Set.of(rocks.get(49)), near(0, 100));
        assertEquals(1, problems.size(), problems::toString);
        whileAsked = ref -> {
        };
        now += 1;
        assertEquals(new HashSet<>(rocks), near(0, 100), "asked again at the next instant");
        assertEquals(1, problems.size(), problems::toString);
    }

    @Test
    void whatIsMadeOrRemovedWhileAnotherIsAskedCounts() {
        Thing rock = thing(1, 100);
        Thing gone = thing(2, 100);
        whileAsked = ref -> {
            if (ref.equals(rock.ref) && things.containsKey(gone.ref)) {
                things.remove(gone.ref);
                index.changed(gone.ref);
                thing(3, 50);
            }
        };
        assertEquals(Set.of(rock.ref, Ref.object(new UUID(0, 3))), near(0, 100));
    }

    @Test
    void aSearchInsideASearchIsRefused() {
        Thing rock = thing(1, 100);
        List<RuntimeException> refused = new ArrayList<>();
        whileAsked = ref -> refused.add(assertThrows(IllegalStateException.class, () -> near(0, 1)));
        assertEquals(Set.of(rock.ref), near(0, 100));
        assertEquals(1, refused.size());
        whileAsked = ref -> {
        };
        assertEquals(Set.of(rock.ref), near(0, 100));
    }

    @Test
    void aNegativeRadiusIsRefusedAndTheIndexKept() {
        thing(1, 100);
        assertThrows(IllegalArgumentException.class, () -> near(0, -1));
        assertThrows(IllegalArgumentException.class, () -> near(0, Double.NaN));
        assertEquals(List.of(), problems);
    }

    /** Un rangement de mod qui lève, où que ce soit : remplacé par le plus simple, et la réponse est quand même juste. */
    @Test
    void anIndexThatThrowsIsReplaced() {
        for (String broken : List.of("put", "remove", "near", "nothing")) {
            things.clear();
            problems.clear();
            LinearIndex real = new LinearIndex();
            index = new LiveIndex(new SpatialIndex() {
                private void may(String what) {
                    if (what.equals(broken)) {
                        throw new IllegalStateException("broken " + what);
                    }
                }

                @Override
                public void put(Entry entry) {
                    may("put");
                    real.put(entry);
                }

                @Override
                public boolean remove(Ref ref) {
                    may("remove");
                    return real.remove(ref);
                }

                @Override
                public void clear() {
                    may("clear");
                    real.clear();
                }

                @Override
                public void near(SpacePos centre, double radius, Frames frames, Consumer<Ref> found) {
                    may("near");
                    real.near(centre, radius, frames, found);
                    if (broken.equals("nothing")) {
                        found.accept(null);
                    }
                }

                @Override
                public void along(SpacePos from, Vec3d motion, double radius, Frames frames, Consumer<Ref> found) {
                    may("near");
                    real.along(from, motion, radius, frames, found);
                }
            }, new Source());
            Thing rock = thing(1, 100);
            Thing gone = thing(2, 100);
            assertEquals(Set.of(rock.ref, gone.ref), near(0, 100), broken);
            assertEquals(2, index.size(), broken);
            things.remove(gone.ref);
            index.changed(gone.ref);
            assertEquals(Set.of(rock.ref), near(0, 100), broken);
            assertEquals(1, index.size(), broken);
            assertEquals(1, problems.size(), broken + ": " + problems);
        }
    }

    /** Un rangement de mod qui rend ce qu'on ne lui a pas confié, ou plus : rien de tel ne sort d'ici. */
    @Test
    void whatWasNeverSortedIsNotGiven() {
        LinearIndex real = new LinearIndex();
        Ref stranger = new Ref(Ref.OBJECT, "not an id");
        index = new LiveIndex(new SpatialIndex() {
            private final Set<Ref> ever = new HashSet<>(Set.of(stranger));

            @Override
            public void put(Entry entry) {
                ever.add(entry.ref());
                real.put(entry);
            }

            @Override
            public boolean remove(Ref ref) {
                return real.remove(ref);
            }

            @Override
            public void clear() {
                real.clear();
            }

            @Override
            public void near(SpacePos centre, double radius, Frames frames, Consumer<Ref> found) {
                ever.forEach(found);
            }

            @Override
            public void along(SpacePos from, Vec3d motion, double radius, Frames frames, Consumer<Ref> found) {
                ever.forEach(found);
            }
        }, new Source());
        Thing rock = thing(1, 100);
        Thing gone = thing(2, 100);
        assertEquals(Set.of(rock.ref, gone.ref), near(0, 100));
        things.remove(gone.ref);
        index.changed(gone.ref);
        assertEquals(Set.of(rock.ref), near(0, 100));
        assertEquals(1, index.size());
        assertEquals(List.of(), problems);
    }

    /** Une orientation n'est unitaire qu'à 1e-12 près : ce qui tourne à bout de bras sort d'autant de sa boule. */
    @Test
    void aTurnThatStretchesDoesNotHideAThing() {
        for (double arm = 1; arm < 1e13; arm *= 10) {
            things.clear();
            Thing held = thing(1, 0);
            index = new LiveIndex(new FrameIndex(), new Source() {
                @Override
                public Optional<LiveIndex.Place> place(Ref ref) {
                    return Optional.of(new LiveIndex.Place(SYSTEM, Vec3d.ZERO, held.radius, 0));
                }
            });
            held.radius = arm;
            Quat facing = new Quat(0, Math.sqrt(1 + 9e-13), 0, 0);
            Vec3d there = facing.rotate(new Vec3d(arm, 0, 0));
            assertEquals(List.of(held.ref),
                    index.near(SpacePos.origin(SOL).plus(there), 0, now, WINDOW, this::pose), "at " + arm + " m");
        }
    }

    /** La loi d'un mod qui tourne sa chose avec le repère, et ce qu'elle dit de sa distance. */
    private record Bolted(Vec3d arm, DistanceRange told) implements MotionType {
        static final Id ID = Id.parse("t:bolted");

        @Override
        public Id id() {
            return ID;
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            return context -> context.poseOf(anchor.around()).map(around -> new Pose(around.position()
                    .plus(around.orientation().rotate(arm)), around.orientation(), Vec3d.ZERO, Vec3d.ZERO)).orElse(null);
        }

        /** Comme la javadoc le demande : pour un repère qui ne tourne pas. */
        @Override
        public double maxSpeed(Motion motion) {
            return 0;
        }

        @Override
        public DistanceRange distance(Motion motion) {
            return told;
        }
    }

    /** Un vaisseau à l'origine et ce qui le suit : {@code bolt} par la loi d'un mod, {@code twin} par le moteur. */
    private final class Dock implements MotionContext {
        final Ref ship = Ref.vessel(new UUID(0, 9));
        final Ref bolt = Ref.object(new UUID(0, 1));
        final Ref twin = Ref.object(new UUID(0, 2));
        final Map<Ref, Anchor> hung = new LinkedHashMap<>();
        final MotionCache laws;
        final LiveIndex live;
        Quat facing = Quat.IDENTITY;

        /** @param speed ce qu'on sait de la vitesse du vaisseau : infinie si son corps vient d'un mod */
        Dock(DistanceRange told, double speed) {
            Motions motions = new Motions();
            motions.register(new Bolted(new Vec3d(100, 0, 0), told));
            laws = new MotionCache(motions);
            hung.put(bolt, new Anchor(ship, new Motion(Bolted.ID, "{}")));
            hung.put(twin, new Anchor(ship, Motion.fixed(100, 0, 0)));
            live = new LiveIndex(new FrameIndex(), new Source() {
                @Override
                public Collection<Ref> all() {
                    return List.of(ship, bolt, twin);
                }

                @Override
                public Optional<LiveIndex.Place> place(Ref ref) {
                    asked.add(ref);
                    return ref.equals(ship) ? Optional.of(new LiveIndex.Place(SYSTEM, Vec3d.ZERO, 0, speed))
                            : laws.span(ref, hung.get(ref), false, Dock.this).map(span ->
                                    new LiveIndex.Place(ship, span.local(), span.reach(), span.speed()));
                }
            });
        }

        /** Les deux sont-ils trouvés là où ils sont vraiment ? */
        void find(String when) {
            SpacePos there = poseOf(bolt).orElseThrow().position();
            assertEquals(0, there.distanceTo(poseOf(twin).orElseThrow().position()), 1e-9);
            List<Ref> found = live.near(there, 5, now, window, this::poseOf);
            assertTrue(found.containsAll(List.of(bolt, twin)), when + ": only " + found);
        }

        long times(Ref ref) {
            return asked.stream().filter(ref::equals).count();
        }

        @Override
        public double time() {
            return now;
        }

        @Override
        public MotionContext at(double time) {
            return this;
        }

        @Override
        public Optional<Pose> poseOf(Ref ref) {
            return ref.equals(SYSTEM) ? Optional.of(Pose.at(SpacePos.origin(SOL))) : ref.equals(ship)
                    ? Optional.of(new Pose(SpacePos.origin(SOL), facing, Vec3d.ZERO, Vec3d.ZERO))
                    : Optional.ofNullable(laws.at(ref, hung.get(ref), this));
        }

        @Override
        public Optional<Pose> poseOf(Destination destination) {
            return Optional.empty();
        }
    }

    /** Un vaisseau qui fait demi-tour emmène ce qui est boulonné à sa coque, par la loi du moteur ou celle d'un mod. */
    @Test
    void whatIsBoltedToATurningFrameIsFoundAfterItTurned() {
        for (DistanceRange told : List.of(DistanceRange.ANY, new DistanceRange(100, 100))) {
            asked.clear();
            Dock dock = new Dock(told, 0);
            dock.find(told + ", at first");
            dock.facing = Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI);
            dock.live.changed(dock.ship);
            Vec3d there = dock.poseOf(dock.bolt).orElseThrow().position().relativeTo(SpacePos.origin(SOL));
            assertEquals(-100, there.x(), 1e-9);
            dock.find(told + ", turned");
            int times = told.max() < Double.POSITIVE_INFINITY ? 1 : 2;
            assertEquals(times, dock.times(dock.bolt), "how often the bolt was asked");
            assertEquals(1, dock.times(dock.twin), "how often the fixed one was asked");
        }
    }

    /**
     * Le temps de l'univers arrêté, un vaisseau dont seul le corps d'un mod sait où il est tourne sur place, sans que
     * rien ne l'écrive : ce qui le suit est à sa vraie place à chaque tick, et n'est demandé qu'une fois par tick.
     */
    @Test
    void whatFollowsACraftThatTurnsByItselfIsFoundWhileTimeStands() {
        window = 0;
        Dock dock = new Dock(DistanceRange.ANY, Double.POSITIVE_INFINITY);
        dock.find("at first");
        for (int tick = 1; tick <= 200; tick++) {
            dock.facing = Quat.axisAngle(new Vec3d(0.6, 0.8, 0), tick * 0.7);
            dock.live.tick(now, window, 20);
            asked.clear();
            for (int search = 0; search < 3; search++) {
                dock.live.mayHaveMoved(dock.ship);
                dock.find("tick " + tick);
            }
            assertEquals(1, dock.times(dock.bolt), "how often the bolt was asked in one tick");
            assertEquals(0, dock.times(dock.twin), "how often the fixed one was asked");
        }
    }

    @Test
    void forgettingStartsOver() {
        Thing rock = thing(1, 100);
        near(0, 100);
        index.forget();
        assertEquals(0, index.size());
        rock.centre = new Vec3d(300, 0, 0);
        assertEquals(Set.of(), near(0, 100));
        assertEquals(Set.of(rock.ref), near(300, 1));
    }

    /**
     * Des centaines de choses qui tournent les unes autour des autres, changent de repère et disparaissent, le temps qui
     * avance, saute et change de vitesse : tout ce qui touche la recherche est rendu, à chaque fois.
     */
    @Test
    void nothingIsEverMissing() {
        Random random = new Random(20_261_231);
        for (int i = 0; i < 400; i++) {
            scatter(random, thing(i, 0));
        }
        int touched = 0;
        for (int step = 0; step < 3_000; step++) {
            int ticks = 20;
            double rate = step / 1_000 == 1 ? 1_000 : 1;
            window = (ticks + 1) * 0.05 * rate;
            now += random.nextInt(200) == 0 ? (random.nextDouble() - 0.5) * 1e5 : 0.05 * rate;
            if (random.nextInt(4) > 0) {
                index.tick(now, window, ticks);
            }
            if (random.nextInt(3) == 0) {
                Thing moved = things.get(Ref.object(new UUID(0, random.nextInt(400))));
                if (moved == null) {
                    scatter(random, thing(random.nextInt(400), 0));
                } else if (random.nextInt(4) == 0) {
                    things.remove(moved.ref);
                    index.changed(moved.ref);
                } else {
                    scatter(random, moved);
                    index.changed(moved.ref);
                }
            }
            Pose target = pose(List.copyOf(things.keySet()).get(random.nextInt(things.size()))).orElse(null);
            if (target == null) {
                continue;
            }
            double radius = random.nextInt(3) == 0 ? 0 : Math.pow(10, random.nextDouble() * 6);
            Set<Ref> found = new HashSet<>(index.near(target.position(), radius, now, window, this::pose));
            for (Thing thing : things.values()) {
                Optional<Pose> there = pose(thing.ref);
                if (there.isPresent()
                        && there.get().position().distanceTo(target.position()) <= radius + thing.radius) {
                    touched++;
                    assertTrue(found.contains(thing.ref), "step " + step + " forgot " + thing.ref);
                }
            }
        }
        assertTrue(touched > 5_000, "too few things were near to prove anything: " + touched);
        assertEquals(List.of(), problems);
    }

    private void scatter(Random random, Thing thing) {
        thing.frame = SYSTEM;
        int number = Integer.parseInt(thing.ref.key().substring(24), 16);
        // Toujours autour d'un plus petit numéro : jamais en rond.
        if (number > 0 && random.nextInt(3) > 0) {
            thing.frame = Ref.object(new UUID(0, random.nextInt(number)));
        }
        double size = Math.pow(10, 2 + random.nextDouble() * 5);
        thing.centre = new Vec3d(random.nextGaussian() * size, random.nextGaussian() * size, random.nextGaussian() * size);
        thing.turn = random.nextInt(3) == 0 ? 0 : size;
        thing.speed = thing.turn == 0 ? 0 : Math.pow(10, random.nextDouble() * 4);
        thing.radius = random.nextInt(3) == 0 ? random.nextDouble() * 1_000 : 0;
        thing.said = random.nextInt(8) == 0 ? Double.POSITIVE_INFINITY : Double.NaN;
    }
}
