package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.environment.EnvironmentLayer;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Ce que disent les types des régions qui couvrent le bloc, la plus intérieure en dernier. */
public final class RegionLayer implements EnvironmentLayer {
    /** L'identifiant de cette couche. */
    public static final Id ID = new Id(EriniumSpace.ID, "region");
    /** Après l'astre, avant les fournisseurs des mods. */
    private static final int PRIORITY = -500;

    private final Function<Id, ServerLevel> levels;
    private final BiFunction<ServerLevel, BlockPos, List<Region>> regions;
    private final Function<Id, Optional<RegionType>> types;
    private final BiConsumer<Id, Throwable> onError;

    /**
     * @param levels  le monde d'un identifiant, ou {@code null}
     * @param regions les régions qui couvrent un bloc, la plus intérieure d'abord
     * @param types   le type déclaré sous un identifiant
     * @param onError où dire qu'un type de région a levé
     */
    public RegionLayer(Function<Id, ServerLevel> levels, BiFunction<ServerLevel, BlockPos, List<Region>> regions,
            Function<Id, Optional<RegionType>> types, BiConsumer<Id, Throwable> onError) {
        this.levels = levels;
        this.regions = regions;
        this.types = types;
        this.onError = onError;
    }

    @Override
    public int priority() {
        return PRIORITY;
    }

    @Override
    public Id id() {
        return ID;
    }

    @Override
    public void apply(EnvironmentQuery query, EnvironmentField out) {
        ServerLevel level = query.dimension().map(levels).orElse(null);
        if (level == null) {
            return;
        }
        BlockPos pos = BlockPos.containing(query.x(), query.y(), query.z());
        List<Region> covering = regions.apply(level, pos);
        EnvironmentField running = out;
        for (int i = covering.size() - 1; i >= 0; i--) {
            Region region = covering.get(i);
            RegionType type = types.apply(region.type()).orElse(null);
            if (type == null) {
                continue;
            }
            Environment given = Views.view(running);
            EnvironmentField said = new EnvironmentField();
            try {
                Views.write(said, given, type.environment(region, level, pos, given));
            } catch (RuntimeException | LinkageError error) {
                onError.accept(region.type(), error);
                continue;
            }
            // Ce qui ne peut pas être n'atteint pas la région suivante.
            running = running.merge(said.finite());
        }
        copy(running, out);
    }

    private static void copy(EnvironmentField from, EnvironmentField to) {
        if (from == to) {
            return;
        }
        to.gravity(from.gravity()).pressure(from.pressure()).temperature(from.temperature())
                .radiation(from.radiation()).composition(from.composition().orElse(null));
        from.valueKeys().forEach(key -> to.value(key, from.value(key).getAsDouble()));
    }
}
