package fr.eriniumgroup.space.core.simulation;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.VersionedTable;
import fr.eriniumgroup.space.core.universe.BodyLayers;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * L'univers d'un monde en marche : les couches de définitions, les changements faits en jeu sauvegardés avec le monde,
 * et l'instantané courant. Les changements viennent du fil du serveur ; {@link #universe()} se lit de partout.
 */
public final class LiveUniverse {
    private static final String BODIES = "universe_bodies";
    private static final String SYSTEMS = "universe_systems";
    private static final int FORMAT = 1;

    /** Ce que le moteur décide ou apprend. */
    public interface Hooks {
        /** Vide pour annuler le retrait ; sinon s'il faut rattacher ce qui dépend de l'astre. */
        default Optional<Boolean> beforeRemove(Body body, boolean reattach) {
            return Optional.of(reattach);
        }

        /** Vrai si quelque chose qu'on ne sait pas rattacher tient à cet astre. */
        default boolean inUse(Id body) {
            return false;
        }

        default void changed(Universe universe, Universes.Changes changes) {
        }

        /** Un lot abandonné a rendu l'instantané d'avant ; ce qui en a été annoncé n'est pas rappelé. */
        default void restored(Universe universe) {
        }

        /** L'heure de l'univers, pour dire où est ce qu'on rattache. */
        default double time() {
            return 0;
        }

        default void problem(Notice notice) {
        }
    }

    public enum Reason {
        CANCELLED, DEPENDENTS, NEWER_DATA
    }

    /** Une demande valide mais refusée ; rien n'a changé. */
    public static final class Refused extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final Reason reason;

        Refused(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }

    /** Ce qui change d'un bloc, pour revenir en arrière avec un lot abandonné. */
    private record State(BodyLayers layers, Universe universe, Set<Notice> problems, Map<Id, Map<Id, Integer>> data,
            Map<Id, Map<Id, Integer>> live) {
    }

    private final Motions motions;
    private final DefinitionLoader loader;
    private final CachedStore store;
    private final Hooks hooks;
    private final VersionedTable bodies;
    private final VersionedTable systems;
    /** Enregistrements qu'on n'a pas su lire : on n'y touche plus. */
    private final Set<String> locked = new HashSet<>();
    private volatile State state;

    /**
     * @param layers ce que le code déclare, et les data packs s'ils sont déjà lus
     */
    public LiveUniverse(Motions motions, DefinitionLoader loader, CachedStore store, BodyLayers layers, Hooks hooks) {
        this.motions = Objects.requireNonNull(motions, "motions");
        this.loader = Objects.requireNonNull(loader, "loader");
        this.store = Objects.requireNonNull(store, "store");
        this.hooks = Objects.requireNonNull(hooks, "hooks");
        this.bodies = new VersionedTable(store, BODIES, FORMAT, (key, value, from) -> value);
        this.systems = new VersionedTable(store, SYSTEMS, FORMAT, (key, value, from) -> value);
        Map<Id, Map<Id, Integer>> live = new HashMap<>();
        read(bodies, "body", layers.bodies(), loader::loadBodies, live);
        read(systems, "system", layers.systems(), loader::loadSystems, live);
        Universes.Built built = layers.build(motions);
        this.state = new State(layers, built.universe(), report(built, Set.of()), Map.of(), live);
    }

    private <T> void read(VersionedTable table, String kind, BodyLayers.Layer<T> layer,
            Function<Map<Id, String>, DefinitionLoader.Loaded<T>> parse, Map<Id, Map<Id, Integer>> versions) {
        for (String key : table.keys()) {
            try {
                Id id = Id.parse(key);
                JsonObject record = JsonParser.parseString(new String(table.get(key).orElseThrow(), UTF_8))
                        .getAsJsonObject();
                if (record.has("removed")) {
                    layer.remove(id);
                    continue;
                }
                DefinitionLoader.Loaded<T> loaded = parse.apply(Map.of(id, record.toString()));
                if (loaded.items().isEmpty()) {
                    throw new IllegalArgumentException(Notice.all(loaded.problems()).text());
                }
                layer.put(id, loaded.items().get(0));
                Map<Id, Integer> kept = loaded.componentVersions().get(id);
                if (kept != null) {
                    versions.put(id, kept);
                }
            } catch (RuntimeException e) {
                locked.add(kind + " " + key);
                hooks.problem(Notice.of("data.universe_change",
                        "the saved change of %1$s %2$s cannot be read, it is left as it is: %3$s", kind, key,
                        e.getMessage()));
            }
        }
    }

