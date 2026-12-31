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

        /** L'écart de leurs surfaces au début. */
        double before();

        /** Le même à la fin. */
        double after();

        /** Quand il descend à cette valeur, s'il le fait. */
        Optional<Sweep.Contact> first(double reach);
    }

    /**
     * Elles viennent à portée, ou en sortent.
     *
     * @param gap     l'écart à cet instant
     * @param contact comment elles se sont rencontrées ; {@code null} quand on les trouve ainsi, sans chemin pour y venir,
     *                et quand elles se séparent
     */
    public record Change(double time, boolean entering, double gap, Sweep.Contact contact) {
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
         * Un morceau de pas de plus.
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
                    sink.accept(new Change(from, false, way.before(), null));
                }
                return;
            }
            if (in) {
                double gap = way.before();
                if (gap > leave) {
                    flip(from);
                    sink.accept(new Change(from, false, gap, null));
                }
            }
            if (!in) {
                Sweep.Contact contact = way.first(enter).orElse(null);
                if (contact == null) {
                    return;
                }
                double gap = contact.fraction() == 0 ? way.before() : enter;
                // Déjà à portée au début : elles n'ont fait aucun chemin pour y venir.
                boolean found = contact.fraction() == 0 && gap <= enter;
                double time = from + (to - from) * contact.fraction();
                flip(time);
                sink.accept(new Change(time, true, gap, found ? null : contact));
            }
            double gap = way.after();
            if (gap > leave) {
                flip(to);
                sink.accept(new Change(to, false, gap, null));
            }
        }

        /** Un morceau de pas qu'un autre juge : on ne retient d'elles que leur séparation. */
        public void skip(long now, double to, double leave, Way way) {
            begin(now, to);
            if (in && (way.apart(leave) || way.after() > leave)) {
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
