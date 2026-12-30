package fr.eriniumgroup.space.example.film;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.api.event.VesselTowEvent;
import fr.eriniumgroup.space.api.meteors.MeteorCrater;
import fr.eriniumgroup.space.api.meteors.MeteorEntityHitEvent;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.meteors.MeteorStep;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import org.joml.Vector3f;

/**
 * Ce que le film « limites » déclare, comme le ferait le mod d'un autre auteur : engins, chute des bateaux et des
 * wagonnets, trajectoire, cratère, météo, sortes de régions, événements et scénario. Seulement pendant ce film.
 */
final class LimitesRules {
    static final Id BUGGY = id("film_buggy");
    static final Id WINCH = id("film_winch");
    static final Id STRAIGHT = id("film_straight");
    static final Id PIERCE = id("film_pierce");
    static final Id GUSTS = id("film_gusts");
    static final Id HOUSE = id("film_house");
    static final Id SAFE = id("film_safe");
    static final Id NATURAL = id("film_natural");
    static final Id FLARE = id("film_flare");
    static final Id STRIKE = id("film_strike");
    static final Id SHOW = id("film_show");

    /** Ce que le mod fait d'un animal que touche une météorite. */
    enum Hit {
        NOTHING, KILL, BURN
    }

    static volatile Hit hit = Hit.NOTHING;
    /** Vrai : le mod laisse l'amarré où il est. */
    static volatile boolean leaveBehind;

    private static final Set<UUID> STRUCK = ConcurrentHashMap.newKeySet();

    private LimitesRules() {
    }

    private static Id id(String path) {
        return new Id(EriniumSpaceExample.ID, path);
    }

