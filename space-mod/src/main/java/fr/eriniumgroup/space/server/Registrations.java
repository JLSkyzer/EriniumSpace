package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.environment.Hazard;
import fr.eriniumgroup.space.api.settings.BodySettings;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import fr.eriniumgroup.space.config.SettingOverrides;
import fr.eriniumgroup.space.api.vessels.AtmosphereDragRule;
import fr.eriniumgroup.space.api.vessels.RadialGravityRule;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.VisibilityFilter;
import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.api.layouts.FlightArrangement;
import fr.eriniumgroup.space.api.vessels.PilotableBodyDecorator;
import fr.eriniumgroup.space.api.bodies.LowOrbits;
import fr.eriniumgroup.space.api.clock.ClockPolicy;
import fr.eriniumgroup.space.api.damage.DamageRule;
import fr.eriniumgroup.space.api.damage.DestructionRule;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.api.environment.AirtightRule;
import fr.eriniumgroup.space.api.bodies.AtmosphereEntry;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.environment.EnvironmentProtection;
import fr.eriniumgroup.space.api.environment.EnvironmentProvider;
import fr.eriniumgroup.space.api.environment.EnvironmentRule;
import fr.eriniumgroup.space.api.generation.SystemGenerator;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.api.ownership.OwnershipProvider;
import fr.eriniumgroup.space.api.regions.MachineOwners;
import fr.eriniumgroup.space.api.regions.OverlapRule;
import fr.eriniumgroup.space.api.surfaces.SurfaceProvider;
import fr.eriniumgroup.space.api.regions.RegionType;
import com.google.gson.JsonElement;
import fr.eriniumgroup.space.api.spaceevents.EventCondition;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.sectors.SectorFiller;
import fr.eriniumgroup.space.api.spatial.CollisionRule;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.api.storage.StorageBackendFactory;
import fr.eriniumgroup.space.api.storage.TableMigration;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryLoadingRule;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.VesselAttachmentType;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.regions.CellSpace;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.environment.AltitudeLaw;
import fr.eriniumgroup.space.core.environment.AltitudeLawType;
import fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws;
import fr.eriniumgroup.space.core.environment.BuiltinSkyVisibility;
import fr.eriniumgroup.space.core.environment.SkyVisibility;
import fr.eriniumgroup.space.core.environment.SkyVisibilityType;
import fr.eriniumgroup.space.core.environment.SolarLaw;
import fr.eriniumgroup.space.server.environment.BodyLayer;
import fr.eriniumgroup.space.server.environment.RegionLayer;
import fr.eriniumgroup.space.server.environment.SolarLayer;
import fr.eriniumgroup.space.core.weather.BuiltinSolarLaws;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.api.bodies.AxialTilts;
import fr.eriniumgroup.space.api.bodies.Dominances;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.DominanceRule;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.registration.Registry;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import fr.eriniumgroup.space.core.spatialindex.FrameIndex;
import fr.eriniumgroup.space.core.spatialindex.LinearIndex;
import fr.eriniumgroup.space.core.universe.BodyLayers;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import fr.eriniumgroup.space.server.environment.ZoneLayer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModLoadingContext;

/**
 * Ce que les mods ont déclaré, et ce que le moteur fournit lui-même. Rempli une fois au chargement, lu ensuite de
 * partout.
 */
public final class Registrations extends RegisterSpaceEvent {
    private static final Id FILES = new Id(EriniumSpace.ID, "files");
    private static final Id ELAPSED = new Id(EriniumSpace.ID, "elapsed");
    private static final Id PAUSED = new Id(EriniumSpace.ID, "paused");

