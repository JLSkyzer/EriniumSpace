package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.orbits.Orbits;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.AsteroidShape;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SiteKey;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Les lieux à découvrir : astéroïdes et épaves. Aucun n'existe en blocs tant que personne n'y va ; la première visite
 * en fait une région, que le joueur garde en y changeant quoi que ce soit, et le bâtit par le service de constructions du
 * moteur (un plan construit en code, enregistré, posé à son rythme).
 */
public final class Sites {
    /** Astéroïdes proposés par champ sur la carte, et lieux déjà visités. */
    private static final int LISTED = 4;
    private static final int VISITED = 12;
    private static final ResourceLocation WRECK_LOOT =
            ResourceLocation.fromNamespaceAndPath(EriniumSpaceExample.ID, "chests/wreck");
    private static final String PLACE = "Place";
    private static final String PAD = "Pad";
    private static final String CREATED = "Created";
    /** Vrai tant que le lieu n'est pas entièrement bâti (un arrêt en pleine pose le laisse vrai : on rebâtit). */
    private static final String PENDING = "Pending";
    private static final String EXPIRES = "Expires";

    private Sites() {
    }

    private static Optional<SiteKey> key(Region region) {
        return SiteKey.read(region.data().getString(PLACE));
    }

    /** La région du lieu de ce nom, s'il a déjà été visité. */
    static Optional<Region> visited(MinecraftServer server, String name) {
        return Game.regions(server, Ids.SITE).stream()
                .filter(region -> key(region).map(key -> key.name().equals(name)).orElse(false)).findFirst();
    }

    private static List<SpaceEvent> wrecks(SpaceService space) {
        return space.events().active().stream()
                .filter(event -> event.type().equals(Ids.WRECK) && event.anchor().isPresent())
                .map(SpaceEvent.class::cast).toList();
    }

    /** L'orbite écrite dans un mouvement képlérien, ce que sont les épaves. */
    private static Optional<OrbitElements> orbit(Anchor anchor) {
        return Events.orbit(anchor);
    }

    private static Optional<SiteKey> wreck(SpaceEvent event) {
        Anchor anchor = event.anchor().orElseThrow();
        return orbit(anchor).map(
                orbit -> new SiteKey(SiteKey.wreck(event.id()), Id.parse(anchor.around().key()), orbit));
    }

    private static SiteKey asteroid(Body body, AsteroidField field, int index) {
        return new SiteKey(SiteKey.asteroid(body.id(), index), body.id(), field.asteroid(body.id(), index).orbit());
    }

    /**
     * Le lieu de ce nom tel qu'il existe : celui d'une visite passée, l'épave d'un événement en cours, ou l'astéroïde
     * d'un champ.
     */
    static Optional<SiteKey> find(MinecraftServer server, String name) {
        Optional<SiteKey> visited = visited(server, name).flatMap(Sites::key);
        if (visited.isPresent()) {
            return visited;
        }
        SpaceService space = Game.space(server);
        if (SiteKey.isWreck(name)) {
            return wrecks(space).stream().filter(event -> SiteKey.wreck(event.id()).equals(name)).findFirst()
                    .flatMap(Sites::wreck);
        }
        for (Body body : space.universe().bodies()) {
            Optional<AsteroidField> field = AsteroidField.of(body);
            Optional<Integer> index = SiteKey.index(name, body.id());
            if (field.isPresent() && index.isPresent() && index.get() >= 0 && index.get() < field.get().count()) {
                return Optional.of(asteroid(body, field.get(), index.get()));
            }
        }
        return Optional.empty();
    }

    /** Vrai si cette clé de destination désigne un lieu qui existe, orbite comprise. */
    static boolean genuine(MinecraftServer server, String text) {
        return SiteKey.read(text).map(key -> find(server, key.name()).map(key::equals).orElse(false)).orElse(false);
    }

    static Label name(MinecraftServer server, SiteKey key) {
        if (SiteKey.isWreck(key.name())) {
            return Label.translatable("destination." + EriniumSpaceExample.ID + ".wreck");
        }
        return Game.space(server).universe().body(key.around()).flatMap(body -> AsteroidField.of(body)
                        .flatMap(field -> SiteKey.index(key.name(), body.id())
                                .map(index -> Label.literal(field.name() + " #" + index))))
                .orElseGet(() -> Label.translatable("destination." + EriniumSpaceExample.ID + ".lost"));
    }

