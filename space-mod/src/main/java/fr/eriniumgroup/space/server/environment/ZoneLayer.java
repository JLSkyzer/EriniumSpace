package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.environment.EnvironmentLayer;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.LongSupplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Ce que disent les zones de conditions propres qui contiennent le point, la plus petite en dernier. Celle d'un volume
 * percé voit sa pression aller vers celle que disent les couches d'avant ; quand elle l'a rejointe, son air (pression,
 * composition, température) n'est plus dit. Là où aucune couche d'avant ne dit la pression, il n'y a rien vers quoi
 * aller : l'air n'est plus dit dès la fuite, et celui du lieu (celui de Minecraft) reprend.
 */
public final class ZoneLayer implements EnvironmentLayer {
    /** L'identifiant de cette couche. */
    public static final Id ID = new Id(EriniumSpace.ID, "zone");
    /** Après les régions, avant les fournisseurs des mods. */
    private static final int PRIORITY = -250;

    private final Function<EnvironmentQuery, List<Zone>> zones;
    private final LongSupplier gameTime;
    private final Leaking leaking;

    /**
     * @param zones         les zones de conditions propres du point, la plus petite d'abord
     * @param gameTime      le temps du monde principal, en ticks
     * @param leaking       la pression d'un volume percé
     */
    public ZoneLayer(Function<EnvironmentQuery, List<Zone>> zones, LongSupplier gameTime,
            Leaking leaking) {
        this.zones = zones;
        this.gameTime = gameTime;
        this.leaking = leaking;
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
        List<Zone> covering = zones.apply(query);
        EnvironmentField running = out;
        for (int i = covering.size() - 1; i >= 0; i--) {
            CompoundTag data = covering.get(i).data();
            // Ce qui ne peut pas être n'est pas dit.
            EnvironmentField said = said(data).finite();
            CompoundTag volume = data.getCompound("volume");
            if (volume.getBoolean("leaking")) {
                said = leaked(query, said, running, volume.getLong("since"));
            }
            running = running.merge(said);
        }
        if (running != out) {
            EnvironmentField result = running;
            out.gravity(result.gravity()).pressure(result.pressure()).temperature(result.temperature())
                    .radiation(result.radiation()).composition(result.composition().orElse(null));
            result.valueKeys().forEach(key -> out.value(key, result.value(key).getAsDouble()));
        }
    }

    /** La pression d'un volume percé. */
    @FunctionalInterface
    public interface Leaking {
        /**
         * {@return la pression au point, en kPa}
         *
         * @param query   le point
         * @param inside  la pression du volume avant la fuite
         * @param outside celle du lieu
         * @param seconds depuis le percement
         */
        double pressure(EnvironmentQuery query, double inside, double outside, double seconds);
    }

    private EnvironmentField leaked(EnvironmentQuery query, EnvironmentField said, EnvironmentField around,
            long since) {
        double target = said.pressure();
        double outside = around.pressure();
        if (!Double.isNaN(outside)) {
            double pressure = leaking.pressure(query, target, outside,
                    Math.max(0, gameTime.getAsLong() - since) / 20.0);
            // La différence gardée : rejointe, l'air du lieu est revenu.
            if (pressure != outside && !Double.isNaN(pressure)) {
                return said.pressure(pressure);
            }
        }
        said.pressure(Double.NaN).temperature(Double.NaN).composition(null);
        return said;
    }

    /** {@return ce que disent les données d'une zone de conditions propres} */
    public static EnvironmentField said(CompoundTag data) {
        EnvironmentField said = new EnvironmentField();
        if (data.contains("gravity", Tag.TAG_ANY_NUMERIC)) {
            said.gravity(data.getDouble("gravity"));
        }
        if (data.contains("pressure", Tag.TAG_ANY_NUMERIC)) {
            said.pressure(data.getDouble("pressure"));
        }
        if (data.contains("temperature", Tag.TAG_ANY_NUMERIC)) {
            said.temperature(data.getDouble("temperature"));
        }
        if (data.contains("radiation", Tag.TAG_ANY_NUMERIC)) {
            said.radiation(data.getDouble("radiation"));
        }
        if (data.contains("composition", Tag.TAG_COMPOUND)) {
            said.composition(numbers(data.getCompound("composition")));
        }
        numbers(data.getCompound("values")).forEach(said::value);
        return said;
    }

    /** Les nombres d'un objet, par identifiant ; ce qui n'est ni un identifiant ni un nombre est ignoré. */
    private static Map<Id, Double> numbers(CompoundTag data) {
        Map<Id, Double> numbers = new LinkedHashMap<>();
        for (String name : data.getAllKeys().stream().sorted().toList()) {
            if (!data.contains(name, Tag.TAG_ANY_NUMERIC)) {
                continue;
            }
            try {
                numbers.put(Id.parse(name), data.getDouble(name));
            } catch (IllegalArgumentException ignored) {
                // Pas un identifiant : ce n'est la grandeur de personne.
            }
        }
        return numbers;
    }
}
