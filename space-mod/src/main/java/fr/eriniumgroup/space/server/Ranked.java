package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/** Une règle de mod, avec la place et le nom qu'elle a donnés une fois pour toutes. */
record Ranked<R>(int priority, Id id, R rule) {

    /**
     * {@return les règles dans leur ordre, par nom à place égale} Celle qui ne sait pas dire sa place ou son nom est
     * laissée de côté.
     *
     * @param what          ce que sont ces règles, pour le journal
     * @param greatestFirst vrai si la plus grande place passe d'abord
     */
    static <R> List<Ranked<R>> ordered(String what, Collection<R> declared, Function<R, Id> id, ToIntFunction<R> priority,
            boolean greatestFirst) {
        List<Ranked<R>> rules = new ArrayList<>();
        for (R rule : declared) {
            try {
                rules.add(new Ranked<>(priority.applyAsInt(rule), Objects.requireNonNull(id.apply(rule), "id"), rule));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("The {} {} cannot say its place: it is left aside", what,
                        rule.getClass().getName(), e);
            }
        }
        Comparator<Ranked<R>> place = Comparator.comparingInt(Ranked::priority);
        rules.sort((greatestFirst ? place.reversed() : place).thenComparing(Ranked::id));
        return List.copyOf(rules);
    }
}