    /** Ce que la carte propose depuis {@code from} : épaves signalées, lieux déjà visités, astéroïdes proches. */
    static List<Destination> listed(MinecraftServer server, SpacePos from) {
        SpaceService space = Game.space(server);
        List<SiteKey> found = new ArrayList<>();
        wrecks(space).forEach(event -> wreck(event).ifPresent(found::add));
        Game.regions(server, Ids.SITE).stream()
                .sorted(Comparator.comparingDouble((Region r) -> r.data().getDouble(CREATED)).reversed())
                .limit(VISITED).forEach(region -> key(region).ifPresent(found::add));
        double time = space.time();
        for (Body body : space.universe().bodies()) {
            AsteroidField field = AsteroidField.of(body).orElse(null);
            SpacePos centre = space.universe().poseOf(Ref.body(body.id()), time).map(Pose::position).orElse(null);
            if (field == null || centre == null || !centre.system().equals(from.system())) {
                continue;
            }
            record Near(int index, double distance) {
            }
            IntStream.range(0, field.count())
                    .mapToObj(i -> new Near(i,
                            centre.plus(Orbits.positionAt(field.asteroid(body.id(), i).orbit(), time))
                                    .distanceTo(from)))
                    .sorted(Comparator.comparingDouble(Near::distance)).limit(LISTED)
                    .forEach(near -> found.add(asteroid(body, field, near.index())));
        }
        return found.stream().map(key -> new Destination(Ids.PLACE, key.write())).distinct().toList();
    }

    // Visite

    /** La région et le pas de tir d'un lieu. */
    record Opened(Region region, BlockPos pad) {
    }

    /** Le lieu, bâti à sa première visite (par le service de constructions : voir {@link Building}) ; vide s'il n'existe plus. */
    static Optional<Opened> open(MinecraftServer server, String text) {
        ServerLevel level = Game.spaceLevel(server);
        SiteKey wanted = SiteKey.read(text).orElse(null);
        if (level == null || wanted == null) {
            return Optional.empty();
        }
        SpaceService space = Game.space(server);
        Region known = visited(server, wanted.name()).orElse(null);
        if (known != null) {
            Building building = BUILDING.get(known.id());
            if (building == null && known.data().getBoolean(PENDING)) {
                // Un arrêt est venu en pleine pose : le moteur a défait ce qui était écrit, on bâtit de nouveau. Si cela ne se
                // peut pas (plan refusé, région retirée), il n'y a plus de lieu : jamais un pas de tir posé dans le vide.
                building = key(known).map(key -> start(server, known, key)).orElse(null);
                if (building == null) {
                    return Optional.empty();
                }
            }
            if (building != null) {
                return Optional.of(new Opened(known, building.pad));
            }
            BlockPos at = BlockPos.of(known.data().getLong(PAD));
            BlockPos pad = Arrival.restorePad(level, at);
            if (!pad.equals(at)) {
                set(space, known, PAD, pad);
            }
            return Optional.of(new Opened(known, pad));
        }
        SiteKey key = find(server, wanted.name()).orElse(null);
        if (key == null) {
            return Optional.empty();
        }
        double now = space.time();
        CompoundTag data = new CompoundTag();
        data.putString(PLACE, key.write());
        data.putDouble(CREATED, now);
        data.putDouble(EXPIRES, now + ExampleConfig.SITE_LIFETIME_SECONDS.get());
        data.putBoolean(PENDING, true);
        Region region = space.regions().request(Ids.SITE).inSpace(Ids.SPACE, 1, 1).name(name(server, key))
                .anchor(key.anchor()).data(data).create();
        Building building = start(server, region, key);
        if (building == null) {
            return Optional.empty();
        }
        set(space, region, PAD, building.pad);
        return Optional.of(new Opened(region, building.pad));
    }

    private static void set(SpaceService space, Region region, String name, BlockPos pos) {
        space.regions().get(region.id()).ifPresent(current -> {
            CompoundTag data = current.data();
            data.putLong(name, pos.asLong());
            space.regions().setData(region.id(), data);
        });
    }

    private static String state(Map<Id, String> known, Id id) {
        return known.computeIfAbsent(id, Sites::state);
    }

    private static String state(Id id) {
        Block block = ForgeRegistries.BLOCKS.getValue(Ids.location(id));
        return BlockStateParser.serialize(
                block == null || block == Blocks.AIR ? Blocks.STONE.defaultBlockState() : block.defaultBlockState());
    }

