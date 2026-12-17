package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.asteroids.AsteroidField;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.events.EventOverride;
import fr.eriniumgroup.space.core.legacy.bodies.LegacyBodies;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.universe.BodyLayers;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import fr.eriniumgroup.space.core.zones.Zone;
import fr.eriniumgroup.space.core.regions.CellSpace;
import java.util.ArrayList;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Les définitions des datapacks, relues à chaque {@code /reload}. On garde le texte brut : c'est lui qu'on envoie
 * aux clients, qui le lisent avec le même chargeur.
 */
public final class Definitions extends SimplePreparableReloadListener<Definitions.Raw> {
    /** Le texte des fichiers, par genre. */
    record Raw(Map<Id, String> systems, Map<Id, String> bodies, Map<Id, String> fields, Map<Id, String> zones,
            Map<Id, String> spaces, Map<Id, String> events, boolean declared) {
    }

    /** Ce que les data packs disent des systèmes et des astres. */
    record Data(List<StarSystem> systems, List<Body> bodies, Map<Id, Map<Id, Integer>> componentVersions) {
    }

    static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final String FOLDER = "eriniumspace/bodies";

    private static volatile Map<Id, String> bodyJson = Map.of();
    private static volatile Universe universe = Universe.of(List.of()).universe();
    private static volatile int version;
    private static volatile List<AsteroidField> fields = List.of();
    private static volatile List<Zone> zones = List.of();
    private static volatile Map<Id, CellSpace> spaces = Map.of();
    private static volatile Map<Id, EventOverride> eventOverrides = Map.of();
    private static volatile List<String> problems = List.of();
    private static volatile List<String> fileProblems = List.of();
    private static volatile Data data = new Data(List.of(), List.of(), Map.of());
    private static volatile boolean declared;

    @Override
    protected Raw prepare(ResourceManager resources, ProfilerFiller profiler) {
        return new Raw(read(resources, "eriniumspace/systems"), read(resources, FOLDER),
                read(resources, "eriniumspace/fields"), read(resources, "eriniumspace/zones"),
                read(resources, "eriniumspace/spaces"), read(resources, "eriniumspace/events"),
                !resources.listResources("eriniumspace", path -> true).isEmpty());
    }

    private static Map<Id, String> read(ResourceManager resources, String folder) {
        Map<Id, String> found = new TreeMap<>();
        for (Map.Entry<ResourceLocation, Resource> entry : resources
                .listResources(folder, path -> path.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = entry.getKey();
            String path = file.getPath().substring(folder.length() + 1, file.getPath().length() - ".json".length());
            try (Reader reader = entry.getValue().openAsReader()) {
                StringWriter text = new StringWriter();
                reader.transferTo(text);
                found.put(new Id(file.getNamespace(), path), text.toString());
            } catch (IOException e) {
                EriniumSpace.LOGGER.error("Cannot read {}", file, e);
            }
        }
        return found;
    }

    @Override
    protected void apply(Raw found, ResourceManager resources, ProfilerFiller profiler) {
        Registrations registrations = EriniumSpace.registrations();
        DefinitionLoader loader = registrations.loader();
        DefinitionLoader.Loaded<StarSystem> loadedSystems = loader.loadSystems(found.systems());
        DefinitionLoader.Loaded<Body> loadedBodies = loader.loadBodies(found.bodies());
        DefinitionLoader.Loaded<AsteroidField> loadedFields = DefinitionLoader.loadFields(found.fields());
        DefinitionLoader.Loaded<Zone> loadedZones = DefinitionLoader.loadZones(found.zones());
        fields = loadedFields.items();
        zones = loadedZones.items();
        List<String> spaceProblems = new ArrayList<>();
        Map<Id, CellSpace> loadedSpaces = new TreeMap<>();
        found.spaces().forEach((id, json) -> {
            try {
                loadedSpaces.put(id, CellSpace.parse(json));
            } catch (IllegalArgumentException e) {
                spaceProblems.add("space " + id + ": " + e.getMessage());
            }
        });
        spaces = loadedSpaces;
        DefinitionLoader.Loaded<EventOverride> loadedEvents = DefinitionLoader.loadEvents(found.events());
        eventOverrides = loadedEvents.items().stream()
                .collect(Collectors.toUnmodifiableMap(EventOverride::type, Function.identity()));
        fileProblems = Stream.of(loadedSystems.problems(), loadedBodies.problems(), loadedFields.problems(),
                loadedZones.problems(), spaceProblems, loadedEvents.problems()).flatMap(List::stream).toList();
        fileProblems.forEach(problem -> EriniumSpace.LOGGER.error("Invalid space definition: {}", problem));
        data = new Data(loadedSystems.items(), loadedBodies.items(), loadedBodies.componentVersions());
        declared = found.declared();
        SpaceServer space = SpaceServer.get();
        if (space != null) {
            space.dataReloaded(data);
        } else {
            BodyLayers layers = registrations.layers();
            layers.data(data.systems(), data.bodies());
            Universes.Built built = layers.build(registrations.motions());
            built.problems().forEach(problem -> EriniumSpace.LOGGER.error("Invalid space definition: {}", problem));
            Map<Id, Map<Id, Integer>> kept = data.componentVersions();
            publish(built.universe(), built.problems().stream().map(Universes.Problem::toString).toList(),
                    id -> kept.getOrDefault(id, Map.of()));
        }
        EriniumSpace.LOGGER.info("Erinium Space: {} bodies loaded", universe.bodies().size());
    }

    /**
     * L'univers qui fait foi a changé : le prototype le relit, et ce qui sera envoyé aux clients est récrit.
     *
     * @param refused      ce que cet univers écarte
     * @param keptVersions les versions des composants à garder telles quelles, par astre
     */
    static void publish(fr.eriniumgroup.space.core.bodies.Universe current, Collection<String> refused,
            Function<Id, Map<Id, Integer>> keptVersions) {
        Universe.Built prototype = LegacyBodies.from(current);
        DefinitionLoader loader = EriniumSpace.registrations().loader();
        Map<Id, String> json = new TreeMap<>();
        for (Body body : current.bodies()) {
            // Le client du prototype ne connaît que le système par défaut.
            if (body.system().equals(StarSystem.DEFAULT)) {
                json.put(body.id(), loader.write(body, keptVersions.apply(body.id())));
            }
        }
        bodyJson = json;
        universe = prototype.universe();
        problems = Stream.of(fileProblems, refused, prototype.problems()).<String>flatMap(Collection::stream)
                .toList();
        prototype.problems().forEach(problem -> EriniumSpace.LOGGER.error("Invalid space definition: {}", problem));
        version++;
    }

    static Data data() {
        return data;
    }

    /** Vrai si un data pack ou un mod a au moins un fichier pour le moteur. */
    static boolean declaredByData() {
        return declared;
    }

    /** L'univers tel que le prototype le comprend. */
    public static Universe universe() {
        return universe;
    }

    /** Les espaces à parcelles des data packs. */
    static Map<Id, CellSpace> spaces() {
        return spaces;
    }

    /** Ce que les data packs changent aux types d'événements, par type. */
    static Map<Id, EventOverride> eventOverrides() {
        return eventOverrides;
    }

    public static List<AsteroidField> fields() {
        return fields;
    }

    public static List<Zone> zones() {
        return zones;
    }

    /** Les fichiers écartés au dernier chargement, et pourquoi. */
    public static List<String> problems() {
        return problems;
    }

    public static Map<Id, String> bodyJson() {
        return bodyJson;
    }

    /** Change à chaque rechargement : sert à renvoyer les définitions aux clients. */
    public static int version() {
        return version;
    }
}
