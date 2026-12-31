package fr.eriniumgroup.space.core.collisions;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleConsumer;

/**
 * Où une chose a été depuis qu'on ne l'a plus regardée : une suite de places, chacune tenue jusqu'à la suivante. D'une
 * place à l'autre elle a sauté (un mod l'a écrite ailleurs), ou fait le chemin (elle a volé pendant un tick).
 *
 * <p>Une même heure peut porter un saut : {@code before} dit de quel côté on se tient. Ce qui est écrit puis rendu à la
 * même heure, comme par un lot abandonné, n'a pas eu lieu.
 *
 * @param <P> une place : une loi, une pose… Deux places égales n'en font qu'une
 */
public final class Course<P> {

    /**
     * Où elle est à un instant.
     *
     * @param from la place d'où elle vient, ou celle où elle est
     * @param to   celle où elle va, {@code null} si elle ne va nulle part
     * @param part la part du chemin déjà faite
     */
    public record Spot<P>(P from, P to, double part) {
    }

    /**
     * Une place depuis cette heure ; {@code to} non nul : elle va vers cette autre place, où elle arrive à {@code there}.
     * La suivante commence là, ou plus tôt si elle n'a pas fini le chemin.
     */
    private record Leg<P>(double since, P place, P to, double there) {
        Leg(double since, P place) {
            this(since, place, null, since);
        }

        P end() {
            return to == null ? place : to;
        }
    }

    private final double birth;
    /** De la plus ancienne à la plus récente, qui n'est jamais un chemin. */
    private final List<Leg<P>> legs = new ArrayList<>(1);

    /** @param birth l'heure où elle est apparue ; moins l'infini si elle était déjà là */
    public Course(double birth, P place) {
        this.birth = birth;
        legs.add(new Leg<>(birth, Objects.requireNonNull(place, "place")));
    }

    public double birth() {
        return birth;
    }

    private Leg<P> latest() {
        return legs.get(legs.size() - 1);
    }

    /** {@return la place qu'elle tient maintenant} */
    public P last() {
        return latest().place;
    }

    /** {@return si cette écriture l'a fait sauter à cette heure} */
    public boolean write(double now, P place) {
        Objects.requireNonNull(place, "place");
        Leg<P> last = latest();
        if (last.place.equals(place)) {
            return false;
        }
        if (last.since < now) {
            legs.add(new Leg<>(now, place));
            return true;
        }
        legs.remove(legs.size() - 1);
        if (legs.isEmpty()) {
            legs.add(new Leg<>(last.since, place));
            return true;
        }
        Leg<P> before = latest();
        boolean jumped = !before.end().equals(place);
        if (jumped || before.to != null) {
            legs.add(new Leg<>(last.since, place));
        }
        return jumped;
    }

    /** Elle a fait le chemin entre ces deux heures ; ce qu'on a écrit d'elle à la seconde reste un saut. */
    public void glide(double from, double now, P place) {
        Leg<P> last = latest();
        double start = Math.max(from, last.since);
        if (last.place.equals(place) || start >= now) {
            write(now, place);
            return;
        }
        if (start == last.since) {
            legs.remove(legs.size() - 1);
        }
        legs.add(new Leg<>(start, last.place, place, now));
        legs.add(new Leg<>(now, place));
    }

    /**
     * {@return où elle est à cette heure}
     *
     * @param before vrai pour ce qui précède un saut de cette même heure
     */
    public Spot<P> at(double time, boolean before) {
        int i = legs.size() - 1;
        while (i > 0 && (before ? legs.get(i).since >= time : legs.get(i).since > time)) {
            i--;
        }
        Leg<P> leg = legs.get(i);
        if (leg.to == null) {
            return new Spot<>(leg.place, null, 0);
        }
        double part = (time - leg.since) / (leg.there - leg.since);
        return new Spot<>(leg.place, leg.to, Math.max(0, Math.min(1, part)));
    }

    /** Les heures, strictement entre ces deux-là, où sa route a changé. */
    public void turns(double after, double until, DoubleConsumer each) {
        for (Leg<P> leg : legs) {
            if (leg.since > after && leg.since < until) {
                each.accept(leg.since);
            }
        }
    }

    /** Personne ne demandera plus où elle était avant cette heure. */
    public void forget(double before) {
        while (legs.size() > 1 && legs.get(1).since <= before) {
            legs.remove(0);
        }
    }

    /** {@return si l'une des places gardées est celle d'un chemin} */
    public boolean glided() {
        return legs.stream().anyMatch(leg -> leg.to != null);
    }

    /** {@return combien de places sont gardées} */
    public int size() {
        return legs.size();
    }

    /** {@return la première heure après celle-ci où elle a sauté, l'infini si elle n'a plus fait que des chemins} */
    public double jump(double after) {
        for (int i = 1; i < legs.size(); i++) {
            if (legs.get(i).since > after && !legs.get(i - 1).end().equals(legs.get(i).place)) {
                return legs.get(i).since;
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** {@return la dernière heure où elle a sauté, moins l'infini si elle n'a fait que des chemins} */
    public double jumped() {
        for (int i = legs.size() - 1; i > 0; i--) {
            if (!legs.get(i - 1).end().equals(legs.get(i).place)) {
                return legs.get(i).since;
            }
        }
        return Double.NEGATIVE_INFINITY;
    }

    /**
     * Sa dernière place, écrite à {@code now}, vaut en fait depuis une heure passée : la suite d'une rencontre, qu'on
     * n'apprend qu'après. Le chemin qu'elle faisait alors s'arrête là.
     *
     * @return faux, et rien ne change, si sa place n'a pas été écrite à {@code now} ou si sa route avait changé entre les
     *         deux heures
     */
    public boolean redate(double now, double time) {
        int last = legs.size() - 1;
        if (last == 0 || legs.get(last).since != now || !(time <= now)) {
            return false;
        }
        Leg<P> before = legs.get(last - 1);
        P place = legs.get(last).place;
        if (before.since > time || before.to != null && before.to.equals(place)) {
            return false;
        }
        legs.set(last, new Leg<>(time, place));
        return true;
    }
}
