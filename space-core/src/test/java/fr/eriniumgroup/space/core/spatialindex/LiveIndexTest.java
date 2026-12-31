package fr.eriniumgroup.space.core.spatialindex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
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

    private final class Source implements LiveIndex.Source {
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
        for (String broken : List.of("put", "remove", "near")) {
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
                public int size() {
                    return real.size();
                }

                @Override
                public void near(SpacePos centre, double radius, Frames frames, Consumer<Ref> found) {
                    may("near");
                    real.near(centre, radius, frames, found);
                }

                @Override
                public void along(SpacePos from, Vec3d motion, double radius, Frames frames, Consumer<Ref> found) {
                    may("near");
                    real.along(from, motion, radius, frames, found);
                }
            }, new Source());
            Thing rock = thing(1, 100);
            Thing gone = thing(2, 100);
            near(0, 100);
            things.remove(gone.ref);
            index.changed(gone.ref);
            assertEquals(Set.of(rock.ref), near(0, 100), broken);
            assertEquals(1, problems.size(), broken + ": " + problems);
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
