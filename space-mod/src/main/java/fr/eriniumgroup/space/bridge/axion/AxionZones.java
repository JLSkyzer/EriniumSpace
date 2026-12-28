package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.physics.DistanceScale;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.core.Id;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceLocation;

/**
 * L'échelle qu'une zone de vol demande à la physique : des distances qui défilent plus vite loin de tout. Sa pesanteur
 * et son air sont ceux de l'environnement, poussés par {@link EnvironmentBridge}. Le fichier de réglage d'AxionEngine du serveur, s'il parle de la même dimension, l'emporte : le moteur calcule
 * donc avec l'échelle que chaque engin dit avoir.
 */
final class AxionZones {
    private AxionZones() {
    }

    static void apply(Id dimension, double scale, double near, double far) {
        PhysicsService physics = AxionApi.get().physics();
        ResourceKey<Level> world = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path()));
        physics.setDistanceScale(world, new DistanceScale((float) scale, DistanceScale.Axes.ALL, (float) near,
                (float) far));
    }

    static void clear(Id dimension) {
        PhysicsService physics = AxionApi.get().physics();
        ResourceKey<Level> world = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path()));
        physics.setDistanceScale(world, DistanceScale.NONE);
    }
}
