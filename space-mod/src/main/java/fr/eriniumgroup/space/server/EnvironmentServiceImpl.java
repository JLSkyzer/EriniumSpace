package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.environment.RefillRule;
import java.util.function.Predicate;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.config.SettingOverrides;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.LeakLaw;
import fr.eriniumgroup.space.api.environment.EnvironmentService;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.EnvironmentChain;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.environment.EnvironmentLayer;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.server.environment.Altitudes;
import fr.eriniumgroup.space.server.environment.BodyLayer;
import fr.eriniumgroup.space.server.environment.Laws;
import fr.eriniumgroup.space.server.environment.EnvironmentCache;
import fr.eriniumgroup.space.server.environment.ProviderLayer;
import fr.eriniumgroup.space.server.environment.Reading;
import fr.eriniumgroup.space.server.environment.RegionLayer;
import fr.eriniumgroup.space.server.environment.SolarLayer;
import fr.eriniumgroup.space.server.environment.Views;
import fr.eriniumgroup.space.server.environment.ZoneLayer;
import java.util.stream.Collectors;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** La chaîne des couches, ce qu'il faut pour dire où est un bloc, et les réponses gardées. */
final class EnvironmentServiceImpl implements EnvironmentService {

    /** Les conditions d'un point et qui les a dites. */
    private record Answer(Environment environment, List<Contribution> contributions) {
    }

    /** Ce dont dépendent les réponses gardées. */
    private record Stamp(Universe universe, long regions, ZoneServiceImpl zones, long zoneRevision, List<?> disabled,
            long overrides, boolean falloff, double deepSpace, double luminosity, double dose, double leak,
            List<?> solar, List<?> laws) {
    }

    /** Un fournisseur peut regarder à côté, pas sans fin : au-delà, sa demande est refusée. */
    private static final int DEEPEST = 8;

    private final SpaceServer space;
    private int depth;
    /** L'univers pour lequel {@link #declaringSystems} vaut. */
    private Universe declaredFor;
    private Set<Id> declaringSystems = Set.of();
    private final EnvironmentChain chain;
    /** La même sans les zones ni les régions, les fournisseurs n'y disant que ce qui vaut pour un monde entier. */
    private final EnvironmentChain wide;
    private final EnvironmentLayer regionLayer;
    private final ZoneLayer zoneLayer;
    /** La zone dont on calcule l'effet, absente de ce qu'on lui montre. */
    private UUID excluded;
    private final EnvironmentCache<Answer> cache = new EnvironmentCache<>();
    private final Map<Id, Integer> reports = new HashMap<>();
    private final Altitudes altitudes;
    private final Laws laws;

    EnvironmentServiceImpl(SpaceServer space) {
        this.space = space;
        Registrations declared = EriniumSpace.registrations();
        List<EnvironmentLayer> layers = new ArrayList<>();
        this.altitudes = new Altitudes(declared.altitudeLaws::get, this::report);
        this.laws = new Laws(id -> declared.temperatureLaws.get(id).orElse(null),
                id -> declared.sunlightLaws.get(id).orElse(null), id -> declared.starlightLaws.get(id).orElse(null),
                id -> declared.leakLaws.get(id).orElse(null), id -> declared.refillRules.get(id).orElse(null), this::report);
        BodyLayer bodies = new BodyLayer(() -> space.universe().universe(), () -> space.simulation().clock().time(),
                this::level, altitudes, laws);
        layers.add(bodies);
        layers.add(new SolarLayer(bodies, star -> space.weather().solarActivity(star)));
        layers.add(new RegionLayer(this::level, (level, pos) -> space.regions().allAt(level, pos),
                declared.regionTypes::get, this::report));
        this.zoneLayer = new ZoneLayer(this::zones, () -> space.server().overworld().getGameTime(),
                (query, inside, outside, seconds) -> {
                    SettingPlace here = place(query);
                    return laws.leak(here, new LeakLaw.Leak(query, inside, outside, seconds,
                            SpaceConfig.VOLUME_LEAK_PER_SECOND.at(here)));
                }, this::level, declared.zoneTypes::get, this::report);
        layers.add(zoneLayer);
        declared.environmentProviders.all().forEach(provider -> layers.add(new ProviderLayer(provider.id(), provider,
                this::level, this::report)));
        this.chain = chain(layers);
        this.wide = chain(layers.stream()
                .filter(layer -> !(layer instanceof RegionLayer) && !(layer instanceof ZoneLayer))
                .map(layer -> layer instanceof ProviderLayer provider ? provider.wholeWorld() : layer).toList());
        this.regionLayer = layers.stream().filter(RegionLayer.class::isInstance).findFirst().orElseThrow();
    }

