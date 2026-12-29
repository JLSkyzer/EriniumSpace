package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Dominance;
import fr.eriniumgroup.space.core.bodies.DominanceRule;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Motion;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

/** Qui domine un point : le rang d'un astre, puis les règles des mods. */
class DominanceTest {
    private static final Id ALPHA = Id.parse("t:alpha");
    private static final Id PLANET = Id.parse("t:planet");
    private static final Id MOON = Id.parse("t:moon");
    private static final Id FAR = Id.parse("t:far");

    private final Motions motions = new Motions();

    private static Body.Builder planet() {
        return Body.builder(PLANET).system(ALPHA).radius(10).sphereOfInfluence(2_000);
    }

    /** La lune, à mille mètres de la planète : un point à côté d'elle est dans les deux sphères. */
    private static Body moon() {
        return Body.builder(MOON).system(ALPHA).radius(1).parent(PLANET).motion(Motion.fixed(1_000, 0, 0))
                .sphereOfInfluence(200).build();
    }

    private static final SpacePos NEAR_MOON = new SpacePos(ALPHA, 1_050, 0, 0);

    private Universe universe(List<DominanceRule> rules, Body... bodies) {
        Universes.Built built = Universes.of(List.of(StarSystem.builder(ALPHA).build()), List.of(bodies), motions, rules);
        assertTrue(built.problems().isEmpty(), built.problems()::toString);
        return built.universe();
    }

    private static Optional<Id> dominant(Universe universe, SpacePos at) {
        return universe.dominantBodyAt(at, 0).map(Body::id);
    }

    private static DominanceRule rule(String name, int priority,
            BiFunction<Universe, Optional<Body>, Optional<Body>> what) {
        return new DominanceRule() {
            @Override
            public Id id() {
                return Id.parse("t:" + name);
            }

            @Override
            public int priority() {
                return priority;
            }

            @Override
            public Optional<Body> apply(Universe universe, SpacePos at, double time, Optional<Body> current) {
                return what.apply(universe, current);
            }
        };
    }

    @Test
    void aBodyOfHigherPriorityDominatesInItsSphere() {
        Body strong = planet().component(Dominance.COMPONENT, new Dominance(1).toJson()).build();
        Universe universe = universe(List.of(), strong, moon());
        assertEquals(Optional.of(PLANET), dominant(universe, NEAR_MOON), "the planet outranks its moon");
        // Un rang négatif cède : la lune domine de nouveau, comme partout où la planète seule est là.
        Body weak = planet().component(Dominance.COMPONENT, new Dominance(-1).toJson()).build();
        assertEquals(Optional.of(MOON), dominant(universe(List.of(), weak, moon()), NEAR_MOON));
        assertEquals(Optional.of(PLANET), dominant(universe(List.of(), weak, moon()), new SpacePos(ALPHA, 500, 0, 0)));
    }

    @Test
    void aWrittenPriorityMustBeAWholeNumber() {
        assertEquals(0, Dominance.parse("{}").priority());
        assertEquals(-3, Dominance.parse("{\"priority\":-3}").priority());
        assertThrows(IllegalArgumentException.class, () -> Dominance.parse("{\"priority\":1.5}"));
        assertThrows(IllegalArgumentException.class, () -> Dominance.parse("{\"prio\":1}"));
    }

    @Test
    void theRuleOfAModReplacesTheAnswerAndTheHighestPriorityHasTheLastWord() {
        List<String> seen = new ArrayList<>();
        DominanceRule toPlanet = rule("to_planet", 5, (universe, current) -> {
            seen.add("high after " + current.map(body -> body.id().path()).orElse("none"));
            return universe.body(PLANET);
        });
        DominanceRule toNone = rule("to_none", -5, (universe, current) -> {
            seen.add("low after " + current.map(body -> body.id().path()).orElse("none"));
            return Optional.empty();
        });
        Universe universe = universe(List.of(toPlanet, toNone), planet().build(), moon());
        assertEquals(Optional.of(PLANET), dominant(universe, NEAR_MOON));
        assertEquals(List.of("low after moon", "high after none"), seen);
        // Même loin de toute sphère, la règle peut répondre.
        assertEquals(Optional.of(PLANET), dominant(universe, new SpacePos(ALPHA, 0, 1_000_000_000, 0)));
    }

    @Test
    void aRuleThatThrowsOrAnswersElsewhereIsIgnored() {
        DominanceRule broken = rule("broken", 1, (universe, current) -> {
            throw new IllegalStateException("this rule is broken");
        });
        Body elsewhere = Body.builder(FAR).system(StarSystem.DEFAULT).radius(1).build();
        DominanceRule astray = rule("astray", 2, (universe, current) -> Optional.of(elsewhere));
        DominanceRule unknown = rule("unknown", 3, (universe, current) -> Optional.of(
                Body.builder(Id.parse("t:nowhere")).system(ALPHA).radius(1).build()));
        Universe universe = universe(List.of(broken, astray, unknown), planet().build(), moon(), elsewhere);
        assertEquals(Optional.of(MOON), dominant(universe, NEAR_MOON));
    }

    @Test
    void theRulesStayWithTheLayersAndTheirCopies() {
        BodyLayers layers = new BodyLayers();
        layers.bodies().declare(PLANET, planet().build());
        layers.bodies().declare(MOON, moon());
        layers.data(List.of(StarSystem.builder(ALPHA).build()), List.of());
        layers.dominance(List.of(rule("to_planet", 0, (universe, current) -> universe.body(PLANET))));
        assertEquals(Optional.of(PLANET), dominant(layers.build(motions).universe(), NEAR_MOON));
        assertEquals(Optional.of(PLANET), dominant(layers.copy().build(motions).universe(), NEAR_MOON));
    }
}