    final Registry<StarSystem> systems = new Registry<>("star system");
    final Registry<Body> bodies = new Registry<>("body");
    final Registry<MotionType> motionTypes = new Registry<>("motion type");
    final Registry<ComponentKey<?>> components = new Registry<>("component");
    final Registry<FlightZone> flightZones = new Registry<>("flight zone");
    final Registry<CellSpace> cellSpaces = new Registry<>("parcel space");
    final Registry<FlightArrangement> flightArrangements = new Registry<>("flight arrangement");
    final Registry<PilotableBodyDecorator> bodyDecorators = new Registry<>("pilotable body decorator");
    final Registry<VesselType> vesselTypes = new Registry<>("vessel type");
    final Registry<DestinationType> destinationTypes = new Registry<>("destination type");
    final Registry<TrajectoryPlanner> planners = new Registry<>("trajectory planner");
    final Registry<VesselAttachmentType> attachments = new Registry<>("vessel attachment");
    final Registry<VisibilityFilter> visibilityFilters = new Registry<>("visibility filter");
    final Registry<LevelClock> levelClocks = new Registry<>("level clock");
    final Registry<LevelWeather> levelWeathers = new Registry<>("level weather");
    final Registry<VesselBodyProvider> bodyProviders = new Registry<>("vessel body provider");
    final Registry<SpaceObjectType> objectTypes = new Registry<>("object type");
    final Registry<RegionType> regionTypes = new Registry<>("region type");
    final Registry<MachineOwners> machineOwners = new Registry<>("machine owner resolver");
    final Registry<OverlapRule> overlapRules = new Registry<>("region overlap rule");
    final Registry<OwnerLimit> ownerLimits = new Registry<>("owner limit");
    final Registry<SpaceEventType> eventTypes = new Registry<>("event type");
    final Registry<Scenario> scenarios = new Registry<>("scenario");
    final Registry<Function<JsonElement, EventCondition>> eventConditions = new Registry<>("event condition");
    final Registry<OwnershipProvider> ownershipProviders = new Registry<>("ownership provider");
    final Registry<ClockPolicy> clockPolicies = new Registry<>("clock policy");
    final Registry<StorageBackendFactory> storageBackends = new Registry<>("storage backend");
    final Registry<TableMigration> migrations = new Registry<>("table migration");
    final Registry<SystemGenerator> systemGenerators = new Registry<>("system generator");
    final Registry<SurfaceProvider> surfaceProviders = new Registry<>("surface provider");
    final Registry<DominanceRule> dominanceRules = new Registry<>("dominance rule");
    final Registry<EnvironmentProvider> environmentProviders = new Registry<>("environment provider");
    final Registry<AltitudeLawType> altitudeLaws = new Registry<>("altitude law");
    final Registry<SkyVisibilityType> skyLaws = new Registry<>("sky visibility law");
    final Registry<ZoneType> zoneTypes = new Registry<>("zone type");
    final Registry<ZoneShape.Factory> zoneShapes = new Registry<>("zone shape");
    final Registry<AirtightRule> airtightRules = new Registry<>("airtight rule");
    final Registry<EnvironmentRule> environmentRules = new Registry<>("environment rule");
    final Registry<EnvironmentProtection> environmentProtections = new Registry<>("environment protection");
    final Registry<Id> breathableGases = new Registry<>("breathable gas");
    final Registry<fr.eriniumgroup.space.api.environment.TemperatureLaw> temperatureLaws =
            new Registry<>("temperature law");
    final Registry<fr.eriniumgroup.space.api.environment.SunlightLaw> sunlightLaws = new Registry<>("sunlight law");
    final Registry<fr.eriniumgroup.space.api.environment.StarlightLaw> starlightLaws = new Registry<>("starlight law");
    final Registry<fr.eriniumgroup.space.api.environment.LeakLaw> leakLaws = new Registry<>("leak law");
    final Registry<fr.eriniumgroup.space.api.environment.RefillRule> refillRules = new Registry<>("refill rule");
    final Registry<DeclaredHazard> hazards = new Registry<>("hazard");
    final Registry<java.util.function.ToDoubleFunction<net.minecraft.world.entity.Entity>> fallingEntities =
            new Registry<>("falling entities");
    private final java.util.Set<Object> failedPulls = java.util.concurrent.ConcurrentHashMap.newKeySet();
    final Registry<java.util.function.Predicate<net.minecraft.world.entity.LivingEntity>> exposedEntities =
            new Registry<>("exposed entities");

    /** Un danger d'un mod et son intensité. */
    record DeclaredHazard(Hazard hazard, fr.eriniumgroup.space.api.environment.HazardSource source) {
        DeclaredHazard {
            Objects.requireNonNull(source, "source");
        }
    }

