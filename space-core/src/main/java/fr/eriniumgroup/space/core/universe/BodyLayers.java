package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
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
 * D'où viennent les astres et les systèmes : déclarés par le code, lus des data packs, changés en jeu. Le changement en
 * jeu l'emporte sur le data pack, qui l'emporte sur le code ; un retrait en jeu laisse une marque qui cache les deux.
 * Un seul fil.
 */
public final class BodyLayers {
    private final Layer<Body> bodies;
    private final Layer<StarSystem> systems;

    public BodyLayers() {
        bodies = new Layer<>();
        systems = new Layer<>();
    }

    private BodyLayers(BodyLayers other) {
        bodies = new Layer<>(other.bodies);
        systems = new Layer<>(other.systems);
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

    /** Remplace tout ce qui vient des data packs. */
    public void data(Collection<StarSystem> dataSystems, Collection<Body> dataBodies) {
        systems.data(dataSystems, StarSystem::id);
        bodies.data(dataBodies, Body::id);
    }

    public Universes.Built build(Motions motions) {
        return Universes.of(systems.effective(), bodies.effective(), motions);
    }

    /** Les trois couches d'une sorte de chose. */
    public static final class Layer<T> {
        private final Map<Id, T> code;
        private final Map<Id, T> data;
        private final Map<Id, T> live;
        private final Set<Id> removed;

        private Layer() {
            code = new LinkedHashMap<>();
            data = new LinkedHashMap<>();
            live = new LinkedHashMap<>();
            removed = new TreeSet<>();
        }

        private Layer(Layer<T> other) {
            code = new LinkedHashMap<>(other.code);
            data = new LinkedHashMap<>(other.data);
            live = new LinkedHashMap<>(other.live);
            removed = new TreeSet<>(other.removed);
        }

        private void data(Collection<T> values, java.util.function.Function<T, Id> id) {
            data.clear();
            values.forEach(value -> data.put(id.apply(value), value));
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

        /** Vrai si un data pack ou le code le déclare. */
        public boolean declared(Id id) {
            return data.containsKey(id) || code.containsKey(id);
        }

        /** Ce que les data packs ou le code déclarent, changements en jeu mis à part. */
        public Optional<T> declaration(Id id) {
            return Optional.ofNullable(data.getOrDefault(id, code.get(id)));
        }

        public List<T> effective() {
            Map<Id, T> all = new TreeMap<>(code);
            all.putAll(data);
            all.putAll(live);
            all.keySet().removeAll(removed);
            return new ArrayList<>(all.values());
        }
    }
}