    // Bâtir par le service de constructions

    /**
     * Un lieu en train de se bâtir. Le lieu est un plan que ce code construit ({@code Blueprint.builder}), enregistre
     * ({@code StructureService.register}) puis pose par le service de constructions : la pose s'étale sur plusieurs ticks,
     * et les joueurs qui attendent le pas de tir sont envoyés quand elle est finie (voir {@link #whenReady}).
     */
    private static final class Building {
        final UUID region;
        final Id plan;
        final Box zone;
        final BlockPos pad;
        final List<Consumer<Boolean>> waiting = new ArrayList<>();
        /** Heure ({@code System.nanoTime}) après laquelle on renonce à faire démarrer la pose : une attente de chunks se compte en temps réel. */
        final long deadline;
        UUID hold;
        StructureJob<StructureResult> job;
        /** Le dernier refus passager du moteur, pour le dire si l'on renonce. */
        String lastRefusal = "the chunks of the zone are not loaded";

        Building(UUID region, Id plan, Box zone, BlockPos pad, long deadline) {
            this.region = region;
            this.plan = plan;
            this.zone = zone;
            this.pad = pad;
            this.deadline = deadline;
        }
    }

    private static final Map<UUID, Building> BUILDING = new HashMap<>();

    /** Ce que dit la prise de chunks d'un lieu en train de se bâtir (le reste d'un arrêt s'y reconnaît). */
    private static final String HOLD_REASON = "building " + EriniumSpaceExample.ID + ":site/";

    /** Le préfixe des plans de ce code : {@code site/<région>}. */
    private static final String PLAN_PREFIX = "site/";

    /** Le plan d'un lieu et la place de son pas de tir par rapport au centre de la parcelle. */
    private record Shape(Blueprint plan, int padX, int padY, int padZ) {
    }

    /**
     * Un refus du moteur qui peut passer : un autre travail tient la zone ({@code OVERLAP}, un {@code RecoveryJob} aussi),
     * les plafonds de prises ou de travaux sont atteints ({@code LIMIT_REACHED}), le moteur est occupé ({@code BUSY}), le monde
     * ou un chunk n'est pas encore là ({@code UNREACHABLE}). On réessaie jusqu'à l'échéance. Tout autre refus ({@code TOO_LARGE},
     * {@code NOT_ALLOWED}, {@code CANCELLED}, {@code UNREADABLE}…) ne changera pas en attendant.
     */
    private static boolean passing(SpaceRefusedException refusal) {
        Id reason = refusal.reason();
        return reason.equals(SpaceRefusedException.OVERLAP) || reason.equals(SpaceRefusedException.LIMIT_REACHED)
                || reason.equals(SpaceRefusedException.BUSY) || reason.equals(SpaceRefusedException.UNREACHABLE);
    }

    /** Le lieu à bâtir ; {@code null} (et la région retirée) si le moteur refuse pour de bon. */
    private static Building start(MinecraftServer server, Region region, SiteKey key) {
        SpaceService space = Game.space(server);
        Shape shape = SiteKey.isWreck(key.name()) ? wreck(key.name().hashCode()) : asteroid(space, key);
        BlockPos pad = Game.dock(region).offset(shape.padX(), shape.padY(), shape.padZ());
        int[] anchor = shape.plan().anchor("pad");
        BlockPos origin = pad.offset(-anchor[0], -anchor[1], -anchor[2]);
        Box zone = new Box(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + shape.plan().sizeX() - 1,
                origin.getY() + shape.plan().sizeY() - 1, origin.getZ() + shape.plan().sizeZ() - 1);
        Id plan = planOf(region.id());
        if (space.structures().blueprint(plan).isPresent()) {
            space.structures().delete(plan);
        }
        try {
            space.structures().register(plan, shape.plan());
        } catch (SpaceRefusedException e) {
            EriniumSpaceExample.LOGGER.warn("the site {} cannot be planned: {}", key.name(), e.getMessage());
            space.regions().remove(region.id());
            return null;
        }
        long wait = ExampleConfig.SITE_BUILD_WAIT_SECONDS.get() * 1_000_000_000L;
        Building building = new Building(region.id(), plan, zone, pad, System.nanoTime() + wait);
        BUILDING.put(region.id(), building);
        try {
            hold(space, building);
        } catch (SpaceRefusedException e) {
            if (!passing(e)) {
                EriniumSpaceExample.LOGGER.warn("the site {} cannot hold its chunks: {}", key.name(), e.getMessage());
                close(server, building, false);
                return null;
            }
            // Un plafond atteint passe : settle réessaie jusqu'à l'échéance.
            building.lastRefusal = e.getMessage();
        }
        return building;
    }