    /** Le quota propre d'un espace de noms : ses météorites et ses événements ne prennent pas sur ceux des autres. */
    final Map<String, Integer> meteorQuotas = new LinkedHashMap<>();
    final Map<String, Integer> eventQuotas = new LinkedHashMap<>();
    final Registry<fr.eriniumgroup.space.api.environment.BreathRule> breathRules = new Registry<>("breath rule");
    final Registry<RadialGravityRule> radialGravityRules = new Registry<>("radial gravity rule");
    final Registry<AtmosphereDragRule> atmosphereDragRules = new Registry<>("atmosphere drag rule");
    final Registry<TrajectoryLoadingRule> trajectoryLoadingRules = new Registry<>("trajectory loading rule");
    final Registry<SolarLaw> solarLaws = new Registry<>("solar law");
    final Registry<fr.eriniumgroup.space.api.meteors.MeteorTrajectory> meteorTrajectories =
            new Registry<>("meteor trajectory");
    final Registry<fr.eriniumgroup.space.api.meteors.MeteorCraterLaw> meteorCraters = new Registry<>("meteor crater law");
    final Registry<PhysicalProfileRule> physicalProfiles = new Registry<>("physical profile rule");
    final Registry<SpatialIndexFactory> spatialIndexes = new Registry<>("spatial index");
    final Registry<SectorFiller> sectorFillers = new Registry<>("sector filler");
    final Registry<CollisionRule> collisionRules = new Registry<>("collision rule");
    final Registry<DamageRule> damageRules = new Registry<>("damage rule");
    final Registry<DestructionRule> destructionRules = new Registry<>("destruction rule");

    /** Ce que lève un code de mod interrogé sans cesse, dit une fois par minute. */
    final RepeatedFailures failures = new RepeatedFailures();
    private final Motions motions = new Motions();

    public Registrations() {
        clockPolicies.add(ELAPSED, policy(ELAPSED, SpaceSimulation.CatchUp.ELAPSED), EriniumSpace.ID);
        clockPolicies.add(PAUSED, policy(PAUSED, SpaceSimulation.CatchUp.NONE), EriniumSpace.ID);
        // Les fichiers sont ouverts par le moteur lui-même : la place est prise pour qu'aucun mod ne la prenne.
        storageBackends.add(FILES, (server, directory) -> {
            throw new IllegalStateException("the files backend is opened by the engine");
        }, EriniumSpace.ID);
        motions.onFailure((type, error) -> {
            if (failures.toSay("rule " + type)) {
                EriniumSpace.LOGGER.error("Motion or dominance rule {} failed (said once a minute, whatever the number of "
                        + "things)", type, error);
            }
        });
        engineTypes();
        BuiltinLaws.clocks().forEach(clock -> levelClocks.add(clock.id(), clock, EriniumSpace.ID));
        BuiltinLaws.weathers().forEach(weather -> levelWeathers.add(weather.id(), weather, EriniumSpace.ID));
        solarLaws.add(BuiltinSolarLaws.FIXED, BuiltinSolarLaws.fixed(star -> SolarChoices.of(star).activity()),
                EriniumSpace.ID);
        solarLaws.add(BuiltinSolarLaws.SEEDED_CYCLE,
                BuiltinSolarLaws.seededCycle(star -> SolarChoices.of(star).periodSeconds()), EriniumSpace.ID);
        surfaceProviders.add(TemplateProvider.ID, new TemplateProvider(), EriniumSpace.ID);
        // Déclarés par le moteur, ils ne le réveillent pas.
        zoneShapes.add(ZoneShapes.BOX, ZoneShapes.boxes(), EriniumSpace.ID);
        zoneShapes.add(ZoneShapes.SPHERE, ZoneShapes.spheres(), EriniumSpace.ID);
        zoneShapes.add(ZoneShapes.CELLS, ZoneShapes.cellSets(), EriniumSpace.ID);
        zoneTypes.add(EnvironmentOverride.TYPE, new EnvironmentOverrideType(), EriniumSpace.ID);
        components.add(BodyEnvironment.KEY.id(), BodyEnvironment.KEY, EriniumSpace.ID);
        components.add(AtmosphereEntry.KEY.id(), AtmosphereEntry.KEY, EriniumSpace.ID);
        components.add(LowOrbits.KEY.id(), LowOrbits.KEY, EriniumSpace.ID);
        components.add(AxialTilts.KEY.id(), AxialTilts.KEY, EriniumSpace.ID);
        components.add(Dominances.KEY.id(), Dominances.KEY, EriniumSpace.ID);
        components.add(BodySettings.KEY.id(), BodySettings.KEY, EriniumSpace.ID);
        altitudeLaws.add(BuiltinAltitudeLaws.EXPONENTIAL_FADE, exponentialFade(), EriniumSpace.ID);
        skyLaws.add(BuiltinSkyVisibility.DAYLIGHT, daylight(), EriniumSpace.ID);
        spatialIndexes.add(FrameIndex.FACTORY.id(), FrameIndex.FACTORY, EriniumSpace.ID);
        spatialIndexes.add(LinearIndex.FACTORY.id(), LinearIndex.FACTORY, EriniumSpace.ID);
    }

