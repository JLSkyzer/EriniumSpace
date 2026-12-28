package fr.eriniumgroup.space.core.weather;

import fr.eriniumgroup.space.core.Id;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** What a server says about particular stars: {@code <star> law=<id> period=<seconds> activity=<0 to 1>}. */
public final class SolarSettings {

    /**
     * The law of one star and its numbers.
     *
     * @param law           the law that gives its activity
     * @param periodSeconds the period of {@link BuiltinSolarLaws#SEEDED_CYCLE}, at least 1
     * @param activity      the activity of {@link BuiltinSolarLaws#FIXED}, from 0 to 1
     */
    public record Choice(Id law, double periodSeconds, double activity) {
    }

    private SolarSettings() {
    }

    /**
     * {@return the choice of each star named by these lines} Each line names a star, then any of {@code law=},
     * {@code period=} and {@code activity=}; what it leaves out is taken from the defaults. A line that cannot be read
     * is reported and ignored whole.
     *
     * @param lines    the lines of the setting
     * @param defaults the choice for what a line does not say
     * @param problems told about each line that is ignored
     */
    public static Map<Id, Choice> overrides(List<? extends String> lines, Choice defaults, Consumer<String> problems) {
        Map<Id, Choice> read = new LinkedHashMap<>();
        for (String line : lines) {
            String[] words = line.trim().split("\\s+");
            if (words[0].isEmpty()) {
                continue;
            }
            try {
                read.put(Id.parse(words[0]), choice(words, defaults));
            } catch (IllegalArgumentException bad) {
                problems.accept("\"" + line + "\" is ignored: " + bad.getMessage());
            }
        }
        return read;
    }

    private static Choice choice(String[] words, Choice defaults) {
        Id law = defaults.law();
        double period = defaults.periodSeconds();
        double activity = defaults.activity();
        for (int i = 1; i < words.length; i++) {
            int equals = words[i].indexOf('=');
            String name = equals < 0 ? words[i] : words[i].substring(0, equals);
            String value = equals < 0 ? "" : words[i].substring(equals + 1);
            switch (name) {
                case "law" -> law = Id.parse(value);
                case "period" -> {
                    period = Double.parseDouble(value);
                    if (!(period >= 1) || period == Double.POSITIVE_INFINITY) {
                        throw new IllegalArgumentException("a period is at least 1 second: " + value);
                    }
                }
                case "activity" -> {
                    activity = Double.parseDouble(value);
                    if (!(activity >= 0 && activity <= 1)) {
                        throw new IllegalArgumentException("an activity goes from 0 to 1: " + value);
                    }
                }
                default -> throw new IllegalArgumentException("unknown word " + words[i]);
            }
        }
        return new Choice(law, period, activity);
    }
}
