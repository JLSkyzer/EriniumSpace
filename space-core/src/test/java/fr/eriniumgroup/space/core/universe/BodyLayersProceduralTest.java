package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BodyLayersProceduralTest {
    private static final Id ROCK = Id.parse("t:rock");
    private static final Id OTHER = Id.parse("t:other");

    private static Body rock(double gravity) {
        return Body.builder(ROCK).gravity(gravity).radius(10).build();
    }

    private static double gravity(BodyLayers layers) {
        return layers.bodies().effective().stream().filter(body -> body.id().equals(ROCK)).findFirst().orElseThrow()
                .gravity();
    }

    private static boolean has(BodyLayers layers, Id id) {
        return layers.bodies().effective().stream().anyMatch(body -> body.id().equals(id));
    }

    @Test
    void whatIsGeneratedIsTheLowestLayer() {
        BodyLayers layers = new BodyLayers();
        layers.procedural(List.of(), List.of(rock(1)));
        assertEquals(1, gravity(layers));
        layers.bodies().declare(ROCK, rock(2));
        assertEquals(2, gravity(layers), "the code covers the generator");
        layers.data(List.of(), List.of(rock(3)));
        assertEquals(3, gravity(layers), "a data pack covers the code");
        layers.bodies().put(ROCK, rock(4));
        assertEquals(4, gravity(layers), "a change in game covers everything");
        layers.bodies().reset(ROCK);
        assertEquals(3, gravity(layers));
        layers.data(List.of(), List.of());
        assertEquals(2, gravity(layers));
        layers.bodies().reset(ROCK);
        assertEquals(2, gravity(layers));
    }

    @Test
    void aBodyRemovedInGameStaysHiddenEvenWhenTheGeneratorMakesItAgain() {
        BodyLayers layers = new BodyLayers();
        layers.procedural(List.of(), List.of(rock(1)));
        layers.bodies().remove(ROCK);
        assertFalse(has(layers, ROCK));
        layers.procedural(List.of(), List.of(rock(1), Body.builder(OTHER).radius(10).build()));
        assertFalse(has(layers, ROCK), "the removal is a mark, not a deletion");
        assertTrue(has(layers, OTHER));
        layers.bodies().reset(ROCK);
        assertTrue(has(layers, ROCK), "resetting gives the generated body back");
        assertEquals(1, gravity(layers));
    }

    @Test
    void generatedMeansTheGeneratorIsTheOnlySource() {
        BodyLayers layers = new BodyLayers();
        assertFalse(layers.bodies().generated(ROCK));
        layers.procedural(List.of(), List.of(rock(1)));
        assertTrue(layers.bodies().generated(ROCK));
        assertTrue(layers.bodies().declared(ROCK), "reset returns it, so it counts as declared");
        assertEquals(Optional.of(1.0), layers.bodies().declaration(ROCK).map(Body::gravity));

        BodyLayers other = layers.copy();
        other.bodies().put(ROCK, rock(5));
        assertFalse(other.bodies().generated(ROCK), "a change in game");
        assertTrue(layers.bodies().generated(ROCK), "the copy is independent");
        other.bodies().reset(ROCK);
        other.bodies().remove(ROCK);
        assertFalse(other.bodies().generated(ROCK), "a removal");
        other = layers.copy();
        other.bodies().declare(ROCK, rock(2));
        assertFalse(other.bodies().generated(ROCK), "the code");
        other = layers.copy();
        other.data(List.of(), List.of(rock(3)));
        assertFalse(other.bodies().generated(ROCK), "a data pack");
    }

    @Test
    void theGeneratedLayerIsReplacedAsAWholeAndTheFirstOfTwinsWins() {
        BodyLayers layers = new BodyLayers();
        layers.procedural(List.of(), List.of(rock(1), Body.builder(OTHER).radius(10).build()));
        layers.procedural(List.of(), List.of(rock(7), rock(8)));
        assertEquals(7, gravity(layers));
        assertFalse(has(layers, OTHER), "what the generator no longer makes is gone");
        StarSystem system = StarSystem.builder(Id.parse("t:sys")).build();
        layers.procedural(List.of(system), List.of());
        assertTrue(layers.systems().effective().stream().anyMatch(found -> found.id().equals(system.id())));
        assertTrue(layers.systems().generated(system.id()));
    }

    @Test
    void theCopyKeepsTheGeneratedLayer() {
        BodyLayers layers = new BodyLayers();
        layers.procedural(List.of(), List.of(rock(1)));
        BodyLayers copy = layers.copy();
        layers.procedural(List.of(), List.of());
        assertEquals(1, gravity(copy));
        assertFalse(has(layers, ROCK));
    }
}
