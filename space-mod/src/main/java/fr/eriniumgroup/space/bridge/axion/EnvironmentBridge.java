package fr.eriniumgroup.space.bridge.axion;

import java.util.UUID;
import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.DimensionEnvironmentSetting;
import dev.axion.api.physics.DistanceScaleSetting.Source;
import dev.axion.api.physics.EnvironmentZone;
import dev.axion.api.physics.EnvironmentZone.Operation;
import dev.axion.api.physics.EnvironmentZones;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Le fournisseur d'environnement pour AxionEngine (M5b), dans la forme qu'il a : le moteur pousse, lui applique. */
final class EnvironmentBridge {
    /** Les blocs autour d'une zone où un engin est réveillé quand sa pesanteur change. */
    private static final double WAKE_MARGIN = 2;

    private EnvironmentBridge() {
    }

    /**
     * {@code setEnvironment} remplace tout ce que l'API avait posé : ce que d'autres mods y ont mis et que nous ne disons
     * pas est reposé avec le nôtre.
     *
     * @param level  le monde, {@code null} s'il n'est pas ouvert : il n'y a alors rien à relire
     * @param before ce que ce monde avait reçu de nous
     */
    static void world(Id dimension, @Nullable ServerLevel level, EnvironmentPush.World before,
            EnvironmentPush.World world) {
        PhysicsService physics = AxionApi.get().physics();
        DimensionEnvironment wanted = environment(world);
        if (level != null) {
            wanted = keeping(physics.environment(level), environment(before), wanted, world.wind() != null);
        }
        physics.setEnvironment(key(dimension), wanted);
    }

    private static DimensionEnvironment keeping(DimensionEnvironmentSetting now, DimensionEnvironment ours,
            DimensionEnvironment wanted, boolean windSaid) {
        DimensionEnvironment theirs = now.environment();
        // Le moteur ne dit jamais de rafales.
        if (now.gusts() == Source.API) {
            wanted = wanted.withGusts(theirs.gusts());
        }
        // Le vent d'un autre passe avant notre vent nul, qui ne veut dire qu'« aucun vent » ; pas avant un vent déclaré.
        if (now.wind() == Source.API && !windSaid && !Objects.equals(theirs.wind(), ours.wind())) {
            wanted = wanted.withWind(theirs.wind());
        }
        if (now.gravity() == Source.API && wanted.gravity() == null
                && !Objects.equals(theirs.gravity(), ours.gravity())) {
            wanted = wanted.withGravity(theirs.gravity());
        }
        if (now.air() == Source.API && wanted.air() == null && !Objects.equals(theirs.air(), ours.air())) {
            wanted = wanted.withAir(theirs.air());
        }
        return wanted;
    }

    /** {@return vrai si ce que nous avons dit à ce monde n'y est plus posé par l'API} */
    static boolean erased(ServerLevel level, EnvironmentPush.World world) {
        DimensionEnvironmentSetting now = AxionApi.get().physics().environment(level);
        DimensionEnvironment ours = environment(world);
        return gone(ours.gravity(), now.gravity()) || gone(ours.air(), now.air()) || gone(ours.wind(), now.wind());
    }

    private static boolean gone(@Nullable Object said, Source source) {
        return said != null && (source == Source.NONE || source == Source.CONTENT);
    }