    private EnvironmentChain chain(List<EnvironmentLayer> layers) {
        return new EnvironmentChain(layers,
                id -> SpaceConfig.ENVIRONMENT_DISABLED.get().contains(id.toString()), this::report);
    }

    @Override
    public Environment at(ServerLevel level, BlockPos pos) {
        return answer(level, pos).environment();
    }

    @Override
    public Environment at(Pose pose) {
        return answer(pose).environment();
    }

    @Override
    public List<Contribution> explain(ServerLevel level, BlockPos pos) {
        return answer(level, pos).contributions();
    }

    @Override
    public List<Contribution> explain(Pose pose) {
        return answer(pose).contributions();
    }

    /** Les conditions de ce bloc et ce que les réglages d'application peuvent en prendre. */
    Reading reading(ServerLevel level, BlockPos pos) {
        Answer answer = answer(level, pos);
        return Reading.of(answer.environment(), answer.contributions(), declares(level, pos));
    }

    Reading reading(Pose pose) {
        Answer answer = answer(pose);
        return Reading.of(answer.environment(), answer.contributions(), declares(pose));
    }

    /**
     * Les conditions d'un point d'un monde sans les zones ni les régions, sans garder la réponse : ce qu'un monde entier
     * reçoit.
     */
    Reading world(Id dimension, double x, double y, double z) {
        return outside(new EnvironmentQuery(Optional.of(dimension), x, y, z, Optional.empty(),
                (long) space.simulation().clock().time()));
    }

    /**
     * Les conditions là où est un engin, zones et régions comprises, sauf les zones qu'il porte : elles valent pour son
     * intérieur, pas pour sa course.
     */
    Reading craft(ServerLevel level, Vec3d at, Predicate<Ref> own) {
        without = own;
        try {
            return read(chain, new EnvironmentQuery(Optional.of(Convert.dimension(level)), at.x(), at.y(), at.z(),
                    inSpace(level, BlockPos.containing(at.x(), at.y(), at.z())),
                    (long) space.simulation().clock().time()));
        } finally {
            without = null;
        }
    }

    /** Vrai si une région dit la pesanteur à ce point d'un monde. */
    boolean regionsSayGravity(Id dimension, Vec3d at) {
        if (SpaceConfig.ENVIRONMENT_DISABLED.get().contains(RegionLayer.ID.toString())) {
            return false;
        }
        EnvironmentField field = new EnvironmentField();
        regionLayer.apply(new EnvironmentQuery(Optional.of(dimension), at.x(), at.y(), at.z(), Optional.empty(),
                (long) space.simulation().clock().time()), field);
        return !Double.isNaN(field.gravity());
    }

    /**
     * Vrai si une zone dit la pesanteur à ce point d'un monde, place {@code position} de l'univers, sauf celles accrochées
     * à ce que {@code own} désigne.
     */
    boolean zonesSayGravity(Id dimension, Vec3d at, Pose position, Predicate<Ref> own) {
        if (SpaceConfig.ENVIRONMENT_DISABLED.get().contains(ZoneLayer.ID.toString())) {
            return false;
        }
        EnvironmentField field = new EnvironmentField();
        without = own;
        try {
            zoneLayer.apply(new EnvironmentQuery(Optional.of(dimension), at.x(), at.y(), at.z(),
                    Optional.ofNullable(position), (long) space.simulation().clock().time()), field);
        } finally {
            without = null;
        }
        return !Double.isNaN(field.gravity());
    }

    /** {@return ce que le type de cette zone change aux conditions en ce point d'un monde, sans elle} */
    EnvironmentField typedZone(Zone zone, Id dimension, Vec3d at) {
        ServerLevel level = level(dimension);
        if (level == null) {
            return new EnvironmentField();
        }
        EnvironmentQuery query = new EnvironmentQuery(Optional.of(dimension), at.x(), at.y(), at.z(),
                inSpace(level, BlockPos.containing(at.x(), at.y(), at.z())), (long) space.simulation().clock().time());
        excluded = zone.id();
        try {
            return zoneLayer.typed(query, zone, chain.sample(query, (layer, before, after) -> {
            }));
        } finally {
            excluded = null;
        }
    }

    /** Les mêmes en un point de l'espace. */
    Reading open(Pose pose) {
        return outside(new EnvironmentQuery(Optional.empty(), 0, 0, 0, Optional.of(pose),
                (long) space.simulation().clock().time()));
    }

    private Reading outside(EnvironmentQuery query) {
        return read(wide, query);
    }

    private Reading read(EnvironmentChain layers, EnvironmentQuery query) {
        Answer answer = sample(layers, query);
        boolean declares = query.pose().map(this::declares).orElseGet(() -> query.dimension()
                .flatMap(id -> space.universe().universe().bodyAt(id, (int) query.x(), (int) query.y(), (int) query.z()))
                .map(EnvironmentServiceImpl::declares).orElse(false));
        return Reading.of(answer.environment(), answer.contributions(), declares);
    }

