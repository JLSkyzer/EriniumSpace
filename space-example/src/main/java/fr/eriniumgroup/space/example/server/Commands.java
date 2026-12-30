package fr.eriniumgroup.space.example.server;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.eriniumgroup.space.api.Notices;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RestoreReport;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.Looks;
import fr.eriniumgroup.space.example.common.SiteKey;
import fr.eriniumgroup.space.example.skiff.Skiffs;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Ce que l'exemple ajoute sous {@code /space} : les stations, le pont d'observation, les petites lunes et les
 * sondes posées en cours de partie. La voie normale est la navette ; créer une station ou la rejoindre par commande demande un
 * opérateur.
 */
public final class Commands {
    private interface Action {
        int run(CommandContext<CommandSourceStack> context, SpaceService space) throws CommandSyntaxException;
    }

    @SubscribeEvent
    public void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(literal("space")
                .then(stations())
                .then(bases())
                .then(literal("site").requires(source -> source.hasPermission(2))
                        .then(literal("build").executes(context -> run(context, Commands::buildSite))))
                .then(Skiffs.commands())
                .then(literal("goto").requires(source -> source.hasPermission(2))
                        .then(net.minecraft.commands.Commands.argument("id", ResourceLocationArgument.id())
                                .suggests((context, builder) -> {
                                    Game.running().ifPresent(space -> space.universe().bodies()
                                            .forEach(body -> builder.suggest(body.id().toString())));
                                    return builder.buildFuture();
                                })
                                .executes(context -> run(context, Commands::observe))))
                .then(literal("habitat").requires(source -> source.hasPermission(2))
                        .executes(context -> run(context, Commands::buildHabitat)))
                .then(literal("probe").requires(source -> source.hasPermission(2))
                        .then(literal("launch").executes(context -> run(context, Commands::launchProbe))))
                .then(literal("moonlet").requires(source -> source.hasPermission(2))
                        .then(literal("add").then(moonletName()
                                .executes(context -> run(context, Commands::addMoonlet))))
                        .then(literal("remove").then(moonletName()
                                .executes(context -> run(context, Commands::removeMoonlet))))));
    }

    /**
     * Visite le premier astéroïde de la ceinture du soleil, comme le fait une navette : le lieu se bâtit par le service de
     * constructions du moteur (ou reprend, si un arrêt l'a coupé). Sert à la vérification du serveur dédié.
     */
    private static int buildSite(CommandContext<CommandSourceStack> context, SpaceService space) {
        var server = context.getSource().getServer();
        Body sun = space.universe().body(Ids.id("sun")).orElseThrow(() -> new IllegalArgumentException("There is no sun"));
        String name = SiteKey.asteroid(sun.id(), 0);
        SiteKey key = Sites.find(server, name).orElseThrow(() -> new IllegalArgumentException("There is no asteroid " + name));
        Sites.Opened site = Sites.open(server, key.write())
                .orElseThrow(() -> new IllegalArgumentException("The place " + name + " cannot be opened"));
        reply(context, Sites.building(site) ? Say.of("site.building", "Building %1$s...", name) : Say.of("site.already", "%1$s is already built", name));
        Sites.whenReady(site, built -> reply(context, built ? Say.of("site.built", "%1$s is built", name)
                : Say.of("site.failed", "%1$s could not be built", name)));
        return 1;
    }

    /** Une pièce étanche autour du joueur, pressurisée. */
    private static int buildHabitat(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        Habitats.build(context.getSource().getPlayerOrException(), space);
        reply(context, Say.of("habitat", "The habitat is sealed and pressurized"));
        return 1;
    }

    /** Une sonde de plus en orbite basse autour de la planète de départ : un objet libre, sans joueur ni chunk. */
    private static int launchProbe(CommandContext<CommandSourceStack> context, SpaceService space) {
        double phase = space.objects().all().size() * 0.7 % 6.28;
        space.objects().spawn(Ids.PROBE,
                new Anchor(Ref.body(Ids.id("home")),
                        Motion.kepler(new OrbitElements(18_000, 0, 0.6, 0, 0, phase, 900))),
                new CompoundTag(), Double.POSITIVE_INFINITY);
        reply(context, Say.of("probe", "Probe launched"));
        return 1;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> moonletName() {
        return net.minecraft.commands.Commands.argument("moonlet", StringArgumentType.word());
    }

    private static Id moonlet(CommandContext<CommandSourceStack> context) {
        return Ids.id("moonlet_" + StringArgumentType.getString(context, "moonlet").toLowerCase(Locale.ROOT));
    }

    /** Une petite lune de plus autour de la planète de départ : un astre ajouté en cours de partie, gardé avec le monde. */
    private static int addMoonlet(CommandContext<CommandSourceStack> context, SpaceService space) {
        String name = StringArgumentType.getString(context, "moonlet");
        Id id = moonlet(context);
        if (space.universe().body(id).isPresent()) {
            throw new IllegalArgumentException("There is already a moonlet named " + name);
        }
        double phase = Math.floorMod(id.hashCode(), 628) / 100.0;
        space.bodies().put(Body.builder(id).name(Label.literal(name)).type(new Id("eriniumspace", "moon"))
                .parent(Ids.id("home")).radius(900).gravity(0.4).rotationPeriod(2400)
                .motion(Motion.kepler(new OrbitElements(55_000, 0, 0.25, 0, 0, phase, 4200)))
                .component(Looks.COLORS.id(), "{\"color\":\"#b9a58c\",\"secondary_color\":\"#8c7a66\"}").build());
        reply(context, Say.of("moonlet.added", "%1$s now circles Terra", name));
        return 1;
    }

    private static int removeMoonlet(CommandContext<CommandSourceStack> context, SpaceService space) {
        if (!space.bodies().remove(moonlet(context), RemovalPolicy.REFUSE)) {
            throw new IllegalArgumentException("No moonlet of that name");
        }
        reply(context, Say.of("moonlet.removed", "Removed"));
        return 1;
    }

    // Les bases : un plan capturé dans un monde, posé dans un autre par le service de constructions du moteur

    /** Les travaux lancés par ces commandes, par qui les a lancés (la console a le sien), pour que chacun annule les siens. */
    private static final Map<UUID, List<StructureJob<?>>> BASE_JOBS = new HashMap<>();
    private static final UUID CONSOLE = new UUID(0, 0);

    private static UUID who(CommandSourceStack source) {
        return source.getEntity() == null ? CONSOLE : source.getEntity().getUUID();
    }

    private static boolean running(StructureJob<?> job) {
        return job.state() == StructureJob.State.QUEUED || job.state() == StructureJob.State.RUNNING;
    }

    /** Les travaux de cette source encore en cours (ceux qui sont finis sont oubliés au passage). */
    private static List<StructureJob<?>> jobsOf(CommandSourceStack source) {
        List<StructureJob<?>> jobs = BASE_JOBS.computeIfAbsent(who(source), key -> new ArrayList<>());
        jobs.removeIf(job -> !running(job));
        return jobs;
    }

    /** Le serveur s'arrête : les travaux, eux, sont défaits par le moteur au prochain démarrage. */
    static void forget() {
        BASE_JOBS.clear();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> bases() {
        return literal("base").requires(source -> source.hasPermission(2))
                .then(literal("capture").then(net.minecraft.commands.Commands.argument("name", StringArgumentType.word())
                        .then(net.minecraft.commands.Commands.argument("from", BlockPosArgument.blockPos())
                                .then(net.minecraft.commands.Commands.argument("to", BlockPosArgument.blockPos())
                                        .executes(context -> run(context, Commands::captureBase))))))
                .then(literal("place").then(net.minecraft.commands.Commands.argument("name", StringArgumentType.word())
                        .then(net.minecraft.commands.Commands.argument("at", BlockPosArgument.blockPos())
                                .then(net.minecraft.commands.Commands.argument("pace",
                                        IntegerArgumentType.integer(1, 100_000))
                                        .executes(context -> run(context, Commands::placeBase))))))
                .then(literal("cancel").executes(context -> run(context, Commands::cancelBases)))
                .then(literal("forget").then(net.minecraft.commands.Commands.argument("name", StringArgumentType.word())
                        .executes(context -> run(context, Commands::forgetBase))));
    }

    private static Id base(CommandContext<CommandSourceStack> context) {
        return Ids.id("base/" + StringArgumentType.getString(context, "name").toLowerCase(Locale.ROOT));
    }

    private static Id dimension(CommandSourceStack source) {
        return Ids.of(source.getLevel().dimension());
    }

    private static int captureBase(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        BlockPos from = BlockPosArgument.getLoadedBlockPos(context, "from");
        BlockPos to = BlockPosArgument.getLoadedBlockPos(context, "to");
        Id plan = base(context);
        StructureJob<?> job = space.structures().capture(plan, dimension(context.getSource()))
                .box(Box.between(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ())).submit();
        jobsOf(context.getSource()).add(job);
        reply(context, Say.of("base.capturing", "Capturing %1$s...", plan.path()));
        job.result().whenComplete((info, failure) -> context.getSource().getServer().execute(() -> context.getSource()
                .sendSystemMessage(failure == null ? Say.of("base.captured", "Captured %1$s", plan.path())
                        : Say.of("base.capture_failed", "Capture failed: %1$s", failure.getMessage()))));
        return 1;
    }

    private static int placeBase(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        BlockPos at = BlockPosArgument.getLoadedBlockPos(context, "at");
        int pace = IntegerArgumentType.getInteger(context, "pace");
        Id plan = base(context);
        StructureJob<?> job = space.structures().place(plan).at(dimension(context.getSource()), at).pace(pace).submit();
        jobsOf(context.getSource()).add(job);
        reply(context, Say.of("base.placing", "Placing %1$s at %2$s blocks per second...", plan.path(), pace));
        job.result().whenComplete((result, failure) -> context.getSource().getServer().execute(() -> context.getSource()
                .sendSystemMessage(failure == null ? Say.of("base.placed", "Placed %1$s: %2$s", plan.path(), result)
                        : Say.of("base.ended", "Placement ended: %1$s", failure.getCause() == null ? failure : failure.getCause()))));
        return 1;
    }

    private static int cancelBases(CommandContext<CommandSourceStack> context, SpaceService space) {
        List<StructureJob<?>> mine = jobsOf(context.getSource());
        int cancelled = mine.size();
        mine.forEach(StructureJob::cancel);
        mine.clear();
        reply(context, Say.of("base.cancelled", "%1$s job(s) cancelled", cancelled));
        return cancelled;
    }

    private static int forgetBase(CommandContext<CommandSourceStack> context, SpaceService space) {
        space.structures().delete(base(context));
        reply(context, Say.of("base.forgotten", "Forgotten"));
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return net.minecraft.commands.Commands.literal(name);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> stations() {
        return literal("station")
                .then(literal("list").executes(context -> run(context, Commands::list)))
                .then(literal("create").requires(source -> source.hasPermission(2))
                        .then(net.minecraft.commands.Commands.argument("name", StringArgumentType.string())
                                .executes(context -> run(context, Commands::create))))
                .then(literal("go").requires(source -> source.hasPermission(2))
                        .then(station().executes(context -> run(context, Commands::go))))
                .then(literal("info").then(station().executes(context -> run(context, Commands::info))))
                .then(literal("invite").then(station()
                        .then(net.minecraft.commands.Commands.argument("player", GameProfileArgument.gameProfile())
                                .executes(context -> run(context, (c, s) -> member(c, s, true))))))
                .then(literal("kick").then(station()
                        .then(net.minecraft.commands.Commands.argument("player", GameProfileArgument.gameProfile())
                                .executes(context -> run(context, (c, s) -> member(c, s, false))))))
                .then(literal("public").then(station()
                        .then(net.minecraft.commands.Commands.argument("open", BoolArgumentType.bool())
                                .executes(context -> run(context, Commands::open)))))
                .then(literal("rename").then(station()
                        .then(net.minecraft.commands.Commands.argument("newName", StringArgumentType.string())
                                .executes(context -> run(context, Commands::rename)))))
                .then(literal("delete").then(station()
                        .then(literal("confirm").executes(context -> run(context, Commands::delete)))))
                .then(literal("restore").requires(source -> source.hasPermission(3))
                        .then(station().executes(context -> run(context, Commands::restore))
                                .then(net.minecraft.commands.Commands.argument("backup", StringArgumentType.word())
                                        .suggests((context, builder) -> {
                                            Game.running().ifPresent(space -> space.regions().backups()
                                                    .forEach(builder::suggest));
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> run(context, Commands::restore)))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> station() {
        return net.minecraft.commands.Commands.argument("station", StringArgumentType.string())
                .suggests((context, builder) -> {
                    if (Game.running().isPresent()) {
                        visible(context.getSource()).forEach(s -> builder.suggest(StringArgumentType
                                .escapeIfRequired(s.name().fallback())));
                    }
                    return builder.buildFuture();
                });
    }

    private static int run(CommandContext<CommandSourceStack> context, Action action) throws CommandSyntaxException {
        SpaceService space = Game.running().orElse(null);
        if (space == null) {
            context.getSource().sendFailure(Say.of("not_running", "Erinium Space is not running on this server"));
            return 0;
        }
        try {
            return action.run(context, space);
        } catch (IllegalArgumentException | SpaceRefusedException e) {
            context.getSource().sendFailure(Say.of("refused", "Refused: %1$s", e.getMessage()));
            return 0;
        }
    }

    private static List<Region> visible(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player == null || source.hasPermission(2) ? Stations.all(source.getServer())
                : Stations.visibleTo(source.getServer(), player.getUUID());
    }

    /** Par son nom (la sienne d'abord) ou par son identifiant. */
    private static Region named(CommandContext<CommandSourceStack> context) {
        String name = StringArgumentType.getString(context, "station");
        List<Region> matches = visible(context.getSource()).stream()
                .filter(s -> s.name().fallback().equalsIgnoreCase(name) || s.id().toString().equals(name)).toList();
        ServerPlayer player = context.getSource().getPlayer();
        if (player != null) {
            List<Region> own = matches.stream().filter(s -> Stations.owns(s, player.getUUID())).toList();
            if (!own.isEmpty()) {
                return own.get(0);
            }
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        throw new IllegalArgumentException(matches.isEmpty() ? "No station named " + name
                : "Several stations are named " + name + ", use one of: "
                        + matches.stream().map(s -> s.id().toString()).collect(Collectors.joining(", ")));
    }

    /** La station, si l'appelant en est propriétaire ou opérateur. */
    private static Region owned(CommandContext<CommandSourceStack> context) {
        Region station = named(context);
        ServerPlayer player = context.getSource().getPlayer();
        if (player != null && !context.getSource().hasPermission(2) && !Stations.owns(station, player.getUUID())) {
            throw new IllegalArgumentException("Only its owner can do that");
        }
        return station;
    }

    private static void reply(CommandContext<CommandSourceStack> context, Component text) {
        context.getSource().sendSuccess(() -> text, false);
    }

    private static Component visibility(boolean open) {
        return open ? Say.of("station.public", "public") : Say.of("station.private", "private");
    }

    private static String ownerName(CommandSourceStack source, Region station) {
        return station.owner().map(owner -> {
            var cache = source.getServer().getProfileCache();
            try {
                UUID id = UUID.fromString(owner.key());
                return cache == null ? owner.key() : cache.get(id).map(GameProfile::getName).orElse(owner.key());
            } catch (IllegalArgumentException e) {
                return owner.key();
            }
        }).orElse("nobody");
    }

    private static String around(Region station) {
        return station.anchor().map(anchor -> anchor.around().key()).orElse("nowhere");
    }

    private static boolean isOpen(Region station) {
        return station.data().getBoolean(Areas.OPEN);
    }

    private static int list(CommandContext<CommandSourceStack> context, SpaceService space) {
        List<Region> stations = visible(context.getSource());
        stations.forEach(s -> reply(context, Say.of("station.line", "%1$s - %2$s, %3$s, around %4$s", s.name().fallback(), ownerName(context.getSource(), s), visibility(isOpen(s)), around(s))));
        if (stations.isEmpty()) {
            reply(context, Say.of("station.none", "No station"));
        }
        return stations.size();
    }

    private static int create(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Body body = space.universe().bodyByDimension(Ids.of(player.level().dimension()))
                .orElseGet(() -> Shuttles.home(space.universe()));
        Region station = Stations.create(player, StringArgumentType.getString(context, "name"), body);
        Shuttles.leave(player);
        Stations.sendTo(player, station);
        reply(context, Say.of("station.created", "Station %1$s created around %2$s", station.name().fallback(), body.name().fallback()));
        return 1;
    }

    private static int go(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Region station = named(context);
        Shuttles.leave(player);
        Stations.sendTo(player, station);
        reply(context, Say.of("station.docked", "Docked at %1$s", station.name().fallback()));
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> context, SpaceService space) {
        Region s = named(context);
        reply(context, Say.of("station.info", "%1$s (%2$s), owner %3$s, %4$s, %5$s guest(s), around %6$s", s.name().fallback(), s.id(), ownerName(context.getSource(), s), visibility(isOpen(s)), Areas.members(s.data()).size(), around(s)));
        return 1;
    }

    private static int member(CommandContext<CommandSourceStack> context, SpaceService space, boolean invite)
            throws CommandSyntaxException {
        Region station = owned(context);
        for (GameProfile profile : GameProfileArgument.getGameProfiles(context, "player")) {
            Stations.invite(context.getSource().getServer(),
                    Stations.get(context.getSource().getServer(), station.id()).orElseThrow(), profile.getId(),
                    invite);
            reply(context, invite
                    ? Say.of("station.invited", "%1$s can now build at %2$s", profile.getName(), station.name().fallback())
                    : Say.of("station.uninvited", "%1$s no longer a guest of %2$s", profile.getName(), station.name().fallback()));
        }
        return 1;
    }

    private static int open(CommandContext<CommandSourceStack> context, SpaceService space) {
        Region station = owned(context);
        boolean open = BoolArgumentType.getBool(context, "open");
        Stations.setOpen(context.getSource().getServer(), station, open);
        reply(context, Say.of("station.now", "%1$s is now %2$s", station.name().fallback(), visibility(open)));
        return 1;
    }

    private static int rename(CommandContext<CommandSourceStack> context, SpaceService space) {
        String name = StringArgumentType.getString(context, "newName");
        Stations.rename(context.getSource().getServer(), owned(context), name);
        reply(context, Say.of("station.renamed", "Station renamed to %1$s", Stations.cleanName(name)));
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> context, SpaceService space) {
        Region station = owned(context);
        Stations.delete(context.getSource().getServer(), station);
        reply(context, Say.of("station.deleted", "Station %1$s deleted", station.name().fallback()));
        return 1;
    }

    private static int restore(CommandContext<CommandSourceStack> context, SpaceService space) {
        Region station = named(context);
        String backup = context.getNodes().stream().anyMatch(node -> node.getNode().getName().equals("backup"))
                ? StringArgumentType.getString(context, "backup") : null;
        RestoreReport result = space.regions().restore(station.id(), backup);
        reply(context, Say.of("station.restored", "Restored %1$s: %2$s block(s) placed, %3$s other block(s) left as they are", station.name().fallback(), result.placed(), result.kept()));
        result.problems().forEach(p -> context.getSource().sendFailure(Notices.component(p)));
        return result.placed();
    }

    private static int observe(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var name = ResourceLocationArgument.getId(context, "id");
        Id id = new Id(name.getNamespace(), name.getPath());
        Body body = space.universe().body(id).orElse(null);
        if (body == null) {
            context.getSource().sendFailure(Say.of("unknown_body", "Unknown body %1$s", id));
            return 0;
        }
        if (!Deck.observe(player, body)) {
            context.getSource().sendFailure(Say.of("no_space", "The space dimension is missing"));
            return 0;
        }
        reply(context, Say.of("orbiting", "Orbiting %1$s", body.name().fallback()));
        return 1;
    }
}