    public Universe universe() {
        return state.universe;
    }

    /** Ce que l'instantané actuel écarte, et pourquoi. */
    public List<Notice> problems() {
        return List.copyOf(state.problems);
    }

    /** Les versions des composants de cet astre gardés tels quels, pour le réécrire sans les changer. */
    public Map<Id, Integer> keptVersions(Id body) {
        State now = state;
        return (now.layers.bodies().changed(body) ? now.live : now.data).getOrDefault(body, Map.of());
    }

    /** Les data packs ont été relus. */
    public void data(Collection<StarSystem> dataSystems, Collection<Body> dataBodies,
            Map<Id, Map<Id, Integer>> componentVersions) {
        State now = state;
        BodyLayers layers = now.layers.copy();
        layers.data(dataSystems, dataBodies);
        Universes.Built built = layers.build(motions);
        publish(new State(layers, built.universe(), report(built, now.problems), componentVersions, now.live));
    }

    /**
     * Ce que les générateurs engendrent a changé : remplace la couche la plus basse. Rien n'est sauvegardé (la graine
     * refait les mêmes astres) et ce qu'un data pack, le code ou le jeu déclare l'emporte ; un astre engendré qui
     * contredit l'univers est écarté et signalé, il ne fait pas échouer l'appel.
     */
    public void procedural(Collection<StarSystem> generatedSystems, Collection<Body> generatedBodies) {
        State now = state;
        BodyLayers layers = now.layers.copy();
        layers.procedural(generatedSystems, generatedBodies);
        Universes.Built built = layers.build(motions);
        publish(new State(layers, built.universe(), report(built, now.problems), now.data, now.live));
    }

    /** Vrai si l'astre n'existe que parce qu'un générateur l'a engendré : personne ne l'a déclaré, posé ni retiré. */
    public boolean generated(Id body) {
        return state.layers.bodies().generated(body);
    }

    /** Vrai si le système n'existe que parce qu'un générateur l'a engendré. */
    public boolean generatedSystem(Id system) {
        return state.layers.systems().generated(system);
    }

    /**
     * Fait de cet astre engendré un astre posé en jeu : il est sauvegardé tel qu'il est, et ne changera plus avec le
     * générateur. Son système et ses ancêtres engendrés suivent (sans eux il n'aurait plus de place si le générateur
     * changeait). Rien ne change à ce que l'univers montre.
     *
     * @return faux si l'astre n'est pas engendré (inconnu, déclaré, déjà posé ou retiré)
     */
    public boolean materialize(Id id) {
        State now = state;
        if (!now.layers.bodies().generated(id)) {
            return false;
        }
        List<Body> chain = new ArrayList<>();
        Set<Id> systemIds = new LinkedHashSet<>();
        Optional<Body> next = now.universe.body(id);
        while (next.isPresent() && now.layers.bodies().generated(next.get().id()) && !chain.contains(next.get())) {
            Body body = next.get();
            chain.add(body);
            systemIds.add(body.system());
            next = body.parent().flatMap(now.universe::body);
        }
        List<StarSystem> toKeep = systemIds.stream().filter(system -> now.layers.systems().generated(system))
                .map(system -> now.universe.system(system)).flatMap(Optional::stream).toList();
        store.batch(false, () -> {
            if (!toKeep.isEmpty()) {
                putSystems(toKeep);
            }
            put(chain);
        });
        return true;
    }