    /**
     * Vrai si ce bloc est à la surface d'un astre qui porte {@code eriniumspace:environment}, ou dans son espace :
     * chaque astre est jugé seul.
     */
    private boolean declares(ServerLevel level, BlockPos pos) {
        if (declaringSystems().isEmpty()) {
            return false;
        }
        return space.universe().universe()
                .bodyAt(Convert.dimension(level), pos.getX(), pos.getY(), pos.getZ())
                .map(EnvironmentServiceImpl::declares)
                .orElseGet(() -> inSpace(level, pos).map(this::declares).orElse(false));
    }

    /**
     * Vrai si la planète ou la lune qui domine ce point déclare son environnement. Entre elles (l'espace de l'étoile,
     * ou loin de tous), l'espace est au système : un astre du système qui déclare suffit.
     */
    private boolean declares(Pose pose) {
        Set<Id> systems = declaringSystems();
        if (systems.isEmpty()) {
            return false;
        }
        return dominant(space.universe().universe(), pose).filter(body -> body.parent().isPresent())
                .map(EnvironmentServiceImpl::declares)
                .orElseGet(() -> systems.contains(pose.position().system()));
    }

    private static boolean declares(Body body) {
        return body.component(BodyEnvironment.KEY.id()).isPresent();
    }

    /** Les systèmes où un astre porte {@code eriniumspace:environment} : relus quand l'univers change. */
    private Set<Id> declaringSystems() {
        Universe now = space.universe().universe();
        if (now != declaredFor) {
            declaredFor = now;
            declaringSystems = now.bodies().stream().filter(EnvironmentServiceImpl::declares).map(Body::system)
                    .collect(Collectors.toUnmodifiableSet());
        }
        return declaringSystems;
    }

    /** {@return la règle de remplissage d'un mod en ce bloc, ou {@code null} : l'air revient aussitôt} */
    RefillRule refillRule(ServerLevel level, BlockPos pos) {
        return laws.refill(place(level, pos));
    }

    /** {@return le lieu de ce bloc, pour les réglages : son monde, et son astre de surface ou celui qui y domine} */
    SettingPlace place(ServerLevel level, BlockPos pos) {
        Id dimension = Convert.dimension(level);
        Universe now = space.universe().universe();
        Body body = now.bodyAt(dimension, pos.getX(), pos.getY(), pos.getZ())
                .orElseGet(() -> inSpace(level, pos).flatMap(pose -> dominant(now, pose)).orElse(null));
        return new SettingPlace(dimension, body);
    }

    /** {@return le lieu d'un monde entier : l'astre de surface à son origine} */
    SettingPlace place(Id dimension) {
        return new SettingPlace(dimension, space.universe().universe().bodyAt(dimension, 0, 0, 0).orElse(null));
    }

    /** {@return le lieu d'un point de l'espace} */
    SettingPlace place(Pose pose) {
        return new SettingPlace(null, dominant(space.universe().universe(), pose).orElse(null));
    }

    private SettingPlace place(EnvironmentQuery query) {
        Id dimension = query.dimension().orElse(null);
        Universe now = space.universe().universe();
        Body body = query.pose().flatMap(pose -> dominant(now, pose))
                .or(() -> query.dimension()
                        .flatMap(id -> now.bodyAt(id, (int) query.x(), (int) query.y(), (int) query.z())))
                .orElse(null);
        return new SettingPlace(dimension, body);
    }

    private Optional<Body> dominant(Universe now, Pose pose) {
        return now.dominantBodyAt(pose.position(), space.simulation().clock().time());
    }

    /** Les zones écartées de la réponse en cours : celles de l'engin dont on demande la pesanteur. */
    private Predicate<Ref> without;

    /** Les lois d'altitude, les mêmes pour les conditions, les engins et la vue des joueurs. */
    Altitudes altitudes() {
        return altitudes;
    }

    @Override
    public void invalidate() {
        onServerThread();
        cache.clear();
        space.weather().forget();
    }

    @Override
    public double dose(UUID subject) {
        onServerThread();
        return space.effects().dose(subject);
    }

    @Override
    public boolean setDose(UUID subject, double sieverts) {
        onServerThread();
        return space.effects().setDose(subject, sieverts);
    }

    /** Combien de fois la panne de cette couche, de cette loi ou de cette donnée a été écrite au journal. */
    int reports(Id who) {
        return reports.getOrDefault(who, 0);
    }

    private void report(Id who, Throwable error) {
        if (reports.putIfAbsent(who, 1) == null) {
            EriniumSpace.LOGGER.error("The environment ignores {}, which failed; said once", who, error);
        }
    }

