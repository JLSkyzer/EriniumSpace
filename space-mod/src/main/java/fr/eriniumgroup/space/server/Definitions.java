package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.asteroids.AsteroidField;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.legacy.bodies.LegacyBodies;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import fr.eriniumgroup.space.core.zones.Zone;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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
    record Raw(Map<Id, String> systems, Map<Id, String> bodies, Map<Id, String> fields, Map<Id, String> zones) {
    }

    static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final String FOLDER = "eriniumspace/bodies";

    private static volatile Map<Id, String> bodyJson = Map.of();
    private static volatile Universe universe = Universe.of(List.of()).universe();
    private static volatile int version;
    private static volatile List<AsteroidField> fields = List.of();
    private static volatile List<Zone> zones = List.of();
    private static volatile List<String> problems = List.of();

    @Override
    protected Raw prepare(ResourceManager resources, ProfilerFiller profiler) {
        return new Raw(read(resources, "eriniumspace/systems"), read(resources, FOLDER),
                read(resources, "eriniumspace/fields"), read(resources, "eriniumspace/zones"));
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
        bodyJson = found.bodies();
        Motions motions = new Motions();
        DefinitionLoader loader = new DefinitionLoader(motions);
        DefinitionLoader.Loaded<StarSystem> loadedSystems = loader.loadSystems(found.systems());
        DefinitionLoader.Loaded<Body> loadedBodies = loader.loadBodies(found.bodies());
        Universes.Built built = Universes.of(loadedSystems.items(), loadedBodies.items(), motions);
        Universe.Built prototype = LegacyBodies.from(built.universe());
        universe = prototype.universe();
        DefinitionLoader.Loaded<AsteroidField> loadedFields = DefinitionLoader.loadFields(found.fields());
        DefinitionLoader.Loaded<Zone> loadedZones = DefinitionLoader.loadZones(found.zones());
        fields = loadedFields.items();
        zones = loadedZones.items();
        version++;
        problems = Stream.of(loadedSystems.problems(), loadedBodies.problems(),
                built.problems().stream().map(Universes.Problem::toString).toList(), prototype.problems(),
                loadedFields.problems(), loadedZones.problems()).flatMap(List::stream).toList();
        problems.forEach(problem -> EriniumSpace.LOGGER.error("Invalid space definition: {}", problem));
        EriniumSpace.LOGGER.info("Erinium Space: {} bodies loaded", built.universe().bodies().size());
    }

    /** L'univers tel que le prototype le comprend. */
    public static Universe universe() {
        return universe;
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