    public void put(Collection<Body> added) {
        State now = state;
        BodyLayers layers = now.layers.copy();
        Map<Id, Map<Id, Integer>> live = new HashMap<>(now.live);
        List<Body> values = List.copyOf(added);
        for (Body body : values) {
            writable("body", body.id());
            Map<Id, Integer> kept = keptVersions(body.id());
            now.universe.body(body.id()).ifPresent(old -> unchanged(body.id(), kept, old::component, body::component));
            if (!kept.isEmpty()) {
                live.put(body.id(), kept);
            }
            layers.bodies().put(body.id(), body);
        }
        Universes.Built built = accepted(layers, now);
        commit(() -> values.forEach(body -> write(bodies, body.id(),
                loader.write(body, live.getOrDefault(body.id(), Map.of())))),
                new State(layers, built.universe(), now.problems, now.data, live));
    }

    public void putSystems(Collection<StarSystem> added) {
        State now = state;
        BodyLayers layers = now.layers.copy();
        List<StarSystem> values = List.copyOf(added);
        for (StarSystem system : values) {
            writable("system", system.id());
            layers.systems().put(system.id(), system);
        }
        Universes.Built built = accepted(layers, now);
        commit(() -> values.forEach(system -> write(systems, system.id(),
                loader.write(system, now.live.getOrDefault(system.id(), Map.of())))),
                new State(layers, built.universe(), now.problems, now.data, now.live));
    }

    /** Faux si l'astre n'existe pas. */
    public boolean remove(Id id, boolean reattach) {
        Body body = state.universe.body(id).orElse(null);
        if (body == null) {
            return false;
        }
        writable("body", id);
        discard(body, reattach, true);
        return true;
    }

    /** Faux s'il n'y avait aucun changement à annuler. */
    public boolean reset(Id id) {
        State now = state;
        if (bodies.keys().stream().noneMatch(id.toString()::equals)) {
            return false;
        }
        writable("body", id);
        Body body = now.universe.body(id).orElse(null);
        if (!now.layers.bodies().declared(id) && body != null) {
            discard(body, false, false);
            return true;
        }
        BodyLayers layers = now.layers.copy();
        layers.bodies().reset(id);
        Map<Id, Map<Id, Integer>> live = new HashMap<>(now.live);
        live.remove(id);
        Universes.Built built = accepted(layers, now);
        commit(() -> bodies.remove(id.toString()),
                new State(layers, built.universe(), now.problems, now.data, live));
        return true;
    }

    private void discard(Body body, boolean reattach, boolean mark) {
        Id id = body.id();
        State now = state;
        boolean attach = hooks.beforeRemove(body, reattach).orElseThrow(
                () -> new Refused(Reason.CANCELLED, "the removal of " + id + " was cancelled"));
        if (hooks.inUse(id)) {
            throw new Refused(Reason.DEPENDENTS, id + " still holds things that cannot be moved elsewhere");
        }
        List<Body> children = now.universe.bodies().stream()
                .filter(child -> child.parent().equals(Optional.of(id))).toList();
        if (!children.isEmpty() && !attach) {
            throw new Refused(Reason.DEPENDENTS, id + " still has " + children.size() + " satellite(s)");
        }
        BodyLayers layers = now.layers.copy();
        List<Body> moved = new ArrayList<>();
        Map<Id, Map<Id, Integer>> live = new HashMap<>(now.live);
        for (Body child : children) {
            moved.add(reattached(now.universe, child, body));
            live.put(child.id(), keptVersions(child.id()));
        }
        moved.forEach(child -> layers.bodies().put(child.id(), child));
        layers.bodies().remove(id);
        if (!mark) {
            layers.bodies().reset(id);
        }
        live.remove(id);
        Universes.Built built = accepted(layers, now);
        commit(() -> {
            moved.forEach(child -> write(bodies, child.id(), loader.write(child, keptVersions(child.id()))));
            if (mark) {
                write(bodies, id, "{\"removed\":true}");
            } else {
                bodies.remove(id.toString());
            }
        }, new State(layers, built.universe(), now.problems, now.data, live));
    }

    /** L'enfant rattaché au parent de l'astre retiré, immobile à sa place du moment. */
    private Body reattached(Universe universe, Body child, Body removed) {
        Optional<Id> parent = removed.parent();
        Ref frame = parent.map(Ref::body).orElseGet(() -> Ref.system(removed.system()));
        Body.Builder builder = child.toBuilder().parent(parent.orElse(null));
        double time = hooks.time();
        universe.poseOf(Ref.body(child.id()), time).ifPresent(at -> {
            SpacePos origin = universe.poseOf(frame, time).map(pose -> pose.position()).orElse(null);
            if (origin != null) {
                Vec3d offset = at.position().relativeTo(origin);
                builder.motion(Motion.fixed(offset.x(), offset.y(), offset.z()));
            }
        });
        return builder.build();
    }

