package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.EnvironmentZone;
import dev.axion.api.physics.EnvironmentZone.Operation;
import dev.axion.api.physics.EnvironmentZones;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Le fournisseur d'environnement pour AxionEngine (M5b), dans la forme qu'il a : le moteur pousse, lui applique. */
final class EnvironmentBridge {
    private EnvironmentBridge() {
    }

    static void world(Id dimension, EnvironmentPush.World world) {
        AxionApi.get().physics().setEnvironment(key(dimension), environment(world));
    }

    private static DimensionEnvironment environment(EnvironmentPush.World world) {
        if (world.equals(EnvironmentPush.World.NOTHING)) {
            return DimensionEnvironment.NONE;
        }
        DimensionEnvironment.Vector gravity = Double.isNaN(world.gravity()) ? null : down(world.gravity());
        EnvironmentPush.Air air = world.air();
        return new DimensionEnvironment(gravity, world.still() ? DimensionEnvironment.Vector.ZERO : null,
                air == null ? null : new DimensionEnvironment.Air(air.density(), air.referenceY(), air.scaleHeight(),
                        air.temperature()));
    }

    private static DimensionEnvironment.Vector down(double gravity) {
        // -0.0 n'est pas égal à 0.0 dans un record : sans pesanteur, le vecteur nul.
        return gravity == 0 ? DimensionEnvironment.Vector.ZERO : new DimensionEnvironment.Vector(0, -gravity, 0);
    }

    /**
     * Fait porter à ce monde ces zones du moteur, et elles seules : celles d'un autre ne sont pas touchées. Comparé à ce
     * qu'AxionEngine porte vraiment : ce qu'il a gardé d'un monde fermé, ou perdu, est remis d'aplomb.
     *
     * @param most les poses faites au plus cette fois ; les retraits se font tous
     */
    static EnvironmentPush.Synced zones(Id dimension, List<EnvironmentPush.Zone> wanted, int most) {
        EnvironmentZones zones = AxionApi.get().physics().environmentZones(key(dimension));
        Map<String, EnvironmentZone> have = new HashMap<>();
        for (EnvironmentZone zone : zones.zones()) {
            if (zone.id().startsWith(EnvironmentPush.ZONE_PREFIX)) {
                have.put(zone.id(), zone);
            }
        }
        Map<String, EnvironmentZone> target = new java.util.LinkedHashMap<>();
        wanted.forEach(zone -> target.put(zone.id(), zone(zone)));
        have.keySet().stream().filter(id -> !target.containsKey(id)).forEach(zones::remove);
        int pushed = 0;
        int refused = 0;
        int pending = 0;
        int changed = 0;
        for (EnvironmentZone zone : target.values()) {
            EnvironmentZone old = have.get(zone.id());
            if (zone.equals(old)) {
                pushed++;
            } else if (changed >= most) {
                pending++;
                pushed += old == null ? 0 : 1;
            } else {
                changed++;
                try {
                    zones.put(zone);
                    pushed++;
                } catch (IllegalStateException full) {
                    refused++;
                }
            }
        }
        return new EnvironmentPush.Synced(pushed, refused, pending, changed);
    }

    private static EnvironmentZone zone(EnvironmentPush.Zone wanted) {
        Vec3d centre = wanted.centre();
        Vec3d half = wanted.half();
        EnvironmentZone zone = wanted.radius() > 0
                ? EnvironmentZone.sphere(wanted.id(), vector(centre), wanted.radius())
                : EnvironmentZone.box(wanted.id(), vector(centre.minus(half)), vector(centre.plus(half)));
        zone = zone.priority(wanted.priority());
        if (!Double.isNaN(wanted.gravity())) {
            zone = zone.gravity(down(wanted.gravity()), Operation.REPLACE);
        }
        if (!Double.isNaN(wanted.density())) {
            zone = zone.airDensity(wanted.density(), Operation.REPLACE);
        }
        if (!Double.isNaN(wanted.temperature())) {
            zone = zone.airTemperature(wanted.temperature(), Operation.REPLACE);
        }
        return zone;
    }

    /** {@return où sont les engins d'AxionEngine de ce monde} */
    static List<Vec3d> craft(ServerLevel level) {
        return AxionApi.get().assemblies().all(level).stream().filter(Assembly::isValid)
                .map(assembly -> assembly.entity().position()).map(at -> new Vec3d(at.x, at.y, at.z)).toList();
    }

    /** {@return la pesanteur qu'AxionEngine applique en ce point, zones comprises, en m/s²} */
    static double gravityAt(ServerLevel level, Vec3d at) {
        PhysicsService physics = AxionApi.get().physics();
        DimensionEnvironment.Vector gravity = physics.environmentAt(level, new Vec3(at.x(), at.y(), at.z())).gravity();
        return new Vec3d(gravity.x(), gravity.y(), gravity.z()).length();
    }

    private static DimensionEnvironment.Vector vector(Vec3d at) {
        return new DimensionEnvironment.Vector(at.x(), at.y(), at.z());
    }

    private static ResourceKey<Level> key(Id dimension) {
        return ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path()));
    }
}
