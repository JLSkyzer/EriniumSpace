package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentProtection;
import fr.eriniumgroup.space.api.environment.EnvironmentProvider;
import fr.eriniumgroup.space.api.environment.EnvironmentRule;
import fr.eriniumgroup.space.api.environment.Exposure;
import fr.eriniumgroup.space.api.environment.Hazard;
import fr.eriniumgroup.space.api.environment.Subject;
import fr.eriniumgroup.space.api.weather.SpaceWeatherService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.environment.SolarLaw;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.content.ExampleContent;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/**
 * Ce que l'exemple fait des dangers : le moteur dit qui est exposé à quoi, et rien d'autre ; l'exemple avertit, engourdit
 * de froid, protège qui porte le casque, et ajoute le rayonnement d'un orage solaire.
 */
public final class Hazards {
    private Hazards() {
    }

    /** {@return vrai si cette entité porte le casque étanche} */
    public static boolean helmeted(Entity entity) {
        return entity instanceof LivingEntity living
                && living.getItemBySlot(EquipmentSlot.HEAD).is(ExampleContent.SPACE_HELMET.get());
    }

    /** Le casque étanche : ce qu'il laisse passer de chaque danger. */
    public static EnvironmentProtection helmet() {
        Id id = new Id(EriniumSpaceExample.ID, "space_helmet");
        return new EnvironmentProtection() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public double factor(Entity entity, Hazard hazard) {
                if (!helmeted(entity)) {
                    return 1;
                }
                if (hazard.equals(Hazard.RADIATION) || hazard.equals(Hazard.COLD)) {
                    return 0.1;
                }
                if (hazard.equals(Hazard.HEAT)) {
                    return 0.3;
                }
                // Le vide est arrêté ; les dangers d'autres mods, la combinaison ne les connaît pas.
                return hazard.equals(Hazard.VACUUM) ? 0 : 1;
            }
        };
    }

    /**
     * Avertit le joueur exposé, au plus toutes les cinq secondes par danger, et l'engourdit par le froid. Il ne blesse
     * personne : l'étouffement, seul dégât, est celui de Minecraft. Un rayonnement infime ne s'annonce pas (réglage
     * {@code radiationWarningSievertsPerHour}).
     */
    public static EnvironmentRule warnings() {
        Id id = new Id(EriniumSpaceExample.ID, "warnings");
        Map<UUID, Map<Hazard, Integer>> told = new HashMap<>();
        return new EnvironmentRule() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public void apply(Subject subject, Environment here, Exposure exposure) {
                ServerPlayer player = subject.player().orElse(null);
                // Les dangers d'autres mods ont leurs propres avertissements.
                if (player == null || !exposure.hazard().id().namespace().equals("eriniumspace") || !Warnings.worthTelling(exposure.hazard(), exposure.value(),
                        ExampleConfig.RADIATION_WARNING_FLOOR.get())) {
                    return;
                }
                if (exposure.hazard().equals(Hazard.COLD)) {
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 0, true, false));
                }
                int now = player.server.getTickCount();
                Map<Hazard, Integer> mine = told.computeIfAbsent(subject.id(), key -> new HashMap<>());
                Integer last = mine.get(exposure.hazard());
                if (last != null && now - last >= 0 && now - last < 100) {
                    return;
                }
                mine.put(exposure.hazard(), now);
                String key = "message." + EriniumSpaceExample.ID + ".exposure."
                        + exposure.hazard().id().path();
                Object detail = exposure.hazard().equals(Hazard.RADIATION)
                        ? String.format(java.util.Locale.ROOT, "%.1f", exposure.dose() * 1000) : "";
                player.displayClientMessage(Component.translatable(key, detail), true);
            }
        };
    }

    /**
     * Le rayonnement qu'un orage solaire ajoute là où son activité se fait sentir, diminué du bouclier magnétique de
     * l'astre qui domine le lieu. Le moteur ne renforce que le rayonnement des étoiles, nul par défaut : c'est à
     * l'exemple de dire ce que vaut un orage chez lui.
     */
    public static EnvironmentProvider storm() {
        Id id = new Id(EriniumSpaceExample.ID, "storm_radiation");
        return new EnvironmentProvider() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public Environment apply(ServerLevel level, BlockPos pos, Environment current) {
                OptionalDouble activity = current.value(SpaceWeatherService.SOLAR_ACTIVITY);
                if (activity.isEmpty() || !(activity.getAsDouble() > 0) || !current.says(Contribution.RADIATION)) {
                    return current;
                }
                double dose = ExampleConfig.STORM_SIEVERTS_PER_HOUR.get() * activity.getAsDouble()
                        * (1 - shield(level, pos));
                return current.toBuilder().radiation(current.radiation() + dose).build();
            }
        };
    }

    private static double shield(ServerLevel level, BlockPos pos) {
        SpaceService space = SpaceApi.of(level.getServer()).orElse(null);
        if (space == null) {
            return 0;
        }
        Pose at = space.viewpoints().positionOf(level, pos).orElse(null);
        if (at == null) {
            return 0;
        }
        return space.universe().dominantBodyAt(at.position(), space.time())
                .flatMap(BodyEnvironment.KEY::read).map(BodyEnvironment::magneticShield).orElse(0.0);
    }

    /**
     * Une loi d'activité solaire : des sursauts courts et rares, tirés de l'heure de l'univers. Aucune étoile ne
     * l'emploie tant qu'un réglage {@code environment.solar} du moteur ne la nomme pas.
     */
    public static SolarLaw flares() {
        return (star, seconds, seed) -> {
            long window = Math.floorDiv(seconds, 1800);
            Random random = new Random(seed * 31 + star.hashCode() * 0x9E3779B97F4A7C15L + window);
            return random.nextDouble() < 0.1 ? 0.2 + 0.4 * random.nextDouble() : 0;
        };
    }

    public static Id flaresId() {
        return new Id(EriniumSpaceExample.ID, "flares");
    }
}