    public boolean removeSystem(Id id) {
        State now = state;
        if (now.universe.system(id).isEmpty()) {
            return false;
        }
        writable("system", id);
        emptyOrRefuse(now, id);
        BodyLayers layers = now.layers.copy();
        layers.systems().remove(id);
        Universes.Built built = accepted(layers, now);
        commit(() -> write(systems, id, "{\"removed\":true}"),
                new State(layers, built.universe(), now.problems, now.data, now.live));
        return true;
    }

    public boolean resetSystem(Id id) {
        State now = state;
        if (systems.keys().stream().noneMatch(id.toString()::equals)) {
            return false;
        }
        writable("system", id);
        if (!now.layers.systems().declared(id) && !id.equals(StarSystem.DEFAULT)) {
            emptyOrRefuse(now, id);
        }
        BodyLayers layers = now.layers.copy();
        layers.systems().reset(id);
        Universes.Built built = accepted(layers, now);
        commit(() -> systems.remove(id.toString()),
                new State(layers, built.universe(), now.problems, now.data, now.live));
        return true;
    }

    private static void emptyOrRefuse(State now, Id system) {
        if (system.equals(StarSystem.DEFAULT)) {
            throw new Refused(Reason.DEPENDENTS, "the default system always exists");
        }
        if (now.universe.bodies().stream().anyMatch(body -> body.system().equals(system))) {
            throw new Refused(Reason.DEPENDENTS, system + " still contains bodies");
        }
    }

    private void writable(String kind, Id id) {
        if (locked.contains(kind + " " + id)) {
            throw new Refused(Reason.NEWER_DATA,
                    "the saved change of " + kind + " " + id + " cannot be read and will not be overwritten");
        }
    }

    /** Un composant gardé à une version qu'on ne sait pas lire ne se remplace ni ne s'enlève. */
    private static void unchanged(Id body, Map<Id, Integer> kept, Function<Id, Optional<String>> before,
            Function<Id, Optional<String>> after) {
        for (Id key : kept.keySet()) {
            if (!before.apply(key).equals(after.apply(key))) {
                throw new Refused(Reason.NEWER_DATA, "component " + key + " of " + body
                        + " was written by another version of its mod and will not be replaced");
            }
        }
    }

    /** Refuse un changement qui écarterait quelque chose : une pose ne doit jamais échouer sans le dire. */
    private Universes.Built accepted(BodyLayers layers, State now) {
        Universes.Built built = layers.build(motions);
        Set<Notice> fresh = new LinkedHashSet<>();
        built.problems().forEach(problem -> fresh.add(problem.notice()));
        fresh.removeAll(now.problems);
        if (!fresh.isEmpty()) {
            throw new IllegalArgumentException(Notice.all(fresh).text());
        }
        return built;
    }

    private Set<Notice> report(Universes.Built built, Set<Notice> known) {
        Set<Notice> all = new LinkedHashSet<>();
        built.problems().forEach(problem -> all.add(problem.notice()));
        all.stream().filter(problem -> !known.contains(problem)).forEach(hooks::problem);
        return all;
    }

    private static void write(VersionedTable table, Id id, String json) {
        table.put(id.toString(), json.getBytes(UTF_8));
    }

    /** Les écritures et le nouvel état, tous deux dans le lot en cours s'il y en a un. */
    private void commit(Runnable writes, State next) {
        store.batch(false, () -> {
            writes.run();
            State previous = state;
            store.onRollback(() -> {
                state = previous;
                hooks.restored(previous.universe);
            });
            publish(next);
        });
    }

    private void publish(State next) {
        State previous = state;
        state = next;
        Universes.Changes changes = Universes.changes(previous.universe, next.universe);
        if (!changes.isEmpty()) {
            hooks.changed(next.universe, changes);
        }
    }
}
