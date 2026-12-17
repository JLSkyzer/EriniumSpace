package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.eriniumgroup.space.example.server.Stations;
import org.junit.jupiter.api.Test;

class StationNamesTest {
    @Test
    void namesAreTrimmedAndChecked() {
        assertEquals("Base", Stations.cleanName("  Base "));
        for (String bad : new String[] {"   ", "x".repeat(33), "§cRed", "a\nb"}) {
            assertThrows(IllegalArgumentException.class, () -> Stations.cleanName(bad), bad);
        }
    }
}
