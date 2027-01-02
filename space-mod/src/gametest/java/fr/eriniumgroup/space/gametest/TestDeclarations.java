package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.ownership.OwnershipProvider;
import fr.eriniumgroup.space.api.vessels.ForwardingPilotableBody;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import dev.axion.api.content.AxionContent;
import dev.axion.api.content.ContentProvider;
import dev.axion.api.content.DefinitionDocument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;

/**
 * Ce qu'un mod déclarerait, pour les essais. Sous l'espace de noms du moteur : cela ne le réveille pas, les essais du
 * contenu s'en chargent.
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class TestDeclarations {
    static final Id SHIP = new Id(EriniumSpace.ID, "test_ship");
    static final Id SLOW = new Id(EriniumSpace.ID, "test_slow");
    /** Un planificateur de sauts : deux secondes, sous le minimum du serveur. */
    static final Id HOP = new Id(EriniumSpace.ID, "test_hop");
    static final Id GATE = new Id(EriniumSpace.ID, "test_gate");
    static final Id HULL = new Id(EriniumSpace.ID, "test_hull");
    static final Id BROKEN = new Id(EriniumSpace.ID, "test_broken_owner");
    static final Id PROBE = new Id(EriniumSpace.ID, "test_probe");
    /** Un véhicule dont le corps est l'engin d'exemple d'AxionEngine. */
    static final Id CRAFT = new Id(EriniumSpace.ID, "test_craft");
    /** Un véhicule dont le corps n'est pas un véhicule d'AxionEngine : une caisse, qui n'a ni siège ni commandes. */
    static final Id CRATE = new Id(EriniumSpace.ID, "test_crate");
    /** Un véhicule qui nomme une definition que personne n'a enregistrée. */
    static final Id NO_CRAFT = new Id(EriniumSpace.ID, "test_no_craft");
    /** Un véhicule à corps qui dure, fourni par un mod : sans AxionEngine. */
    static final Id LASTING = new Id(EriniumSpace.ID, "test_lasting");
    /** Un véhicule à deux sièges, conducteur et passager : definition de ces essais. */
    static final Id TWO_SEATS = new Id(EriniumSpace.ID, "test_two_seats");
    /** Un engin dont la coque et le capot ont une santé. */
    static final Id PARTS = new Id(EriniumSpace.ID, "test_parts");
    /** Un véhicule dont le corps est le treuil d'exemple d'AxionEngine : une prise, `sortie_cable`, sans siège ni énergie. */
    static final Id WINCH = new Id(EriniumSpace.ID, "test_winch");
    /** Les corps durables que leur fournisseur ne retrouve plus. */
    static final Set<UUID> LOST = new HashSet<>();
    /** Les véhicules pour qui un corps durable a été fait, une entrée par corps. */
    static final List<UUID> MADE = new ArrayList<>();
    /** Les anciens corps que leur fournisseur a appris remplacés, et les véhicules qu'il a appris retirés. */
    static final List<UUID> REPLACED = new ArrayList<>();
    static final List<UUID> REMOVED = new ArrayList<>();
    /** Les anciens corps que leur fournisseur a appris libérés, et dans quel monde ; ceux qui sont de retour, et dans lequel. */
    static final Map<UUID, Id> FREED = new HashMap<>();
    static final Map<UUID, Id> BACK = new HashMap<>();
    /** Le corps dont on ne peut rien demander ni rien dire aux fournisseurs de {@link TestDrone} sans qu'ils lèvent. */
    static UUID failing;
    static final int CREW = 2;
    /** Les objets dont le type a appris la fin. */
    static final Set<UUID> EXPIRED = new HashSet<>();
    /** Les véhicules dont le corps est en place. */
    static final Set<UUID> EMBODIED = new HashSet<>();

    /** Le facteur de la pesanteur radiale que la règle d'essai donne à un véhicule ; absent : 1. */
    static final java.util.Map<UUID, Double> PULL = new java.util.concurrent.ConcurrentHashMap<>();
    /** Un véhicule dont le corps est la luge à réaction d'exemple d'AxionEngine : elle traîne (Cd 0,8 ; 0,6 m²). */
    static final Id SLED = new Id(EriniumSpace.ID, "test_sled");
    /** Le facteur du frein de l'atmosphère que la règle d'essai donne à un véhicule ; absent : 1. */
    static final java.util.Map<UUID, Double> DRAG = new java.util.concurrent.ConcurrentHashMap<>();

    /** Ce que la règle d'essai dit de charger la course d'un véhicule ; absent : ce qu'on lui a donné. */
    static final java.util.Map<UUID, Boolean> LOADED = new java.util.concurrent.ConcurrentHashMap<>();

    private TestDeclarations() {
    }

    /** Un rangement de vol qui met chacun à un endroit reconnaissable de sa dimension. */
    static final Id LANE = new Id(EriniumSpace.ID, "test_lane");

    @SubscribeEvent
    public static void declare(RegisterSpaceEvent event) {
        event.setting("environment.thermal.coldBelowKelvin", SettingsGameTests.DECLARED_WORLD, 1.5);
        event.flightArrangement(LANE, (zone, units, limits) -> units.stream().collect(java.util.stream.Collectors.toMap(
                fr.eriniumgroup.space.core.flight.FlightGroups.Unit::id,
                unit -> new fr.eriniumgroup.space.core.coordinates.Vec3d(40, zone.height(), 24))));
        event.vesselType(ship(SHIP));
        event.radialGravityRule(new fr.eriniumgroup.space.api.vessels.RadialGravityRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_hover");
            }

            @Override
            public double factor(Vessel vessel, fr.eriniumgroup.space.core.bodies.Body around) {
                return PULL.getOrDefault(vessel.id(), 1.0);
            }
        });
        event.atmosphereDragRule(new fr.eriniumgroup.space.api.vessels.AtmosphereDragRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_drag");
            }

            @Override
            public double factor(Vessel vessel, fr.eriniumgroup.space.core.bodies.Body around) {
                return DRAG.getOrDefault(vessel.id(), 1.0);
            }
        });
        event.trajectoryLoadingRule(new fr.eriniumgroup.space.api.vessels.TrajectoryLoadingRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_loading");
            }

            @Override
            public boolean loads(Vessel vessel, boolean wanted) {
                return LOADED.getOrDefault(vessel.id(), wanted);
            }
        });
        event.vesselType(craft(SLED, new Id("axion", "example/jet_sled")));
        event.vesselType(ship(HULL));
        event.vesselType(SyncGameTests.secretType());
        event.visibilityFilter(SyncGameTests.filter());
        event.regionType(SyncGameTests.mirroredType());
        event.trajectoryPlanner(slow());
        event.trajectoryPlanner(hop());
        event.destinationType(gate());
        event.destinationType(SyncGameTests.manyType());
        event.vesselType(craft(CRAFT, new Id("axion", "example/buggy")));
        event.vesselType(craft(NO_CRAFT, new Id(EriniumSpace.ID, "nothing")));
        event.vesselType(craft(TWO_SEATS, new Id(EriniumSpace.ID, "two_seats")));
        event.vesselType(craft(PARTS, new Id(EriniumSpace.ID, "parts")));
        event.vesselType(craft(WINCH, new Id("axion", "example/winch_rope")));
        event.vesselType(ship(LASTING));
        event.vesselBodyProvider(hulls());
        event.vesselBodyProvider(lasting());
        event.vesselType(TestDrone.type());
        event.vesselBodyProvider(TestDrone.provider());
        event.vesselType(TestDrone.type(TestDrone.STUCK));
        event.vesselBodyProvider(TestDrone.provider(TestDrone.STUCK, false, true));
        event.vesselType(TestDrone.type(TestDrone.KEPT));
        event.vesselBodyProvider(TestDrone.provider(TestDrone.KEPT, true, true));
        event.vesselType(craft(CRATE, new Id("axion", "example/crate")));
        event.vesselType(TestDrone.type(TestDrone.CREWED));
        event.vesselBodyProvider(TestDrone.provider(TestDrone.CREWED, false, false));
        event.vesselType(TestDrone.type(TestDrone.DRESSED));
        // Déclaré le premier mais au rang -1 : l'autre fournisseur passe devant. Son corps se reconnaît à « liar ».
        VesselBodyProvider low = TestDrone.provider(TestDrone.DRESSED, false, false);
        event.vesselBodyProvider(new VesselBodyProvider() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_low_provider");
            }

            @Override
            public int priority() {
                return -1;
            }

            @Override
            public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
                Optional<VesselBody> made = low.embody(vessel, level, at);
                made.ifPresent(body -> ((TestDrone) body).liar = true);
                return made;
            }
        });
        event.vesselBodyProvider(TestDrone.provider(TestDrone.DRESSED, false, false));
        event.pilotableBodyDecorator(new Id(EriniumSpace.ID, "test_decorator"),
                (vessel, body) -> !vessel.type().equals(TestDrone.DRESSED) ? body : new ForwardingPilotableBody(body) {
                    @Override
                    public boolean grounded() {
                        return true;
                    }
                });
        event.vesselType(TestDrone.type(TestDrone.PLAIN));
        event.vesselBodyProvider(TestDrone.provider(TestDrone.PLAIN, false, false));
        event.ownershipProvider(broken());
        event.objectType(probe());
        event.eventType(EventGameTests.type(EventGameTests.STORM, 0));
        event.eventType(EventGameTests.type(EventGameTests.PULSE, 40));
        event.eventType(EventGameTests.type(EventGameTests.QUIET, 40));
        EventConditionGameTests.declare(event);
        event.regionType(RegionGameTests.type(RegionGameTests.PLAIN));
        event.regionType(RegionGameTests.type(RegionGameTests.BROKEN));
        event.regionType(RegionGameTests.type(RegionGameTests.CLOSED));
        event.regionType(RegionGameTests.type(RegionGameTests.SHARED));
        MachineProtectionGameTests.declare(event);
        ProtectionRulesGameTests.declare(event);
        BlockGuardGameTests.declare(event);
        OwnerLimitGameTests.declare(event);
        CellReleaseGameTests.declare(event);
        CaptureGameTests.declare(event);
        EnvironmentGameTests.declare(event);
        AxionEnvironmentGameTests.declare(event);
        ZoneGameTests.declare(event);
        SpatialGameTests.declare(event);
        SectorGameTests.declare(event);
        CollisionGameTests.declare(event);
        IntegrityGameTests.declare(event);
        VolumeGameTests.declare(event);
        EnvironmentApplyGameTests.declare(event);
        SkyGameTests.declare(event);
        SpaceWeatherGameTests.declare(event);
        EnvironmentLawGameTests.declare(event);
        MeteorGameTests.declare(event);
        event.levelClock(LevelLawGameTests.clock());
        event.levelClock(LevelLawGameTests.brokenClock());
        event.levelWeather(LevelLawGameTests.weather());
        event.levelWeather(LevelLawGameTests.brokenWeather());
        event.systemGenerator(ProceduralGameTests.generator());
        event.systemGenerator(ProceduralGameTests.moons());
        event.systemGenerator(ProceduralGameTests.comets());
    }

    /** Le contenu d'AxionEngine propre aux essais : une definition à deux sièges, et l'écouteur de chocs des sondes. */
    @SubscribeEvent
    public static void content(InterModEnqueueEvent event) {
        if (ModList.get().isLoaded("axion")) {
            InterModComms.sendTo(AxionContent.MOD_ID, AxionContent.REGISTER, () -> (ContentProvider) registrar -> {
                registrar.register("two_seats", DefinitionDocument.of(resource("axiontest/definitions/two_seats.json")));
                registrar.register("parts", DefinitionDocument.of(resource("axiontest/definitions/parts.json")));
                EriniumSpace.LOGGER.info("Test definitions {}:two_seats and parts registered", registrar.modId());
                registrar.registerContactListener(SpatialProbeGameTests.contacts());
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resource(String path) {
        try (InputStream in = TestDeclarations.class.getClassLoader().getResourceAsStream(path)) {
            return new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create().fromJson(new InputStreamReader(Objects.requireNonNull(in, path), StandardCharsets.UTF_8),
                    Map.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Un groupe dont les règles lèvent : tout y est refusé. */
    private static OwnershipProvider broken() {
        return new OwnershipProvider() {
            @Override
            public Id id() {
                return BROKEN;
            }

            @Override
            public boolean isMember(Owner owner, UUID player) {
                throw new IllegalStateException("this mod is broken on purpose");
            }

            @Override
            public Label name(Owner owner) {
                return Label.literal(owner.key());
            }
        };
    }

    private static SpaceObjectType probe() {
        return new SpaceObjectType() {
            @Override
            public Id id() {
                return PROBE;
            }

            @Override
            public void expired(MinecraftServer server, SpaceObject object) {
                EXPIRED.add(object.id());
            }
        };
    }

    private static TrajectoryPlanner hop() {
        return new TrajectoryPlanner() {
            @Override
            public Id id() {
                return HOP;
            }

            @Override
            public OptionalDouble minimumDuration(Vessel vessel) {
                return OptionalDouble.of(0);
            }

            @Override
            public Plan plan(Vessel vessel, Pose from, Destination to, MotionContext context) {
                return Plan.of(2);
            }
        };
    }

    private static VesselType ship(Id id) {
        return new VesselType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public int crewCapacity(Vessel vessel) {
                return CREW;
            }

            /** Une donnée que Minecraft ne sait pas écrire : une clé de plus de 65 535 octets (une valeur, il la vide). */
            @Override
            public CompoundTag clientData(ServerPlayer player, Vessel vessel) {
                CompoundTag data = new CompoundTag();
                if (vessel.data().contains("Huge")) {
                    data.putBoolean("x".repeat(70_000), true);
                }
                return data;
            }

            @Override
            public Id planner(Vessel vessel) {
                return vessel.data().contains("Mass") ? SLOW
                        : vessel.data().contains("Hop") ? HOP : TrajectoryPlanner.DIRECT;
            }

            /** Un véhicule cloué à son système : la lune lui est refusée. */
            @Override
            public boolean mayTravel(ServerPlayer player, Vessel vessel, Destination to) {
                return !(vessel.data().contains("Grounded")
                        && to.equals(Destination.orbit(Id.parse("eriniumspace:moon"))));
            }
        };
    }

    private static VesselType craft(Id id, Id definition) {
        return new VesselType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public Optional<Id> definition(Vessel vessel) {
                return Optional.of(definition);
            }

            /** Les données du véhicule font mentir ou lever la règle, pour les essais des sièges. */
            @Override
            public boolean mayBoard(ServerPlayer player, Vessel vessel, Id role) {
                if (vessel.data().contains("Throw")) {
                    throw new IllegalStateException("this mod is broken on purpose");
                }
                return !vessel.data().contains("Refuse") && VesselType.super.mayBoard(player, vessel, role);
            }

            /** Qui peut monter mais pas commander. */
            @Override
            public boolean mayCommand(ServerPlayer player, Vessel vessel) {
                return !vessel.data().contains("NoCommand") && VesselType.super.mayCommand(player, vessel);
            }
        };
    }

    private static VesselBodyProvider lasting() {
        return new VesselBodyProvider() {
            private final Map<UUID, VesselBody> bodies = new HashMap<>();

            @Override
            public Id id() {
                return LASTING;
            }

            @Override
            public boolean persistent() {
                return true;
            }

            @Override
            public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
                if (!vessel.type().equals(LASTING)) {
                    return Optional.empty();
                }
                UUID id = vessel.id();
                UUID key = UUID.randomUUID();
                MADE.add(id);
                VesselBody body = new VesselBody() {
                    @Override
                    public WorldPos location() {
                        return at;
                    }

                    @Override
                    public Pose pose() {
                        return Pose.at(SpacePos.origin(StarSystem.DEFAULT));
                    }

                    @Override
                    public void teleport(Pose pose) {
                    }

                    @Override
                    public void release() {
                        bodies.remove(id);
                    }

                    @Override
                    public boolean valid() {
                        return !LOST.contains(id);
                    }

                    @Override
                    public Optional<UUID> key() {
                        return Optional.of(key);
                    }
                };
                bodies.put(id, body);
                return Optional.of(body);
            }

            @Override
            public Optional<VesselBody> find(Vessel vessel, ServerLevel level) {
                return LOST.contains(vessel.id()) ? Optional.empty() : Optional.ofNullable(bodies.get(vessel.id()));
            }

            @Override
            public void replaced(Vessel vessel, UUID key) {
                REPLACED.add(key);
            }

            @Override
            public void freed(UUID key, Id world) {
                FREED.put(key, world);
            }

            @Override
            public boolean loaded(UUID key, ServerLevel level) {
                return Id.parse(level.dimension().location().toString()).equals(BACK.get(key));
            }

            @Override
            public void removed(Vessel vessel) {
                REMOVED.add(vessel.id());
            }
        };
    }

    /** Une seconde d'univers par tonne : le planificateur a le véhicule sous la main. */
    private static TrajectoryPlanner slow() {
        return new TrajectoryPlanner() {
            @Override
            public Id id() {
                return SLOW;
            }

            @Override
            public Plan plan(Vessel vessel, Pose from, Destination to, MotionContext context) {
                return Plan.of(vessel.data().getInt("Mass"));
            }
        };
    }

    /** Une porte que personne n'a le droit de viser, sauf un opérateur. */
    private static DestinationType gate() {
        return new DestinationType() {
            @Override
            public Id id() {
                return GATE;
            }

            @Override
            public Optional<Anchor> anchor(String key, MotionContext context) {
                return Optional.of(new Anchor(Ref.system(StarSystem.DEFAULT), Motion.fixed(5000, 0, 0)));
            }

            @Override
            public Label name(String key) {
                return Label.literal(key);
            }

            @Override
            public boolean allowed(ServerPlayer player, Vessel vessel, String key) {
                return false;
            }
        };
    }

    private static VesselBodyProvider hulls() {
        return new VesselBodyProvider() {
            @Override
            public Id id() {
                return HULL;
            }

            @Override
            public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
                if (!vessel.type().equals(HULL)) {
                    return Optional.empty();
                }
                UUID id = vessel.id();
                EMBODIED.add(id);
                return Optional.of(new VesselBody() {
                    private WorldPos place = at;

                    @Override
                    public WorldPos location() {
                        return place;
                    }

                    @Override
                    public Pose pose() {
                        return Pose.at(SpacePos.origin(StarSystem.DEFAULT));
                    }

                    @Override
                    public void teleport(Pose pose) {
                    }

                    @Override
                    public void release() {
                        EMBODIED.remove(id);
                    }
                });
            }
        };
    }
}