    private static DimensionEnvironment environment(EnvironmentPush.World world) {
        if (world.equals(EnvironmentPush.World.NOTHING)) {
            return DimensionEnvironment.NONE;
        }
        DimensionEnvironment.Vector gravity = Double.isNaN(world.gravity()) ? null : down(world.gravity());
        EnvironmentPush.Air air = world.air();
        DimensionEnvironment.Vector wind = world.wind() != null ? vector(world.wind())
                : world.still() ? DimensionEnvironment.Vector.ZERO : null;
        return new DimensionEnvironment(gravity, wind,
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
     * @param level   le monde dont les engins sont réveillés, {@code null} : personne
     * @param most    les poses faites au plus cette fois ; les retraits se font tous
     * @param waiting les zones que le plafond a fait attendre, la plus ancienne d'abord ; mis à jour ici
     */
    static EnvironmentPush.Synced zones(@Nullable ServerLevel level, Id dimension, List<EnvironmentPush.Zone> wanted, int most,
            Set<String> waiting) {
        EnvironmentZones zones = AxionApi.get().physics().environmentZones(key(dimension));
        Map<String, EnvironmentZone> have = new HashMap<>();
        for (EnvironmentZone zone : zones.zones()) {
            if (zone.id().startsWith(EnvironmentPush.ZONE_PREFIX)) {
                have.put(zone.id(), zone);
            }
        }
        Map<String, EnvironmentZone> target = new LinkedHashMap<>();
        wanted.forEach(zone -> target.put(zone.id(), zone(zone)));
        List<AABB> stirred = new ArrayList<>();
        have.forEach((id, old) -> {
            if (!target.containsKey(id)) {
                zones.remove(id);
                stir(stirred, old);
            }
        });
        // Les nouvelles d'abord, puis celles qui attendent depuis le plus longtemps : le plafond n'en oublie aucune.
        Map<String, Integer> turn = new HashMap<>();
        waiting.forEach(id -> turn.put(id, turn.size()));
        List<EnvironmentZone> changing = target.values().stream().filter(zone -> !zone.equals(have.get(zone.id())))
                .sorted(Comparator.<EnvironmentZone>comparingInt(zone -> have.containsKey(zone.id()) ? 1 : 0)
                        .thenComparingInt(zone -> turn.getOrDefault(zone.id(), Integer.MAX_VALUE)))
                .toList();
        waiting.retainAll(changing.stream().map(EnvironmentZone::id).collect(Collectors.toSet()));
        int pushed = target.size() - changing.size();
        int refused = 0;
        int pending = 0;
        int changed = 0;
        for (EnvironmentZone zone : changing) {
            EnvironmentZone old = have.get(zone.id());
            if (changed >= most) {
                pending++;
                pushed += old == null ? 0 : 1;
                waiting.add(zone.id());
                continue;
            }
            waiting.remove(zone.id());
            try {
                zones.put(zone);
            } catch (IllegalStateException full) {
                // Un refus n'envoie rien : il ne prend pas la place d'une autre.
                refused++;
                continue;
            }
            changed++;
            pushed++;
            if (old == null || !Objects.equals(old.gravity(), zone.gravity())
                    || zone.gravity() != null && !(old.min().equals(zone.min()) && old.max().equals(zone.max()))) {
                stir(stirred, old);
                stir(stirred, zone);
            }
        }
        if (level != null && !stirred.isEmpty()) {
            wake(level, box -> stirred.stream().anyMatch(box::intersects));
        }
        return new EnvironmentPush.Synced(pushed, refused, pending, changed);
    }

    /** Note où cette zone disait la pesanteur, un peu large. */
    private static void stir(List<AABB> into, @Nullable EnvironmentZone zone) {
        if (zone == null || zone.gravity() == null) {
            return;
        }
        DimensionEnvironment.Vector low = zone.min();
        DimensionEnvironment.Vector high = zone.max();
        AABB box = zone.shape() == EnvironmentZone.Shape.SPHERE
                ? new AABB(low.x(), low.y(), low.z(), low.x(), low.y(), low.z()).inflate(high.x())
                : new AABB(low.x(), low.y(), low.z(), high.x(), high.y(), high.z());
        into.add(box.inflate(WAKE_MARGIN));
    }

    /**
     * Réveille les engins dont l'emprise est désignée : une force nulle suffit à AxionEngine, qui ne réveille pas un engin
     * endormi quand sa pesanteur change.
     */
    static void wake(ServerLevel level, Predicate<AABB> which) {
        AxionApi.get().assemblies().all(level).stream()
                .filter(one -> one.isValid() && !one.isFrozen() && one.massProperties().isPresent()
                        && which.test(one.entity().getBoundingBox()))
                .forEach(one -> one.applyForce(Vec3.ZERO, null));
    }

    private static EnvironmentZone zone(EnvironmentPush.Zone wanted) {
        Vec3d centre = wanted.centre();
        Vec3d half = wanted.half();
        EnvironmentZone zone = wanted.radius() < 0 ? EnvironmentZone.dimension(wanted.id())
                : wanted.radius() > 0 ? EnvironmentZone.sphere(wanted.id(), vector(centre), wanted.radius())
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
        if (wanted.wind() != null) {
            zone = zone.wind(vector(wanted.wind()), Operation.REPLACE);
        }
        if (!Double.isNaN(wanted.rain())) {
            zone = zone.rain(wanted.rain());
        }
        if (!Double.isNaN(wanted.wet())) {
            zone = zone.wet(wanted.wet());
        }
        return zone;
    }

    /** {@return où sont les engins d'AxionEngine de ce monde} */
    static List<Vec3d> craft(ServerLevel level) {
        return AxionApi.get().assemblies().all(level).stream().filter(Assembly::isValid)
                .map(assembly -> assembly.entity().position()).map(at -> new Vec3d(at.x, at.y, at.z)).toList();
    }

    /** {@return les engins d'AxionEngine de ce monde qu'une force peut bouger} */
    static List<EnvironmentPush.Craft> bodies(ServerLevel level) {
        return AxionApi.get().assemblies().all(level).stream()
                .filter(one -> one.isValid() && !one.isFrozen() && one.massProperties().isPresent())
                .map(one -> {
                    var at = one.entity().position();
                    return new EnvironmentPush.Craft(one.id(), AxionBody.mark(one).orElse(null),
                            new Vec3d(at.x, at.y, at.z));
                }).toList();
    }

    static void push(UUID assembly, Vec3d acceleration) {
        AxionApi.get().assemblies().byId(assembly).ifPresent(one -> RadialGravity.pull(one, acceleration));
    }

    /** {@return la pesanteur qu'AxionEngine applique en ce point, zones comprises, en vecteur} */
    static Vec3d gravity(ServerLevel level, Vec3d at) {
        DimensionEnvironment.Vector gravity = AxionApi.get().physics()
                .environmentAt(level, new Vec3(at.x(), at.y(), at.z())).gravity();
        return new Vec3d(gravity.x(), gravity.y(), gravity.z());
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