    static void register(RegisterSpaceEvent event) {
        event.vesselType(craft(BUGGY, "example/buggy"));
        event.vesselType(craft(WINCH, "example/winch_rope"));
        event.fallingEntities(id("film_falls"),
                entity -> entity instanceof Boat || entity instanceof AbstractMinecart ? 0.04 : 0);
        event.meteorTrajectory(STRAIGHT, moment -> new MeteorStep(
                moment.position().plus(moment.velocity().scale(moment.seconds())), moment.velocity(), moment.mass()));
        event.meteorCrater(PIERCE, impact -> {
            Blueprint.Builder plan = Blueprint.builder(9, 9, 9);
            for (int x = 0; x < 9; x++) {
                for (int y = 0; y < 9; y++) {
                    for (int z = 0; z < 9; z++) {
                        if (Math.sqrt((x - 4) * (x - 4) + (y - 4) * (y - 4) + (z - 4) * (z - 4)) <= 4.3) {
                            plan.block(x, y, z, "minecraft:air");
                        }
                    }
                }
            }
            return Optional.of(new MeteorCrater(plan.build(), impact.block().offset(-4, -4, -4),
                    EnumSet.of(MeteorCrater.Protection.REGIONS)));
        });
        event.levelWeather(new LevelWeather() {
            @Override
            public Id id() {
                return GUSTS;
            }

            /** Des grains : la pluie monte et retombe toutes les quatorze secondes. */
            @Override
            public Conditions at(ServerLevel level, double universeTime, CompoundTag params) {
                double wave = Math.sin(universeTime * 2 * Math.PI / 14);
                return new Conditions((float) (0.55 + 0.45 * wave), 0);
            }
        });
        event.regionType(() -> HOUSE);
        event.regionType(safe());
        event.regionType(natural());
        event.eventType(flare());
        event.eventType(strike());
        event.scenario(new Scenario(SHOW, java.util.List.of(new Scenario.Step(FLARE, 0),
                new Scenario.Step(STRIKE, 1).keepingPlace().keepingData())));

        MinecraftForge.EVENT_BUS.addListener((VesselTowEvent tow) -> {
            if (leaveBehind) {
                tow.setFollows(false);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((MeteorEntityHitEvent met) -> {
            if (hit == Hit.BURN) {
                met.entity().setSecondsOnFire(8);
            } else if (hit == Hit.KILL && met.consumed()) {
                met.entity().hurt(met.level().damageSources().generic(), 100);
            }
        });
    }

    private static VesselType craft(Id id, String definition) {
        return new VesselType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public Optional<Id> definition(fr.eriniumgroup.space.api.vessels.Vessel vessel) {
                return Optional.of(new Id("axion", definition));
            }
        };
    }

    /** Rien n'y blesse, rien n'y casse, hors {@code /kill}. */
    private static RegionType safe() {
        return new RegionType() {
            @Override
            public Id id() {
                return SAFE;
            }

            @Override
            public boolean protects(Region region, Entity entity) {
                return !(entity instanceof Player);
            }

            @Override
            public boolean mayAffect(Region region, Access access) {
                return false;
            }

            @Override
            public boolean mayHarm(Region region, Access access) {
                return access.damage().map(damage -> damage.is(DamageTypeTags.BYPASSES_INVULNERABILITY))
                        .orElse(false);
            }
        };
    }

    /** Même ce que Minecraft fait pousser ou monter tout seul s'arrête à sa limite. */
    private static RegionType natural() {
        return new RegionType() {
            @Override
            public Id id() {
                return NATURAL;
            }

            @Override
            public boolean guardsNaturalChanges() {
                return true;
            }
        };
    }

    // Les événements : une fusée de couleur qui monte, puis une météorite au même endroit.

    static float[] rgb(String color) {
        return switch (color) {
            case "rouge" -> new float[] {1, 0.15f, 0.1f};
            case "bleu" -> new float[] {0.2f, 0.45f, 1};
            default -> new float[] {0.25f, 0.95f, 0.3f};
        };
    }

    private static String block(String color) {
        return switch (color) {
            case "rouge" -> "minecraft:red_concrete";
            case "bleu" -> "minecraft:blue_concrete";
            default -> "minecraft:lime_concrete";
        };
    }

    /** La place fixe d'un événement, d'après le mouvement de son ancrage. */
    static Optional<Vec3d> spot(SpaceEvent event) {
        return event.anchor().map(Anchor::motion).map(motion -> {
            JsonObject params = JsonParser.parseString(motion.params()).getAsJsonObject();
            return new Vec3d(params.get("x").getAsDouble(), params.get("y").getAsDouble(),
                    params.get("z").getAsDouble());
        });
    }

    private static SpaceEventType flare() {
        return new SpaceEventType() {
            @Override
            public Id id() {
                return FLARE;
            }

            @Override
            public double interval() {
                return 0;
            }

            @Override
            public double duration() {
                return 7;
            }

            @Override
            public void onTick(EventContext context, SpaceEvent event) {
                ServerLevel level = context.server().getLevel(Level.OVERWORLD);
                String color = event.data().getString("Color");
                spot(event).ifPresent(at -> {
                    float[] c = rgb(color);
                    level.sendParticles(new DustParticleOptions(new Vector3f(c[0], c[1], c[2]), 3),
                            at.x(), at.y() + 4, at.z(), 120, 0.25, 4, 0.25, 0);
                    level.addFreshEntity(new FireworkRocketEntity(level, at.x(), at.y() + 1, at.z(), rocket(c)));
                });
            }
        };
    }

    private static ItemStack rocket(float[] c) {
        int color = (int) (c[0] * 255) << 16 | (int) (c[1] * 255) << 8 | (int) (c[2] * 255);
        CompoundTag burst = new CompoundTag();
        burst.putByte("Type", (byte) 1);
        burst.putIntArray("Colors", new int[] {color});
        ListTag bursts = new ListTag();
        bursts.add(burst);
        ItemStack rocket = new ItemStack(Items.FIREWORK_ROCKET);
        CompoundTag fireworks = rocket.getOrCreateTagElement("Fireworks");
        fireworks.putByte("Flight", (byte) 1);
        fireworks.put("Explosions", bursts);
        return rocket;
    }

    private static SpaceEventType strike() {
        return new SpaceEventType() {
            @Override
            public Id id() {
                return STRIKE;
            }

            @Override
            public double interval() {
                return 0;
            }

            @Override
            public double duration() {
                return 4;
            }

            @Override
            public void onTick(EventContext context, SpaceEvent event) {
                if (!STRUCK.add(event.id())) {
                    return;
                }
                ServerLevel level = context.server().getLevel(Level.OVERWORLD);
                String color = event.data().getString("Color");
                float[] c = rgb(color);
                spot(event).ifPresent(at -> SpaceApi.require(context.server()).meteors().spawn(level, MeteorSpec
                        .builder(LimitesRules.id("film_marker"), new Vec3d(at.x(), at.y() + 34, at.z()), new Vec3d(0, -22, 0),
                                900, 1.5)
                        .block(block(color))
                        .particle("minecraft:dust " + c[0] + " " + c[1] + " " + c[2] + " 3", 30)
                        .trajectory(STRAIGHT).crater(MeteorSpec.BOWL).seed(3L).build()));
            }
        };
    }
}