    private static SkyVisibilityType daylight() {
        return new SkyVisibilityType() {
            @Override
            public Id id() {
                return BuiltinSkyVisibility.DAYLIGHT;
            }

            @Override
            public SkyVisibility create(String paramsJson) {
                return BuiltinSkyVisibility.of(new LawRef(id(), paramsJson)).orElseThrow();
            }
        };
    }

    private static AltitudeLawType exponentialFade() {
        return new AltitudeLawType() {
            @Override
            public Id id() {
                return BuiltinAltitudeLaws.EXPONENTIAL_FADE;
            }

            @Override
            public AltitudeLaw create(String paramsJson) {
                return BuiltinAltitudeLaws.of(new LawRef(id(), paramsJson)).orElseThrow();
            }
        };
    }

    /** Ce que le moteur fournit sous les mêmes formes que les mods. */
    private void engineTypes() {
        EngineTypes.destinations().forEach(type -> destinationTypes.add(type.id(), type, EriniumSpace.ID));
        TrajectoryPlanner direct = EngineTypes.direct();
        planners.add(direct.id(), direct, EriniumSpace.ID);
        OwnershipImpl.builtIn().forEach(provider -> ownershipProviders.add(provider.id(), provider, EriniumSpace.ID));
    }

    private static ClockPolicy policy(Id id, SpaceSimulation.CatchUp rule) {
        return new ClockPolicy() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public double catchUp(double stoppedRealSeconds, double rate) {
                return rule.seconds(stoppedRealSeconds, rate);
            }
        };
    }

    static boolean isFiles(Id backend) {
        return FILES.equals(backend);
    }

    // Forge 1.20.1 n'a pas d'autre moyen de savoir quel mod écoute en ce moment.
    @SuppressWarnings("removal")
    private static String mod() {
        return ModLoadingContext.get().getActiveNamespace();
    }

    /** Un type de lieu déclaré, pour le client qui place ce qu'il voit. */
    public Optional<DestinationType> destinationType(Id id) {
        return destinationTypes.get(id);
    }

    /** La sorte de forme de zone, pour que le client relise celles qu'il reçoit. */
    public Optional<ZoneShape.Factory> zoneShape(Id id) {
        return zoneShapes.get(id);
    }

    public Optional<TrajectoryPlanner> planner(Id id) {
        return planners.get(id);
    }

    /** Les lois de mouvement, celles du moteur et des mods. */
    public Motions motions() {
        return motions;
    }

    /** Vrai si un mod a déclaré quoi que ce soit. */
    public boolean any() {
        return registries().stream().anyMatch(registry -> registry.declaredByOtherThan(EriniumSpace.ID));
    }

    private List<Registry<?>> registries() {
        return new ArrayList<>(List.of(systems, bodies, motionTypes, components, vesselTypes, destinationTypes,
                planners, attachments, visibilityFilters, levelClocks, levelWeathers, bodyProviders, objectTypes,
                regionTypes, machineOwners, overlapRules, ownerLimits, eventTypes, scenarios, eventConditions, ownershipProviders, clockPolicies, storageBackends, migrations,
                systemGenerators, surfaceProviders, environmentProviders, altitudeLaws, skyLaws, zoneTypes, zoneShapes,
                airtightRules, environmentRules, environmentProtections, hazards, exposedEntities, fallingEntities, breathableGases, breathRules, temperatureLaws, sunlightLaws,
                starlightLaws, leakLaws, solarLaws, meteorTrajectories,
                meteorCraters, radialGravityRules, atmosphereDragRules, trajectoryLoadingRules, flightZones, cellSpaces, flightArrangements, bodyDecorators,
                dominanceRules, physicalProfiles, spatialIndexes, sectorFillers, collisionRules, damageRules,
                destructionRules));
    }

    /** Les couches de départ : ce que le code déclare. */
    public BodyLayers layers() {
        BodyLayers layers = new BodyLayers();
        systems.all().forEach(system -> layers.systems().declare(system.id(), system));
        bodies.all().forEach(body -> layers.bodies().declare(body.id(), body));
        layers.dominance(dominanceRules.all());
        return layers;
    }

    /** Un chargeur qui connaît les composants des mods. */
    public DefinitionLoader loader() {
        Function<Id, Optional<DefinitionLoader.ComponentRule>> rules = id -> components.get(id)
                .map(key -> new DefinitionLoader.ComponentRule(key.version(),
                        (json, from) -> key.upgrader().upgrade(json, from), key::decode));
        return new DefinitionLoader(motions, rules);
    }

    @Override
    public void system(StarSystem system) {
        add(systems, system.id(), system);
    }

    @Override
    public void body(Body body) {
        add(bodies, body.id(), body);
    }

    @Override
    public void scenario(Scenario scenario) {
        add(scenarios, scenario.id(), scenario);
    }

    @Override
    public void eventCondition(Id id, Function<JsonElement, EventCondition> reader) {
        add(eventConditions, id, reader);
    }

    @Override
    public void zoneType(ZoneType type) {
        add(zoneTypes, type.id(), type);
    }

    @Override
    public void zoneShape(ZoneShape.Factory factory) {
        add(zoneShapes, factory.type(), factory);
    }

    @Override
    public void environmentProvider(EnvironmentProvider provider) {
        Id id = provider.id();
        if (BodyLayer.ID.equals(id) || SolarLayer.ID.equals(id) || RegionLayer.ID.equals(id)
                || ZoneLayer.ID.equals(id)) {
            throw new IllegalStateException("environment provider " + id + " is a layer of the engine");
        }
        add(environmentProviders, id, provider);
    }

    @Override
    public void breathRule(fr.eriniumgroup.space.api.environment.BreathRule rule) {
        add(breathRules, rule.id(), rule);
    }

    @Override
    public void temperatureLaw(Id id, fr.eriniumgroup.space.api.environment.TemperatureLaw law) {
        add(temperatureLaws, id, law);
    }

    @Override
    public void sunlightLaw(Id id, fr.eriniumgroup.space.api.environment.SunlightLaw law) {
        add(sunlightLaws, id, law);
    }

    @Override
    public void starlightLaw(Id id, fr.eriniumgroup.space.api.environment.StarlightLaw law) {
        add(starlightLaws, id, law);
    }

    @Override
    public void leakLaw(Id id, fr.eriniumgroup.space.api.environment.LeakLaw law) {
        add(leakLaws, id, law);
    }

    @Override
    public void refillRule(Id id, fr.eriniumgroup.space.api.environment.RefillRule rule) {
        add(refillRules, id, rule);
    }

    @Override
    public void hazard(fr.eriniumgroup.space.api.environment.Hazard hazard,
            fr.eriniumgroup.space.api.environment.HazardSource source) {
        Objects.requireNonNull(hazard, "hazard");
        if (List.of(Hazard.RADIATION, Hazard.COLD, Hazard.HEAT, Hazard.VACUUM).contains(hazard)) {
            throw new IllegalArgumentException("the engine reads " + hazard.id() + " itself");
        }
        add(hazards, hazard.id(), new DeclaredHazard(hazard, source));
    }

    @Override
    public void exposedEntities(Id id, java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> exposed) {
        add(exposedEntities, id, exposed);
    }

    @Override
    public void fallingEntities(Id id, java.util.function.ToDoubleFunction<net.minecraft.world.entity.Entity> pull) {
        add(fallingEntities, id, pull);
    }

    /**
     * {@return la traction qu'un mod dit que Minecraft exerce sur cette entité, 0 si aucun} La première désignation qui
     * répond ; une qui lève ne compte pas.
     */
    public double pull(net.minecraft.world.entity.Entity entity) {
        for (java.util.function.ToDoubleFunction<net.minecraft.world.entity.Entity> designation : fallingEntities.all()) {
            try {
                double pull = designation.applyAsDouble(entity);
                if (pull > 0 && pull != Double.POSITIVE_INFINITY) {
                    return pull;
                }
            } catch (RuntimeException | LinkageError error) {
                if (failedPulls.add(entity.getType())) {
                    fr.eriniumgroup.space.EriniumSpace.LOGGER.error("A falling entity designation failed for {}",
                            entity.getType(), error);
                }
            }
        }
        return 0;
    }

    /** Vrai pendant les déclarations d'un {@link #replacing}. */
    private boolean replacing;
    private boolean keptAwake;

    @Override
    public void replacing(Runnable declarations) {
        boolean before = replacing;
        replacing = true;
        try {
            declarations.run();
        } finally {
            replacing = before;
        }
    }

    @Override
    public void keepAwake() {
        keptAwake = true;
    }

    /** Vrai si un mod demande que le moteur reste éveillé sans rien déclarer. */
    public boolean keptAwake() {
        return keptAwake;
    }

    private <T> boolean add(Registry<T> registry, Id id, T value) {
        String owner = mod();
        if (replacing) {
            registry.get(id).ifPresent(before -> EriniumSpace.LOGGER.info("{} replaces the declaration of {}", owner, id));
        }
        return registry.add(id, value, owner, replacing);
    }

    @Override
    public void meteorQuota(String namespace, int max) {
        quota(meteorQuotas, namespace, max);
    }

    @Override
    public void eventQuota(String namespace, int max) {
        quota(eventQuotas, namespace, max);
    }

    private static void quota(Map<String, Integer> quotas, String namespace, int max) {
        if (!ResourceLocation.isValidNamespace(namespace) || max < 0) {
            throw new IllegalArgumentException("a quota is a namespace and a number from 0: " + namespace + " " + max);
        }
        quotas.put(namespace, max);
    }

    @Override
    public void setting(String path, Object value) {
        SettingOverrides.set(true, path, null, value);
    }

    @Override
    public void setting(String path, Id dimension, Object value) {
        SettingOverrides.set(true, path, Objects.requireNonNull(dimension, "dimension"), value);
    }

    @Override
    public void solarLaw(Id id, SolarLaw law) {
        add(solarLaws, id, law);
    }

    @Override
    public void meteorTrajectory(Id id, fr.eriniumgroup.space.api.meteors.MeteorTrajectory law) {
        add(meteorTrajectories, id, law);
    }

    @Override
    public void meteorCrater(Id id, fr.eriniumgroup.space.api.meteors.MeteorCraterLaw law) {
        add(meteorCraters, id, law);
    }

    @Override
    public void airtightRule(AirtightRule rule) {
        add(airtightRules, rule.id(), rule);
    }

    @Override
    public void environmentRule(EnvironmentRule rule) {
        add(environmentRules, rule.id(), rule);
    }

    @Override
    public void radialGravityRule(RadialGravityRule rule) {
        add(radialGravityRules, rule.id(), rule);
    }

    @Override
    public void atmosphereDragRule(AtmosphereDragRule rule) {
        add(atmosphereDragRules, rule.id(), rule);
    }

    @Override
    public void trajectoryLoadingRule(TrajectoryLoadingRule rule) {
        add(trajectoryLoadingRules, rule.id(), rule);
    }

    @Override
    public void environmentProtection(EnvironmentProtection protection) {
        add(environmentProtections, protection.id(), protection);
    }

    @Override
    public void breathableGas(Id gas) {
        // Deux mods peuvent dire le même gaz.
        if (breathableGases.get(gas).isEmpty()) {
            add(breathableGases, gas, gas);
        }
    }

    @Override
    public void altitudeLaw(AltitudeLawType law) {
        add(altitudeLaws, law.id(), law);
    }

    @Override
    public void skyVisibility(SkyVisibilityType law) {
        add(skyLaws, law.id(), law);
    }

    @Override
    public void motionType(MotionType type) {
        if (!add(motionTypes, type.id(), type)) {
            return;
        }
        if (replacing) {
            motions.replace(type);
        } else {
            motions.register(type);
        }
    }

    @Override
    public void flightZone(Id name, FlightZone zone) {
        if (add(flightZones, name, zone)) {
            Definitions.flightZones.declare(name, zone);
        }
    }

    @Override
    public void cellSpace(Id name, CellSpace space) {
        if (add(cellSpaces, name, space)) {
            Definitions.spaces.declare(name, space);
        }
    }

    @Override
    public void flightArrangement(Id id, FlightArrangement arrangement) {
        add(flightArrangements, id, arrangement);
    }

    @Override
    public void pilotableBodyDecorator(Id id, PilotableBodyDecorator decorator) {
        add(bodyDecorators, id, decorator);
    }

    @Override
    public void component(ComponentKey<?> key) {
        add(components, key.id(), key);
    }

    @Override
    public void vesselType(VesselType type) {
        add(vesselTypes, type.id(), type);
    }

    @Override
    public void destinationType(DestinationType type) {
        add(destinationTypes, type.id(), type);
    }

    @Override
    public void trajectoryPlanner(TrajectoryPlanner planner) {
        add(planners, planner.id(), planner);
    }

    @Override
    public void vesselAttachment(VesselAttachmentType type) {
        add(attachments, type.id(), type);
    }

    @Override
    public void visibilityFilter(VisibilityFilter filter) {
        add(visibilityFilters, filter.id(), filter);
    }

    @Override
    public void levelClock(LevelClock clock) {
        add(levelClocks, clock.id(), clock);
    }

    @Override
    public void levelWeather(LevelWeather weather) {
        add(levelWeathers, weather.id(), weather);
    }

    @Override
    public void vesselBodyProvider(VesselBodyProvider provider) {
        add(bodyProviders, provider.id(), provider);
    }

    @Override
    public void objectType(SpaceObjectType type) {
        add(objectTypes, type.id(), type);
    }

    @Override
    public void regionType(RegionType type) {
        add(regionTypes, type.id(), type);
    }

    @Override
    public void machineOwner(MachineOwners resolver) {
        add(machineOwners, resolver.id(), resolver);
    }

    @Override
    public void ownerLimit(Id id, OwnerLimit rule) {
        add(ownerLimits, id, rule);
    }

    @Override
    public void overlapRule(OverlapRule rule) {
        add(overlapRules, rule.id(), rule);
    }

    @Override
    public void eventType(SpaceEventType type) {
        add(eventTypes, type.id(), type);
    }

    @Override
    public void ownershipProvider(OwnershipProvider provider) {
        add(ownershipProviders, provider.id(), provider);
    }

    @Override
    public void clockPolicy(ClockPolicy policy) {
        add(clockPolicies, policy.id(), policy);
    }

    @Override
    public void storageBackend(Id id, StorageBackendFactory factory) {
        if (isFiles(id)) {
            throw new IllegalStateException("the files backend is the engine's own: name another in storage.backend");
        }
        add(storageBackends, id, factory);
    }

    @Override
    public void systemGenerator(SystemGenerator generator) {
        add(systemGenerators, generator.id(), generator);
    }

    @Override
    public void dominanceRule(DominanceRule rule) {
        add(dominanceRules, rule.id(), rule);
    }

    @Override
    public void physicalProfile(PhysicalProfileRule rule) {
        add(physicalProfiles, rule.id(), rule);
    }

    @Override
    public void collisionRule(CollisionRule rule) {
        add(collisionRules, rule.id(), rule);
    }

    @Override
    public void damageRule(DamageRule rule) {
        add(damageRules, rule.id(), rule);
    }

    @Override
    public void destructionRule(DestructionRule rule) {
        add(destructionRules, rule.id(), rule);
    }

    @Override
    public void spatialIndex(SpatialIndexFactory factory) {
        add(spatialIndexes, factory.id(), factory);
    }

    @Override
    public void sectorFiller(SectorFiller filler) {
        add(sectorFillers, filler.id(), filler);
    }

    /** {@return les règles de domination des mods} Le client s'en sert comme le serveur. */
    public java.util.Collection<DominanceRule> allDominanceRules() {
        return dominanceRules.all();
    }

    @Override
    public void surfaceProvider(SurfaceProvider provider) {
        add(surfaceProviders, provider.id(), provider);
    }

    @Override
    public void tableMigration(TableMigration migration) {
        add(migrations, migration.table(), migration);
    }

    /** {@return la loi d'altitude déclarée sous cet identifiant} Le client s'en sert comme le serveur. */
    public java.util.Optional<AltitudeLawType> findAltitudeLaw(Id id) {
        return altitudeLaws.get(id);
    }

    /** {@return la loi de visibilité du ciel déclarée sous cet identifiant} Seul le client s'en sert. */
    public java.util.Optional<SkyVisibilityType> findSkyLaw(Id id) {
        return skyLaws.get(id);
    }
}
