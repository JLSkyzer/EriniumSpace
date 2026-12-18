package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.DistanceScale;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.core.Id;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceLocation;

/**
 * Ce qu'une zone de vol demande à la physique : ni pesanteur ni air, et des distances qui défilent plus vite loin de
 * tout. Le fichier de réglage d'AxionEngine du serveur, s'il parle de la même dimension, l'emporte : le moteur calcule
 * donc avec l'échelle que chaque engin dit avoir.
 */
final class AxionZones {
    private AxionZones() {
    }

    static void apply(Id dimension, double scale, double near, double far) {
        PhysicsService physics = AxionApi.get().physics();
        ResourceKey<Level> world = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path()));
        physics.setEnvironment(world, new DimensionEnvironment(DimensionEnvironment.Vector.ZERO,
                DimensionEnvironment.Vector.ZERO, new DimensionEnvironment.Air(0, 63, 8500, 288.15)));
        physics.setDistanceScale(world, new DistanceScale((float) scale, DistanceScale.Axes.ALL, (float) near,
                (float) far));
    }

    static void clear(Id dimension) {
        PhysicsService physics = AxionApi.get().physics();
        ResourceKey<Level> world = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path()));
        physics.setEnvironment(world, DimensionEnvironment.NONE);
        physics.setDistanceScale(world, DistanceScale.NONE);
    }
}
