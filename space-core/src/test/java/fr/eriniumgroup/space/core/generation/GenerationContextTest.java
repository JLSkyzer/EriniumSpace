package fr.eriniumgroup.space.core.generation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.eriniumgroup.space.core.Id;
import org.junit.jupiter.api.Test;

class GenerationContextTest {
    private final GalaxyGrid grid = new GalaxyGrid(20);
    private final GalaxyCell cell = new GalaxyCell(1, -2, 3);

    @Test
    void theRootOfTheIdentifiersIsGenUnlessTheGeneratorSaysOtherwise() {
        assertEquals(Id.parse("t:gen/1_-2_3/star"), GenerationContext.of("t", 7, grid, cell).id("star"));
        assertEquals(Id.parse("t:moons/1_-2_3/star"), GenerationContext.of("t", "moons", 7, grid, cell).id("star"));
        // La racine ne change rien au tirage.
        assertEquals(GenerationContext.of("t", 7, grid, cell).random().nextLong(),
                GenerationContext.of("t", "moons", 7, grid, cell).random().nextLong());
        assertThrows(IllegalArgumentException.class, () -> GenerationContext.of("t", "Bad Root", 7, grid, cell));
        assertThrows(IllegalArgumentException.class, () -> GenerationContext.of("t", "", 7, grid, cell));
    }
}
