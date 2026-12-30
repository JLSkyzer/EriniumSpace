package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.events.EventOverride;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.universe.BodyLayers;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import fr.eriniumgroup.space.core.regions.CellSpace;
import fr.eriniumgroup.space.core.internal.Layered;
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
    record Raw(Map<Id, String> systems, Map<Id, String> bodies, Map<Id, String> spaces, Map<Id, String> events,
            Map<Id, String> flights, Map<Id, String> zones, Map<Id, String> scenarios, boolean declared) {
    }

    /** Ce que les data packs disent des systèmes et des astres. */
    record Data(List<StarSystem> systems, List<Body> bodies, Map<Id, Map<Id, Integer>> componentVersions) {
    }

    private static final String FOLDER = "eriniumspace/bodies";

    /** Les espaces à parcelles et les zones de vol : code, data packs et changements en jeu. */
    static final Layered<CellSpace> spaces = new Layered<>();
    static final Layered<FlightZone> flightZones = new Layered<>();
    private static volatile List<Notice> flightProblems = List.of();
    private static volatile Map<Id, EventOverride> eventOverrides = Map.of();
    private static volatile List<Notice> problems = List.of();
    private static volatile List<Notice> fileProblems = List.of();
    private static volatile Data data = new Data(List.of(), List.of(), Map.of());
    private static volatile Map<Id, String> zones = Map.of();
    private static volatile Map<Id, Scenario> scenarios = Map.of();
    private static volatile boolean declared;

    @Override
    protected Raw prepare(ResourceManager resources, ProfilerFiller profiler) {
        return new Raw(read(resources, "eriniumspace/systems"), read(resources, FOLDER),
                read(resources, "eriniumspace/spaces"), read(resources, "eriniumspace/events"),
                read(resources, "eriniumspace/flight"), read(resources, "eriniumspace/zones"),
                read(resources, "eriniumspace/scenarios"),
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
        List<Notice> spaceProblems = new ArrayList<>();
        Map<Id, CellSpace> loadedSpaces = new TreeMap<>();
        found.spaces().forEach((id, json) -> {
            try {
                loadedSpaces.put(id, CellSpace.parse(json));
            } catch (IllegalArgumentException e) {
                spaceProblems.add(Notice.of("data.space_file", "space %1$s: %2$s", id, e.getMessage()));
            }
        });
        spaces.data(loadedSpaces);
        Map<Id, FlightZone> loadedFlights = new TreeMap<>();
        found.flights().forEach((id, json) -> {
            try {
                loadedFlights.put(id, FlightZone.parse(json));
            } catch (IllegalArgumentException e) {
                spaceProblems.add(Notice.of("data.flight_zone_file", "flight zone %1$s: %2$s", id, e.getMessage()));
            }
        });
        flightZones.data(loadedFlights);
        DefinitionLoader.Loaded<EventOverride> loadedEvents = DefinitionLoader.loadEvents(found.events());
        eventOverrides = loadedEvents.items().stream()
                .collect(Collectors.toUnmodifiableMap(EventOverride::type, Function.identity()));
        ScenarioLoader.Read loadedScenarios = ScenarioLoader.read(found.scenarios());
        scenarios = loadedScenarios.scenarios();
        fileProblems = Stream.of(loadedSystems.problems(), loadedBodies.problems(), spaceProblems,
                loadedEvents.problems(), loadedScenarios.problems()).flatMap(List::stream).toList();
        fileProblems.forEach(problem -> EriniumSpace.LOGGER.error("Invalid space definition: {}", problem));
        data = new Data(loadedSystems.items(), loadedBodies.items(), loadedBodies.componentVersions());
        declared = found.declared();
        zones = found.zones();
        SpaceServer space = SpaceServer.get();
        if (space != null) {
            space.dataReloaded(data);
        } else {
            BodyLayers layers = registrations.layers();
            layers.data(data.systems(), data.bodies());
            Universes.Built built = layers.build(registrations.motions());
            built.problems().forEach(problem -> EriniumSpace.LOGGER.error("Invalid space definition: {}", problem));
            publish(built.universe(), built.problems().stream().map(Universes.Problem::notice).toList());
        }
    }

    /**
     * L'univers qui fait foi a changé.
     *
     * @param refused ce que cet univers écarte
     */
    static void publish(Universe current, Collection<Notice> refused) {
        problems = Stream.of(fileProblems, refused).<Notice>flatMap(Collection::stream).toList();
        EriniumSpace.LOGGER.info("Erinium Space: {} bodies loaded", current.bodies().size());
    }

    static Data data() {
        return data;
    }

    /** Les zones des data packs, en texte : les types et les formes des mods les lisent sur le serveur. */
    static Map<Id, String> zones() {
        return zones;
    }

    /** Les scénarios des data packs, par identifiant. */
    static Map<Id, Scenario> scenarios() {
        return scenarios;
    }

    /** Vrai si un data pack ou un mod a au moins un fichier pour le moteur. */
    static boolean declaredByData() {
        return declared;
    }

    /** Les zones de vol en vigueur, dans l'ordre de leurs noms ; la même instance tant que rien ne change. */
    static Map<Id, FlightZone> flightZones() {
        return flightZones.view();
    }

    /** Les zones que les réglages ou le serveur refusent en ce moment. */
    static void flightProblems(List<Notice> refused) {
        flightProblems = List.copyOf(refused);
    }

    /** Les espaces à parcelles en vigueur. */
    static Map<Id, CellSpace> spaces() {
        return spaces.view();
    }

    /** Ce que les data packs changent aux types d'événements, par type. */
    static Map<Id, EventOverride> eventOverrides() {
        return eventOverrides;
    }

    /** Les fichiers écartés au dernier chargement, et pourquoi. */
    public static List<Notice> problems() {
        return Stream.of(problems, flightProblems).flatMap(List::stream).toList();
    }
}
