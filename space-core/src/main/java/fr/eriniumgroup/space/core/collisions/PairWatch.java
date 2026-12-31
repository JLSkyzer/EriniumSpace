package fr.eriniumgroup.space.core.collisions;

import fr.eriniumgroup.space.core.spatial.Sweep;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Ce qu'on sait des paires de choses proches : si elles se touchent, et jusqu'à quand on les a regardées. Une paire n'est
 * gardée que le temps qu'elle a quelque chose à retenir. Un seul fil.
 *
 * @param <E> une chose
 */
public final class PairWatch<E> {
    /** Combien de fois deux choses peuvent se retrouver pendant un même morceau : au-delà, la suite n'est pas cherchée. */
    public static final int MEETINGS = 16;
    /** En mètres : le premier pas de qui cherche la sortie d'une forme creuse, et la finesse avec laquelle elle est dite. */
    private static final double FIRST_STEP = 1e-3;
    private static final double FINE = 1e-4;

    /**
     * Deux choses, et ce qui les regarde.
     *
     * @param by {@code null}, ou ce qui distingue plusieurs regards sur les deux mêmes
     */
    public record Pair<E>(E first, E second, Object by) {
        public Pair {
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
        }
    }

    /** Les deux choses pendant un morceau de pas : chacune y va en ligne droite. */
    public interface Way {
        /** Vrai si elles restent sûrement plus loin que cela pendant tout le morceau : évite de mesurer. */
        boolean apart(double reach);

        /** Le chemin que fait l'une vue de l'autre, en mètres : leur écart ne change jamais de plus que cela. */
        double length();

        /** Vrai si, une fois éloignées, elles ne peuvent plus se rapprocher pendant ce morceau. */
        boolean convex();

        /** L'écart de leurs surfaces, à cette part du morceau : 0 au début, 1 à la fin. */
        double gap(double part);

        /** Quand il descend à cette valeur, à partir de cette part, s'il le fait ; compté depuis le début du morceau. */
        Optional<Sweep.Contact> first(double after, double reach);
    }

    /**
     * Elles viennent à portée, ou en sortent.
     *
     * @param gap     l'écart à cet instant
     * @param contact comment elles se sont rencontrées ; {@code null} quand on les trouve ainsi, sans chemin pour y venir,
     *                et quand elles se séparent
     * @param coarse  vrai si elles se touchent trop souvent dans ce morceau pour que la suite ait été cherchée
     */
    public record Change(double time, boolean entering, double gap, Sweep.Contact contact, boolean coarse) {
    }

    /** Une paire regardée. */
    public static final class State {
        private static final long NEVER = Long.MIN_VALUE;

        private double until;
        private boolean in;
        private boolean told;
        private long heard = NEVER;
        /** Les heures où {@code in} a changé pendant le dernier tick, pour pouvoir y revenir. */
        private final List<Double> flips = new ArrayList<>(0);
        private long tick = NEVER;

        private State(double until) {
            this.until = until;
        }

        /** {@return jusqu'à quelle heure elle a été regardée} */
        public double until() {
            return until;
        }

        /** {@return si elles sont à portée l'une de l'autre} */
        public boolean in() {
            return in;
        }

        /** Leur rencontre a été annoncée : une autre source qui la voit aussi se tait. */
        public void tell() {
            told = true;
        }

        private void flip(double time) {
            in = !in;
            flips.add(time);
            if (!in) {
                told = false;
            }
        }

        private void begin(long now, double to) {
            if (tick != now) {
                tick = now;
                flips.clear();
            }
            until = to;
        }

        /**
         * Un morceau de pas de plus. Une forme creuse, ou en plusieurs parties, peut être quittée puis retrouvée dans le
         * même morceau : chaque rencontre est dite, {@link #MEETINGS} au plus.
         *
         * @param now   le tick du serveur
         * @param enter l'écart où elles viennent à portée
         * @param leave celui, plus grand, au-delà duquel elles en sortent
         */
        public void pass(long now, double from, double to, double enter, double leave, Way way, Consumer<Change> sink) {
            begin(now, to);
            if (way.apart(in ? leave : enter)) {
                if (in) {
                    flip(from);
                    sink.accept(new Change(from, false, way.gap(0), null, false));
                }
                return;
            }
            double part = 0;
            for (int meetings = 0;;) {
                if (in) {
                    double out = exit(way, part, leave);
                    if (Double.isNaN(out)) {
                        return;
                    }
                    boolean gone = out > part && way.convex();
                    part = out;
                    double time = from + (to - from) * part;
                    flip(time);
                    sink.accept(new Change(time, false, way.gap(part), null, false));
                    if (gone) {
                        return;
                    }
                }
                Sweep.Contact contact = way.first(part, enter).orElse(null);
                if (contact == null) {
                    return;
                }
                part = contact.fraction();
                double gap = part == 0 ? way.gap(0) : enter;
                // Déjà à portée au début : elles n'ont fait aucun chemin pour y venir.
                boolean found = part == 0 && gap <= enter;
                boolean last = ++meetings == MEETINGS;
                double time = from + (to - from) * part;
                flip(time);
                sink.accept(new Change(time, true, gap, found ? null : contact, last));
                if (last || !contact.converged()) {
                    // La suite n'est pas cherchée : on ne retient que ce qu'il en est à la fin.
                    double end = way.gap(1);
                    if (end > leave) {
                        flip(to);
                        sink.accept(new Change(to, false, end, null, false));
                    }
                    return;
                }
            }
        }

