package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Les définitions des datapacks, relues à chaque {@code /reload}. On garde le texte brut : c'est lui qu'on envoie
 * aux clients, qui le lisent avec le même chargeur.
 */
public final class Definitions extends SimplePreparableReloadListener<Map<Id, String>> {
    static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final String FOLDER = "eriniumspace/bodies";

    private static volatile Map<Id, String> bodyJson = Map.of();
    private static volatile Universe.Built built = DefinitionLoader.loadBodies(Map.of());
    private static volatile int version;

    @Override
    protected Map<Id, String> prepare(ResourceManager resources, ProfilerFiller profiler) {
        Map<Id, String> found = new TreeMap<>();
        for (Map.Entry<ResourceLocation, Resource> entry : resources
                .listResources(FOLDER, path -> path.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = entry.getKey();
            String path = file.getPath().substring(FOLDER.length() + 1, file.getPath().length() - ".json".length());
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
    protected void apply(Map<Id, String> found, ResourceManager resources, ProfilerFiller profiler) {
        bodyJson = found;
        built = DefinitionLoader.loadBodies(found);
        version++;
        built.problems().forEach(problem -> EriniumSpace.LOGGER.error("Invalid space definition: {}", problem));
        EriniumSpace.LOGGER.info("Erinium Space: {} bodies loaded", built.universe().bodies().size());
    }

    public static Universe universe() {
        return built.universe();
    }

    public static List<String> problems() {
        return built.problems();
    }

    public static Map<Id, String> bodyJson() {
        return bodyJson;
    }

    /** Change à chaque rechargement : sert à renvoyer les définitions aux clients. */
    public static int version() {
        return version;
    }
}
