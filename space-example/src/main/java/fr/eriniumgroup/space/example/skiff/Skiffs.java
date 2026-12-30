package fr.eriniumgroup.space.example.skiff;

import fr.eriniumgroup.space.example.server.Say;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.vessels.BodyCause;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.content.ExampleContent;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * The skiff, as a vessel: its type for the engine, and the commands that make one and send it somewhere.
 *
 * <p>Everything here goes through the public API ({@code VesselService}, {@code PilotableBody}); the craft itself,
 * its model and its flight rules, are AxionEngine content named by {@link #type()}'s {@code definition}.
 */
public final class Skiffs {
    /** The names the definition gives its stores and its socket ({@code axion/definitions/skiff.json}). */
    public static final String FUEL = "fuel";
    public static final String BATTERY = "battery";
    public static final String SOCKET = "anchor";
    /** How close a skiff must be to dock to another, in blocks. */
    private static final double REACH = 12;
    /** How far from a launch pad a skiff is put on it, in blocks. */
    private static final int PAD_RADIUS = 6;

    private Skiffs() {
    }

    /** The vessel type to declare in {@code RegisterSpaceEvent}. */
    public static VesselType type() {
        return new VesselType() {
            @Override
            public Id id() {
                return Ids.SKIFF;
            }

            /** The engine makes the craft from this AxionEngine definition; without AxionEngine there is none. */
            @Override
            public Optional<Id> definition(Vessel vessel) {
                return Optional.of(Ids.id("skiff"));
            }

            @Override
            public int crewCapacity(Vessel vessel) {
                return 2;
            }

            /** A new craft starts with full tanks; a loaded one keeps what it had. */
            @Override
            public void bodyAttached(MinecraftServer server, Vessel vessel, VesselBody body, BodyCause cause) {
                if (cause.equals(BodyCause.CREATED) && body instanceof PilotableBody craft) {
                    craft.energy().ifPresent(energy -> energy.stores()
                            .forEach(store -> craft.setEnergy(store.name(), store.capacity())));
                }
            }

            /** What the client shows on its display: the stores' charge and where the autopilot is going. */
            @Override
            public CompoundTag clientData(ServerPlayer player, Vessel vessel) {
                CompoundTag data = new CompoundTag();
                SpaceService space = SpaceApi.require(player.server);
                space.vessels().bodyOf(vessel.id()).filter(PilotableBody.class::isInstance)
                        .map(PilotableBody.class::cast).flatMap(PilotableBody::energy)
                        .ifPresent(energy -> energy.stores().forEach(store -> data.putDouble(store.name(),
                                store.capacity() > 0 ? store.amount() / store.capacity() : 0)));
                Autopilot.target(vessel).ifPresent(target -> data.putString("Target", target.toString()));
                return data;
            }
        };
    }

    /** {@return the stores of this vessel's craft, empty when it has none (AxionEngine absent or not yet loaded)} */
    public static List<EnergyReading.Store> stores(SpaceService space, Vessel vessel) {
        return space.vessels().bodyOf(vessel.id()).filter(PilotableBody.class::isInstance)
                .map(PilotableBody.class::cast).flatMap(PilotableBody::energy).map(EnergyReading::stores)
                .orElse(List.of());
    }

    /**
     * Makes a skiff standing on a surface: on the nearest launch pad if there is one, or beside the player.
     *
     * @param owner the player who owns it
     * @param at    where to put it, as a world position of the player's dimension
     */
    public static Vessel spawn(SpaceService space, ServerPlayer owner, WorldPos at) {
        Id dimension = Ids.of(owner.level().dimension());
        Body body = space.universe().bodyByDimension(dimension)
                .orElseThrow(() -> new IllegalArgumentException("No body has a surface in " + dimension));
        Surface surface = body.surfaces().stream().filter(one -> one.dimension().equals(dimension)).findFirst()
                .orElseThrow();
        return space.vessels().request(Ids.SKIFF).owner(Owner.player(owner.getUUID()))
                .name(Label.literal(owner.getGameProfile().getName() + "'s skiff"))
                .landed(body.id(), surface.id(), at).create();
    }

    /** Where to put a skiff for this player: over the nearest launch pad within reach, else a few blocks ahead. */
    public static WorldPos spot(ServerPlayer player) {
        BlockPos pad = BlockPos.betweenClosedStream(player.blockPosition().offset(-PAD_RADIUS, -3, -PAD_RADIUS),
                        player.blockPosition().offset(PAD_RADIUS, 3, PAD_RADIUS))
                .filter(pos -> player.level().getBlockState(pos).is(ExampleContent.LAUNCH_PAD.get()))
                .min(Comparator.comparingDouble(pos -> pos.distSqr(player.blockPosition())))
                .map(BlockPos::immutable).orElse(null);
        Vec3 position;
        if (pad != null) {
            position = new Vec3(pad.getX() + 0.5, pad.getY() + 0.6, pad.getZ() + 0.5);
        } else {
            Vec3 look = player.getLookAngle();
            Vec3 ahead = new Vec3(look.x, 0, look.z).normalize().scale(4);
            position = new Vec3(player.getX() + ahead.x, player.getY() + 0.2, player.getZ() + ahead.z);
        }
        return new WorldPos(Ids.of(player.level().dimension()), new Vec3d(position.x, position.y, position.z),
                Quat.IDENTITY);
    }

    /** {@return the skiff this player owns and is aboard, or else the first one they own} */
    public static Optional<Vessel> of(SpaceService space, ServerPlayer player) {
        List<Vessel> mine = space.vessels().ownedBy(Owner.player(player.getUUID())).stream()
                .filter(vessel -> vessel.type().equals(Ids.SKIFF)).map(Vessel.class::cast).toList();
        return mine.stream().filter(vessel -> vessel.crew().stream()
                .anyMatch(member -> member.entity().equals(player.getUUID()))).findFirst()
                .or(() -> mine.stream().findFirst());
    }

    /** Sets or clears the body the autopilot flies this skiff to. */
    public static void goTo(SpaceService space, Vessel vessel, Optional<Id> body) {
        CompoundTag data = vessel.data().copy();
        body.ifPresentOrElse(id -> data.putString(Autopilot.TARGET, id.toString()),
                () -> data.remove(Autopilot.TARGET));
        space.vessels().setData(vessel.id(), data);
        if (body.isEmpty()) {
            Autopilot.release(space, vessel);
        }
    }

    /** Ties this skiff's rope to the nearest other skiff within reach. */
    public static DockResult dock(SpaceService space, ServerPlayer player, Vessel vessel) {
        PilotableBody mine = space.vessels().bodyOf(vessel.id()).filter(PilotableBody.class::isInstance)
                .map(PilotableBody.class::cast).orElse(null);
        if (mine == null) {
            return DockResult.NO_BODY;
        }
        WorldPos here = mine.location();
        Vessel nearest = space.vessels().all().stream()
                .filter(other -> other.type().equals(Ids.SKIFF) && !other.id().equals(vessel.id()))
                .filter(other -> space.vessels().bodyOf(other.id()).map(VesselBody::location)
                        .filter(there -> there.dimension().equals(here.dimension())
                                && there.position().minus(here.position()).length() <= REACH).isPresent())
                .min(Comparator.comparingDouble(other -> space.vessels().bodyOf(other.id()).orElseThrow().location()
                        .position().minus(here.position()).length()))
                .orElse(null);
        return nearest == null ? DockResult.UNREACHABLE
                : space.vessels().dock(player, vessel.id(), SOCKET, nearest.id(), SOCKET);
    }

    // The commands: /space skiff ...

    /** The {@code /space skiff} command, to put under {@code /space}. */
    public static LiteralArgumentBuilder<CommandSourceStack> commands() {
        return literal("skiff").requires(source -> source.hasPermission(2))
                .then(literal("spawn").executes(context -> run(context, Skiffs::spawnCommand)))
                .then(literal("board").executes(context -> run(context, (c, s) -> board(c, s, CrewMember.PILOT)))
                        .then(literal("passenger").executes(
                                context -> run(context, (c, s) -> board(c, s, CrewMember.PASSENGER)))))
                .then(literal("goto").then(net.minecraft.commands.Commands.argument("body",
                                ResourceLocationArgument.id())
                        .suggests((context, builder) -> {
                            Optional.ofNullable(net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer())
                                    .flatMap(SpaceApi::of).ifPresent(space -> space.universe().bodies()
                                            .forEach(body -> builder.suggest(body.id().toString())));
                            return builder.buildFuture();
                        })
                        .executes(context -> run(context, Skiffs::goCommand))))
                .then(literal("stop").executes(context -> run(context, Skiffs::stopCommand)))
                .then(literal("dock").executes(context -> run(context, Skiffs::dockCommand)))
                .then(literal("undock").executes(context -> run(context, Skiffs::undockCommand)));
    }

    private interface Action {
        int run(CommandContext<CommandSourceStack> context, SpaceService space) throws CommandSyntaxException;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return net.minecraft.commands.Commands.literal(name);
    }

    private static int run(CommandContext<CommandSourceStack> context, Action action) throws CommandSyntaxException {
        SpaceService space = SpaceApi.of(context.getSource().getServer()).orElse(null);
        if (space == null) {
            context.getSource().sendFailure(Say.of("not_running", "Erinium Space is not running on this server"));
            return 0;
        }
        return action.run(context, space);
    }

    private static void reply(CommandContext<CommandSourceStack> context, Component text) {
        context.getSource().sendSuccess(() -> text, false);
    }

    private static Vessel mine(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        return of(space, player).orElseThrow(() -> new IllegalArgumentException("You own no skiff: /space skiff spawn"));
    }

    private static int spawnCommand(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Vessel skiff = spawn(space, player, spot(player));
        reply(context, Say.of("skiff.made", "Skiff made (%1$s); /space skiff board to take the seat", skiff.id()));
        return 1;
    }

    private static int board(CommandContext<CommandSourceStack> context, SpaceService space, Id role)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Vessel skiff = mine(context, space);
        if (!space.vessels().board(skiff.id(), player, role)) {
            context.getSource().sendFailure(Say.of("skiff.no_seat", "Could not take the seat: is the craft there yet?"));
            return 0;
        }
        reply(context, Say.of("skiff.aboard", "Aboard as %1$s", role.path()));
        return 1;
    }

    private static int goCommand(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        var name = ResourceLocationArgument.getId(context, "body");
        Id id = new Id(name.getNamespace(), name.getPath());
        if (space.universe().body(id).isEmpty()) {
            context.getSource().sendFailure(Say.of("unknown_body", "Unknown body %1$s", id));
            return 0;
        }
        goTo(space, mine(context, space), Optional.of(id));
        reply(context, Say.of("skiff.autopilot", "The autopilot flies to %1$s; it never fights a pilot at the wheel", id));
        return 1;
    }

    private static int stopCommand(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        goTo(space, mine(context, space), Optional.empty());
        reply(context, Say.of("skiff.autopilot_off", "Autopilot off"));
        return 1;
    }

    private static int dockCommand(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        DockResult result = dock(space, player, mine(context, space));
        reply(context, Say.of("skiff.dock", "Dock: %1$s", Component.translatableWithFallback("eriniumspace.command.dock." + result.reason().path(),
                result.reason().path())));
        return result.equals(DockResult.DOCKED) ? 1 : 0;
    }

    private static int undockCommand(CommandContext<CommandSourceStack> context, SpaceService space)
            throws CommandSyntaxException {
        boolean freed = space.vessels().undock(context.getSource().getPlayerOrException(),
                mine(context, space).id(), SOCKET);
        reply(context, freed ? Say.of("skiff.untied", "Rope untied") : Say.of("skiff.not_tied", "Nothing was tied"));
        return freed ? 1 : 0;
    }
}
