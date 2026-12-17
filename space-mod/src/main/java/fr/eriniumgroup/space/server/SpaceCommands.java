package fr.eriniumgroup.space.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.context.CommandContext;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.sites.Site;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.time.UniverseClock;
import java.util.ArrayList;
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
                            Definitions.universe().bodies().forEach(body -> builder.suggest(body.id().toString()));
                            return builder.buildFuture();
                        })
                        .executes(context -> run(context, SpaceCommands::body))))
                .then(StationCommands.tree())
                .then(Commands.literal("event").requires(Permissions.command("event", 0))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::events)))
                        .then(Commands.literal("start").then(Commands.argument("type", ResourceLocationArgument.id())
                                .suggests((context, builder) -> {
                                    EriniumSpace.registrations().eventTypes.all()
                                            .forEach(type -> builder.suggest(type.id().toString()));
                                    return builder.buildFuture();
                                })
                                .executes(context -> run(context, SpaceCommands::startEvent)))))
                .then(Commands.literal("goto").requires(Permissions.command("goto", 0))
                        .then(Commands.argument("id", ResourceLocationArgument.id())
                                .suggests((context, builder) -> {
                                    Definitions.universe().bodies()
                                            .forEach(body -> builder.suggest(body.id().toString()));
                                    return builder.buildFuture();
                                })
                                .executes(context -> run(context, SpaceCommands::observe))))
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

    private static int bodies(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Definitions.universe().bodies().forEach(body -> reply(context, body.id() + " - " + body.name() + " ("
                + body.type().name().toLowerCase(Locale.ROOT) + (body.surface() == null ? "" : ", landable") + ")"));
        Definitions.problems().forEach(problem -> context.getSource().sendFailure(Component.literal(problem)));
        return Definitions.universe().bodies().size();
    }

    private static Body namedBody(CommandContext<CommandSourceStack> context) {
        ResourceLocation name = ResourceLocationArgument.getId(context, "id");
        Id id = new Id(name.getNamespace(), name.getPath());
        Body body = Definitions.universe().body(id).orElse(null);
        if (body == null) {
            context.getSource().sendFailure(Component.literal("Unknown body " + id));
        }
        return body;
    }

    private static int observe(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ServerPlayer player = context.getSource().getPlayer();
        Body body = namedBody(context);
        if (player == null || body == null) {
            return 0;
        }
        if (!space.observe(player, body)) {
            context.getSource().sendFailure(Component.literal("The space dimension is missing"));
            return 0;
        }
        reply(context, "Orbiting " + body.name());
        return 1;
    }

    private static int body(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Body body = namedBody(context);
        if (body == null) {
            return 0;
        }
        SpacePos position = Definitions.universe().positionOf(body.id(), space.simulation().clock().time());
        reply(context, String.format(Locale.ROOT, "%s: radius %.0f, gravity %.2f m/s2, position %d %d %d",
                body.name(), body.radius(), body.surfaceGravity(), position.x(), position.y(), position.z()));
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
            context.getSource().sendSuccess(() -> Component.literal(event.type() + ", " + left + ": ")
                    .append(Exploration.describe(event.type(), event.anchor())), false);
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
        SpaceSimulation simulation = space.simulation();
        reply(context, String.format(Locale.ROOT, "tick %.3f ms (average of the last second), free objects %d,"
                        + " bodies %d", space.averageTickMillis(), space.objects().all().size(), Definitions.universe().bodies().size()));
        reply(context, String.format(Locale.ROOT, "stations %d, vehicles %d (%d travelling), visited sites %d (%d kept),"
                        + " active events %d", space.stations().registry().all().size(), space.vessels().all().size(),
                space.vessels().all().stream().filter(v -> v.state() instanceof VesselState.Travelling).count(),
                space.sites().all().size(), space.sites().all().stream().filter(Site::permanent).count(),
                space.events().running().size()));
        return 1;
    }

    private static int check(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<String> problems = new ArrayList<>(space.simulation().verify());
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
