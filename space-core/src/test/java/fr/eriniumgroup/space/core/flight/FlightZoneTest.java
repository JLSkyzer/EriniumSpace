package fr.eriniumgroup.space.core.flight;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class FlightZoneTest {

    /** Les champs de l'exemple, à changer ou à retirer un par un. */
    private static Map<String, String> example() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("format", "1");
        fields.put("dimension", "\"mymod:flight\"");
        fields.put("system", "\"mymod:sol\"");
        fields.put("cell_spacing", "16384");
        fields.put("height", "128");
        fields.put("scale", "20");
        fields.put("near", "2000");
        fields.put("far", "4000");
        return fields;
    }

    private static String json(Map<String, String> fields) {
        return fields.entrySet().stream().map(e -> "\"" + e.getKey() + "\":" + e.getValue())
                .collect(Collectors.joining(",", "{", "}"));
    }

    private static String with(String field, String value) {
        Map<String, String> fields = example();
        fields.put(field, value);
        return json(fields);
    }

    private static void refused(String json, String named) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> FlightZone.parse(json), json);
        assertTrue(e.getMessage().contains(named), () -> "'" + e.getMessage() + "' does not name " + named);
    }

    @Test
    void theExampleFileReads() {
        assertEquals(new FlightZone(Id.parse("mymod:flight"), Id.parse("mymod:sol"), 16384, 128, 20, 2000, 4000),
                FlightZone.parse(json(example())));
    }

    @Test
    void aZoneWritesItsOwnGrouping() {
        Map<String, String> fields = example();
        fields.put("arrangement", "\"mymod:lanes\"");
        fields.put("join_distance", "10");
        fields.put("recenter_height", "8");
        FlightZone.Grouping grouping = FlightZone.parse(json(fields)).grouping();
        assertEquals(java.util.Optional.of(Id.parse("mymod:lanes")), grouping.arrangement());
        assertEquals(10, grouping.joinDistance().getAsDouble());
        assertEquals(8, grouping.recenterHeight().getAsDouble());
        assertTrue(grouping.splitDistance().isEmpty() && grouping.recenterRadius().isEmpty());
        refused(with("split_distance", "-1"), "split_distance");
    }

    @Test
    void aMissingFieldIsNamed() {
        for (String field : List.of("format", "dimension", "system", "cell_spacing", "height", "scale", "near",
                "far")) {
            Map<String, String> fields = example();
            fields.remove(field);
            refused(json(fields), "'" + field + "'");
        }
    }

    @Test
    void anUnknownFormatIsRefused() {
        refused(with("format", "2"), "format");
    }

    @Test
    void aMinecraftDimensionIsRefused() {
        refused(with("dimension", "\"minecraft:overworld\""), "minecraft:overworld");
    }

    @Test
    void theScaleStaysBetweenOneAndTenThousand() {
        refused(with("scale", "0.5"), "scale");
        refused(with("scale", "10000.5"), "scale");
        assertDoesNotThrow(() -> FlightZone.parse(with("scale", "1")));
        assertDoesNotThrow(() -> FlightZone.parse(with("scale", "10000")));
    }

    @Test
    void nearStaysUnderFar() {
        refused(with("near", "4000"), "near");
        refused(with("near", "4001"), "near");
        refused(with("near", "0"), "near");
        refused(with("near", "-10"), "near");
    }

    @Test
    void theCellsHoldTwiceTheFarDistance() {
        refused(with("cell_spacing", "7999"), "cell_spacing");
        assertDoesNotThrow(() -> FlightZone.parse(with("cell_spacing", "8000")));
    }

    @Test
    void aValueOfTheWrongKindIsNamed() {
        refused(with("dimension", "5"), "'dimension'");
        refused(with("system", "\"no colon\""), "'system'");
        refused(with("scale", "\"20\""), "'scale'");
        refused(with("far", "1e999"), "'far'");
        refused(with("cell_spacing", "16384.5"), "'cell_spacing'");
        refused(with("height", "null"), "'height'");
        refused(with("height", "1e12"), "'height'");
    }

    @Test
    void anUnknownFieldIsRefused() {
        refused(with("scal", "20"), "'scal'");
    }

    @Test
    void whatIsNotAnObjectIsRefused() {
        for (String json : List.of("", "[1]", "{", "3")) {
            assertThrows(IllegalArgumentException.class, () -> FlightZone.parse(json), json);
        }
    }

    @Test
    void aZoneBuiltInCodeIsCheckedToo() {
        Id system = Id.parse("t:s");
        assertThrows(IllegalArgumentException.class,
                () -> new FlightZone(Id.parse("minecraft:the_end"), system, 16384, 128, 20, 2000, 4000));
        assertThrows(IllegalArgumentException.class,
                () -> new FlightZone(Id.parse("t:d"), system, 16384, 128, Double.NaN, 2000, 4000));
        assertThrows(IllegalArgumentException.class,
                () -> new FlightZone(Id.parse("t:d"), system, 16384, 128, 20, Double.NaN, 4000));
        assertThrows(IllegalArgumentException.class,
                () -> new FlightZone(Id.parse("t:d"), system, 16384, 128, 20, 2000, Double.POSITIVE_INFINITY));
    }
}
