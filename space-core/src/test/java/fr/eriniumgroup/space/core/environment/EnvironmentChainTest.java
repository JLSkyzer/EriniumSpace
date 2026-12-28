package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class EnvironmentChainTest {
    private static final Id OXYGEN = Id.parse("t:oxygen");
    private static final Id K = Id.parse("t:k");
    private static final Id J = Id.parse("t:j");
    private static final EnvironmentQuery HERE = new EnvironmentQuery(Optional.of(Id.parse("t:world")), 1, 2, 3,
            Optional.empty(), 0);

    private final List<String> errors = new ArrayList<>();

    private static EnvironmentLayer layer(String id, int priority, Consumer<EnvironmentField> work) {
        return new EnvironmentLayer() {
            @Override
            public int priority() {
                return priority;
            }

            @Override
            public Id id() {
                return Id.parse(id);
            }

            @Override
            public void apply(EnvironmentQuery query, EnvironmentField out) {
                work.accept(out);
            }
        };
    }

    private EnvironmentField sample(Predicate<Id> disabled, EnvironmentLayer... layers) {
        EnvironmentField field = new EnvironmentChain(List.of(layers), disabled,
                (id, error) -> errors.add(id + " " + error.getMessage())).sample(HERE);
        assertNotNull(field, "a chain always answers");
        return field;
    }

    private EnvironmentField sample(EnvironmentLayer... layers) {
        return sample(id -> false, layers);
    }

    @Test
    void chainAppliesLayersInPriorityOrderThenId() {
        List<String> order = new ArrayList<>();
        EnvironmentField field = sample(
                layer("t:b", 10, out -> {
                    order.add("b after " + out.gravity());
                    out.gravity(3);
                }),
                layer("t:c", 0, out -> {
                    order.add("c after " + out.gravity());
                    out.gravity(1);
                }),
                layer("t:a", 10, out -> {
                    order.add("a after " + out.gravity());
                    out.gravity(2);
                }));
        assertEquals(List.of("c after NaN", "a after 1.0", "b after 2.0"), order);
        assertEquals(3, field.gravity(), 0);
    }

    @Test
    void aLayerThatThrowsKeepsThePreviousValue() {
        EnvironmentField field = sample(
                layer("t:first", 0, out -> out.gravity(3).pressure(50)),
                layer("t:bad", 1, out -> {
                    out.gravity(9).composition(Map.of(OXYGEN, 1.0)).value(K, 7);
                    throw new IllegalStateException("broken");
                }),
                layer("t:last", 2, out -> out.temperature(200)));
        assertEquals(3, field.gravity(), 0);
        assertEquals(50, field.pressure(), 0);
        assertEquals(200, field.temperature(), 0);
        assertEquals(Optional.empty(), field.composition());
        assertEquals(OptionalDouble.empty(), field.value(K));
        assertEquals(List.of("t:bad broken"), errors);
    }

    @Test
    void aLayerReturningNaNIsIgnored() {
        EnvironmentField field = sample(
                layer("t:first", 0, out -> out.gravity(3).pressure(50).temperature(280).radiation(1)
                        .composition(Map.of(OXYGEN, 0.2)).value(K, 1)),
                layer("t:bad", 1, out -> out.gravity(Double.NaN).pressure(Double.POSITIVE_INFINITY).temperature(-5)
                        .radiation(Double.NEGATIVE_INFINITY).composition(Map.of(OXYGEN, Double.NaN))
                        .value(K, Double.NaN).value(J, 2)));
        assertEquals(3, field.gravity(), 0);
        assertEquals(50, field.pressure(), 0);
        assertEquals(280, field.temperature(), 0);
        assertEquals(1, field.radiation(), 0);
        assertEquals(Optional.of(Map.of(OXYGEN, 0.2)), field.composition());
        assertEquals(OptionalDouble.of(1), field.value(K));
        assertEquals(OptionalDouble.of(2), field.value(J));
        assertEquals(List.of(), errors);
    }

    @Test
    void aLayerMayEmptyTheAir() {
        EnvironmentField field = sample(
                layer("t:air", 0, out -> out.pressure(100).composition(Map.of(OXYGEN, 0.2))),
                layer("t:vacuum", 1, out -> out.pressure(0).composition(Map.of())));
        assertEquals(0, field.pressure(), 0);
        assertEquals(Optional.of(Map.of()), field.composition());
    }

    @Test
    void aDisabledLayerIsSkipped() {
        List<String> ran = new ArrayList<>();
        EnvironmentField field = sample(Id.parse("t:off")::equals,
                layer("t:on", 0, out -> {
                    ran.add("on");
                    out.gravity(1);
                }),
                layer("t:off", 1, out -> {
                    ran.add("off");
                    out.gravity(2);
                }));
        assertEquals(List.of("on"), ran);
        assertEquals(1, field.gravity(), 0);
    }

    @Test
    void theDisabledLayersAreAskedAtEverySample() {
        boolean[] off = {false};
        EnvironmentChain chain = new EnvironmentChain(List.of(layer("t:one", 0, out -> out.gravity(1))), id -> off[0],
                (id, error) -> errors.add(error.toString()));
        assertNotNull(chain.sample(HERE), "a chain always answers");
        assertEquals(1, chain.sample(HERE).gravity(), 0);
        off[0] = true;
        assertTrue(Double.isNaN(chain.sample(HERE).gravity()));
    }

    @Test
    void anEmptyChainIsNeutral() {
        EnvironmentField field = sample();
        assertTrue(Double.isNaN(field.gravity()) && Double.isNaN(field.pressure()) && Double.isNaN(field.temperature())
                && Double.isNaN(field.radiation()), "nothing is said");
        assertEquals(Optional.empty(), field.composition());
        assertEquals(Set.of(), field.valueKeys());
    }

    @Test
    void mergeKeepsWhatTheOtherDoesNotSay() {
        EnvironmentField below = new EnvironmentField().gravity(1).pressure(2).value(K, 3);
        EnvironmentField over = new EnvironmentField().pressure(5).radiation(6).composition(Map.of(OXYGEN, 1.0))
                .value(J, 4);
        EnvironmentField both = below.merge(over);
        assertEquals(1, both.gravity(), 0);
        assertEquals(5, both.pressure(), 0);
        assertEquals(6, both.radiation(), 0);
        assertTrue(Double.isNaN(both.temperature()));
        assertEquals(Optional.of(Map.of(OXYGEN, 1.0)), both.composition());
        assertEquals(Set.of(K, J), both.valueKeys());
        assertEquals(2, below.pressure(), 0, "merging changes neither side");
        assertEquals(Set.of(J), over.valueKeys());
    }

    @Test
    void finiteDropsWhatCannotBe() {
        EnvironmentField field = new EnvironmentField().gravity(-2).pressure(-1).temperature(Double.NaN)
                .radiation(Double.POSITIVE_INFINITY).composition(Map.of(OXYGEN, 1.5)).value(K, -3)
                .value(J, Double.POSITIVE_INFINITY).finite();
        assertEquals(-2, field.gravity(), 0, "a mod may push upwards");
        assertTrue(Double.isNaN(field.pressure()) && Double.isNaN(field.radiation()));
        assertEquals(Optional.empty(), field.composition());
        assertEquals(Set.of(K), field.valueKeys());
    }

    @Test
    void aQueryRefusesWhatIsNotAPlace() {
        assertThrows(NullPointerException.class, () -> new EnvironmentQuery(null, 0, 0, 0, Optional.empty(), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new EnvironmentQuery(Optional.empty(), Double.NaN, 0, 0, Optional.empty(), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new EnvironmentQuery(Optional.empty(), 0, 0, Double.POSITIVE_INFINITY, Optional.empty(), 0));
    }

    @Test
    void aTraceTellsWhatEachLayerThatAnsweredDid() {
        List<String> seen = new ArrayList<>();
        EnvironmentChain chain = new EnvironmentChain(List.of(
                layer("t:off", 0, out -> out.gravity(9)),
                layer("t:first", 1, out -> out.gravity(3)),
                layer("t:broken", 2, out -> {
                    out.gravity(7);
                    throw new IllegalStateException("broken");
                }),
                layer("t:second", 3, out -> out.pressure(5))),
                id -> id.equals(Id.parse("t:off")), (id, error) -> errors.add(id.toString()));
        EnvironmentField field = chain.sample(HERE, (id, before, after) -> seen.add(
                id + " " + before.gravity() + "/" + before.pressure() + " " + after.gravity() + "/" + after.pressure()));
        assertEquals(List.of("t:first NaN/NaN 3.0/NaN", "t:second 3.0/NaN 3.0/5.0"), seen);
        assertEquals(3, field.gravity(), 0);
    }
}
