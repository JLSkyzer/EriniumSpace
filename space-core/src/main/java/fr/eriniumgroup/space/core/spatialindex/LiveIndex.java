package fr.eriniumgroup.space.core.spatialindex;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.internal.Throttle;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Un index toujours juste à l'instant où on l'interroge : il sait jusqu'à quand vaut ce qu'il a rangé, et redemande où
 * est une chose avant de répondre si ce n'est plus sûr. Vide et sans coût tant que personne ne cherche ; rempli à la
 * première recherche, entretenu ensuite.
 *
 * <ul>
 * <li>Ce qui ne bouge pas par rapport à son repère n'est redemandé que si quelqu'un dit qu'il a changé ;
 * <li>ce qui bouge à une vitesse connue est rangé avec la marge de ce qu'il peut parcourir pendant une durée, la
 * <em>fenêtre</em>, et redemandé avant qu'elle ne passe, une part à chaque tick ;
 * <li>ce qui bouge sans qu'on sache à quelle vitesse est redemandé avant la première recherche de chaque tick, même si
 * l'heure d'univers est arrêtée, puis d'une heure différente, ou qui suit une écriture : il dépend peut-être de ce qui
 * vient d'être écrit ;
 * <li>ce qui bouge au milieu d'un instant sans rien écrire est à dire par {@link #mayHaveMoved}.
 * </ul>
 *
 * <p>Un saut du temps ou un changement de sa vitesse n'a pas à être dit : l'heure et la fenêtre données à chaque appel
 * suffisent à le voir. Un seul fil.
 */
public final class LiveIndex {
    /**
     * Un code de mod qui récrit une chose, ou fait tout oublier, pendant qu'on demande une place fait redemander, ce
     * nombre de fois au plus. Au-delà, l'index ne sert plus jusqu'au prochain tick : tout est rendu.
     */
    private static final int ROUNDS = 8;

    /**
     * Où est une chose maintenant.
     *
     * @param frame  ce qui la porte ; {@code null} : elle n'a pas de place maintenant, mais peut en retrouver une
     * @param local  du repère à la chose, dans les axes du système
     * @param radius le rayon de la boule qui la contient, sans marge
     * @param speed  la plus grande vitesse à laquelle elle s'éloigne de {@code local}, en mètres par seconde d'univers :
     *               nulle si elle n'en bouge pas, infinie si on ne la connaît pas
     */
    public record Place(Ref frame, Vec3d local, double radius, double speed) {
        /** Pas de place maintenant : redemandée comme ce dont on ignore la vitesse. */
        public static final Place NOWHERE = new Place(null, Vec3d.ZERO, 0, Double.POSITIVE_INFINITY);

        public Place {
            if (!local.isFinite() || !(radius >= 0) || !(speed >= 0)) {
                throw new IllegalArgumentException("not a place: " + local + ", radius " + radius + ", speed " + speed);
            }
        }
    }

    /** Ce que l'index demande à qui connaît les choses. Il peut écrire ce qu'il veut, sauf chercher. */
    public interface Source {
        /** Toutes les choses, au premier remplissage. */
        Collection<Ref> all();

        /**
         * Où est cette chose ; vide si elle n'existe plus, ou n'aura pas de place tant qu'elle ne change pas. Une
         * question qui lève n'a pas de réponse pour l'instant : elle est reposée, comme pour {@link Place#NOWHERE}.
         */
        Optional<Place> place(Ref ref);

        /** Un défaut à dire : le rangement d'un mod qui lève, une place qui lève, une chose qui se récrit sans fin. */
        void problem(String what, RuntimeException cause);
    }

    private final Source source;
    private SpatialIndex index;
    /** Ce qui est rangé : l'index d'un mod n'est pas cru sur ce qu'il contient. */
    private final Set<Ref> sorted = new HashSet<>();
    private boolean filled;
    private boolean busy;
    /** Les choses dont la place est à redemander avant la prochaine recherche. */
    private final Set<Ref> written = new LinkedHashSet<>();
    /** Ce qui bouge à une vitesse connue et l'heure où sa marge ne suffit plus, du plus ancien rangement au plus récent. */
    private final Map<Ref, Double> moving = new LinkedHashMap<>();
    /** Ce dont on ignore la vitesse, ou qui n'a pas de place maintenant. */
    private final Set<Ref> wild = new LinkedHashSet<>();
    private boolean stirred;
    /** Rien n'a pu être rangé juste à ce tick : inutile de l'essayer de nouveau à chaque recherche. */
    private boolean aside;
    /** Ces défauts reviennent à chaque recherche : le journal ne les dit pas chaque fois. */
    private final Throttle failing = new Throttle(60_000);
    private final Throttle restless = new Throttle(60_000);
    /** L'heure à laquelle ce qui bouge a été rangé pour la dernière fois, et celle où l'on a redemandé le reste. */
    private double time;
    private double asked;
    private double window;

