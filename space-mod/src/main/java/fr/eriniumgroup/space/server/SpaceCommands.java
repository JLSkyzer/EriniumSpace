package fr.eriniumgroup.space.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.core.dimensions.Seeds;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.time.UniverseClock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToIntBiFunction;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** {@code /space …} : consultation pour tous, réglages et entretien pour les opérateurs. */
public final class SpaceCommands {
    private SpaceCommands() {
    }

    public static final class Events {
        @SubscribeEvent
        public void register(RegisterCommandsEvent event) {
            SpaceCommands.register(event.getDispatcher());
        }
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // Moteur endormi : la commande n'existe pas.
        dispatcher.register(Commands.literal("space").requires(source -> !SpaceServer.dormant())
                .then(Commands.literal("bodies").executes(context -> run(context, SpaceCommands::bodies)))
                .then(Commands.literal("body").then(Commands.argument("id", ResourceLocationArgument.id())
                        .suggests((context, builder) -> {
                            suggestBodies(context.getSource(), builder);
                            return builder.buildFuture();
                        })
                        .executes(context -> run(context, SpaceCommands::body))))
                .then(Commands.literal("event").requires(Permissions.command("event", 0))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::events)))
                        .then(Commands.literal("start").then(Commands.argument("type", ResourceLocationArgument.id())
                                .suggests((context, builder) -> {
                                    EriniumSpace.registrations().eventTypes.all()
                                            .forEach(type -> builder.suggest(type.id().toString()));
                                    return builder.buildFuture();
                                })
                                .executes(context -> run(context, SpaceCommands::startEvent)))))
                .then(Commands.literal("time").executes(context -> run(context, SpaceCommands::time))
                        .then(Commands.literal("rate").requires(Permissions.command("time", 0))
                                .then(Commands.argument("rate", DoubleArgumentType.doubleArg(0))
                                        .executes(context -> run(context, SpaceCommands::rate)))))
                .then(Commands.literal("dimension").requires(Permissions.command("dimension", 3))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::dimensions)))
                        .then(Commands.literal("info").then(world("key")
                                .executes(context -> run(context, SpaceCommands::dimensionInfo))))
                        .then(Commands.literal("clock").then(world("key")
                                .then(Commands.literal("clear").executes(context -> run(context, SpaceCommands::clearClock)))
                                .then(law("law", true).executes(context -> run(context, SpaceCommands::setClock))
                                        .then(Commands.argument("params", CompoundTagArgument.compoundTag())
                                                .executes(context -> run(context, SpaceCommands::setClock))))))
                        .then(Commands.literal("weather").then(world("key")
                                .then(Commands.literal("clear").executes(context -> run(context, SpaceCommands::clearWeather)))
                                .then(law("law", false).executes(context -> run(context, SpaceCommands::setWeather))
                                        .then(Commands.argument("params", CompoundTagArgument.compoundTag())
                                                .executes(context -> run(context, SpaceCommands::setWeather))))))
                        .then(Commands.literal("seed").then(world("key").then(Commands.argument("seed",
                                StringArgumentType.word()).executes(context -> run(context, SpaceCommands::setSeed)))))
                        .then(Commands.literal("create").then(Commands.argument("key", ResourceLocationArgument.id())
                                .then(Commands.argument("template", ResourceLocationArgument.id())
                                        .suggests((context, builder) -> {
                                            context.getSource().registryAccess().registryOrThrow(Registries.LEVEL_STEM)
                                                    .keySet().forEach(name -> builder.suggest(name.toString()));
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> run(context, SpaceCommands::createWorld))
                                        .then(Commands.argument("seed", StringArgumentType.word())
                                                .executes(context -> run(context, SpaceCommands::createWorld))))))
                        .then(Commands.literal("load").then(world("key")
                                .executes(context -> run(context, SpaceCommands::loadWorld))))
                        .then(Commands.literal("unload").then(world("key")
                                .executes(context -> run(context, SpaceCommands::unloadWorld))))
                        .then(Commands.literal("remove").then(world("key")
                                .executes(context -> run(context, SpaceCommands::removeWorld)))))
                .then(Commands.literal("holds").requires(Permissions.command("holds", 3))
                        .executes(context -> run(context, SpaceCommands::holds))
                        .then(Commands.literal("release").then(Commands.argument("id", UuidArgument.uuid())
                                .executes(context -> run(context, SpaceCommands::releaseHold)))))
                .then(Commands.literal("stats").requires(Permissions.command("stats", 0))
                        .executes(context -> run(context, SpaceCommands::stats)))
                .then(Commands.literal("check").requires(Permissions.command("check", 0))
                        .executes(context -> run(context, SpaceCommands::check)))
                .then(Commands.literal("backup").requires(Permissions.command("backup", 3))
                        .executes(context -> run(context, SpaceCommands::backup)))
                .then(Commands.literal("dock").requires(Permissions.command("dock", 0))
                        .then(vessel("vessel").then(Commands.argument("socket", StringArgumentType.word())
                                .then(vessel("other").then(Commands.argument("otherSocket", StringArgumentType.word())
                                        .executes(context -> run(context, SpaceCommands::dock)))))))
                .then(Commands.literal("undock").requires(Permissions.command("undock", 0))
                        .then(vessel("vessel").then(Commands.argument("socket", StringArgumentType.word())
                                .executes(context -> run(context, SpaceCommands::undock)))))
                .then(Commands.literal("links").requires(Permissions.command("links", 0))
                        .then(vessel("vessel").executes(context -> run(context, SpaceCommands::links))))
                .then(Commands.literal("energy").requires(Permissions.command("energy", 0))
                        .then(vessel("vessel").executes(context -> run(context, SpaceCommands::energy)))));
    }

    /** Un monde par sa clé, proposés ceux qui sont chargés. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> world(
            String name) {
        return Commands.argument(name, ResourceLocationArgument.id()).suggests((context, builder) -> {
            context.getSource().getServer().getAllLevels()
                    .forEach(level -> builder.suggest(level.dimension().location().toString()));
            return builder.buildFuture();
        });
    }

    /** Une loi du jour ou du temps, proposées celles qui sont déclarées. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> law(
            String name, boolean clock) {
        return Commands.argument(name, ResourceLocationArgument.id()).suggests((context, builder) -> {
            if (clock) {
                EriniumSpace.registrations().levelClocks.all().forEach(law -> builder.suggest(law.id().toString()));
            } else {
                EriniumSpace.registrations().levelWeathers.all().forEach(law -> builder.suggest(law.id().toString()));
            }
            return builder.buildFuture();
        });
    }

    /** Un véhicule par son identifiant, proposés ceux de la flotte. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, UUID> vessel(String name) {
        return Commands.argument(name, UuidArgument.uuid()).suggests((context, builder) -> {
            SpaceServer space = SpaceServer.get();
            if (space != null) {
                space.vessels().all().forEach(vessel -> builder.suggest(vessel.id().toString()));
            }
            return builder.buildFuture();
        });
    }

    private static int run(CommandContext<CommandSourceStack> context,
            ToIntBiFunction<CommandContext<CommandSourceStack>, SpaceServer> action) {
        SpaceServer space = SpaceServer.get();
        if (space == null) {
            context.getSource().sendFailure(Component.literal("Erinium Space is disabled on this server"));
            return 0;
        }
        return action.applyAsInt(context, space);
    }

    private static void reply(CommandContext<CommandSourceStack> context, String text) {
        context.getSource().sendSuccess(() -> Component.literal(text), false);
    }

    /** La console, les blocs de commande et les opérateurs voient tout ; un joueur, ce que les mods lui montrent. */
    private static boolean everything(CommandSourceStack source, SpaceServer space) {
        return !(source.getEntity() instanceof ServerPlayer player)
                || source.hasPermission(SpaceConfig.OPERATOR_LEVEL.get()) || space.isOperator(player);
    }

    private static List<Body> visibleBodies(CommandSourceStack source, SpaceServer space) {
        Collection<Body> bodies = space.universe().universe().bodies();
        if (everything(source, space)) {
            return List.copyOf(bodies);
        }
        Visibility.Sight sight = space.visibility().sight((ServerPlayer) source.getEntity());
        return bodies.stream().filter(body -> sight.sees(Ref.body(body.id()))).toList();
    }

    private static void suggestBodies(CommandSourceStack source, SuggestionsBuilder builder) {
        SpaceServer space = SpaceServer.get();
        if (space != null) {
            visibleBodies(source, space).forEach(body -> builder.suggest(body.id().toString()));
        }
    }

    private static int bodies(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<Body> bodies = visibleBodies(context.getSource(), space);
        bodies.forEach(body -> reply(context, body.id() + " - " + body.name().fallback() + " (" + body.type()
                + (body.surfaces().isEmpty() ? "" : ", landable") + ")"));
        // Les défauts des data packs nomment des astres : ils ne regardent que les opérateurs.
        if (everything(context.getSource(), space)) {
            Definitions.problems().forEach(problem -> context.getSource().sendFailure(Component.literal(problem)));
        }
        return bodies.size();
    }

    private static Body namedBody(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceLocation name = ResourceLocationArgument.getId(context, "id");
        Id id = new Id(name.getNamespace(), name.getPath());
        // Un astre caché répond comme un astre qui n'existe pas.
        Body body = visibleBodies(context.getSource(), space).stream().filter(found -> found.id().equals(id))
                .findFirst().orElse(null);
        if (body == null) {
            context.getSource().sendFailure(Component.literal("Unknown body " + id));
        }
        return body;
    }

    private static int body(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Body body = namedBody(context, space);
        if (body == null) {
            return 0;
        }
        SpacePos position = space.universe().universe()
                .poseOf(Ref.body(body.id()), space.simulation().clock().time()).map(Pose::position).orElse(null);
        reply(context, String.format(Locale.ROOT, "%s: radius %.0f, gravity %.2f m/s2, position %s",
                body.name().fallback(), body.radius(), body.gravity(), position == null ? "unknown"
                        : position.x() + " " + position.y() + " " + position.z()));
        return 1;
    }

    private static int time(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UniverseClock clock = space.simulation().clock();
        reply(context, String.format(Locale.ROOT, "Universe time %.0f s, rate x%s", clock.time(), clock.rate()));
        return (int) Math.min(Integer.MAX_VALUE, clock.time());
    }

    private static int rate(CommandContext<CommandSourceStack> context, SpaceServer space) {
        try {
            space.setTimeRate(DoubleArgumentType.getDouble(context, "rate"));
        } catch (IllegalArgumentException e) {
            context.getSource().sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
        return time(context, space);
    }

    private static int events(CommandContext<CommandSourceStack> context, SpaceServer space) {
        double now = space.simulation().clock().time();
        List<SpaceEventImpl> active = space.events().running();
        for (SpaceEventImpl event : active) {
            String left = event.end() == Double.POSITIVE_INFINITY ? "lasting"
                    : "ends in " + Math.round(event.end() - now) + " universe seconds";
            String where = event.anchor() == null ? "nowhere in particular" : "around " + event.anchor().around().key();
            reply(context, event.type() + ", " + left + ", " + where);
        }
        int past = space.events().finished();
        context.getSource().sendSuccess(
                () -> Component.literal(active.size() + " active, " + past + " in history"), false);
        return active.size();
    }

    private static int startEvent(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceLocation id = ResourceLocationArgument.getId(context, "type");
        Id type = new Id(id.getNamespace(), id.getPath());
        if (EriniumSpace.registrations().eventTypes.get(type).isEmpty()) {
            context.getSource().sendFailure(Component.literal("Unknown event type " + id));
            return 0;
        }
        try {
            space.events().start(type);
        } catch (SpaceRefusedException e) {
            context.getSource().sendFailure(Component.literal("Refused: " + e.getMessage()));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Started " + id), true);
        return 1;
    }

    // Mondes : jour, météo, graine

    private static ResourceKey<Level> worldKey(CommandContext<CommandSourceStack> context) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocationArgument.getId(context, "key"));
    }

    private static String describe(DimensionInfo info) {
        return info.key().location() + ": " + info.origin().name().toLowerCase(Locale.ROOT) + ", "
                + info.phase().name().toLowerCase(Locale.ROOT) + ", seed " + info.seed()
                + ", clock " + info.clock().map(Id::toString).orElse("minecraft")
                + ", weather " + info.weather().map(Id::toString).orElse("minecraft");
    }

    private static int dimensions(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<DimensionInfo> all = space.levels().all();
        all.forEach(info -> reply(context, describe(info)));
        return all.size();
    }

    private static int dimensionInfo(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        Optional<DimensionInfo> info = space.levels().info(key);
        if (info.isEmpty()) {
            context.getSource().sendFailure(Component.literal("Unknown world " + key.location()));
            return 0;
        }
        reply(context, describe(info.get()));
        return 1;
    }

    private static CompoundTag paramsOf(CommandContext<CommandSourceStack> context) {
        try {
            return CompoundTagArgument.getCompoundTag(context, "params");
        } catch (IllegalArgumentException e) {
            return new CompoundTag();
        }
    }

    private static Id lawOf(CommandContext<CommandSourceStack> context) {
        ResourceLocation law = ResourceLocationArgument.getId(context, "law");
        return new Id(law.getNamespace(), law.getPath());
    }

    private static int setting(CommandContext<CommandSourceStack> context, SpaceServer space, Runnable change) {
        try {
            change.run();
        } catch (IllegalArgumentException | IllegalStateException e) {
            context.getSource().sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
        return dimensionInfo(context, space);
    }

    private static int setClock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space,
                () -> space.levels().setClock(worldKey(context), lawOf(context), paramsOf(context)));
    }

    private static int clearClock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space, () -> space.levels().setClock(worldKey(context), null, new CompoundTag()));
    }

    private static int setWeather(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space,
                () -> space.levels().setWeather(worldKey(context), lawOf(context), paramsOf(context)));
    }

    private static int clearWeather(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space, () -> space.levels().setWeather(worldKey(context), null, new CompoundTag()));
    }

    private static int setSeed(CommandContext<CommandSourceStack> context, SpaceServer space) {
        int done = setting(context, space, () -> space.levels().setSeed(worldKey(context),
                Seeds.parse(StringArgumentType.getString(context, "seed"))));
        if (done > 0) {
            reply(context, "The seed is kept for the next start: a world is built with its seed");
        }
        return done;
    }

    /** Dit le résultat d'une demande de monde quand elle s'achève, à la fin du tick. */
    private static <T> void answer(CommandContext<CommandSourceStack> context,
            java.util.concurrent.CompletableFuture<T> future, java.util.function.Function<T, String> success) {
        CommandSourceStack source = context.getSource();
        future.whenComplete((result, error) -> {
            if (error != null) {
                source.sendFailure(Component.literal(error.getMessage() == null ? error.toString() : error.getMessage()));
            } else {
                source.sendSuccess(() -> Component.literal(success.apply(result)), true);
            }
        });
    }

    private static int createWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        ResourceLocation template = ResourceLocationArgument.getId(context, "template");
        LevelStem stem = context.getSource().registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(template);
        if (stem == null) {
            context.getSource().sendFailure(Component.literal("No world template " + template
                    + ": it is a dimension a data pack or a mod declares"));
            return 0;
        }
        long seed;
        try {
            seed = Seeds.parse(StringArgumentType.getString(context, "seed"));
        } catch (IllegalArgumentException absent) {
            seed = Seeds.derive(space.simulation().worldSeed(), Convert.id(key.location()));
        }
        long chosen = seed;
        try {
            answer(context, space.dimensions().create(key, stem, seed),
                    level -> "World " + key.location() + " is ready (seed " + chosen + ")");
        } catch (IllegalArgumentException e) {
            context.getSource().sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
        reply(context, "Creating " + key.location() + " at the end of the tick");
        return 1;
    }

    private static int loadWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        answer(context, space.dimensions().load(key), level -> level.isPresent()
                ? "World " + key.location() + " is loaded" : "No world " + key.location() + " to load");
        return 1;
    }

    private static int unloadWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        answer(context, space.dimensions().unload(key), done -> done
                ? "World " + key.location() + " is unloaded"
                : "World " + key.location() + " stays: a player or a craft is in it, or it is not a created world");
        return 1;
    }

    private static int removeWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        answer(context, space.dimensions().remove(key), done -> done
                ? "World " + key.location() + " is removed; its folder is set aside under eriniumspace/removed"
                : "No created world " + key.location() + " to remove");
        return 1;
    }

    private static int holds(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<ChunkHold> all = space.holds().all();
        all.forEach(hold -> reply(context, hold.id() + ": " + hold.dimension() + " chunks x " + hold.minX() + ".."
                + hold.maxX() + " z " + hold.minZ() + ".." + hold.maxZ() + (hold.ticking() ? ", ticking" : ", loaded")
                + ", owner " + hold.owner()
                + (hold.expires() ? String.format(Locale.ROOT, ", until %.0f s", hold.expiresAt()) : "")
                + (hold.reason().isEmpty() ? "" : ", " + hold.reason())));
        reply(context, all.size() + " hold(s), " + space.chunkLedger().chunksTotal() + " chunk(s) held");
        return all.size();
    }

    private static int releaseHold(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UUID id = UuidArgument.getUuid(context, "id");
        if (space.holds().get(id).isEmpty()) {
            context.getSource().sendFailure(Component.literal("No chunk hold " + id));
            return 0;
        }
        space.holds().release(id);
        reply(context, "Released the chunk hold " + id);
        return 1;
    }

    private static int stats(CommandContext<CommandSourceStack> context, SpaceServer space) {
        reply(context, String.format(Locale.ROOT, "tick %.3f ms (average of the last second), free objects %d,"
                        + " bodies %d", space.averageTickMillis(), space.objects().all().size(),
                space.universe().universe().bodies().size()));
        reply(context, String.format(Locale.ROOT, "regions %d, vehicles %d (%d travelling), active events %d",
                space.regions().records().size(), space.vessels().all().size(),
                space.vessels().all().stream().filter(v -> v.state() instanceof VesselState.Travelling).count(),
                space.events().running().size()));
        return 1;
    }

    private static int check(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<String> problems = new ArrayList<>(space.simulation().verify());
        space.simulation().writeFailures().ifPresent(problems::add);
        problems.addAll(space.regions().problems());
        if (problems.isEmpty()) {
            reply(context, "Space data: no problem found");
        }
        problems.forEach(problem -> context.getSource().sendFailure(Component.literal(problem)));
        return problems.isEmpty() ? 1 : 0;
    }

    private static int backup(CommandContext<CommandSourceStack> context, SpaceServer space) {
        CommandSourceStack source = context.getSource();
        if (!space.simulation().canBackup()) {
            source.sendFailure(Component.literal("The configured storage backend makes its own backups"));
            return 0;
        }
        space.backup().whenComplete((path, error) -> source.getServer().execute(() -> {
            if (error != null) {
                EriniumSpace.LOGGER.error("Space backup failed", error);
                source.sendFailure(Component.literal("Backup failed, see the log"));
            } else {
                source.sendSuccess(() -> Component.literal("Backup written: " + path.getFileName()), true);
            }
        }));
        return 1;
    }

    // Amarrage et énergie

    private static boolean known(CommandContext<CommandSourceStack> context, SpaceServer space, String name) {
        UUID id = UuidArgument.getUuid(context, name);
        if (space.vessels().get(id).isPresent()) {
            return true;
        }
        context.getSource().sendFailure(Component.literal("Unknown vessel " + id));
        return false;
    }

    private static int dock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel") || !known(context, space, "other")) {
            return 0;
        }
        ServerPlayer by = context.getSource().getEntity() instanceof ServerPlayer player ? player : null;
        DockResult result = space.vessels().dock(UuidArgument.getUuid(context, "vessel"),
                StringArgumentType.getString(context, "socket"), UuidArgument.getUuid(context, "other"),
                StringArgumentType.getString(context, "otherSocket"), by);
        if (DockResult.DOCKED.equals(result)) {
            reply(context, "Docked");
            return 1;
        }
        context.getSource().sendFailure(Component.literal("Dock refused: " + result.reason().path()
                + (DockResult.NO_BODY.equals(result) ? " (a vessel has no physical body, or AxionEngine is off)" : "")));
        return 0;
    }

    private static int undock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel")) {
            return 0;
        }
        ServerPlayer by = context.getSource().getEntity() instanceof ServerPlayer player ? player : null;
        String socket = StringArgumentType.getString(context, "socket");
        if (space.vessels().undock(UuidArgument.getUuid(context, "vessel"), socket, by)) {
            reply(context, "Undocked " + socket);
            return 1;
        }
        context.getSource().sendFailure(Component.literal("Nothing undocked at " + socket
                + ": the socket is free, the vessel has no body, or a mod refused"));
        return 0;
    }

    private static int links(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel")) {
            return 0;
        }
        List<BodyLink> links = space.vessels().links(UuidArgument.getUuid(context, "vessel"));
        if (links.isEmpty()) {
            reply(context, "No link");
        }
        links.forEach(link -> reply(context, link.socket() + " -> "
                + link.otherVessel().map(UUID::toString).or(() -> link.otherBody().map(id -> "body " + id))
                        .orElse(link.anchor().map(block -> "block " + block.toShortString()).orElse("nothing"))
                + (link.otherSocket().isEmpty() ? "" : " (" + link.otherSocket() + ")")));
        return links.size();
    }

    private static int energy(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel")) {
            return 0;
        }
        UUID id = UuidArgument.getUuid(context, "vessel");
        Optional<EnergyReading> reading = space.vessels().pilotable(id).flatMap(PilotableBody::energy);
        if (reading.isEmpty()) {
            reply(context, "No energy: the vessel has no body that holds any");
            return 0;
        }
        reading.get().stores().forEach(store -> reply(context, String.format(Locale.ROOT, "%s %s/%s%s",
                store.name(), trimmed(store.amount()), trimmed(store.capacity()),
                store.carrier().isEmpty() ? "" : " (" + store.carrier() + ")")));
        return reading.get().stores().size();
    }

    private static String trimmed(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.2f", value);
    }
}
