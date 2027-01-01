package fr.eriniumgroup.space.core.integrity;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * Ce qui est écrit d'une chose abîmée : seulement ses composants qui ne sont pas intacts. Ce qu'ils ont repris depuis n'y
 * est pas : cela se calcule d'après l'heure, voir {@link IntegrityMath#points}.
 *
 * @param parts par nom de composant, ce qui en est écrit
 */
public record IntegrityRecord(Map<String, Part> parts) {
    /** Une chose intacte. */
    public static final IntegrityRecord INTACT = new IntegrityRecord(Map.of());

    /**
     * Un composant tel qu'il était quand on l'a écrit, son maximum et sa recharge d'alors compris : si le mod les change,
     * ce qu'il a déjà repris ne se recalcule pas autrement, voir {@link IntegrityMath#follow}.
     *
     * @param points ses points à {@code since}
     * @param max    son maximum
     * @param speed  ce qu'il reprend par seconde
     * @param delay  ce qu'il attend après un coup avant de reprendre, en secondes
     * @param since  l'heure d'univers où ces points ont été écrits
     * @param hitAt  l'heure d'univers de son dernier coup, {@code -Infinity} s'il n'en a pas reçu depuis qu'il est entier
     */
    public record Part(double points, double max, double speed, double delay, double since, double hitAt) {
        public Part {
            if (!(points >= 0) || !Double.isFinite(points) || !(max > 0) || !Double.isFinite(max) || !(speed >= 0)
                    || !Double.isFinite(speed) || !(delay >= 0) || !Double.isFinite(delay) || !Double.isFinite(since)
                    || Double.isNaN(hitAt) || hitAt == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("not a component: " + points + " of " + max + ", " + speed + " a second after "
                        + delay + ", at " + since + ", hit at " + hitAt);
            }
        }

        /** {@return le même, toutes ses heures déplacées d'autant de secondes} */
        Part shifted(double seconds) {
            return new Part(points, max, speed, delay, since + seconds, hitAt + seconds);
        }

        /** {@return le même, sans rien qui soit daté d'après cette heure} */
        Part before(double now) {
            return since <= now && hitAt <= now ? this
                    : new Part(points, max, speed, delay, Math.min(since, now), Math.min(hitAt, now));
        }
    }

    public IntegrityRecord {
        parts = Collections.unmodifiableMap(new LinkedHashMap<>(parts));
    }

    public boolean isIntact() {
        return parts.isEmpty();
    }

    /** {@return la même chose, avec ceci pour ce composant} */
    public IntegrityRecord with(String name, Part part) {
        Map<String, Part> changed = new LinkedHashMap<>(parts);
        changed.put(name, part);
        return new IntegrityRecord(changed);
    }

    /** {@return la même chose, sans les composants que ceci désigne} */
    public IntegrityRecord without(BiPredicate<String, Part> gone) {
        Map<String, Part> changed = new LinkedHashMap<>(parts);
        changed.entrySet().removeIf(entry -> gone.test(entry.getKey(), entry.getValue()));
        return changed.size() == parts.size() ? this : new IntegrityRecord(changed);
    }
}
