package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.DominanceRule;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * D'où viennent les astres et les systèmes : engendrés par un générateur, déclarés par le code, lus des data packs,
 * changés en jeu. Le changement en jeu l'emporte sur le data pack, qui l'emporte sur le code, qui l'emporte sur ce qui
 * est engendré (la couche la plus basse : tout ce qu'un humain ou un mod déclare la masque) ; un retrait en jeu laisse
 * une marque qui cache toutes les autres. Un seul fil.
 */
public final class BodyLayers {
    private final Layer<Body> bodies;
    private final Layer<StarSystem> systems;
    private List<DominanceRule> dominance = List.of();

    public BodyLayers() {
        bodies = new Layer<>();
        systems = new Layer<>();
    }

    private BodyLayers(BodyLayers other) {
        bodies = new Layer<>(other.bodies);
        systems = new Layer<>(other.systems);
        dominance = other.dominance;
    }

    /** Une copie indépendante, pour revenir en arrière. */
    public BodyLayers copy() {
        return new BodyLayers(this);
    }

    public Layer<Body> bodies() {
        return bodies;
    }

    public Layer<StarSystem> systems() {
        return systems;
    }

    /** Remplace tout ce qui est engendré, la couche la plus basse. */
    public void procedural(Collection<StarSystem> generatedSystems, Collection<Body> generatedBodies) {
        systems.procedural(generatedSystems, StarSystem::id);
        bodies.procedural(generatedBodies, Body::id);
    }

    /** Remplace tout ce qui vient des data packs. */
    public void data(Collection<StarSystem> dataSystems, Collection<Body> dataBodies) {
        systems.data(dataSystems, StarSystem::id);
        bodies.data(dataBodies, Body::id);
    }

    /** Les règles de domination des mods, pour les univers construits ensuite, et ceux des copies. */
    public void dominance(Collection<DominanceRule> rules) {
        dominance = List.copyOf(rules);
    }

    public Universes.Built build(Motions motions) {
        return Universes.of(systems.effective(), bodies.effective(), motions, dominance);
    }

    /** Les quatre couches d'une sorte de chose. */
    public static final class Layer<T> {
        private final Map<Id, T> procedural;
        private final Map<Id, T> code;
        private final Map<Id, T> data;
        private final Map<Id, T> live;
        private final Set<Id> removed;

        private Layer() {
            procedural = new LinkedHashMap<>();
            code = new LinkedHashMap<>();
            data = new LinkedHashMap<>();
            live = new LinkedHashMap<>();
            removed = new TreeSet<>();
        }

        private Layer(Layer<T> other) {
            procedural = new LinkedHashMap<>(other.procedural);
            code = new LinkedHashMap<>(other.code);
            data = new LinkedHashMap<>(other.data);
            live = new LinkedHashMap<>(other.live);
            removed = new TreeSet<>(other.removed);
        }

        private void data(Collection<T> values, java.util.function.Function<T, Id> id) {
            data.clear();
            values.forEach(value -> data.put(id.apply(value), value));
        }

        /** Deux valeurs de même identifiant : la première l'emporte, de sorte que l'ordre fixe le résultat. */
        private void procedural(Collection<T> values, java.util.function.Function<T, Id> id) {
            procedural.clear();
            values.forEach(value -> procedural.putIfAbsent(id.apply(value), value));
        }

        /** Déclaré au chargement par un mod. */
        public void declare(Id id, T value) {
            code.put(id, value);
        }

        /** Posé en jeu. */
        public void put(Id id, T value) {
            removed.remove(id);
            live.put(id, value);
        }

        /** Retiré en jeu, même si un data pack ou le code le déclare. */
        public void remove(Id id) {
            live.remove(id);
            removed.add(id);
        }

        /** Oublie ce qui a été fait en jeu : revient ce que les data packs ou le code déclarent. */
        public void reset(Id id) {
            live.remove(id);
            removed.remove(id);
        }

        /** Vrai s'il a été posé en jeu : c'est cette version-là qui sert. */
        public boolean changed(Id id) {
            return live.containsKey(id);
        }

        /** Vrai si un data pack, le code ou un générateur le déclare. */
        public boolean declared(Id id) {
            return data.containsKey(id) || code.containsKey(id) || procedural.containsKey(id);
        }

        /** Vrai si la version qui sert vient d'un générateur seul : rien ne l'a déclarée, posée ni retirée. */
        public boolean generated(Id id) {
            return procedural.containsKey(id) && !live.containsKey(id) && !data.containsKey(id)
                    && !code.containsKey(id) && !removed.contains(id);
        }

        /** Ce que les data packs, le code ou un générateur déclarent, changements en jeu mis à part. */
        public Optional<T> declaration(Id id) {
            T declared = data.get(id);
            if (declared == null) {
                declared = code.get(id);
            }
            return Optional.ofNullable(declared != null ? declared : procedural.get(id));
        }

        public List<T> effective() {
            Map<Id, T> all = new TreeMap<>(procedural);
            all.putAll(code);
            all.putAll(data);
            all.putAll(live);
            all.keySet().removeAll(removed);
            return new ArrayList<>(all.values());
        }
    }
}
