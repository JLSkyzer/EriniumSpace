package fr.eriniumgroup.space.server;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.stations.StationMirror;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /space station …}. Créer et rejoindre une station demandent le niveau opérateur tant que la navette, qui
 * sera la voie normale, n'existe pas.
 */
final class StationCommands {
    private interface Action {
        int run(CommandContext<CommandSourceStack> context, SpaceServer space) throws CommandSyntaxException;
    }

    private StationCommands() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("station")
                .then(Commands.literal("list").executes(context -> run(context, StationCommands::list)))
                .then(Commands.literal("create").requires(Permissions.command("station.create", 0))
                        .then(Commands.argument("name", StringArgumentType.string())
                                .executes(context -> run(context, StationCommands::create))))
                .then(Commands.literal("go").requires(Permissions.command("station.go", 0))
                        .then(station().executes(context -> run(context, StationCommands::go))))
                .then(Commands.literal("info")
                        .then(station().executes(context -> run(context, StationCommands::info))))
                .then(Commands.literal("invite").then(station()
                        .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                .executes(context -> run(context, (c, s) -> member(c, s, true))))))
                .then(Commands.literal("kick").then(station()
                        .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                .executes(context -> run(context, (c, s) -> member(c, s, false))))))
                .then(Commands.literal("public").then(station()
                        .then(Commands.argument("open", BoolArgumentType.bool())
                                .executes(context -> run(context, StationCommands::open)))))
                .then(Commands.literal("rename").then(station()
                        .then(Commands.argument("newName", StringArgumentType.string())
                                .executes(context -> run(context, StationCommands::rename)))))
                .then(Commands.literal("delete").then(station()
                        .then(Commands.literal("confirm")
                                .executes(context -> run(context, StationCommands::delete)))))
                .then(Commands.literal("restore").requires(Permissions.command("station.restore", 3))
                        .then(station().executes(context -> run(context, StationCommands::restore))
                                .then(Commands.argument("backup", StringArgumentType.word())
                                        .suggests((context, builder) -> {
                                            SpaceServer space = SpaceServer.get();
                                            if (space != null) {
                                                space.simulation().backups().forEach(builder::suggest);
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> run(context, StationCommands::restore)))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> station() {
        return Commands.argument("station", StringArgumentType.string()).suggests((context, builder) -> {
            SpaceServer space = SpaceServer.get();
            if (space != null) {
                visible(context.getSource(), space).forEach(s -> builder.suggest(StringArgumentType
                        .escapeIfRequired(s.name())));
            }
            return builder.buildFuture();
        });
    }

    private static int run(CommandContext<CommandSourceStack> context, Action action) throws CommandSyntaxException {
        SpaceServer space = SpaceServer.get();
        if (space == null) {
            context.getSource().sendFailure(Component.literal("Erinium Space is disabled on this server"));
            return 0;
        }
        try {
            return action.run(context, space);
        } catch (IllegalArgumentException | SpaceRefusedException e) {
            context.getSource().sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
    }

    private static List<Station> visible(CommandSourceStack source, SpaceServer space) {
        ServerPlayer player = source.getPlayer();
        return player == null || source.hasPermission(2) ? space.stations().registry().all()
                : space.stations().registry().visibleTo(player.getUUID());
    }

    /** Par son nom (la sienne d'abord) ou par son identifiant. */
    private static Station named(CommandContext<CommandSourceStack> context, SpaceServer space) {
        String name = StringArgumentType.getString(context, "station");
        List<Station> matches = visible(context.getSource(), space).stream()
                .filter(s -> s.name().equalsIgnoreCase(name) || s.id().toString().equals(name)).toList();
        ServerPlayer player = context.getSource().getPlayer();
        if (player != null) {
            List<Station> own = matches.stream().filter(s -> s.owner().equals(player.getUUID())).toList();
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
    private static Station owned(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Station station = named(context, space);
        ServerPlayer player = context.getSource().getPlayer();
        if (player != null && !context.getSource().hasPermission(2) && !station.owner().equals(player.getUUID())) {
            throw new IllegalArgumentException("Only its owner can do that");
        }
        return station;
    }

    private static ServerPlayer player(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return context.getSource().getPlayerOrException();
    }

    private static void reply(CommandContext<CommandSourceStack> context, String text) {
        context.getSource().sendSuccess(() -> Component.literal(text), false);
    }

    private static String ownerName(SpaceServer space, CommandSourceStack source, UUID id) {
        return source.getServer().getProfileCache() == null ? id.toString()
                : source.getServer().getProfileCache().get(id).map(GameProfile::getName).orElse(id.toString());
    }

    private static int list(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<Station> stations = visible(context.getSource(), space);
        stations.forEach(s -> reply(context, s.name() + " - " + ownerName(space, context.getSource(), s.owner())
                + (s.open() ? ", public" : ", private") + ", around " + s.anchor().body()));
        if (stations.isEmpty()) {
            reply(context, "No station");
        }
        return stations.size();
    }

    private static int create(CommandContext<CommandSourceStack> context, SpaceServer space)
            throws CommandSyntaxException {
        ServerPlayer player = player(context);
        var around = space.viewpointOf(player);
        Body body = around == null ? null : Definitions.universe().body(around.body()).orElse(null);
        if (body == null) {
            throw new IllegalArgumentException("No body to orbit");
        }
        Station station = space.stations().create(player.getUUID(), StringArgumentType.getString(context, "name"),
                around);
        space.stations().sendTo(player, station);
        space.sendViewpoint(player);
        reply(context, "Station " + station.name() + " created around " + body.name());
        return 1;
    }

    private static int go(CommandContext<CommandSourceStack> context, SpaceServer space)
            throws CommandSyntaxException {
        ServerPlayer player = player(context);
        Station station = named(context, space);
        space.stations().sendTo(player, station);
        space.sendViewpoint(player);
        reply(context, "Docked at " + station.name());
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Station s = named(context, space);
        reply(context, s.name() + " (" + s.id() + "), owner " + ownerName(space, context.getSource(), s.owner())
                + ", " + (s.open() ? "public" : "private") + ", " + s.members().size() + " guest(s), around "
                + s.anchor().body());
        return 1;
    }

    private static int member(CommandContext<CommandSourceStack> context, SpaceServer space, boolean invite)
            throws CommandSyntaxException {
        Station station = owned(context, space);
        for (GameProfile profile : GameProfileArgument.getGameProfiles(context, "player")) {
            if (invite) {
                space.stations().registry().invite(station.id(), profile.getId());
            } else {
                space.stations().registry().dismiss(station.id(), profile.getId());
            }
            reply(context, profile.getName() + (invite ? " can now build at " : " no longer a guest of ")
                    + station.name());
        }
        return 1;
    }

    private static int open(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Station station = space.stations().registry().setOpen(owned(context, space).id(),
                BoolArgumentType.getBool(context, "open"));
        reply(context, station.name() + " is now " + (station.open() ? "public" : "private"));
        return 1;
    }

    private static int rename(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Station station = space.stations().registry().rename(owned(context, space).id(),
                StringArgumentType.getString(context, "newName"));
        reply(context, "Station renamed to " + station.name());
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Station station = owned(context, space);
        space.stations().delete(station);
        reply(context, "Station " + station.name() + " deleted");
        return 1;
    }

    private static int restore(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Station station = named(context, space);
        StationMirror source = space.simulation().mirror();
        if (context.getNodes().stream().anyMatch(node -> node.getNode().getName().equals("backup"))) {
            try {
                source = space.simulation().mirrorOf(StringArgumentType.getString(context, "backup"));
            } catch (IOException e) {
                throw new IllegalArgumentException("Cannot read that backup: " + e.getMessage());
            }
        }
        Stations.Restore result = space.stations().restore(station, source);
        reply(context, "Restored " + station.name() + ": " + result.placed() + " block(s) placed, "
                + result.kept() + " other block(s) left as they are");
        result.problems().forEach(p -> context.getSource().sendFailure(Component.literal(p)));
        return result.placed();
    }
}