    public LiveIndex(SpatialIndex index, Source source) {
        this.index = Objects.requireNonNull(index, "index");
        this.source = Objects.requireNonNull(source, "source");
    }

    /** Le rangement a levé : ce n'est la faute ni de la recherche, ni de ce qu'on range. */
    private static final class Broken extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Broken(RuntimeException cause) {
            super(cause);
        }

        @Override
        public synchronized RuntimeException getCause() {
            return (RuntimeException) super.getCause();
        }
    }

    /** Cette chose a été créée, changée ou retirée. Peut être appelé à tout moment, même pendant {@link Source#place}. */
    public void changed(Ref ref) {
        mayHaveMoved(ref);
        stir();
    }

    /**
     * Cette chose a pu bouger sans que rien ne l'écrive : elle seule est à redemander. Ce qui en dépend autrement qu'en
     * l'ayant pour repère attend le prochain tick.
     */
    public void mayHaveMoved(Ref ref) {
        if (filled) {
            written.add(ref);
        }
    }

    /** Quelque chose a bougé sans qu'on puisse dire quoi : ce dont on ignore la vitesse est à redemander. */
    public void stir() {
        stirred = true;
    }

    /** Tout est à redemander, à la prochaine recherche. */
    public void forget() {
        filled = false;
    }

    /** Vrai si quelqu'un a cherché : faux, la prochaine recherche doit tout demander et tout ranger. */
    public boolean filled() {
        return filled;
    }

    /** Combien de choses sont rangées ; zéro tant que personne n'a cherché. */
    public int size() {
        return filled ? sorted.size() : 0;
    }

    /** Vrai si cette réponse, qui vient d'être rendue, est tout ce qu'il y a : chercher plus loin n'y ajoute rien. */
    public boolean whole(List<Ref> found) {
        return aside || filled && found.size() == sorted.size();
    }

    /**
     * Un tick du serveur est passé : ce dont on ignore la vitesse a pu bouger, quelle que soit l'heure de l'univers. Ce
     * qui bouge à une vitesse connue est redemandé à tour de rôle, pour que la prochaine recherche n'ait rien à faire.
     * Ne remplit rien.
     *
     * @param now    l'heure de l'univers
     * @param window comme pour une recherche
     * @param ticks  en combien de ticks chacun est redemandé une fois ; zéro laisse tout à la recherche
     */
    public void tick(double now, double window, int ticks) {
        stir();
        aside = false;
        // Un saut, une vitesse changée : la prochaine recherche redemande tout, si quelqu'un cherche encore.
        if (!filled || busy || ticks <= 0 || moving.isEmpty() || now < time || window != this.window) {
            return;
        }
        busy = true;
        try {
            time = now;
            int share = (int) ((moving.size() + (long) ticks - 1) / ticks);
            List<Ref> oldest = new ArrayList<>(share);
            for (Ref ref : moving.keySet()) {
                if (oldest.size() == share) {
                    break;
                }
                oldest.add(ref);
            }
            oldest.forEach(this::place);
        } catch (Broken e) {
            replace(e);
        } finally {
            busy = false;
        }
    }

    /**
     * Ce qui peut toucher une boule : au moins tout ce qui la touche vraiment. La liste rendue n'est liée à rien.
     *
     * @param now    l'heure de l'univers, celle que {@link Source#place} et {@code frames} emploient
     * @param window combien de secondes d'univers doit valoir ce qui est rangé maintenant ; zéro : cet instant seulement
     * @throws IllegalArgumentException si le rayon est négatif ou indéfini
     * @throws IllegalStateException    si l'on est déjà en train de chercher ou de demander une place
     */
    public List<Ref> near(SpacePos centre, double radius, double now, double window, SpatialIndex.Frames frames) {
        requireRadius(radius);
        return search(now, window, (index, found) -> index.near(centre, radius, frames, found));
    }

    /** Ce qui peut toucher une boule qui va en ligne droite ; le reste comme {@link #near}. */
    public List<Ref> along(SpacePos from, Vec3d motion, double radius, double now, double window,
            SpatialIndex.Frames frames) {
        requireRadius(radius);
        if (Double.isNaN(motion.x() + motion.y() + motion.z())
                && (Double.isNaN(motion.x()) || Double.isNaN(motion.y()) || Double.isNaN(motion.z()))) {
            throw new IllegalArgumentException("a motion must be a number on each axis: " + motion);
        }
        return search(now, window, (index, found) -> index.along(from, motion, radius, frames, found));
    }

    /** Vérifié ici : ce que lève ensuite le rangement est alors de son fait. */
    private static void requireRadius(double radius) {
        if (!(radius >= 0)) {
            throw new IllegalArgumentException("a radius must be zero or more: " + radius);
        }
    }

    private List<Ref> search(double now, double window, BiConsumer<SpatialIndex, Consumer<Ref>> question) {
        if (busy) {
            throw new IllegalStateException("space cannot be searched from here: the engine is asking where things are");
        }
        busy = true;
        try {
            for (int round = 0; round < ROUNDS && !aside; round++) {
                try {
                    refresh(now, window);
                    if (aside || !filled) {
                        continue;
                    }
                    // Un rangement de mod peut rendre deux fois la même chose.
                    Set<Ref> found = new LinkedHashSet<>();
                    guarded(() -> {
                        question.accept(index, found::add);
                        if (found.contains(null)) {
                            throw new NullPointerException("the index gave a thing that is null");
                        }
                    });
                    // Sinon quelque chose a changé en route : ce qui le porte, ou ce qu'il porte, a pu être manqué.
                    if (settled()) {
                        found.retainAll(sorted);
                        return List.copyOf(found);
                    }
                } catch (Broken e) {
                    replace(e);
                }
            }
            if (!aside) {
                setAside("everything");
            }
            return List.copyOf(source.all());
        } finally {
            busy = false;
        }
    }

    /** Vrai si tout ce qui est rangé l'est à sa place. */
    private boolean settled() {
        return filled && written.isEmpty() && !stirred;
    }

    /** Range tout juste, à cet instant et pour la durée de la fenêtre ; sinon l'index est mis de côté, ou à remplir. */
    private void refresh(double now, double window) {
        if (!filled) {
            guarded(index::clear);
            sorted.clear();
            written.clear();
            moving.clear();
            wild.clear();
            filled = true;
            written.addAll(source.all());
        } else if (now < time || window != this.window) {
            written.addAll(moving.keySet());
        } else {
            for (Map.Entry<Ref, Double> oldest : moving.entrySet()) {
                if (oldest.getValue() >= now) {
                    break;
                }
                written.add(oldest.getKey());
            }
        }
        stirred |= now != asked;
        time = now;
        asked = now;
        this.window = window;
        for (int round = 0; stirred || !written.isEmpty(); round++) {
            if (round == ROUNDS) {
                setAside((written.isEmpty() ? wild : written).stream().limit(5).toList().toString());
                return;
            }
            if (stirred) {
                stirred = false;
                written.addAll(wild);
            }
            List<Ref> due = List.copyOf(written);
            written.clear();
            for (Ref ref : due) {
                place(ref);
                if (!filled) {
                    return;
                }
            }
        }
    }

    /** @param what ce qu'il faut ranger de nouveau chaque fois qu'on demande une place */
    private void setAside(String what) {
        aside = true;
        if (restless.pass(System.nanoTime() / 1_000_000)) {
            source.problem("asking where things are changes them without end (" + what + "): until the next tick, "
                    + "searches look at everything", null);
        }
    }

    private void place(Ref ref) {
        Place place = ask(ref);
        moving.remove(ref);
        wild.remove(ref);
        if (place == null || place.frame() == null) {
            if (place != null) {
                wild.add(ref);
            }
            if (sorted.remove(ref)) {
                guarded(() -> index.remove(ref));
            }
            return;
        }
        double margin = 0;
        if (place.speed() == Double.POSITIVE_INFINITY) {
            wild.add(ref);
        } else if (place.speed() > 0) {
            moving.put(ref, time + window);
            margin = place.speed() * window;
        }
        // Une même loi, calculée à deux instants, arrondit deux fois ; une place s'arrondit aussi en s'ajoutant au repère ;
        // et tourner étire, une orientation n'étant unitaire qu'à 1e-12 près.
        double doubt = (place.local().length() + place.radius() + margin) * 4e-12 + 1e-6;
        SpatialIndex.Entry entry = new SpatialIndex.Entry(ref, place.frame(), place.local(),
                place.radius() + margin + doubt);
        sorted.add(ref);
        guarded(() -> index.put(entry));
    }

    /** Sa place, {@code null} si elle n'en aura pas. Un défaut ne la fait pas oublier : elle sera redemandée. */
    private Place ask(Ref ref) {
        try {
            return source.place(ref).orElse(null);
        } catch (RuntimeException e) {
            if (failing.pass(System.nanoTime() / 1_000_000)) {
                source.problem(ref + " cannot be sorted now", e);
            }
            return Place.NOWHERE;
        }
    }

    private static void guarded(Runnable work) {
        try {
            work.run();
        } catch (Broken e) {
            throw e;
        } catch (RuntimeException e) {
            throw new Broken(e);
        }
    }

    /** Le rangement qui a levé ne sert plus : tout est rangé de nouveau, dans le plus simple. */
    private void replace(Broken broken) {
        if (index instanceof LinearIndex) {
            throw broken.getCause();
        }
        source.problem("the spatial index failed, " + LinearIndex.FACTORY.id() + " takes its place", broken.getCause());
        index = new LinearIndex();
        filled = false;
    }
}
