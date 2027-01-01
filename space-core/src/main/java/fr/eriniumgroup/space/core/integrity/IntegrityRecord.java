package fr.eriniumgroup.space.core.integrity;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * Ce qui est écrit d'une chose abîmée : seulement ses composants qui ne sont pas intacts. La recharge n'y est pas : elle
 * se calcule d'après l'heure, voir {@link IntegrityMath#points}.
 *
 * @param parts par nom de composant, ce qui en est écrit
 */
public record IntegrityRecord(Map<String, Part> parts) {
    /** Une chose intacte. */
    public static final IntegrityRecord INTACT = new IntegrityRecord(Map.of());

    /**
     * Un composant tel qu'il était quand on l'a écrit.
     *
     * @param points ses points à {@code since}
     * @param max    son maximum d'alors : si le mod le change, c'est la proportion qui est gardée
     * @param since  l'heure d'univers où ces points ont été écrits
     * @param hitAt  l'heure d'univers de son dernier coup, {@code -Infinity} s'il n'en a pas reçu depuis qu'il est entier
     */
    public record Part(double points, double max, double since, double hitAt) {
        public Part {
            if (!(points >= 0) || !Double.isFinite(points) || !(max > 0) || !Double.isFinite(max) || !Double.isFinite(since)
                    || Double.isNaN(hitAt) || hitAt == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("not a component: " + points + " of " + max + " at " + since + ", hit at "
                        + hitAt);
            }
        }

        /** {@return le même, toutes ses heures déplacées d'autant de secondes} */
        Part shifted(double seconds) {
            return new Part(points, max, since + seconds, hitAt + seconds);
        }

        /** {@return le même, sans rien qui soit daté d'après cette heure} */
        Part before(double now) {
            return since <= now && hitAt <= now ? this : new Part(points, max, Math.min(since, now), Math.min(hitAt, now));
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