        /**
         * {@return la part du morceau, à partir de celle-ci, où elles sortent de portée ; pas un nombre si elles y restent}
         * Dans une forme creuse, une sortie plus courte que le chemin déjà fait dedans peut passer inaperçue.
         */
        private static double exit(Way way, double after, double leave) {
            double gap = way.gap(after);
            if (gap > leave) {
                return after;
            }
            double length = way.length();
            double rest = 1 - after;
            if (!(gap + length * rest > leave)) {
                return Double.NaN;
            }
            double inside = after;
            double outside = 1;
            if (way.convex()) {
                // L'écart ne fait plus que grandir une fois qu'il grandit : la fin suffit à savoir.
                if (!(way.gap(1) > leave)) {
                    return Double.NaN;
                }
            } else {
                // Des pas de plus en plus longs : une paroi mince se quitte en quelques millimètres.
                double step = Math.max((leave - gap) / length, Math.max(FIRST_STEP / length, rest * 1e-9));
                for (outside = Math.min(1, after + step); !(way.gap(outside) > leave); outside = Math.min(1, outside + step)) {
                    if (outside == 1) {
                        return Double.NaN;
                    }
                    inside = outside;
                    step = Math.min(2 * step, rest / 16);
                }
            }
            while ((outside - inside) * length > FINE) {
                double middle = (inside + outside) / 2;
                if (middle == inside || middle == outside) {
                    break;
                }
                if (way.gap(middle) > leave) {
                    outside = middle;
                } else {
                    inside = middle;
                }
            }
            return outside;
        }

        /** Un morceau de pas qu'un autre juge : on ne retient d'elles que leur séparation. */
        public void skip(long now, double to, double leave, Way way) {
            begin(now, to);
            if (in && (way.apart(leave) || way.gap(1) > leave)) {
                flip(to);
            }
        }

        /**
         * Une physique qui les tient toutes les deux dit qu'elles se touchent.
         *
         * @param rearm les ticks sans contact après lesquels un autre est un nouveau choc
         * @return si c'est un choc de plus, à annoncer
         */
        public boolean hear(long now, int rearm) {
            boolean more = silent(now, rearm) && !(told && in);
            heard = now;
            return more;
        }

        /** Le même, si doux qu'il n'est pas à annoncer : il prolonge seulement le choc en cours. */
        public void brush(long now, int rearm) {
            if (!silent(now, rearm)) {
                heard = now;
            }
        }

        /** {@return si cette autre physique n'a plus rien dit d'elles depuis assez de ticks} */
        public boolean silent(long now, int rearm) {
            return heard == NEVER || now - heard > rearm;
        }

        private void rewind(double time) {
            if (until <= time) {
                return;
            }
            until = time;
            while (!flips.isEmpty() && flips.get(flips.size() - 1) > time) {
                flips.remove(flips.size() - 1);
                in = !in;
                told &= in;
            }
        }
    }

    private final Map<Pair<E>, State> states = new HashMap<>();
    private final Map<E, Set<Pair<E>>> ends = new HashMap<>();

    /** {@return cette paire, gardée depuis cette heure si elle ne l'était pas encore} */
    public State open(Pair<E> pair, double until) {
        State known = states.get(pair);
        if (known == null) {
            known = new State(until);
            states.put(pair, known);
            ends.computeIfAbsent(pair.first, same -> new LinkedHashSet<>()).add(pair);
            ends.computeIfAbsent(pair.second, same -> new LinkedHashSet<>()).add(pair);
        }
        return known;
    }

    /** {@return cette paire, {@code null} si rien n'en est retenu} */
    public State get(Pair<E> pair) {
        return states.get(pair);
    }

    public void close(Pair<E> pair) {
        if (states.remove(pair) != null) {
            release(pair.first, pair);
            release(pair.second, pair);
        }
    }

    private void release(E end, Pair<E> pair) {
        ends.computeIfPresent(end, (same, pairs) -> {
            pairs.remove(pair);
            return pairs.isEmpty() ? null : pairs;
        });
    }

    /** {@return les paires de cette chose, une liste qui n'est liée à rien} */
    public List<Pair<E>> of(E end) {
        return List.copyOf(ends.getOrDefault(end, Set.of()));
    }

    /** La route de cette chose a changé à cette heure, qu'on avait déjà dépassée : ce qu'on a vu ensuite n'a pas eu lieu. */
    public void rewind(E end, double time) {
        for (Pair<E> pair : ends.getOrDefault(end, Set.of())) {
            states.get(pair).rewind(time);
        }
    }

    /** L'heure a sauté : tout continue de celle-ci, sans rien avoir parcouru. */
    public void restart(double time) {
        states.values().forEach(state -> {
            state.until = time;
            state.flips.clear();
        });
    }

    /** {@return combien de paires sont gardées} */
    public int size() {
        return states.size();
    }

    public void clear() {
        states.clear();
        ends.clear();
    }
}