    private static Id planOf(UUID region) {
        return Ids.id(PLAN_PREFIX + region);
    }

    /** Les chunks de la zone, tenus : la pose les veut chargés. */
    private static void hold(SpaceService space, Building building) {
        // Pas de durée : la prise se compte en secondes réelles, et c'est ce code qui la rend (close), ou le moteur avec la région.
        building.hold = space.chunks().request(Ids.SPACE).box(building.zone).owner(building.region)
                .reason(HOLD_REASON + building.region).hold().id();
    }

    /** Appelé à chaque tick : lance les poses dont les chunks sont prêts, referme celles qui sont finies. */
    static void settle(MinecraftServer server) {
        if (!swept) {
            // Au premier tick d'un serveur : un plan de lieu que personne ne bâtit est le reste d'un arrêt brutal.
            swept = true;
            sweepPlans(Game.space(server));
        }
        if (BUILDING.isEmpty()) {
            return;
        }
        SpaceService space = Game.space(server);
        ServerLevel level = Game.spaceLevel(server);
        for (Building building : List.copyOf(BUILDING.values())) {
            try {
                step(server, space, level, building);
            } catch (RuntimeException e) {
                EriniumSpaceExample.LOGGER.warn("the site {} failed while building: {}", building.region, e.toString());
                close(server, building, false);
            }
        }
    }

    private static void step(MinecraftServer server, SpaceService space, ServerLevel level, Building building) {
        if (building.job != null) {
            switch (building.job.state()) {
                case DONE -> close(server, building, true);
                case FAILED, CANCELLED -> {
                    EriniumSpaceExample.LOGGER.warn("the site {} was not built: {}", building.region,
                            building.job.failure().map(Object::toString).orElse(building.job.state().toString()));
                    close(server, building, false);
                }
                default -> {
                }
            }
            return;
        }
        if (level == null) {
            EriniumSpaceExample.LOGGER.warn("the site {} cannot be built: the world of space is not loaded", building.region);
            close(server, building, false);
            return;
        }
        try {
            if (building.hold == null) {
                hold(space, building);
            }
            if (ready(level, building.zone)) {
                var request = space.structures().place(building.plan).at(Ids.SPACE, building.pad).anchor("pad");
                int pace = ExampleConfig.SITE_BLOCKS_PER_SECOND.get();
                building.job = (pace > 0 ? request.pace(pace) : request).submit();
                // La pose tient elle-même les chunks de sa zone : la nôtre se rend (si elle ne se rend pas, close la rendra).
                UUID mine = building.hold;
                building.hold = null;
                attempt("release the chunks of the site", () -> space.chunks().release(mine));
                return;
            }
            building.lastRefusal = "the chunks of the zone and their entities are not loaded";
        } catch (SpaceRefusedException e) {
            if (!passing(e)) {
                EriniumSpaceExample.LOGGER.warn("the site {} cannot be placed: {}", building.region, e.getMessage());
                close(server, building, false);
                return;
            }
            building.lastRefusal = e.getMessage();
        }
        if (System.nanoTime() - building.deadline > 0) {
            EriniumSpaceExample.LOGGER.warn("the site {} gives up after {} s: {}", building.region,
                    ExampleConfig.SITE_BUILD_WAIT_SECONDS.get(), building.lastRefusal);
            close(server, building, false);
        }
    }

    private static boolean swept;

    /**
     * Efface les plans de lieux que personne ne bâtit : {@code register} les fait vivre jusqu'à {@code delete}, et un arrêt
     * brutal en pleine pose (ou une région retirée avant la fin) les laisse. Le lieu se refait de sa clé à la visite suivante.
     */
    private static void sweepPlans(SpaceService space) {
        for (BlueprintInfo info : space.structures().blueprints()) {
            Id id = info.id();
            if (id.namespace().equals(EriniumSpaceExample.ID) && id.path().startsWith(PLAN_PREFIX)
                    && BUILDING.keySet().stream().noneMatch(region -> planOf(region).equals(id))) {
                attempt("delete the plan " + id + " of a site nobody builds", () -> space.structures().delete(id));
            }
        }
        // Une prise de chunks sans durée survit à un arrêt, et c'est le reste d'une pose interrompue qui la porte.
        for (ChunkHold hold : space.chunks().all()) {
            if (hold.reason().startsWith(HOLD_REASON) && !BUILDING.containsKey(hold.owner())) {
                attempt("release the chunks of a site nobody builds", () -> space.chunks().release(hold.id()));
            }
        }
    }

