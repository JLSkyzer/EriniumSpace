package fr.eriniumgroup.space.core.integrity;

import fr.eriniumgroup.space.core.integrity.IntegrityRecord.Part;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Le calcul des points d'un composant : ce qu'il a à une heure donnée, et qui prend les points d'une frappe. */
public final class IntegrityMath {
    private IntegrityMath() {
    }

    /** Le rôle d'un composant dans une frappe d'une sorte donnée. */
    public enum Role {
        /** Il absorbe cette sorte de dégât avant les autres. */
        FIRST,
        /** Il prend ce qui reste. */
        PLAIN,
        /** Il n'absorbe que d'autres sortes : celle-ci le laisse, sauf si elle le vise. */
        ASIDE
    }

    /**
     * Un composant qui peut recevoir des points.
     *
     * @param name son nom
     * @param left ce qu'il lui reste
     * @param role son rôle dans cette frappe
     */
    public record Taker(String name, double left, Role role) {
    }

    /**
     * {@return les points d'un composant à une heure d'univers} Rien n'est réécrit pour la recharge : elle se déduit de
     * l'heure, comme elle allait quand on l'a écrit. Une heure d'avant ce qui est écrit n'ôte rien.
     */
    public static double points(Part written, double time) {
        double resting = time - Math.max(written.since(), written.hitAt() + written.delay());
        return Math.min(written.max(),
                written.speed() > 0 && resting > 0 ? written.points() + written.speed() * resting : written.points());
    }

    /**
     * {@return ce qu'il faut écrire d'un composant dont on vient de changer le maximum ou la recharge} Ce qu'il avait à cet
     * instant est acquis, et la suite va comme on le dit maintenant ; d'un nouveau maximum, il garde la même part. Le même
     * objet si rien n'a changé.
     *
     * @param written ce qui en est écrit
     * @param max     son maximum
     * @param speed   ce qu'il reprend par seconde
     * @param delay   ce qu'il attend après un coup avant de reprendre, en secondes
     * @param time    l'heure d'univers où l'on voit le changement
     */
    public static Part follow(Part written, double max, double speed, double delay, double time) {
        if (written.max() == max && written.speed() == speed && written.delay() == delay) {
            return written;
        }
        double now = points(written, time);
        double kept = written.max() == max ? now : now == written.max() ? max : now / written.max() * max;
        return new Part(kept, max, speed, delay, time, written.hitAt());
    }

    /**
     * {@return qui prend combien, dans l'ordre où ils sont servis} D'abord ceux qui absorbent cette sorte, puis celui qu'on
     * vise ; si on ne vise rien, ceux qui ne sont pas brisés, l'un après l'autre. Un composant atteint mais déjà vide y est,
     * avec zéro. Ce que personne ne prend est perdu.
     *
     * @param takers les composants, dans l'ordre déclaré
     * @param points les points de la frappe
     * @param aimed  celui qu'on vise, {@code null} si on n'en vise pas
     */
    public static Map<String, Double> spread(List<Taker> takers, double points, String aimed) {
        Map<String, Double> taken = new LinkedHashMap<>();
        double rest = points;
        for (Taker taker : takers) {
            if (rest > 0 && taker.role() == Role.FIRST) {
                rest -= take(taken, taker, rest);
            }
        }
        for (Taker taker : takers) {
            boolean next = aimed == null ? taker.role() == Role.PLAIN && taker.left() > 0 : taker.name().equals(aimed);
            if (rest > 0 && next && !taken.containsKey(taker.name())) {
                rest -= take(taken, taker, rest);
            }
        }
        return taken;
    }

    private static double take(Map<String, Double> taken, Taker taker, double points) {
        double mine = Math.min(points, taker.left());
        taken.put(taker.name(), mine);
        return mine;
    }
}
