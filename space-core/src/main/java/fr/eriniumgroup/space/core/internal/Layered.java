package fr.eriniumgroup.space.core.internal;

import fr.eriniumgroup.space.core.Id;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Des définitions nommées venues du code, des data packs et du jeu : le changement en jeu l'emporte sur le data pack,
 * qui l'emporte sur le code ; un retrait en jeu cache les deux. Un seul fil écrit ; la vue se lit de partout.
 */
public final class Layered<T> {
    private final Map<Id, T> code = new LinkedHashMap<>();
    private final Map<Id, T> data = new LinkedHashMap<>();
    private final Map<Id, T> live = new LinkedHashMap<>();
    private final Set<Id> removed = new HashSet<>();
    private volatile Map<Id, T> view = Map.of();

    /** Déclaré au chargement par un mod. */
    public void declare(Id id, T value) {
        code.put(id, value);
        build();
    }

    /** Ce que disent les data packs : remplace ce qu'ils disaient. */
    public void data(Map<Id, T> values) {
        data.clear();
        data.putAll(values);
        build();
    }

    /** Posé en jeu. */
    public void put(Id id, T value) {
        removed.remove(id);
        live.put(id, value);
        build();
    }

    /** Retiré en jeu ; vrai s'il y en avait un. */
    public boolean remove(Id id) {
        if (!view.containsKey(id)) {
            return false;
        }
        live.remove(id);
        removed.add(id);
        build();
        return true;
    }

    /** Oublie ce qui a été fait en jeu à ce nom ; vrai s'il y avait quelque chose à oublier. */
    public boolean reset(Id id) {
        boolean changed = live.remove(id) != null;
        changed |= removed.remove(id);
        if (changed) {
            build();
        }
        return changed;
    }

    /** Oublie tout ce qui a été fait en jeu : le monde de jeu s'arrête. */
    public void forgetChanges() {
        live.clear();
        removed.clear();
        build();
    }

    /** Ce qui vaut, par nom dans l'ordre : une nouvelle instance à chaque changement, la même sinon. */
    public Map<Id, T> view() {
        return view;
    }

    private void build() {
        Map<Id, T> all = new TreeMap<>(code);
        all.putAll(data);
        all.putAll(live);
        all.keySet().removeAll(removed);
        view = Collections.unmodifiableMap(all);
    }
}
