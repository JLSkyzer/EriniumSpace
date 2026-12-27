package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.VesselDepartEvent;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.Looks;
import fr.eriniumgroup.space.example.common.SiteKey;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.network.ExampleNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Les navettes : la cabine, le pas de tir, le sas, la console et les voyages. Une navette reste où elle est tant
 * qu'on ne l'envoie pas ailleurs ; aucun rappel n'est instantané.
 */
@Temporary(until = "AxionEngine M13", reason = "cabine immobile, téléportée d'un lieu à l'autre, en attendant que les "
        + "véhicules volent avec AxionEngine")
public final class Shuttles {
    private static final int HALF = 3;
    private static final int HEIGHT = 4;
    /** Dans les données d'une cabine, sa navette. */
    private static final String VESSEL = "Vessel";
    private static final String RETURN_PAD = "ReturnPad";

    private Shuttles() {
    }

    public static VesselType type() {
        return new VesselType() {
            @Override
            public Id id() {
                return Ids.SHUTTLE;
            }

            /** Son propriétaire, et depuis la cabine. */
            @Override
            public boolean mayCommand(ServerPlayer player, Vessel vessel) {
                return owns(vessel, player.getUUID()) && boarded(player).map(Vessel::id)
                        .map(vessel.id()::equals).orElse(false);
            }

            @Override
            public void arrived(MinecraftServer server, Vessel vessel) {
                Shuttles.arrived(server, vessel.id());
            }
        };
    }

    private static boolean owns(Vessel vessel, UUID player) {
        return vessel.owner().filter(Owner.player(player)::equals).isPresent();
    }

    /** La navette de ce joueur : l'exemple ne lui en donne qu'une. */
    public static Optional<Vessel> ownedBy(MinecraftServer server, UUID player) {
        return Game.space(server).vessels().ownedBy(Owner.player(player)).stream()
                .filter(vessel -> vessel.type().equals(Ids.SHUTTLE)).map(Vessel.class::cast).findFirst();
    }

    static List<Vessel> all(MinecraftServer server) {
        return Game.space(server).vessels().all().stream().filter(vessel -> vessel.type().equals(Ids.SHUTTLE))
                .map(Vessel.class::cast).toList();
    }

    private static Optional<Vessel> get(MinecraftServer server, UUID id) {
        return Game.space(server).vessels().get(id);
    }

    // Cabine

    private static Optional<Region> cabinOf(MinecraftServer server, UUID vessel) {
        return Game.regions(server, Ids.CABIN).stream()
                .filter(region -> region.data().getUUID(VESSEL).equals(vessel)).findFirst();
    }

    /** La cabine de cette navette, prise dans l'espace à sa première utilisation. */
    private static Region cabin(MinecraftServer server, Vessel vessel) {
        Region known = cabinOf(server, vessel.id()).orElse(null);
        if (known != null) {
            return known;
        }
        CompoundTag data = new CompoundTag();
        data.putUUID(VESSEL, vessel.id());
        // Ancrée à la navette : qui s'y tient voit l'univers depuis elle, à quai comme en route.
        return Game.space(server).regions().request(Ids.CABIN).inSpace(Ids.SPACE, 1, 1)
                .owner(vessel.owner().orElse(null)).name(vessel.name())
                .anchor(new Anchor(vessel.ref(), Motion.still())).data(data).create();
    }

    private static boolean inside(Region cabin, BlockPos pos) {
        BlockPos floor = Game.dock(cabin);
        return Math.abs(pos.getX() - floor.getX()) <= HALF && Math.abs(pos.getZ() - floor.getZ()) <= HALF
                && pos.getY() >= floor.getY() && pos.getY() <= floor.getY() + HEIGHT;
    }

    /** La navette dont la cabine entoure ce joueur. */
    public static Optional<Vessel> boarded(ServerPlayer player) {
        if (!Game.inSpace(player)) {
            return Optional.empty();
        }
        return Game.here(player, Ids.CABIN).filter(cabin -> inside(cabin, player.blockPosition()))
                .flatMap(cabin -> get(player.server, cabin.data().getUUID(VESSEL)));
    }

