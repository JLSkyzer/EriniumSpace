package fr.eriniumgroup.space.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.EriniumSpace;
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
import java.util.function.ToIntBiFunction;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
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
                .then(Commands.literal("stats").requires(Permissions.command("stats", 0))
                        .executes(context -> run(context, SpaceCommands::stats)))
                .then(Commands.literal("check").requires(Permissions.command("check", 0))
                        .executes(context -> run(context, SpaceCommands::check)))
                .then(Commands.literal("backup").requires(Permissions.command("backup", 3))
                        .executes(context -> run(context, SpaceCommands::backup))));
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
}