    private Answer answer(ServerLevel level, BlockPos pos) {
        onServerThread();
        Id dimension = Convert.dimension(level);
        Stamp stamp = new Stamp(space.universe().universe(), space.regions().revision(), space.zones(),
                space.zones().revision(), List.copyOf(SpaceConfig.ENVIRONMENT_DISABLED.get()), SettingOverrides.revision(),
                SpaceConfig.GRAVITY_FALLOFF.get(), SpaceConfig.DEEP_SPACE_KELVIN.get(),
                SpaceConfig.LUMINOSITY_SCALE.get(), SpaceConfig.STAR_DOSE.get(),
                SpaceConfig.VOLUME_LEAK_PER_SECOND.get(), SolarChoices.stamp(), List.of(SpaceConfig.TEMPERATURE_LAW.get(),
                        SpaceConfig.SUNLIGHT_LAW.get(), SpaceConfig.STARLIGHT_LAW.get(), SpaceConfig.LEAK_LAW.get()));
        return cache.get(dimension, pos, space.server().getTickCount(), SpaceConfig.ENVIRONMENT_SAMPLE_TICKS.get(),
                stamp, () -> sample(chain, new EnvironmentQuery(Optional.of(dimension), pos.getX(), pos.getY(), pos.getZ(),
                        inSpace(level, pos), (long) space.simulation().clock().time())));
    }

    /** Sans cache : un point de l'espace ne se redemande pas au même endroit. */
    private Answer answer(Pose pose) {
        onServerThread();
        return sample(chain, new EnvironmentQuery(Optional.empty(), 0, 0, 0, Optional.of(pose),
                (long) space.simulation().clock().time()));
    }

    /** {@return où ce bloc est dans l'espace, s'il y est : région ancrée, ou bord d'un véhicule en vol} */
    private Optional<Pose> inSpace(ServerLevel level, BlockPos pos) {
        Id dimension = Convert.dimension(level);
        double time = space.simulation().clock().time();
        Optional<Pose> anchored = space.regions().recordsAt(dimension, pos).stream().findFirst()
                .filter(region -> region.anchorIfAny().isPresent())
                .flatMap(region -> space.places().context(time).poseOf(Ref.region(region.id())));
        return anchored.or(() -> space.flights().poseAt(dimension, pos));
    }

    private Answer sample(EnvironmentChain layers, EnvironmentQuery query) {
        if (depth >= DEEPEST) {
            throw new IllegalStateException("the environment was asked from inside its own layers too deep");
        }
        depth++;
        try {
            List<Contribution> said = new ArrayList<>();
            EnvironmentField field = layers.sample(query, (layer, before, after) -> {
                Set<Id> changed = changed(before, after);
                if (!changed.isEmpty()) {
                    said.add(new Contribution(layer, Views.resolved(after), changed));
                }
            });
            return new Answer(Views.resolved(field), List.copyOf(said));
        } finally {
            depth--;
        }
    }

    private static Set<Id> changed(EnvironmentField before, EnvironmentField after) {
        Set<Id> changed = new LinkedHashSet<>();
        // Double.compare tient NaN égal à lui-même : ce que personne n'a dit n'a pas changé.
        if (Double.compare(before.gravity(), after.gravity()) != 0) {
            changed.add(Contribution.GRAVITY);
        }
        if (Double.compare(before.pressure(), after.pressure()) != 0) {
            changed.add(Contribution.PRESSURE);
        }
        if (!before.composition().equals(after.composition())) {
            changed.add(Contribution.COMPOSITION);
        }
        if (Double.compare(before.temperature(), after.temperature()) != 0) {
            changed.add(Contribution.TEMPERATURE);
        }
        if (Double.compare(before.radiation(), after.radiation()) != 0) {
            changed.add(Contribution.RADIATION);
        }
        after.valueKeys().stream().filter(key -> !before.value(key).equals(after.value(key))).forEach(changed::add);
        return changed;
    }

    /** Les zones du point qui modifient les conditions : d'un bloc d'un monde, ou d'un point de l'espace. */
    private List<Zone> zones(EnvironmentQuery query) {
        Predicate<Ref> own = without;
        UUID gone = excluded;
        List<Zone> covering = covering(query);
        return own == null && gone == null ? covering : covering.stream()
                .filter(zone -> !zone.id().equals(gone) && (own == null || !own.test(zone.anchor().around())))
                .toList();
    }

    private List<Zone> covering(EnvironmentQuery query) {
        ServerLevel level = query.dimension().map(this::level).orElse(null);
        if (level != null) {
            return space.zones().environmental(level, BlockPos.containing(query.x(), query.y(), query.z()));
        }
        return query.pose().map(pose -> space.zones().environmental(pose.position())).orElseGet(List::of);
    }

    private ServerLevel level(Id dimension) {
        return space.server().getLevel(Convert.levelKey(dimension));
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }
}
