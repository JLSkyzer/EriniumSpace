package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.VesselBoardEvent;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les sièges d'un engin et l'équipage de son véhicule ne font qu'un. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionSeatGameTests {
    private static final String SEAT = "conducteur";
    /** Le siège de conduite vaut le poste de pilote. */
    private static final Id ROLE = CrewMember.PILOT;

    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void sittingBoardsAndLeavingLeaves(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Crew crew = new Crew(helper, 10);
        helper.startSequence()
                .thenWaitUntil(crew.site::loaded)
                .thenExecute(crew::land)
                .thenWaitUntil(crew.site::embodied)
                .thenExecute(() -> {
                    helper.assertTrue(crew.site.body().sit(SEAT, crew.player), "not seated");
                    helper.assertTrue(crew.members().equals(List.of(new CrewMember(crew.player.getUUID(), ROLE))),
                            "crew " + crew.members());
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    crew.player.stopRiding();
                    helper.assertTrue(crew.player.getVehicle() == null, "still seated");
                    helper.assertTrue(crew.members().isEmpty(), "crew after leaving " + crew.members());
                    crew.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void aRefusedPlayerDoesNotSit(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Crew crew = new Crew(helper, 11);
        VesselService vessels = crew.site.vessels;
        helper.startSequence()
                .thenWaitUntil(crew.site::loaded)
                .thenExecute(crew::land)
                .thenWaitUntil(crew.site::embodied)
                .thenExecute(() -> {
                    CompoundTag data = new CompoundTag();
                    data.putBoolean("Refuse", true);
                    vessels.setData(crew.site.id, data);
                    crew.refused(helper, "a rule that says no");
                    data = new CompoundTag();
                    data.putBoolean("Throw", true);
                    vessels.setData(crew.site.id, data);
                    crew.refused(helper, "a rule that throws");
                    vessels.setData(crew.site.id, new CompoundTag());
                    Consumer<VesselBoardEvent> no = event -> {
                        if (event.vessel().id().equals(crew.site.id)) {
                            event.setCanceled(true);
                        }
                    };
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselBoardEvent.class, no);
                    try {
                        crew.refused(helper, "a cancelled event");
                    } finally {
                        MinecraftForge.EVENT_BUS.unregister(no);
                    }
                    vessels.transfer(crew.site.id, Owner.player(UUID.randomUUID()));
                    crew.refused(helper, "somebody else's vessel");
                    crew.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void boardSeatsTheEntity(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Crew crew = new Crew(helper, 12, TestDeclarations.TWO_SEATS);
        VesselService vessels = crew.site.vessels;
        Id guest = new Id(EriniumSpace.ID, "test_guest");
        Pig[] pig = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(crew.site::loaded)
                .thenExecute(crew::land)
                .thenWaitUntil(crew.site::embodied)
                .thenExecute(() -> {
                    helper.assertTrue(vessels.board(crew.site.id, crew.player, guest), "not aboard");
                    // Aucun siège ne donne ce poste : il s'assoit où l'on ne conduit pas.
                    helper.assertTrue(crew.site.body().occupant("passager").equals(Optional.of(crew.player.getUUID())),
                            "not seated by board");
                    helper.assertTrue(crew.members().equals(List.of(new CrewMember(crew.player.getUUID(), guest))),
                            "the role given to board was lost: " + crew.members());
                    vessels.leave(crew.site.id, crew.player);
                    helper.assertTrue(crew.player.getVehicle() == null && crew.members().isEmpty(),
                            "not out: " + crew.members());

                    pig[0] = EntityType.PIG.create(helper.getLevel());
                    WorldPos near = crew.site.at(3);
                    pig[0].moveTo(near.position().x(), near.position().y(), near.position().z(), 0, 0);
                    helper.getLevel().addFreshEntity(pig[0]);
                    helper.assertTrue(vessels.board(crew.site.id, pig[0], guest), "the pig is not aboard");
                    helper.assertTrue(pig[0].getVehicle() != null, "the pig is not seated");
                    pig[0].discard();
                    helper.assertTrue(crew.members().isEmpty(), "a removed animal stays aboard");
                    crew.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void theCrewSurvivesARelog(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Crew crew = new Crew(helper, 13);
        UUID who = crew.player.getUUID();
        helper.startSequence()
                .thenWaitUntil(crew.site::loaded)
                .thenExecute(crew::land)
                .thenWaitUntil(crew.site::embodied)
                .thenExecute(() -> helper.assertTrue(crew.site.body().sit(SEAT, crew.player), "not seated"))
                .thenIdle(20)
                .thenExecute(crew::disconnect)
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(crew.members().equals(List.of(new CrewMember(who, ROLE))),
                            "crew while away " + crew.members());
                    crew.player = TestPlayers.connected(helper, who);
                })
                .thenWaitUntil(() -> helper.assertTrue(crew.player.getVehicle() != null, "not seated again"))
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(crew.members().equals(List.of(new CrewMember(who, ROLE))),
                            "crew after coming back " + crew.members());
                    crew.close();
                })
                .thenSucceed();
    }

    /** Débarqué pendant son absence, un joueur ne retrouve pas son siège. */
    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void whoWasPutOffWhileAwayIsNotSeatedAgain(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Crew crew = new Crew(helper, 14);
        UUID who = crew.player.getUUID();
        helper.startSequence()
                .thenWaitUntil(crew.site::loaded)
                .thenExecute(crew::land)
                .thenWaitUntil(crew.site::embodied)
                .thenExecute(() -> helper.assertTrue(crew.site.body().sit(SEAT, crew.player), "not seated"))
                .thenIdle(20)
                .thenExecute(crew::disconnect)
                .thenExecute(() -> {
                    crew.site.vessels.leave(crew.site.id, who);
                    crew.player = TestPlayers.connected(helper, who);
                })
                .thenIdle(60)
                .thenExecute(() -> {
                    helper.assertTrue(crew.player.getVehicle() == null, "seated again");
                    helper.assertTrue(crew.members().isEmpty(), "crew " + crew.members());
                    crew.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void inFlightTheDefaultRuleKeepsThePilotSeated(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Crew crew = new Crew(helper, 15);
        helper.startSequence()
                .thenWaitUntil(crew.site::loaded)
                .thenExecute(crew::land)
                .thenWaitUntil(crew.site::embodied)
                .thenExecute(() -> helper.assertTrue(crew.site.body().sit(SEAT, crew.player), "not seated"))
                .thenIdle(10)
                .thenExecute(() -> {
                    VesselState landed = crew.site.vessel().state();
                    // Aucune zone de vol ne met encore un véhicule en vol (tâche 6) : l'état est posé à la main.
                    state(crew.site, new VesselState.Flying(Ref.system(StarSystem.DEFAULT), Vec3d.ZERO,
                            crew.site.at(0).orientation(), Vec3d.ZERO, crew.site.at(0)));
                    crew.player.setShiftKeyDown(true);
                    crew.player.stopRiding();
                    boolean kept = crew.player.getVehicle() != null;
                    state(crew.site, landed);
                    helper.assertTrue(kept, "left the seat in flight");
                    helper.assertTrue(crew.members().size() == 1, "crew " + crew.members());
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    crew.player.setShiftKeyDown(true);
                    crew.player.stopRiding();
                    helper.assertTrue(crew.player.getVehicle() == null, "cannot leave on the ground");
                    helper.assertTrue(crew.members().isEmpty(), "crew " + crew.members());
                    crew.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void removingTheVesselFreesTheSeats(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Crew crew = new Crew(helper, 16);
        helper.startSequence()
                .thenWaitUntil(crew.site::loaded)
                .thenExecute(crew::land)
                .thenWaitUntil(crew.site::embodied)
                .thenExecute(() -> helper.assertTrue(crew.site.body().sit(SEAT, crew.player), "not seated"))
                .thenIdle(10)
                .thenExecute(() -> {
                    crew.site.vessels.remove(crew.site.id);
                    helper.assertTrue(crew.player.getVehicle() == null, "still seated");
                    helper.assertTrue(crew.site.vessels.vesselOf(crew.player.getUUID()).isEmpty(), "still aboard");
                    crew.close();
                })
                .thenSucceed();
    }

    /** Sans AxionEngine, monter et descendre ne touchent que l'équipage, comme au lot 1. */
    @GameTest(template = "empty", batch = "seats", timeoutTicks = 800)
    public static void boardingAlsoWorksWithoutABody(GameTestHelper helper) {
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 17);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> {
                    site.land(TestDeclarations.NO_CRAFT);
                    ServerPlayer player = TestPlayers.connected(helper);
                    helper.assertTrue(site.vessels.board(site.id, player, ROLE), "not aboard");
                    helper.assertTrue(site.vessel().crew().size() == 1, "crew " + site.vessel().crew());
                    site.vessels.leave(site.id, player);
                    helper.assertTrue(site.vessel().crew().isEmpty(), "crew " + site.vessel().crew());
                    player.server.getPlayerList().remove(player);
                    site.close();
                })
                .thenSucceed();
    }

    private static void state(AxionBodyGameTests.Site site, VesselState state) {
        try {
            Field field = site.vessels.getClass().getDeclaredField("fleet");
            field.setAccessible(true);
            Fleet fleet = (Fleet) field.get(site.vessels);
            fleet.update(fleet.get(site.id).orElseThrow().withState(state));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Un véhicule à soi et son pilote, à côté. */
    private static final class Crew {
        private final AxionBodyGameTests.Site site;
        private ServerPlayer player;

        private final Id type;

        private Crew(GameTestHelper helper, int number) {
            this(helper, number, TestDeclarations.CRAFT);
        }

        private Crew(GameTestHelper helper, int number, Id type) {
            this.type = type;
            this.site = new AxionBodyGameTests.Site(helper, number);
            this.player = TestPlayers.connected(helper);
        }

        private void land() {
            site.land(type);
            site.vessels.transfer(site.id, Owner.player(player.getUUID()));
            WorldPos near = site.at(3);
            player.teleportTo(site.level, near.position().x(), near.position().y(), near.position().z(), 0, 0);
        }

        private List<CrewMember> members() {
            return site.vessels.get(site.id).map(Vessel::crew).orElse(List.of());
        }

        private void refused(GameTestHelper helper, String why) {
            helper.assertTrue(!site.body().sit(SEAT, player), "seated despite " + why);
            helper.assertTrue(player.getVehicle() == null && members().isEmpty(), "aboard despite " + why);
        }

        private void disconnect() {
            player.server.getPlayerList().remove(player);
        }

        private void close() {
            disconnect();
            site.close();
        }
    }
}
