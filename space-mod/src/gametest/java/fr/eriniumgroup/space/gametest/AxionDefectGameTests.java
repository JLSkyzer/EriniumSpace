package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.AtmosphereExitEvent;
import fr.eriniumgroup.space.api.event.VesselBodyAttachedEvent;
import fr.eriniumgroup.space.api.event.VesselLeaveEvent;
import fr.eriniumgroup.space.api.event.VesselSeatEvent;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les défauts relevés à la relecture du pont : chacun reproduit par un essai tombé avant sa correction. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionDefectGameTests {
    private static final String DRIVER = "conducteur";
    private static final String PASSENGER = "passager";
    private static final Id HOME = Id.parse("eriniumspace:home");

    /** Un équipier sans joueur reste à son bord quand les chunks de l'engin se déchargent. */
    @GameTest(template = "empty", batch = "defects_unload", timeoutTicks = 2000)
    public static void aMobCrewSurvivesAChunkUnload(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 20);
        Pig[] pig = new Pig[1];
        UUID[] who = new UUID[1];
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.TWO_SEATS))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    pig[0] = pig(site, 3);
                    who[0] = pig[0].getUUID();
                    helper.assertTrue(site.vessels.board(site.id, pig[0], CrewMember.PASSENGER), "not aboard");
                    helper.assertTrue(pig[0].getVehicle() != null, "not seated");
                })
                .thenIdle(20)
                .thenExecute(site::unforce)
                .thenWaitUntil(() -> site.gone(key[0]))
                .thenWaitUntil(() -> helper.assertTrue(
                        pig[0].getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK, "the pig is still loaded"))
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(aboard(site, who[0]), "the pig left the crew at unload: " + site.vessel().crew());
                    site.force();
                })
                .thenWaitUntil(site::embodied)
                .thenIdle(60)
                .thenExecute(() -> {
                    Entity back = site.level.getEntity(who[0]);
                    helper.assertTrue(back != null && back.getVehicle() != null, "the pig was thrown off at reload");
                    helper.assertTrue(aboard(site, who[0]), "crew " + site.vessel().crew());
                    back.discard();
                    site.close();
                })
                .thenSucceed();
    }

    /**
     * Un engin parti dans un autre monde, puis déchargé là-bas, n'est pas détruit : la fiche a suivi, et le corps y est
     * repris quand le chunk revient.
     */
    @GameTest(template = "empty", batch = "defects_moved", timeoutTicks = 1600)
    public static void aCraftThatChangesWorldIsNotAWreck(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 21);
        ServerLevel away = helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "test_flight")));
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    Entity craft = site.level.getEntity(key[0]);
                    helper.assertTrue(craft.teleportTo(away, 808, 100, 808, java.util.Set.of(), 0, 0), "not moved");
                })
                .thenIdle(300)
                .thenExecute(() -> {
                    helper.assertTrue(!site.vessel().wrecked(), "a moved craft was taken for destroyed");
                    helper.assertTrue(!site.vessel().bodyMissing(), "a moved craft was looked for where it was");
                    away.setChunkForced(50, 50, true);
                })
                .thenWaitUntil(() -> helper.assertTrue(site.vessels.bodyOf(site.id)
                        .map(body -> body.location().dimension().path().equals("test_flight")).orElse(false),
                        "the craft was not followed"))
                .thenExecute(() -> {
                    helper.assertTrue(!site.vessel().wrecked(), "a wreck after coming back");
                    site.close();
                    away.setChunkForced(50, 50, false);
                })
                .thenSucceed();
    }

    /**
     * Un monde qui se ferme (une dimension qu'un mod décharge, l'arrêt du serveur) ne retire pas ses engins : AxionEngine
     * les dit déchargés (D4). Le véhicule lâche ce corps, garde son lien et son état, n'est ni épave ni introuvable, et
     * reprend l'engin quand il le retrouve.
     */
    @GameTest(template = "empty", batch = "defects_closed", timeoutTicks = 1600)
    public static void aClosedWorldIsNotAWreck(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 25);
        ServerLevel away = helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "test_flight")));
        List<UUID> attached = new ArrayList<>();
        Consumer<VesselBodyAttachedEvent> listener = event -> attached.add(event.vessel().id());
        UUID[] key = new UUID[1];
        int[] before = new int[1];
        away.setChunkForced(50, 50, true);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    Entity craft = site.level.getEntity(key[0]);
                    helper.assertTrue(craft.teleportTo(away, 808, 100, 808, java.util.Set.of(), 0, 0), "not moved");
                })
                .thenWaitUntil(() -> helper.assertTrue(site.vessels.bodyOf(site.id)
                        .map(body -> body.location().dimension().path().equals("test_flight")).orElse(false),
                        "the craft was not followed"))
                .thenIdle(20)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselBodyAttachedEvent.class,
                            listener);
                    before[0] = (int) attached.stream().filter(site.id::equals).count();
                    MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(away));
                })
                // Lâché au tick suivant, puis repris : le corps se reconnaît à l'événement d'un corps attaché.
                .thenWaitUntil(() -> helper.assertTrue(
                        attached.stream().filter(site.id::equals).count() > before[0],
                        "the closed world's craft was never let go of: " + attached.size()))
                .thenExecute(() -> {
                    helper.assertTrue(!site.vessel().wrecked(), "a closed world made a wreck");
                    helper.assertTrue(!site.vessel().bodyMissing(), "a closed world made a missing body");
                    helper.assertTrue(site.vessel().bodyKey().equals(Optional.of(key[0])), "the link changed: "
                            + site.vessel().bodyKey());
                    helper.assertTrue(site.vessels.bodyOf(site.id).isPresent(), "the craft was not taken back");
                })
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    site.close();
                    away.setChunkForced(50, 50, false);
                })
                .thenSucceed();
    }

    /**
     * Un engin qui manque sans avoir été détruit (jamais sauvegardé avant un arrêt brutal) : le véhicule n'est pas une
     * épave. Réparé quand même, puis l'ancien reparaît : il est immobilisé, jamais supprimé.
     */
    @GameTest(template = "empty", batch = "defects_lost", timeoutTicks = 1200)
    public static void aMissingCraftIsNotDestroyedAndRepairNeverDeletesIt(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 22);
        UUID[] old = new UUID[1];
        CompoundTag saved = new CompoundTag();
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    old[0] = site.body().key().orElseThrow();
                    Entity craft = site.level.getEntity(old[0]);
                    helper.assertTrue(craft.save(saved), "the craft cannot be saved");
                    // Parti sans être détruit : ce que rend un engin que Minecraft n'a jamais écrit.
                    craft.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                })
                .thenIdle(200)
                .thenExecute(() -> {
                    helper.assertTrue(!site.vessel().wrecked(), "a craft not found was declared destroyed");
                    helper.assertTrue(site.vessels.bodyOf(site.id).isEmpty(), "a second craft by itself");
                    site.vessels.repair(site.id);
                })
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(!site.body().key().orElseThrow().equals(old[0]), "not a new craft");
                    Entity copy = EntityType.create(saved, site.level).orElseThrow();
                    helper.assertTrue(site.level.addFreshEntity(copy), "the old craft cannot come back");
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    Assembly back = AxionApi.get().assemblies().byId(old[0]).orElse(null);
                    helper.assertTrue(back != null, "the original craft was deleted");
                    helper.assertTrue(!back.freezeCauses().isEmpty(), "the original craft is not held");
                    helper.assertTrue(!site.body().key().orElseThrow().equals(old[0]), "the old craft took over");
                    back.remove();
                    site.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "defects_seats", timeoutTicks = 800)
    public static void theDriverSeatIsThePilot(GameTestHelper helper) {
        seated(helper, 23, (site, player) -> {
            helper.assertTrue(site.body().sit(DRIVER, player), "not seated");
            helper.assertTrue(site.vessel().crew().equals(List.of(new CrewMember(player.getUUID(), CrewMember.PILOT))),
                    "crew " + site.vessel().crew());
        });
    }

    /** Qui a le droit de monter mais pas de commander ne prend pas les commandes. */
    @GameTest(template = "empty", batch = "defects_seats", timeoutTicks = 800)
    public static void theDriverSeatNeedsTheRightToCommand(GameTestHelper helper) {
        seated(helper, 24, (site, player) -> {
            noCommand(site);
            helper.assertTrue(!site.body().sit(DRIVER, player), "took the controls without the right");
            helper.assertTrue(site.body().sit(PASSENGER, player), "the passenger seat is refused too");
        });
    }

    @GameTest(template = "empty", batch = "defects_seats", timeoutTicks = 800)
    public static void boardPutsAPassengerInAPassengerSeat(GameTestHelper helper) {
        seated(helper, 25, (site, player) -> {
            helper.assertTrue(site.vessels.board(site.id, player, CrewMember.PASSENGER), "not aboard");
            helper.assertTrue(site.body().occupant(PASSENGER).equals(Optional.of(player.getUUID())),
                    "driver: " + site.body().occupant(DRIVER) + ", passenger: " + site.body().occupant(PASSENGER));
        });
    }

    /** Un changement de siège vers les commandes, sans le droit, n'a pas lieu : d'où qu'il vienne. */
    @GameTest(template = "empty", batch = "defects_seats", timeoutTicks = 800)
    public static void aRefusedSeatSwitchDoesNotHappen(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 26);
        ServerPlayer player = TestPlayers.connected(helper);
        Assembly[] craft = new Assembly[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> own(site, player, TestDeclarations.TWO_SEATS))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    noCommand(site);
                    helper.assertTrue(site.body().sit(PASSENGER, player), "not seated");
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    craft[0] = AxionApi.get().assemblies().byId(site.body().key().orElseThrow()).orElseThrow();
                    // Ce que fait le paquet du client : un changement de siège dans le même engin.
                    helper.assertTrue(!craft[0].seat(DRIVER, player).seated(), "took the controls");
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(craft[0].occupant(DRIVER).isEmpty(), "still at the controls");
                    helper.assertTrue(craft[0].occupant(PASSENGER).orElse(null) == player, "lost their seat");
                    close(site, player);
                })
                .thenSucceed();
    }

    /** Un changement de siège permis, fait par AxionEngine, est suivi : on reste de l'équipage, au poste du siège. */
    @GameTest(template = "empty", batch = "defects_seats", timeoutTicks = 800)
    public static void aSeatSwitchByTheEngineIsFollowed(GameTestHelper helper) {
        seated(helper, 35, (site, player) -> {
            helper.assertTrue(site.body().sit(PASSENGER, player), "not seated");
            Assembly craft = AxionApi.get().assemblies().byId(site.body().key().orElseThrow()).orElseThrow();
            helper.assertTrue(craft.seat(DRIVER, player).seated(), "the engine refused the change");
            helper.assertTrue(site.vessel().crew().equals(List.of(new CrewMember(player.getUUID(), CrewMember.PILOT))),
                    "crew " + site.vessel().crew());
        });
    }

    @GameTest(template = "empty", batch = "defects_seats", timeoutTicks = 800)
    public static void aRelogKeepsTheRoleGivenByTheMod(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 27);
        ServerPlayer[] player = {TestPlayers.connected(helper)};
        UUID who = player[0].getUUID();
        Id cook = new Id(EriniumSpace.ID, "test_cook");
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> own(site, player[0], TestDeclarations.TWO_SEATS))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    helper.assertTrue(site.vessels.board(site.id, player[0], cook), "not aboard");
                    helper.assertTrue(player[0].getVehicle() != null, "not seated");
                })
                .thenIdle(20)
                .thenExecute(() -> disconnect(player[0]))
                .thenIdle(20)
                .thenExecute(() -> player[0] = TestPlayers.connected(helper, who))
                .thenWaitUntil(() -> helper.assertTrue(player[0].getVehicle() != null, "not seated again"))
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(site.vessel().crew().equals(List.of(new CrewMember(who, cook))),
                            "crew " + site.vessel().crew());
                    close(site, player[0]);
                })
                .thenSucceed();
    }

    /** Déplacé hors d'une région qui retient ses joueurs, un engin garde les siens. */
    @GameTest(template = "empty", batch = "defects_region", timeoutTicks = 800)
    public static void landingOutOfAConfiningRegionKeepsTheCrew(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 28);
        ServerPlayer player = TestPlayers.connected(helper);
        RegionService regions = SpaceApi.require(helper.getLevel().getServer()).regions();
        Region[] held = new Region[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> {
                    own(site, player, TestDeclarations.CRAFT);
                    floor(site, 30);
                })
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    BlockPos centre = block(site.at(0));
                    held[0] = regions.request(RegionGameTests.CLOSED)
                            .at(Id.parse("minecraft:overworld"), List.of(new Box(centre.getX() - 8, centre.getY() - 3,
                                    centre.getZ() - 8, centre.getX() + 8, centre.getY() + 10, centre.getZ() + 8)))
                            .create();
                    helper.assertTrue(site.body().sit(DRIVER, player), "not seated");
                })
                .thenIdle(20)
                .thenExecute(() -> site.vessels.land(site.id, HOME, Surface.MAIN, site.at(20)))
                .thenIdle(30)
                .thenExecute(() -> {
                    helper.assertTrue(player.getVehicle() != null, "thrown out of the craft");
                    helper.assertTrue(player.getX() > site.at(14).position().x(), "brought back: " + player.position());
                    helper.assertTrue(site.vessel().crew().size() == 1, "crew " + site.vessel().crew());
                    regions.remove(held[0].id());
                    close(site, player);
                })
                .thenSucceed();
    }

    /** Une épave ne retient personne, absents compris. */
    @GameTest(template = "empty", batch = "defects_locked", timeoutTicks = 800)
    public static void aWreckHoldsNobody(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 29);
        ServerPlayer player = TestPlayers.connected(helper);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> own(site, player, TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> helper.assertTrue(site.body().sit(DRIVER, player), "not seated"))
                .thenIdle(20)
                .thenExecute(() -> disconnect(player))
                .thenIdle(5)
                .thenExecute(() -> AxionApi.get().assemblies().byId(site.body().key().orElseThrow()).orElseThrow()
                        .remove())
                .thenWaitUntil(() -> helper.assertTrue(site.vessel().wrecked(), "not a wreck"))
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(site.vessel().crew().isEmpty(), "still aboard: " + site.vessel().crew());
                    helper.assertTrue(site.vessels.vesselOf(player.getUUID()).isEmpty(), "locked to a wreck");
                    site.close();
                })
                .thenSucceed();
    }

    /** Revenu sans retrouver son siège, un joueur n'est plus de l'équipage. */
    @GameTest(template = "empty", batch = "defects_locked", timeoutTicks = 1200)
    public static void whoIsNotSeatedAgainAfterARelogIsNotKeptAboard(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 30);
        ServerPlayer[] player = {TestPlayers.connected(helper)};
        UUID who = player[0].getUUID();
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> own(site, player[0], TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> helper.assertTrue(site.body().sit(DRIVER, player[0]), "not seated"))
                .thenIdle(20)
                .thenExecute(() -> disconnect(player[0]))
                .thenIdle(5)
                .thenExecute(() -> {
                    player[0] = TestPlayers.connected(helper, who);
                    // Parti avant qu'AxionEngine le rassoie : il l'oublie.
                    player[0].teleportTo(player[0].getX() + 12, player[0].getY(), player[0].getZ());
                })
                .thenIdle(500)
                .thenExecute(() -> {
                    helper.assertTrue(player[0].getVehicle() == null, "seated after all");
                    helper.assertTrue(site.vessels.vesselOf(who).isEmpty(), "still locked: " + site.vessel().crew());
                    close(site, player[0]);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "defects_locked", timeoutTicks = 800)
    public static void aWreckDoesNotDepart(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 31);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> AxionApi.get().assemblies().byId(site.body().key().orElseThrow()).orElseThrow()
                        .remove())
                .thenWaitUntil(() -> helper.assertTrue(site.vessel().wrecked(), "not a wreck"))
                .thenExecute(() -> {
                    Destination moon = Destination.orbit(Id.parse("eriniumspace:moon"));
                    helper.assertTrue(site.vessels.estimate(site.id, moon).isEmpty(), "a wreck has an estimate");
                    try {
                        site.vessels.travel(site.id, moon);
                        helper.fail("a wreck departed");
                    } catch (SpaceRefusedException expected) {
                        helper.assertTrue(site.vessel().wrecked(), "no longer a wreck");
                    }
                    site.close();
                })
                .thenSucceed();
    }

    /** AxionEngine juge la descente avant de chercher la place : rien n'est annoncé tant qu'elle n'a pas lieu. */
    @GameTest(template = "empty", batch = "defects_exit", timeoutTicks = 800)
    public static void noLeaveEventWithoutAnExit(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 32);
        ServerPlayer player = TestPlayers.connected(helper);
        List<UUID> left = new ArrayList<>();
        Consumer<VesselLeaveEvent> listener = event -> left.add(event.member());
        BlockPos[] around = new BlockPos[2];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> own(site, player, TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    player.setInvulnerable(true);
                    helper.assertTrue(site.body().sit(DRIVER, player), "not seated");
                    site.body().hold(new Id(EriniumSpace.ID, "test"));
                    BlockPos centre = block(site.at(0));
                    around[0] = centre.offset(-9, 0, -9);
                    around[1] = centre.offset(9, 9, 9);
                    fill(site, around[0], around[1], true);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselLeaveEvent.class,
                            listener);
                    player.setShiftKeyDown(true);
                    player.stopRiding();
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    fill(site, around[0], around[1], false);
                    helper.assertTrue(player.getVehicle() != null, "left despite the walls: nothing is being tried");
                    helper.assertTrue(left.isEmpty(), "an exit that did not happen was announced " + left.size()
                            + " time(s)");
                    helper.assertTrue(site.vessel().crew().size() == 1, "crew " + site.vessel().crew());
                    close(site, player);
                })
                .thenSucceed();
    }

    /** L'engin d'un véhicule n'est pas une entité isolée qui quitte l'atmosphère. */
    @GameTest(template = "empty", batch = "defects_sky", timeoutTicks = 800)
    public static void theCraftIsNotALoneEntityAboveTheSky(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 33);
        List<UUID> reported = new ArrayList<>();
        Consumer<AtmosphereExitEvent> listener = event -> event.entity()
                .ifPresent(entity -> reported.add(entity.getUUID()));
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AtmosphereExitEvent.class,
                            listener);
                    site.land(TestDeclarations.CRAFT);
                    WorldPos low = site.at(0);
                    site.vessels.land(site.id, HOME, Surface.MAIN, new WorldPos(low.dimension(),
                            new Vec3d(low.position().x(), 560, low.position().z()), Quat.IDENTITY));
                })
                .thenWaitUntil(() -> helper.assertTrue(site.vessels.bodyOf(site.id).isPresent(), "no craft"))
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    site.body().hold(new Id(EriniumSpace.ID, "test"));
                })
                // Au-dessus du ciel, c'est le véhicule qui passe dans l'espace, avec son engin : pas une entité seule.
                .thenWaitUntil(() -> helper.assertTrue(site.vessels.get(site.id).orElseThrow().state()
                                instanceof VesselState.Flying && site.body().location().dimension()
                                .equals(Id.parse("eriniumspace:test_zone")),
                        "the vessel did not pass to space: " + site.vessels.get(site.id).orElseThrow().state()))
                .thenIdle(5)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    helper.assertTrue(site.body().key().orElseThrow().equals(key[0]), "another craft");
                    helper.assertTrue(!reported.contains(key[0]), "the craft was reported on its own");
                    site.close();
                })
                .thenSucceed();
    }

    /** Un mod rend son plein à un corps créé, puis à celui qui le remplace. */
    @GameTest(template = "empty", batch = "defects_shape", timeoutTicks = 1200)
    public static void aModRestoresABodyWhenItIsAttached(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 34);
        List<String> told = new ArrayList<>();
        Consumer<VesselBodyAttachedEvent> attached = event -> {
            if (event.vessel().id().equals(site.id)) {
                told.add(event.cause().id().path());
                ((PilotableBody) event.body()).setEnergy("fuel", 5);
            }
        };
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselBodyAttachedEvent.class,
                            attached);
                    site.land(TestDeclarations.CRAFT);
                })
                .thenWaitUntil(() -> helper.assertTrue(told.contains("created"), "attached " + told))
                .thenExecute(() -> {
                    PilotableBody body = site.body();
                    helper.assertTrue(fuel(body) == 5, "fuel " + fuel(body));
                    helper.assertTrue(body.fillEnergy("fuel", "", 2) == 2 && fuel(body) == 7, "fuel " + fuel(body));
                    helper.assertTrue(!body.setEnergy("nothing", 1), "an unknown store was filled");
                    AxionApi.get().assemblies().byId(body.key().orElseThrow()).orElseThrow().remove();
                })
                .thenWaitUntil(() -> helper.assertTrue(site.vessel().wrecked(), "not a wreck"))
                .thenExecute(() -> site.vessels.repair(site.id))
                .thenWaitUntil(() -> helper.assertTrue(told.contains("replaced"), "attached " + told))
                .thenExecute(() -> {
                    helper.assertTrue(fuel(site.body()) == 5, "fuel of the new body " + fuel(site.body()));
                    MinecraftForge.EVENT_BUS.unregister(attached);
                    site.close();
                })
                .thenSucceed();
    }

    /** Un changement de siège est dit aux mods, avec le siège quitté, et le poste le suit. */
    @GameTest(template = "empty", batch = "defects_shape", timeoutTicks = 800)
    public static void aModSeesTheSeats(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 36);
        ServerPlayer player = TestPlayers.connected(helper);
        List<String> told = new ArrayList<>();
        Consumer<VesselSeatEvent.Entered> entered = event -> {
            if (event.vessel().id().equals(site.id)) {
                told.add(event.seat().name() + (event.seat().driver() ? "*" : "") + " " + event.role().path()
                        + event.previous().map(seat -> " from " + seat.name()).orElse(""));
            }
        };
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselSeatEvent.Entered.class,
                            entered);
                    own(site, player, TestDeclarations.TWO_SEATS);
                })
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    PilotableBody body = site.body();
                    helper.assertTrue(body.sit(PASSENGER, player), "not seated");
                    helper.assertTrue(body.sit(DRIVER, player), "cannot take the wheel");
                    helper.assertTrue(told.equals(List.of("passager passenger", "conducteur* pilot from passager")),
                            "told " + told);
                    helper.assertTrue(site.vessel().crew().equals(List.of(
                            new CrewMember(player.getUUID(), CrewMember.PILOT))), "crew " + site.vessel().crew());
                    MinecraftForge.EVENT_BUS.unregister(entered);
                    close(site, player);
                })
                .thenSucceed();
    }

    /** Le carburant du corps, négatif s'il n'en a pas : un essai échoue alors au lieu de couper le serveur. */
    private static double fuel(PilotableBody body) {
        return body.energy().flatMap(energy -> energy.stores().stream()
                .filter(store -> store.name().equals("fuel")).findFirst()).map(store -> store.amount()).orElse(-1.0);
    }

    private interface Seated {
        void run(AxionBodyGameTests.Site site, ServerPlayer player);
    }

    /** Un engin à deux sièges à soi, puis le geste essayé. */
    private static void seated(GameTestHelper helper, int number, Seated gesture) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, number);
        ServerPlayer player = TestPlayers.connected(helper);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> own(site, player, TestDeclarations.TWO_SEATS))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    gesture.run(site, player);
                    close(site, player);
                })
                .thenSucceed();
    }

    private static void own(AxionBodyGameTests.Site site, ServerPlayer player, Id type) {
        site.land(type);
        site.vessels.transfer(site.id, Owner.player(player.getUUID()));
        WorldPos near = site.at(3);
        player.teleportTo(site.level, near.position().x(), near.position().y(), near.position().z(), 0, 0);
    }

    private static void noCommand(AxionBodyGameTests.Site site) {
        CompoundTag data = new CompoundTag();
        data.putBoolean("NoCommand", true);
        site.vessels.setData(site.id, data);
    }

    private static void disconnect(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    private static void close(AxionBodyGameTests.Site site, ServerPlayer player) {
        disconnect(player);
        site.close();
    }

    private static boolean aboard(AxionBodyGameTests.Site site, UUID entity) {
        return site.vessels.get(site.id).map(Vessel::crew).orElse(List.of()).stream()
                .anyMatch(member -> member.entity().equals(entity));
    }

    private static Pig pig(AxionBodyGameTests.Site site, int east) {
        Pig pig = EntityType.PIG.create(site.level);
        WorldPos at = site.at(east);
        pig.moveTo(at.position().x(), at.position().y(), at.position().z(), 0, 0);
        site.level.addFreshEntity(pig);
        return pig;
    }

    private static BlockPos block(WorldPos at) {
        return BlockPos.containing(at.position().x(), at.position().y(), at.position().z());
    }

    private static void floor(AxionBodyGameTests.Site site, int east) {
        BlockPos centre = block(site.at(0));
        for (BlockPos at : BlockPos.betweenClosed(centre.offset(-6, -1, -6), centre.offset(east, -1, 6))) {
            site.level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        }
    }

    private static void fill(AxionBodyGameTests.Site site, BlockPos from, BlockPos to, boolean stone) {
        for (BlockPos at : BlockPos.betweenClosed(from, to)) {
            site.level.setBlock(at, (stone ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        }
    }
}