    private static void buildCabin(ServerLevel level, BlockPos floor) {
        level.getChunkAt(floor);
        BlockPos console = floor.offset(0, 1, 1 - HALF);
        if (level.getBlockState(console).is(ExampleContent.NAV_CONSOLE.get())) {
            return;
        }
        BlockState hull = Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        for (int x = -HALF; x <= HALF; x++) {
            for (int y = 0; y <= HEIGHT; y++) {
                for (int z = -HALF; z <= HALF; z++) {
                    boolean wall = Math.abs(x) == HALF || Math.abs(z) == HALF;
                    BlockState state = Blocks.AIR.defaultBlockState();
                    if (y == 0) {
                        // Plancher vitré au centre : un astre sous la navette reste visible.
                        state = wall ? hull : Math.abs(x) <= 1 && Math.abs(z) <= 1 ? glass
                                : Blocks.SMOOTH_STONE.defaultBlockState();
                    } else if (y == HEIGHT) {
                        state = Math.abs(x) <= 1 && Math.abs(z) <= 1 ? glass
                                : Math.abs(x) == 2 && Math.abs(z) == 2 ? Blocks.SEA_LANTERN.defaultBlockState() : hull;
                    } else if (wall) {
                        boolean window = y >= 2 && Math.min(Math.abs(x), Math.abs(z)) <= 1;
                        state = window ? glass : hull;
                    }
                    level.setBlock(floor.offset(x, y, z), state, 2);
                }
            }
        }
        level.setBlock(console, ExampleContent.NAV_CONSOLE.get().defaultBlockState()
                .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH), 2);
        for (int y = 1; y <= 2; y++) {
            level.setBlock(floor.offset(0, y, HALF), ExampleContent.AIRLOCK.get().defaultBlockState(), 2);
        }
    }

    /** Met ce joueur dans la cabine : déplacé, et compté dans l'équipage. */
    private static void enter(ServerPlayer player, Vessel vessel) {
        MinecraftServer server = player.server;
        ServerLevel space = Game.spaceLevel(server);
        Region cabin = cabin(server, vessel);
        BlockPos floor = Game.dock(cabin);
        buildCabin(space, floor);
        Areas.sent(player);
        Vec3 at = Arrival.near(space, floor.above(), floor, Vec3.atBottomCenterOf(floor.above()));
        player.teleportTo(space, at.x, at.y, at.z, 180, 0);
        player.resetFallDistance();
        leave(player);
        Game.space(server).vessels().board(vessel.id(), player,
                owns(vessel, player.getUUID()) ? CrewMember.PILOT : CrewMember.PASSENGER);
    }

    /** Ce joueur n'est plus de l'équipage d'aucune navette. */
    static void leave(ServerPlayer player) {
        SpaceService space = Game.space(player.server);
        space.vessels().vesselOf(player.getUUID()).filter(vessel -> vessel.type().equals(Ids.SHUTTLE))
                .ifPresent(vessel -> space.vessels().leave(vessel.id(), player.getUUID()));
    }

    // Destinations

    static Component name(MinecraftServer server, Destination destination) {
        SpaceService space = Game.space(server);
        if (destination.type().equals(Destination.ORBIT)) {
            Component body = space.universe().body(Id.parse(destination.key())).map(b -> Game.text(b.name()))
                    .orElseGet(() -> Component.literal(destination.key()));
            return Component.translatable("destination." + EriniumSpaceExample.ID + ".orbit", body);
        }
        if (destination.type().equals(Ids.PLACE)) {
            return SiteKey.read(destination.key()).map(key -> Game.text(Sites.name(server, key)))
                    .orElseGet(() -> Component.translatable("destination." + EriniumSpaceExample.ID + ".lost"));
        }
        if (destination.type().equals(Destination.REGION)) {
            return Stations.get(server, UUID.fromString(destination.key()))
                    .map(station -> Game.text(station.name()))
                    .orElseGet(() -> Component.translatable("destination." + EriniumSpaceExample.ID + ".lost"));
        }
        return Component.literal(destination.key());
    }

    private static Component remaining(SpaceService space, double universeSeconds) {
        double rate = space.timeRate();
        return rate == 0 ? Game.message("time_frozen")
                : Component.literal(Game.duration(universeSeconds / rate));
    }

    private static Component remaining(SpaceService space, VesselState.Travelling leg) {
        return remaining(space, leg.arrival() - space.time());
    }

    /** La planète de l'Overworld, à défaut le premier astre qui n'est pas une étoile. */
    static Body home(Universe universe) {
        return universe.bodyByDimension(Ids.of(Level.OVERWORLD))
                .or(() -> universe.bodies().stream().filter(b -> !b.type().equals(Body.STAR)).findFirst())
                .orElseThrow(() -> new IllegalStateException("the universe has no planet"));
    }

    private static boolean exists(MinecraftServer server, Destination at) {
        SpaceService space = Game.space(server);
        if (at.type().equals(Destination.ORBIT)) {
            return space.universe().body(Id.parse(at.key())).isPresent();
        }
        if (at.type().equals(Destination.REGION)) {
            return Stations.get(server, UUID.fromString(at.key())).isPresent();
        }
        return at.type().equals(Ids.PLACE) && SiteKey.read(at.key())
                .map(key -> Sites.find(server, key.name()).isPresent()).orElse(false);
    }

    /**
     * Un lieu qui n'existe plus (station supprimée, épave disparue, astre retiré d'un pack) renvoie la navette au-dessus
     * de sa planète.
     */
    private static Vessel repaired(MinecraftServer server, Vessel vessel) {
        boolean lost = vessel.state() instanceof VesselState.Parked parked && !exists(server, parked.at())
                || vessel.state() instanceof VesselState.Free;
        if (!lost) {
            return vessel;
        }
        SpaceService space = Game.space(server);
        return space.vessels().park(vessel.id(), Destination.orbit(home(space.universe()).id()));
    }

    private static Vessel vesselFor(ServerPlayer player, Destination where) {
        Optional<Vessel> known = ownedBy(player.server, player.getUUID());
        if (known.isPresent()) {
            return repaired(player.server, known.get());
        }
        return Game.space(player.server).vessels().request(Ids.SHUTTLE).owner(Owner.player(player.getUUID()))
                .name(Label.literal(player.getGameProfile().getName() + "'s shuttle")).at(where).create();
    }

    /** Une demande du joueur qu'un mod ou une limite refuse : il le sait, rien d'autre ne change. */
    private static void unlessRefused(ServerPlayer player, Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            Game.tell(player, "shuttle.refused");
            EriniumSpaceExample.LOGGER.info("Shuttle request of {} refused: {}", player.getGameProfile().getName(),
                    e.getMessage());
        }
    }

    // Pas de tir

    public static void padUsed(ServerPlayer player, ServerLevel level, BlockPos pos) {
        padUsed(player, level, pos, ExampleNetwork.reaches(player));
    }

    /** {@code entry} : masquer le changement de monde par un passage plutôt que téléporter aussitôt. */
    public static void padUsed(ServerPlayer player, ServerLevel level, BlockPos pos, boolean entry) {
        Game.running().ifPresent(space -> {
            if (!space.transits().pending(player.getUUID())) {
                unlessRefused(player, () -> usePad(player, level, pos, entry));
            }
        });
    }

    private static void usePad(ServerPlayer player, ServerLevel level, BlockPos pos, boolean entry) {
        MinecraftServer server = player.server;
        Destination here;
        if (level.dimension() == Ids.SPACE_LEVEL) {
            // Le pont d'observation n'est nulle part : son pas de tir ramène chez soi.
            if (Game.at(level, pos, Ids.DECK).isPresent()) {
                goHome(player);
                return;
            }
            Region station = Game.at(level, pos, Ids.STATION).orElse(null);
            Region site = Game.at(level, pos, Ids.SITE).orElse(null);
            if (site != null) {
                here = new Destination(Ids.PLACE, site.data().getString("Place"));
            } else if (station != null && Stations.mayVisit(server, station, player.getUUID())) {
                here = Destination.region(station.id());
            } else {
                Game.tell(player, "pad.nowhere");
                return;
            }
        } else {
            Body body = Game.space(server).universe().bodyByDimension(Ids.of(level.dimension())).orElse(null);
            if (body == null) {
                Game.tell(player, "pad.unreachable");
                return;
            }
            here = Destination.orbit(body.id());
        }
        SpaceService space = Game.space(server);
        Vessel vessel = vesselFor(player, here);
        if (vessel.state() instanceof VesselState.Travelling leg) {
            Game.tell(player, "shuttle.yours_in_flight", name(server, leg.to()), remaining(space, leg));
        } else if (vessel.state() instanceof VesselState.Parked parked && parked.at().equals(here)) {
            board(player, level, pos, vessel, entry);
        } else {
            Vessel called = space.vessels().travel(vessel.id(), here);
            Game.tell(player, "shuttle.called",
                    remaining(space, (VesselState.Travelling) called.state()));
        }
    }

    /** Ceux qui se tiennent sur le pas de tir avec le propriétaire partent avec lui, et eux seuls. */
    private static void board(ServerPlayer owner, ServerLevel from, BlockPos pad, Vessel vessel, boolean entry) {
        ServerLevel space = Game.spaceLevel(owner.server);
        if (space == null) {
            Game.tell(owner, "shuttle.no_space");
            return;
        }
        List<ServerPlayer> party = new ArrayList<>(from.players().stream()
                .filter(p -> p != owner && !p.isSpectator() && p.blockPosition().equals(pad)).toList());
        party.add(0, owner);
        // Le départ d'un astre masque le changement de monde ; chez soi on embarque sur-le-champ.
        if (!entry || from.dimension() == Level.OVERWORLD) {
            takeAboard(party, from, pad, vessel);
            return;
        }
        CompoundTag effect = new CompoundTag();
        effect.putBoolean("air", Game.space(owner.server).universe().bodyByDimension(Ids.of(from.dimension()))
                .map(Looks::hasAir).orElse(false));
        Region cabin = cabin(owner.server, vessel);
        passage(owner, party, space, Game.dock(cabin), Ids.ASCENT, effect,
                p -> stillBoarding(p, owner.getUUID(), from, pad, vessel),
                passengers -> takeAboard(passengers, from, pad, vessel));
    }

    /** Un passage masqué par un effet ; s'il est abandonné, le joueur qui l'a demandé est prévenu. */
    private static void passage(ServerPlayer asker, List<ServerPlayer> party, ServerLevel to, BlockPos at, Id effect,
            CompoundTag data, Predicate<ServerPlayer> valid, Consumer<List<ServerPlayer>> move) {
        MinecraftServer server = asker.server;
        Game.space(server).transits().request(to, at).passengers(party).preload(2).effect(effect, data)
                .validIf((Entity entity) -> entity instanceof ServerPlayer p && p.isAlive() && valid.test(p))
                .mover(moved -> move.accept(moved.stream().map(ServerPlayer.class::cast).toList()))
                .start().thenAccept(moved -> {
                    ServerPlayer still = server.getPlayerList().getPlayer(asker.getUUID());
                    if (moved.isEmpty() && still != null) {
                        Game.tell(still, "shuttle.entry_aborted");
                    }
                });
    }

    private static boolean stillBoarding(ServerPlayer player, UUID owner, ServerLevel from, BlockPos pad,
            Vessel vessel) {
        Vessel now = ownedBy(player.server, owner).orElse(null);
        if (now == null || !now.id().equals(vessel.id()) || !now.state().equals(vessel.state())
                || !from.getBlockState(pad).is(ExampleContent.LAUNCH_PAD.get())) {
            return false;
        }
        return player.getUUID().equals(owner) ? player.blockPosition().closerThan(pad, 8)
                : player.blockPosition().equals(pad);
    }

    private static void takeAboard(List<ServerPlayer> party, ServerLevel from, BlockPos pad, Vessel vessel) {
        for (ServerPlayer player : party) {
            // Seul un départ de l'Overworld dit où y revenir.
            if (from.dimension() == Level.OVERWORLD) {
                rememberPad(player, from, pad);
            }
            enter(player, vessel);
        }
    }

    // Retour

    private static CompoundTag persisted(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        CompoundTag kept = data.getCompound(Player.PERSISTED_NBT_TAG);
        data.put(Player.PERSISTED_NBT_TAG, kept);
        return kept;
    }

    private static void rememberPad(ServerPlayer player, ServerLevel level, BlockPos pad) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Dimension", Ids.of(level.dimension()).toString());
        tag.putLong("Pos", pad.asLong());
        persisted(player).put(EriniumSpaceExample.ID + ":" + RETURN_PAD, tag);
    }

    private static void stepOnto(ServerPlayer player, ServerLevel level, BlockPos pad) {
        Vec3 at = Arrival.byPad(level, pad);
        player.teleportTo(level, at.x, at.y, at.z, 90, 0);
        player.resetFallDistance();
    }

    /** Au pas de tir du dernier départ s'il existe encore, sinon au point de réapparition. */
    static void goHome(ServerPlayer player) {
        MinecraftServer server = player.server;
        leave(player);
        Areas.sent(player);
        CompoundTag tag = persisted(player).getCompound(EriniumSpaceExample.ID + ":" + RETURN_PAD);
        if (tag.contains("Dimension")) {
            ServerLevel level = server.getLevel(Ids.level(Id.parse(tag.getString("Dimension"))));
            BlockPos pos = BlockPos.of(tag.getLong("Pos"));
            if (level != null) {
                level.getChunkAt(pos);
                if (level.getBlockState(pos).is(ExampleContent.LAUNCH_PAD.get())) {
                    stepOnto(player, level, pos);
                    return;
                }
            }
        }
        // Un lit dans l'espace ne compte pas : on rentre sur une planète.
        BlockPos bed = player.getRespawnPosition();
        ServerLevel level = player.getRespawnDimension() == Ids.SPACE_LEVEL ? null
                : server.getLevel(player.getRespawnDimension());
        Vec3 at = level == null || bed == null ? null : Player
                .findRespawnPositionAndUseSpawnBlock(level, bed, player.getRespawnAngle(), player.isRespawnForced(), true)
                .orElse(null);
        if (at == null) {
            level = server.overworld();
            BlockPos spawn = level.getSharedSpawnPos();
            level.getChunkAt(spawn);
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn);
            at = Arrival.near(level, top, top, Vec3.atBottomCenterOf(top));
        }
        player.teleportTo(level, at.x, at.y, at.z, 0, 0);
        player.resetFallDistance();
    }

    /** Renvoie chez lui qui n'a plus le droit d'être où il est. */
    static void evict(ServerPlayer player) {
        Game.tell(player, "station.no_access");
        goHome(player);
    }

    // Atterrissage

    /** Le pas de tir du point d'arrivée d'un astre, construit sur le sol s'il manque, et son aire protégée. */
    public static BlockPos landingPad(ServerLevel level, Surface surface) {
        SpaceService space = Game.space(level.getServer());
        Id dimension = Ids.of(level.dimension());
        Region known = Game.regions(level.getServer(), Ids.LANDING).stream()
                .filter(region -> region.dimension().equals(dimension)).findFirst().orElse(null);
        if (known != null) {
            BlockPos pad = BlockPos.of(known.data().getLong("Pad"));
            BlockPos restored = Arrival.restorePad(level, pad);
            if (!restored.equals(pad)) {
                space.regions().setBoxes(known.id(), List.of(guarded(restored)));
                CompoundTag data = known.data();
                data.putLong("Pad", restored.asLong());
                space.regions().setData(known.id(), data);
            }
            return restored;
        }
        int x = surface.arrivalX();
        int z = surface.arrivalZ();
        level.getChunk(x >> 4, z >> 4);
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        if (ground < level.getMinBuildHeight()) {
            ground = surface.entryY();
        }
        BlockPos pad = new BlockPos(x, ground + 1, z);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(pad.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlockAndUpdate(pad.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
        level.setBlockAndUpdate(pad, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        CompoundTag data = new CompoundTag();
        data.putLong("Pad", pad.asLong());
        space.regions().request(Ids.LANDING).at(dimension, List.of(guarded(pad)))
                .name(Label.translatable("block." + EriniumSpaceExample.ID + ".launch_pad")).data(data).create();
        return pad;
    }

    /** Le volume où l'on ne casse, ne pose et ne pousse rien : 5 par 5, du socle à trois blocs au-dessus. */
    private static Box guarded(BlockPos pad) {
        return new Box(pad.getX() - 2, pad.getY() - 1, pad.getZ() - 2, pad.getX() + 2, pad.getY() + 3,
                pad.getZ() + 2);
    }

    // Sas

    public static void airlockUsed(ServerPlayer player) {
        airlockUsed(player, ExampleNetwork.reaches(player));
    }

    public static void airlockUsed(ServerPlayer player, boolean entry) {
        Game.running().ifPresent(space -> {
            if (!space.transits().pending(player.getUUID())) {
                unlessRefused(player, () -> useAirlock(player, entry));
            }
        });
    }

    private static void useAirlock(ServerPlayer player, boolean entry) {
        MinecraftServer server = player.server;
        SpaceService space = Game.space(server);
        Vessel vessel = boarded(player).map(v -> repaired(server, v)).orElse(null);
        if (vessel == null) {
            return;
        }
        if (vessel.state() instanceof VesselState.Travelling leg) {
            Game.tell(player, "shuttle.in_flight", name(server, leg.to()), remaining(space, leg));
            return;
        }
        Destination at = ((VesselState.Parked) vessel.state()).at();
        if (at.type().equals(Destination.REGION)) {
            Region station = Stations.get(server, UUID.fromString(at.key())).orElse(null);
            if (station == null || !Stations.mayVisit(server, station, player.getUUID())) {
                refused(player, vessel, "station.no_access");
                return;
            }
            leave(player);
            Stations.sendTo(player, station);
        } else if (at.type().equals(Ids.PLACE)) {
            disembark(player, vessel, at.key());
        } else {
            Body body = space.universe().body(Id.parse(at.key())).orElseThrow();
            Surface surface = body.surfaces().stream().findFirst().orElse(null);
            if (surface == null) {
                refused(player, vessel, "shuttle.no_surface", Game.text(body.name()));
            } else if (surface.dimension().equals(Ids.of(Level.OVERWORLD))) {
                goHome(player);
            } else {
                land(player, vessel, body, surface, entry);
            }
        }
    }

    /** Un passager ne pilote pas : quand le sas ne mène nulle part, il le ramène chez lui. */
    private static void refused(ServerPlayer player, Vessel vessel, String key, Object... args) {
        Game.tell(player, key, args);
        if (!owns(vessel, player.getUUID())) {
            goHome(player);
        }
    }

    private static void disembark(ServerPlayer player, Vessel vessel, String key) {
        Sites.Opened site = Sites.open(player.server, key).orElse(null);
        if (site == null) {
            refused(player, vessel, "site.gone");
            return;
        }
        if (Sites.building(site)) {
            Game.tell(player, "site.building");
        }
        // Un lieu qui vient d'être découvert se bâtit sur plusieurs ticks : on y envoie le joueur quand il est fini.
        UUID who = player.getUUID();
        MinecraftServer server = player.server;
        Sites.whenReady(site, built -> {
            ServerPlayer there = server.getPlayerList().getPlayer(who);
            // Encore à bord de la même navette, restée au même endroit : sinon le joueur est parti pendant la pose.
            if (there == null || boarded(there)
                    .filter(v -> v.id().equals(vessel.id()) && v.state().equals(vessel.state())).isEmpty()) {
                return;
            }
            if (!built) {
                refused(there, vessel, "site.gone");
                return;
            }
            leave(there);
            Areas.sent(there);
            stepOnto(there, Game.spaceLevel(server), site.pad());
        });
    }

    private static void land(ServerPlayer player, Vessel vessel, Body body, Surface surface, boolean entry) {
        MinecraftServer server = player.server;
        ServerLevel level = server.getLevel(Ids.level(surface.dimension()));
        if (level == null) {
            refused(player, vessel, "shuttle.no_dimension", surface.dimension().toString());
            return;
        }
        Consumer<ServerPlayer> down = who -> {
            leave(who);
            Areas.sent(who);
            stepOnto(who, level, landingPad(level, surface));
        };
        if (!entry) {
            down.accept(player);
            return;
        }
        CompoundTag effect = new CompoundTag();
        effect.putBoolean("exit", false);
        effect.putString("body", body.id().toString());
        // Encore à bord de la même navette, restée au même endroit.
        passage(player, List.of(player), level, new BlockPos(surface.arrivalX(), 0, surface.arrivalZ()),
                TransitService.ATMOSPHERE, effect,
                p -> boarded(p).filter(v -> v.id().equals(vessel.id()) && v.state().equals(vessel.state()))
                        .isPresent(),
                passengers -> passengers.forEach(down));
    }

    // Console et voyages

    public static void consoleUsed(ServerPlayer player) {
        Game.running().ifPresent(space -> {
            Vessel vessel = boarded(player).map(v -> repaired(player.server, v)).orElse(null);
            if (vessel == null) {
                return;
            }
            if (vessel.state() instanceof VesselState.Travelling leg) {
                Game.tell(player, "shuttle.in_flight", name(player.server, leg.to()), remaining(space, leg));
            } else if (!owns(vessel, player.getUUID())) {
                Game.tell(player, "shuttle.not_owner");
            } else {
                ExampleNetwork.openMap(player, vessel.id());
            }
        });
    }

    /** Ce que la carte propose à une navette. */
    static List<Destination> destinations(MinecraftServer server, Vessel vessel) {
        SpaceService space = Game.space(server);
        List<Destination> targets = new ArrayList<>();
        space.universe().bodies().forEach(body -> targets.add(Destination.orbit(body.id())));
        vessel.owner().filter(owner -> owner.provider().equals(Owner.PLAYER)).ifPresent(owner -> Stations
                .visibleTo(server, UUID.fromString(owner.key())).stream().limit(100)
                .forEach(station -> targets.add(Destination.region(station.id()))));
        space.poseOf(vessel.ref()).map(Pose::position)
                .ifPresent(from -> targets.addAll(Sites.listed(server, from)));
        if (vessel.state() instanceof VesselState.Parked parked && !targets.contains(parked.at())) {
            targets.add(parked.at());
        }
        return targets;
    }

    /** Les refus propres à l'exemple, et l'annonce du cap à bord. */
    public static final class Departures {
        @SubscribeEvent(priority = EventPriority.LOW)
        public void check(VesselDepartEvent event) {
            Vessel vessel = event.vessel();
            if (!vessel.type().equals(Ids.SHUTTLE)) {
                return;
            }
            Game.running().ifPresent(space -> {
                MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
                if (!accepted(server, vessel, event.to())) {
                    event.setCanceled(true);
                }
            });
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void announce(VesselDepartEvent event) {
            if (event.vessel().type().equals(Ids.SHUTTLE)) {
                Game.running().ifPresent(space -> {
                    MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
                    Component course = name(server, event.to());
                    Component time = remaining(space, event.duration());
                    aboard(server, event.vessel()).forEach(p -> Game.tell(p, "shuttle.course", course, time));
                });
            }
        }
    }

    private static boolean accepted(MinecraftServer server, Vessel vessel, Destination to) {
        if (vessel.state() instanceof VesselState.Parked parked && parked.at().equals(to)) {
            return false;
        }
        if (to.type().equals(Destination.ORBIT)) {
            return true;
        }
        if (to.type().equals(Ids.PLACE)) {
            return Sites.genuine(server, to.key());
        }
        if (!to.type().equals(Destination.REGION)) {
            return false;
        }
        Region station = Stations.get(server, UUID.fromString(to.key())).orElse(null);
        return station != null && vessel.owner().filter(owner -> owner.provider().equals(Owner.PLAYER))
                .map(owner -> Stations.mayVisit(server, station, UUID.fromString(owner.key()))).orElse(false);
    }

    private static List<ServerPlayer> aboard(MinecraftServer server, Vessel vessel) {
        ServerLevel space = Game.spaceLevel(server);
        Region cabin = cabinOf(server, vessel.id()).orElse(null);
        return space == null || cabin == null ? List.of() : space.players().stream()
                .filter(player -> inside(cabin, player.blockPosition())).toList();
    }

    /** Prévient les occupants et le propriétaire d'une navette arrivée. */
    private static void arrived(MinecraftServer server, UUID id) {
        Vessel here = get(server, id).map(v -> repaired(server, v)).orElse(null);
        if (here == null || !(here.state() instanceof VesselState.Parked parked)) {
            return;
        }
        List<ServerPlayer> told = new ArrayList<>(aboard(server, here));
        here.owner().filter(owner -> owner.provider().equals(Owner.PLAYER))
                .map(owner -> server.getPlayerList().getPlayer(UUID.fromString(owner.key())))
                .filter(owner -> !told.contains(owner)).ifPresent(told::add);
        Component name = name(server, parked.at());
        told.forEach(player -> Game.tell(player, "shuttle.arrived", name));
    }

    /**
     * Une fois par seconde : les navettes dont le lieu a disparu rentrent, et qui a quitté une cabine n'est plus de
     * son équipage.
     */
    static void tick(MinecraftServer server) {
        SpaceService space = Game.space(server);
        for (Vessel vessel : all(server)) {
            Vessel now = repaired(server, vessel);
            for (CrewMember member : now.crew()) {
                ServerPlayer player = server.getPlayerList().getPlayer(member.entity());
                if (player != null && !boarded(player).map(Vessel::id).map(now.id()::equals).orElse(false)
                        && !space.transits().pending(player.getUUID())) {
                    space.vessels().leave(now.id(), member.entity());
                }
            }
        }
    }

    /** Garde les passagers dans leur cabine : la région les retient dans la parcelle, ceci dans les murs. */
    static void keepAboard(ServerPlayer player, Region cabin) {
        if (!inside(cabin, player.blockPosition())) {
            get(player.server, cabin.data().getUUID(VESSEL)).ifPresent(vessel -> enter(player, vessel));
        }
    }

    // Stations

    /** Fonde une station autour de l'astre que survole la navette, qui s'y amarre. */
    public static Region foundStation(ServerPlayer player, String wanted) {
        MinecraftServer server = player.server;
        SpaceService space = Game.space(server);
        Vessel vessel = boarded(player).map(v -> repaired(server, v)).orElse(null);
        if (vessel == null || !owns(vessel, player.getUUID())) {
            throw new IllegalArgumentException("message." + EriniumSpaceExample.ID + ".core.aboard");
        }
        if (!(vessel.state() instanceof VesselState.Parked parked) || !parked.at().type().equals(Destination.ORBIT)) {
            throw new IllegalArgumentException("message." + EriniumSpaceExample.ID + ".core.orbit");
        }
        Body body = space.universe().body(Id.parse(parked.at().key())).orElseThrow();
        String name = wanted != null ? wanted : player.getGameProfile().getName() + " " + (Stations.all(server)
                .stream().filter(station -> Stations.owns(station, player.getUUID())).count() + 1);
        Region station = Stations.create(player, name, body);
        space.vessels().park(vessel.id(), Destination.region(station.id()));
        Game.tell(player, "station.founded", Game.text(station.name()));
        return station;
    }
}