    private static boolean ready(ServerLevel level, Box zone) {
        for (int cx = zone.minX() >> 4; cx <= zone.maxX() >> 4; cx++) {
            for (int cz = zone.minZ() >> 4; cz <= zone.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz) || !level.areEntitiesLoaded(ChunkPos.asLong(cx, cz))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Referme un lieu : bâti ({@code built}), ou à abandonner sans rien laisser derrière soi (prise rendue, plan effacé, région
     * retirée : le lieu est à refaire à la prochaine visite). Chaque pas est isolé : l'échec de l'un ne laisse pas les autres
     * en plan, ni les joueurs qui attendent.
     */
    private static void close(MinecraftServer server, Building building, boolean built) {
        SpaceService space = Game.space(server);
        BUILDING.remove(building.region);
        attempt("release the chunks of the site", () -> {
            if (building.hold != null) {
                space.chunks().release(building.hold);
            }
        });
        // Le plan ne sert qu'une fois : le lieu se retrouve à partir de sa clé.
        attempt("delete the plan of the site", () -> {
            if (space.structures().blueprint(building.plan).isPresent()) {
                space.structures().delete(building.plan);
            }
        });
        if (built) {
            attempt("mark the site as built", () -> space.regions().get(building.region).ifPresent(region -> {
                CompoundTag data = region.data();
                data.remove(PENDING);
                space.regions().setData(region.id(), data);
            }));
        } else {
            // Rien n'a été écrit (le moteur défait une pose ratée) : le lieu est à refaire à la prochaine visite.
            attempt("remove the region of the site", () -> space.regions().remove(building.region));
        }
        // Un rappel qui lève ne prive pas les suivants : chaque joueur qui attend est servi.
        for (Consumer<Boolean> then : List.copyOf(building.waiting)) {
            attempt("tell a visitor that the site is " + (built ? "built" : "lost"), () -> then.accept(built));
        }
        if (built) {
            EriniumSpaceExample.LOGGER.info("the site {} is built", building.region);
        }
    }

    private static void attempt(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            EriniumSpaceExample.LOGGER.error("could not {}", what, e);
        }
    }

    /**
     * Rend la main quand le lieu est bâti (tout de suite s'il l'est déjà), avec {@code false} s'il n'a pas pu l'être.
     */
    static void whenReady(Opened site, Consumer<Boolean> then) {
        Building building = BUILDING.get(site.region().id());
        if (building == null) {
            then.accept(true);
        } else {
            building.waiting.add(then);
        }
    }

    /** Vrai tant que ce lieu se bâtit. */
    static boolean building(Opened site) {
        return BUILDING.containsKey(site.region().id());
    }

    /** Oublie ce qui se bâtit : le serveur s'arrête, et le moteur défera ce qui était écrit. */
    static void reset() {
        BUILDING.clear();
        swept = false;
    }

    private static Shape asteroid(SpaceService space, SiteKey key) {
        Body body = space.universe().body(key.around()).orElseThrow();
        AsteroidField field = AsteroidField.of(body).orElseThrow();
        AsteroidField.Asteroid asteroid = field.asteroid(body.id(), SiteKey.index(key.name(), body.id()).orElseThrow());
        List<AsteroidShape.Block> blocks = AsteroidShape.of(asteroid.seed(), asteroid.size(), field.rock(),
                field.ores());
        int top = 0;
        int reach = 0;
        for (AsteroidShape.Block b : blocks) {
            reach = Math.max(reach, Math.max(Math.abs(b.x()), Math.max(Math.abs(b.y()), Math.abs(b.z()))));
            if (b.x() == 0 && b.z() == 0) {
                top = Math.max(top, b.y());
            }
        }
        // Un accostage plat au sommet : un socle de 3 par 3, trois blocs d'air au-dessus et le pas de tir au milieu.
        reach = Math.max(reach, 1);
        int size = 2 * reach + 1;
        int height = Math.max(reach, top + 3) + reach + 1;
        Blueprint.Builder plan = Blueprint.builder(size, height, size);
        Map<Id, String> known = new HashMap<>();
        // Le plan commence à y = -reach par rapport au centre ; son centre est à (reach, reach, reach).
        for (AsteroidShape.Block b : blocks) {
            plan.block(b.x() + reach, b.y() + reach, b.z() + reach, state(known, b.id()));
        }
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                plan.block(x + reach, top + reach, z + reach, "minecraft:smooth_stone");
                for (int y = 1; y <= 3; y++) {
                    plan.block(x + reach, top + y + reach, z + reach, "minecraft:air");
                }
            }
        }
        plan.block(reach, top + 1 + reach, reach, state(Ids.id("launch_pad")));
        plan.anchor("pad", reach, top + 1 + reach, reach);
        plan.meta("source", "asteroid " + key.name());
        return new Shape(plan.build(), 0, top + 1, 0);
    }

    private static Shape wreck(int seed) {
        Random random = new Random(seed);
        // 7 de large (x de -3 à 3), 4 de haut (y de -1 à 2), 13 de long (z de -6 à 6) : le centre est à (3, 1, 6).
        Blueprint.Builder plan = Blueprint.builder(7, 4, 13);
        for (int x = -3; x <= 3; x++) {
            for (int z = -6; z <= 6; z++) {
                boolean core = Math.abs(x) <= 1 && Math.abs(z) <= 1;
                if (core || random.nextInt(8) > 0) {
                    plan.block(x + 3, -1 + 1, z + 6, (random.nextInt(5) == 0 ? "minecraft:cracked_stone_bricks"
                            : "minecraft:light_gray_concrete"));
                }
                // Des pans de coque encore debout.
                if (Math.abs(x) == 3 && random.nextInt(3) > 0) {
                    int height = 1 + random.nextInt(3);
                    for (int y = 0; y < height; y++) {
                        plan.block(x + 3, y + 1, z + 6, (random.nextInt(4) == 0 ? "minecraft:iron_bars"
                                : "minecraft:gray_concrete"));
                    }
                }
            }
        }
        plan.block(3, 0, 1, "minecraft:light_gray_concrete");
        plan.block(3, 1, 1, "minecraft:chest");
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.putString("LootTable", WRECK_LOOT.toString());
        chest.putLong("LootTableSeed", random.nextLong());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            NbtIo.write(chest, new DataOutputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        plan.data(3, 1, 1, bytes.toByteArray());
        plan.block(3, 1, 6, state(Ids.id("launch_pad")));
        plan.anchor("pad", 3, 1, 6);
        plan.meta("source", "wreck");
        return new Shape(plan.build(), 0, 0, 0);
    }

    /** Un joueur y a changé quelque chose : ce lieu n'expire plus jamais. */
    static void keep(MinecraftServer server, Region region) {
        CompoundTag data = region.data();
        if (data.getDouble(EXPIRES) != Double.POSITIVE_INFINITY) {
            data.putDouble(EXPIRES, Double.POSITIVE_INFINITY);
            Game.space(server).regions().setData(region.id(), data);
        }
    }

    public static boolean permanent(Region region) {
        return region.data().getDouble(EXPIRES) == Double.POSITIVE_INFINITY;
    }

    /** Un lieu que personne n'a modifié finit par disparaître, sauf si quelqu'un y est ou qu'une navette y va. */
    static void forgetExpired(MinecraftServer server) {
        SpaceService space = Game.space(server);
        ServerLevel level = Game.spaceLevel(server);
        double now = space.time();
        for (Region region : Game.regions(server, Ids.SITE)) {
            if (region.data().getDouble(EXPIRES) > now || BUILDING.containsKey(region.id())) {
                continue;
            }
            SiteKey key = key(region).orElse(null);
            boolean headed = key != null && space.vessels().all().stream().anyMatch(vessel -> {
                Destination to = vessel.state() instanceof VesselState.Parked parked ? parked.at()
                        : vessel.state() instanceof VesselState.Travelling leg ? leg.to() : null;
                return to != null && to.type().equals(Ids.PLACE) && to.key().equals(key.write());
            });
            boolean occupied = level != null
                    && level.players().stream().anyMatch(player -> region.contains(player.blockPosition()));
            if (!headed && !occupied) {
                space.regions().remove(region.id());
            }
        }
        sweepPlans(space);
    }
}
