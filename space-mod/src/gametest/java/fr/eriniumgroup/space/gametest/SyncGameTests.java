package fr.eriniumgroup.space.gametest;

import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.CommandSource;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.VisibilityFilter;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.client.DestinationsReply;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.view.ViewCodec;
import fr.eriniumgroup.space.core.view.ViewData;
import fr.eriniumgroup.space.core.view.Fragments;
import fr.eriniumgroup.space.core.view.ViewSync;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.SpaceServer;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Ce que chaque client reçoit, relevé sur le canal d'un joueur, puis lu par le code du client. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SyncGameTests {
    static final Id SECRET = new Id(EriniumSpace.ID, "test_secret_vessel");
    static final Id MIRRORED = new Id(EriniumSpace.ID, "test_mirrored_region");
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final int PACKET_LIMIT = 256 * 1024;

    /** Les véhicules de ce type qui ne se montrent à personne, et les astres que le filtre cache. */
    static final Set<UUID> HIDDEN_VESSELS = new HashSet<>();
    static final Set<Id> HIDDEN_BODIES = new HashSet<>();
    /** La taille des données d'un véhicule de ce type qui en a de grosses, et ceux à qui le monde entier est offert. */
    static final Map<UUID, Integer> HEAVY = new HashMap<>();
    static final Set<UUID> MANY = new HashSet<>();

    static VesselType secretType() {
        return new VesselType() {
            @Override
            public Id id() {
                return SECRET;
            }

            @Override
            public boolean visibleTo(ServerPlayer player, Vessel vessel) {
                return !HIDDEN_VESSELS.contains(vessel.id());
            }

            @Override
            public CompoundTag clientData(ServerPlayer player, Vessel vessel) {
                CompoundTag data = new CompoundTag();
                data.putString("Note", "shown");
                if (HEAVY.containsKey(vessel.id())) {
                    data.putByteArray("Heavy", new byte[HEAVY.get(vessel.id())]);
                }
                return data;
            }
        };
    }

    /** Une liste de lieux bien plus longue qu'un paquet, pour les véhicules qu'on y met. */
    static DestinationType manyType() {
        return new DestinationType() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_many");
            }

            @Override
            public List<Destination> list(Vessel vessel) {
                return MANY.contains(vessel.id()) ? Collections.nCopies(2_500, Destination.orbit(HOME)) : List.of();
            }

            @Override
            public Optional<Anchor> anchor(String key, MotionContext context) {
                return Optional.empty();
            }

            @Override
            public Label name(String key) {
                return Label.literal(key);
            }
        };
    }

    static VisibilityFilter filter() {
        return new VisibilityFilter() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_filter");
            }

            @Override
            public boolean body(ServerPlayer player, Body body) {
                return !HIDDEN_BODIES.contains(body.id());
            }
        };
    }

    static RegionType mirroredType() {
        return new RegionType() {
            @Override
            public Id id() {
                return MIRRORED;
            }

            @Override
            public boolean mirrored() {
                return true;
            }
        };
    }

    private static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    /** Ce qui est parti vers ce joueur depuis le dernier relevé. */
    record Received(List<byte[]> views, List<byte[]> replies) {
        List<ViewSync.Change> changes() {
            return views.stream().flatMap(view -> ViewCodec.packet(view).changes().stream()).toList();
        }

        Optional<ViewSync.Change> change(ViewSync.Kind kind, Object id) {
            ViewSync.Entry entry = new ViewSync.Entry(kind, id.toString());
            return changes().stream().filter(c -> c.entry().equals(entry)).reduce((first, last) -> last);
        }
    }

    static Received received(ServerPlayer player) {
        return received(player, new int[1]);
    }

    /** Le même, en comptant les morceaux : les messages trop gros pour un paquet sont rassemblés comme le client le fait. */
    private static Received received(ServerPlayer player, int[] parts) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        Received received = new Received(new ArrayList<>(), new ArrayList<>());
        Fragments.Joiner joiner = new Fragments.Joiner();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundCustomPayloadPacket payload) {
                SpaceNetwork.view(payload.getIdentifier(), payload.getData()).ifPresent(received.views()::add);
                SpaceNetwork.reply(payload.getIdentifier(), payload.getData()).ifPresent(received.replies()::add);
                SpaceNetwork.part(payload.getIdentifier(), payload.getData()).ifPresent(part -> {
                    parts[0]++;
                    SpaceNetwork.joined(part, joiner).ifPresent(whole -> {
                        if (whole instanceof SpaceNetwork.View view) {
                            received.views().add(view.changes());
                        } else if (whole instanceof SpaceNetwork.Reply reply) {
                            received.replies().add(reply.reply());
                        }
                    });
                });
            }
        }
        return received;
    }

    static void sync(ServerPlayer player) {
        SpaceServer.get().syncView(player);
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static ViewData.ReplyData ask(ServerPlayer player, UUID vessel, Optional<Destination> to) {
        SpaceServer.get().handleRequest(player, ViewCodec.encode(new ViewData.RequestData(1, vessel, to)));
        return ViewCodec.reply(received(player).replies().get(0));
    }

    @GameTest(template = "empty", batch = "sync")
    public static void anInvisibleVesselIsInNoPacket(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        Vessel vessel = space.vessels().request(SECRET).owner(Owner.player(player.getUUID()))
                .at(Destination.orbit(HOME)).create();
        HIDDEN_VESSELS.add(vessel.id());
        sync(player);
        helper.assertTrue(received(player).change(ViewSync.Kind.VESSEL, vessel.id()).isEmpty(),
                "a hidden vessel was sent");

        // Un client modifié la demande par son identifiant : ni données ni ordre.
        Destination away = Destination.orbit(Id.parse("eriniumspace:cinder"));
        helper.assertTrue(ask(player, vessel.id(), Optional.empty()).refusal()
                .equals(Optional.of(SpaceRefusedException.NOT_ALLOWED)), "destinations of a hidden vessel");
        helper.assertTrue(ask(player, vessel.id(), Optional.of(away)).refusal()
                .equals(Optional.of(SpaceRefusedException.NOT_ALLOWED)), "a hidden vessel took an order");
        helper.assertTrue(space.vessels().get(vessel.id()).orElseThrow().state() instanceof VesselState.Parked,
                "the hidden vessel left");

        HIDDEN_VESSELS.remove(vessel.id());
        sync(player);
        ViewSync.Change shown = received(player).change(ViewSync.Kind.VESSEL, vessel.id()).orElseThrow();
        ViewData.VesselData data = ViewCodec.vessel(shown.value());
        helper.assertTrue(data.state().isPresent() && data.name().isPresent(), "fields are missing");
        sync(player);
        helper.assertTrue(received(player).change(ViewSync.Kind.VESSEL, vessel.id()).isEmpty(),
                "unchanged, yet sent again");

        ViewData.ReplyData travel = ask(player, vessel.id(), Optional.of(away));
        helper.assertTrue(travel.refusal().isEmpty(), "the owner was refused: " + travel.refusal());
        helper.assertTrue(space.vessels().get(vessel.id()).orElseThrow().state() instanceof VesselState.Travelling,
                "the vessel did not leave");

        HIDDEN_VESSELS.add(vessel.id());
        sync(player);
        ViewSync.Change gone = received(player).change(ViewSync.Kind.VESSEL, vessel.id()).orElseThrow();
        helper.assertTrue(gone.value() == null, "it was not withdrawn");

        HIDDEN_VESSELS.remove(vessel.id());
        space.vessels().remove(vessel.id());
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "sync_many", timeoutTicks = 200)
    public static void manyObjectsAreSentInSeveralPackets(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        // L'envoi de la connexion, à part : on relève celui qui suit.
        received(player);
        List<UUID> spawned = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            spawned.add(space.objects().spawn(TestDeclarations.PROBE,
                    new Anchor(Ref.body(HOME), Motion.fixed(1e7 + i, 0, 0)), new CompoundTag(),
                    Double.POSITIVE_INFINITY).id());
        }
        sync(player);
        Received received = received(player);
        List<ViewCodec.Packet> packets = received.views().stream().map(ViewCodec::packet).toList();
        helper.assertTrue(received.views().stream().allMatch(view -> view.length <= PACKET_LIMIT),
                "a packet is over the limit");
        Set<String> seen = new HashSet<>();
        received.changes().stream().filter(c -> c.entry().kind() == ViewSync.Kind.OBJECT)
                .forEach(c -> seen.add(c.entry().id()));
        helper.assertTrue(spawned.stream().allMatch(id -> seen.contains(id.toString())), "objects are missing");
        helper.assertTrue(packets.size() > 1, "a single packet");
        helper.assertTrue(packets.get(packets.size() - 1).last()
                && packets.stream().filter(ViewCodec.Packet::last).count() == 1, "the end of the update is unclear");
        spawned.forEach(id -> space.objects().remove(id));
        leave(helper, player);
        helper.succeed();
    }

    /** Un objet tourne autour d'un véhicule, par une orbite de Kepler attachée à lui. */
    @GameTest(template = "empty", batch = "sync_orbit_vessel")
    public static void anObjectOrbitsAVehicle(GameTestHelper helper) {
        SpaceService space = service(helper);
        Vessel ship = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
        SpaceObject moon = space.objects().spawn(TestDeclarations.PROBE, new Anchor(Ref.vessel(ship.id()),
                Motion.kepler(new fr.eriniumgroup.space.core.orbits.OrbitElements(1000, 0, 0, 0, 0, 0, 100))),
                new CompoundTag(), Double.POSITIVE_INFINITY);
        double now = space.time();
        fr.eriniumgroup.space.core.coordinates.Vec3d around = space.poseOf(Ref.object(moon.id()), now).orElseThrow()
                .position().relativeTo(space.poseOf(Ref.vessel(ship.id()), now).orElseThrow().position());
        fr.eriniumgroup.space.core.coordinates.Vec3d later = space.poseOf(Ref.object(moon.id()), now + 25)
                .orElseThrow().position()
                .relativeTo(space.poseOf(Ref.vessel(ship.id()), now + 25).orElseThrow().position());
        helper.assertTrue(Math.abs(around.length() - 1000) < 1e-3 && Math.abs(later.length() - 1000) < 1e-3,
                "not a thousand metres away: " + around.length() + ", " + later.length());
        helper.assertTrue(later.minus(around).length() > 1000, "it did not move around the vehicle");
        space.objects().remove(moon.id());
        space.vessels().remove(ship.id());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "sync_universe")
    public static void aNewBodyIsADifferenceAndAHiddenOneStaysHome(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        sync(player);
        received(player);
        Id rock = new Id(EriniumSpace.ID, "test_sync_rock");
        space.bodies().put(List.of(Body.builder(rock).radius(10).parent(HOME).build()));
        SpaceObject moored = space.objects().spawn(TestDeclarations.PROBE,
                new Anchor(Ref.body(rock), Motion.fixed(100, 0, 0)), new CompoundTag(), Double.POSITIVE_INFINITY);
        sync(player);
        Received next = received(player);
        List<ViewSync.Change> astral = next.changes().stream().filter(c -> c.entry().kind() == ViewSync.Kind.BODY
                || c.entry().kind() == ViewSync.Kind.SYSTEM).toList();
        helper.assertTrue(astral.size() == 1 && astral.get(0).entry().id().equals(rock.toString()),
                "expected the new body alone: " + astral.stream().map(ViewSync.Change::entry).toList());

        // Cacher un astre cache aussi ce qui tourne autour.
        HIDDEN_BODIES.add(rock);
        sync(player);
        Received hidden = received(player);
        helper.assertTrue(hidden.change(ViewSync.Kind.BODY, rock).map(c -> c.value() == null).orElse(false),
                "the hidden body stayed");
        helper.assertTrue(hidden.change(ViewSync.Kind.OBJECT, moored.id()).map(c -> c.value() == null)
                .orElse(false), "what orbits it stayed");
        HIDDEN_BODIES.remove(rock);
        space.objects().remove(moored.id());
        space.bodies().remove(rock, RemovalPolicy.REFUSE);
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "sync_client")
    public static void theClientReadsWhatTheServerSends(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        List<byte[]> asked = new ArrayList<>();
        ClientView client = new ClientView(asked::add, space::time);
        int[] told = new int[1];
        client.listen(() -> told[0]++);
        Vessel vessel = space.vessels().request(SECRET).owner(Owner.player(player.getUUID()))
                .name(Label.literal("gt sync")).at(Destination.orbit(HOME)).create();
        SpacePos there = space.poseOf(Ref.body(HOME)).orElseThrow().position();
        space.viewpoints().set(player, Pose.at(there));
        sync(player);
        received(player).views().forEach(client::receive);

        helper.assertTrue(client.universe().body(HOME).isPresent(), "the client has no universe");
        VesselView seen = client.vessels().stream().filter(v -> v.id().equals(vessel.id())).findFirst().orElseThrow();
        helper.assertTrue(seen.name().equals(Optional.of(Label.literal("gt sync")))
                && seen.clientData().getString("Note").equals("shown"), "the vessel arrived incomplete");
        double apart = client.poseOf(vessel.ref()).orElseThrow().position()
                .distanceTo(space.poseOf(vessel.ref()).orElseThrow().position());
        helper.assertTrue(apart < 1, "the client places the vessel " + apart + " m away");
        helper.assertTrue(client.viewpoint().map(at -> at.position().distanceTo(there) < 1).orElse(false),
                "the chosen viewpoint is lost");
        helper.assertTrue(told[0] > 0, "the listener was not told");

        DestinationsReply[] reply = new DestinationsReply[1];
        client.requestDestinations(vessel.id()).thenAccept(answer -> reply[0] = answer);
        asked.forEach(request -> SpaceServer.get().handleRequest(player, request));
        received(player).replies().forEach(client::reply);
        helper.assertTrue(reply[0] != null && reply[0].accepted(), "no answer for the destinations");

        space.viewpoints().clear(player);
        helper.assertTrue(space.viewpoints().positionOf(helper.getLevel(), player.blockPosition()).isPresent(),
                "the overworld has no place in space");
        helper.assertTrue(space.viewpoints().lastPositionOf(player.getUUID()).isPresent(), "no last position");
        UUID id = player.getUUID();
        leave(helper, player);
        helper.assertTrue(space.viewpoints().lastPositionOf(id).isPresent(), "forgotten with the departure");
        space.vessels().remove(vessel.id());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "sync_mirror", timeoutTicks = 600)
    public static void aMirroredRegionIsSentInMiniature(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerLevel world = helper.getLevel();
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos corner = helper.absolutePos(new BlockPos(1, 50, 1));
        Region region = space.regions().request(MIRRORED).at(new Id("minecraft", "overworld"),
                List.of(new Box(corner.getX(), corner.getY(), corner.getZ(), corner.getX() + 7, corner.getY() + 7,
                        corner.getZ() + 7))).create();
        world.setBlockAndUpdate(corner, Blocks.GOLD_BLOCK.defaultBlockState());
        world.getChunkSource().save(true);
        helper.succeedWhen(() -> {
            sync(player);
            // La différence n'est envoyée qu'une fois : on relit tout.
            SpaceServer.get().forgetView(player);
            sync(player);
            ViewData.RegionData data = ViewCodec.region(
                    received(player).change(ViewSync.Kind.REGION, region.id()).orElseThrow().value());
            helper.assertTrue(data.miniature().map(shape -> shape.length > 1).orElse(false), "no miniature yet");
            space.regions().remove(region.id());
            world.setBlockAndUpdate(corner, Blocks.AIR.defaultBlockState());
            leave(helper, player);
        });
    }

    /** Les clients ne sont pas tous servis au même tick. */
    @GameTest(template = "empty", batch = "sync_spread", timeoutTicks = 100)
    public static void playersAreNotAllSentToInTheSameTick(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer first = TestPlayers.connected(helper);
        ServerPlayer second = TestPlayers.connected(helper);
        received(first);
        received(second);
        Vessel vessel = space.vessels().request(SECRET).at(Destination.orbit(HOME)).create();
        long[] at = {-1, -1};
        helper.onEachTick(() -> {
            if (at[0] < 0 && received(first).change(ViewSync.Kind.VESSEL, vessel.id()).isPresent()) {
                at[0] = helper.getTick();
            }
            if (at[1] < 0 && received(second).change(ViewSync.Kind.VESSEL, vessel.id()).isPresent()) {
                at[1] = helper.getTick();
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(at[0] >= 0 && at[1] >= 0, "not sent yet");
            helper.assertTrue(at[0] != at[1], "both players were sent to on tick " + at[0]);
            space.vessels().remove(vessel.id());
            leave(helper, first);
            leave(helper, second);
        });
    }

    /** Au-delà du débit, un paquet n'est même plus lu, et les réponses cessent. */
    @GameTest(template = "empty", batch = "sync_flood")
    public static void floodedRequestsAreNotRead(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.connected(helper);
        received(player);
        int limit = SpaceConfig.REQUESTS_PER_SECOND.get();
        for (int i = 0; i < limit; i++) {
            SpaceServer.get().handleRequest(player, new byte[] {1});
        }
        ViewData.ReplyData after = ask(player, UUID.randomUUID(), Optional.of(Destination.orbit(HOME)));
        helper.assertTrue(after.refusal().equals(Optional.of(SpaceRefusedException.BUSY)),
                "unreadable packets do not count: " + after.refusal());
        byte[] request = ViewCodec.encode(new ViewData.RequestData(2, UUID.randomUUID(), Optional.empty()));
        for (int i = 0; i < 1000; i++) {
            SpaceServer.get().handleRequest(player, request);
        }
        int replies = received(player).replies().size();
        helper.assertTrue(replies <= limit, replies + " replies to a flood");

        // La liste des destinations coûte bien plus qu'un ordre de départ : son débit est plus bas.
        ServerPlayer other = TestPlayers.connected(helper);
        received(other);
        int answered = 0;
        for (int i = 0; i < limit; i++) {
            if (!ask(other, UUID.randomUUID(), Optional.empty()).refusal()
                    .equals(Optional.of(SpaceRefusedException.BUSY))) {
                answered++;
            }
        }
        helper.assertTrue(answered <= limit / 2, answered + " destination lists in the same second");
        leave(helper, player);
        leave(helper, other);
        helper.succeed();
    }

    /** Une donnée qu'on ne sait pas écrire ne prive pas un joueur de tout le reste. */
    @GameTest(template = "empty", batch = "sync_huge")
    public static void oneUnwritableDatumDoesNotFailTheWholeUpdate(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        received(player);
        CompoundTag data = new CompoundTag();
        data.putBoolean("Huge", true);
        Vessel huge = space.vessels().request(TestDeclarations.SHIP).owner(Owner.player(player.getUUID())).data(data)
                .at(Destination.orbit(HOME)).create();
        Vessel plain = space.vessels().request(SECRET).at(Destination.orbit(HOME)).create();
        try {
            sync(player);
        } catch (RuntimeException e) {
            helper.fail("the whole update failed: " + e);
        } finally {
            space.vessels().remove(huge.id());
        }
        Received received = received(player);
        space.vessels().remove(plain.id());
        helper.assertTrue(received.change(ViewSync.Kind.VESSEL, plain.id()).isPresent(), "the rest was not sent");
        helper.assertTrue(received.change(ViewSync.Kind.VESSEL, huge.id()).isPresent(),
                "the vessel itself was lost with its datum");
        leave(helper, player);
        helper.succeed();
    }

    /** Un astre caché à un joueur ne se lit pas non plus par les commandes. */
    @GameTest(template = "empty", batch = "sync_commands")
    public static void commandsDoNotTellWhatIsHidden(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.connected(helper);
        Id cinder = Id.parse("eriniumspace:cinder");
        List<String> said = new ArrayList<>();
        CommandSource ears = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                said.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        MinecraftServer server = helper.getLevel().getServer();
        CommandSourceStack asPlayer = server.createCommandSourceStack().withSource(ears).withEntity(player)
                .withPermission(0);
        HIDDEN_BODIES.add(cinder);
        try {
            server.getCommands().performPrefixedCommand(asPlayer, "space bodies");
            String listed = String.join("\n", said);
            helper.assertTrue(listed.contains("eriniumspace:home"), "nothing listed: " + listed);
            helper.assertTrue(!listed.contains("eriniumspace:cinder"), "the hidden body is listed");
            said.clear();
            server.getCommands().performPrefixedCommand(asPlayer, "space body eriniumspace:cinder");
            String told = String.join("\n", said);
            helper.assertTrue(told.contains("Unknown body") && !told.contains("radius"), "told: " + told);
            var dispatcher = server.getCommands().getDispatcher();
            String suggested = dispatcher.getCompletionSuggestions(dispatcher.parse("space body ", asPlayer)).join()
                    .getList().toString();
            helper.assertTrue(suggested.contains("eriniumspace:home") && !suggested.contains("cinder"),
                    "suggested: " + suggested);
            said.clear();
            server.getCommands().performPrefixedCommand(asPlayer.withPermission(4), "space bodies");
            helper.assertTrue(String.join("\n", said).contains("eriniumspace:cinder"), "hidden from an operator");
        } finally {
            HIDDEN_BODIES.remove(cinder);
        }
        leave(helper, player);
        helper.succeed();
    }

    // Rien n'est coupé ni laissé de côté pour sa taille

    @GameTest(template = "empty", batch = "sync_big", timeoutTicks = 200)
    public static void aThingBiggerThanAPacketArrivesInPieces(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        Vessel vessel = space.vessels().request(SECRET).owner(Owner.player(player.getUUID()))
                .at(Destination.orbit(HOME)).create();
        // Plus qu'un paquet de Minecraft (1 Mio) et que la borne de lecture d'un bloc d'avant (16 Mio).
        int heavy = 17 << 20;
        HEAVY.put(vessel.id(), heavy);
        sync(player);
        int[] parts = new int[1];
        Received received = received(player, parts);
        ViewSync.Change change = received.change(ViewSync.Kind.VESSEL, vessel.id()).orElseThrow(
                () -> new GameTestAssertException("the heavy vessel was not sent"));
        helper.assertTrue(parts[0] > 1, "sent in " + parts[0] + " parts");
        ClientView client = new ClientView(request -> {
        }, space::time);
        received.views().forEach(client::receive);
        helper.assertTrue(client.vessels().stream().anyMatch(seen -> seen.id().equals(vessel.id())
                && seen.clientData().getByteArray("Heavy").length == heavy), "the client did not read it");
        helper.assertTrue(change.value().length > heavy, "shorter than its data");
        HEAVY.remove(vessel.id());
        space.vessels().remove(vessel.id());
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "sync_big", timeoutTicks = 200)
    public static void everyDestinationIsListedHoweverMany(GameTestHelper helper) {
        SpaceService space = service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        Vessel vessel = space.vessels().request(SECRET).owner(Owner.player(player.getUUID()))
                .at(Destination.orbit(HOME)).create();
        MANY.add(vessel.id());
        sync(player);
        received(player);
        SpaceServer.get().handleRequest(player, ViewCodec.encode(
                new ViewData.RequestData(1, vessel.id(), Optional.empty())));
        ViewData.ReplyData reply = ViewCodec.reply(received(player).replies().get(0));
        helper.assertTrue(reply.entries().size() >= 2_500, reply.entries().size() + " destinations");
        MANY.remove(vessel.id());
        space.vessels().remove(vessel.id());
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "sync_big_request", timeoutTicks = 200)
    public static void aRequestBiggerThanAPacketIsRebuiltWithinTheSetLimit(GameTestHelper helper) {
        service(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        byte[] request = ViewCodec.encode(new ViewData.RequestData(7, UUID.randomUUID(),
                Optional.of(new Destination(new Id(EriniumSpace.ID, "test_many"), "k".repeat(70_000)))));
        sendInParts(player, request);
        helper.assertTrue(received(player).replies().stream().map(ViewCodec::reply)
                .anyMatch(reply -> reply.number() == 7), "no answer to the rebuilt request");
        Settings.hold(SpaceConfig.MAX_REQUEST_BYTES, 40_000);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "the setting"))
                .thenIdle(25)
                .thenExecute(() -> {
                    received(player);
                    sendInParts(player, request);
                    helper.assertTrue(received(player).replies().isEmpty(), "rebuilt beyond the limit");
                    Settings.release(SpaceConfig.MAX_REQUEST_BYTES);
                    leave(helper, player);
                })
                .thenSucceed();
    }

    private static void sendInParts(ServerPlayer player, byte[] request) {
        List<byte[]> parts = Fragments.split(request, 30_000);
        for (int i = 0; i < parts.size(); i++) {
            SpaceServer.get().handleRequestPart(player, 1, i, parts.size(), parts.get(i));
        }
    }

    @GameTest(template = "empty", batch = "sync_big", timeoutTicks = 100)
    public static void aVeilsDataOfAnySizeCrosses(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.connected(helper);
        received(player);
        CompoundTag data = new CompoundTag();
        data.putByteArray("Heavy", new byte[3 << 20]);
        ResourceLocation world = helper.getLevel().dimension().location();
        SpaceNetwork.transit(player, SpaceNetwork.TRANSIT_ABORT, world, null, data);
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        Fragments.Joiner joiner = new Fragments.Joiner();
        List<SpaceNetwork.Transit> whole = new ArrayList<>();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundCustomPayloadPacket payload) {
                SpaceNetwork.part(payload.getIdentifier(), payload.getData())
                        .flatMap(part -> SpaceNetwork.joined(part, joiner))
                        .ifPresent(read -> whole.add((SpaceNetwork.Transit) read));
            }
        }
        helper.assertTrue(whole.size() == 1 && whole.get(0).data().getByteArray("Heavy").length == 3 << 20,
                "the veil did not arrive whole: " + whole.size());
        leave(helper, player);
        helper.succeed();
    }
}
