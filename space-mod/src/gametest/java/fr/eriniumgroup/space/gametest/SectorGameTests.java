package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.api.damage.IntegrityLayout;
import fr.eriniumgroup.space.api.event.ObjectRemoveEvent;
import fr.eriniumgroup.space.api.event.ObjectRemovedEvent;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.sectors.SectorContext;
import fr.eriniumgroup.space.api.sectors.SectorFiller;
import fr.eriniumgroup.space.api.sectors.SectorHold;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.sectors.SectorReclaimEvent;
import fr.eriniumgroup.space.api.sectors.SectorService;
import fr.eriniumgroup.space.api.sectors.SectorState;
import fr.eriniumgroup.space.api.sectors.SectorStateEvent;
import fr.eriniumgroup.space.api.sectors.SectorView;
import fr.eriniumgroup.space.api.spaceevents.EndReason;
import fr.eriniumgroup.space.api.spaceevents.EventChain;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.ScenarioStart;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.objects.ObjectRegistry;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.SpaceServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les secteurs de l'espace par la seule API des mods. Les réglages et les regards valent pour tout le serveur : chaque
 * essai a son lot à lui, et son système, où rien d'autre ne se trouve.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SectorGameTests {
    private static final Id ROCKS = new Id(EriniumSpace.ID, "test_rocks");
    private static final Id WRECKS = new Id(EriniumSpace.ID, "test_wrecks");
    private static final int EDGE = 1024;
    /** Une loi de mod qui met sa chose sur son repère, tournée comme l'essai le dit, après ce qu'il lui fait faire ou lever. */
    private static final Id LED = new Id(EriniumSpace.ID, "test_sector_led");
    /** Un événement de mod, à la place que dit l'essai. */
    private static final Id HALT = new Id(EriniumSpace.ID, "test_sector_halt");
    /** Deux scénarios : l'un attend longtemps sa seule étape, l'autre la seconde, à la place de la première. */
    private static final Id LATER = new Id(EriniumSpace.ID, "test_sector_later");
    private static final Id TOUR = new Id(EriniumSpace.ID, "test_sector_tour");
    private static final long YEARS = 1_000_000_000L;
    /** Ce que met en attente la fin d'un événement : un peu plus que ce que dure un premier passage de reprise. */
    private static final long THREE_HOURS = 10_800;

    /** Ce qu'un remplisseur d'essai fait dans un repère ; celui qui n'en a pas n'y met rien. */
    private static final class Rule {
        Predicate<SectorKey> wanted = key -> true;
        Consumer<SectorContext> fill = context -> {
        };
        Predicate<SectorView> reclaim = sector -> true;
        /** Les secteurs qu'on lui a fait remplir, dans l'ordre, et le tick de chacun. */
        final List<SectorKey> asked = new ArrayList<>();
        final List<Integer> ticks = new ArrayList<>();
    }

    private static final Map<Id, Map<Ref, Rule>> RULES = Map.of(ROCKS, new HashMap<>(), WRECKS, new HashMap<>());
    private static int fields;
    private static volatile Runnable led = () -> {
    };
    @Nullable
    private static Anchor halt;
    private static volatile Quat turned = Quat.IDENTITY;
    /** Vrai si la fin de cet événement en entraîne un autre au même endroit, plus tard. */
    private static boolean entails;

    private SectorGameTests() {
    }

    static void declare(RegisterSpaceEvent event) {
        event.sectorFiller(filler(ROCKS));
        event.sectorFiller(filler(WRECKS));
        event.motionType(new MotionType() {
            @Override
            public Id id() {
                return LED;
            }

            @Override
            public Function<MotionContext, Pose> read(Anchor anchor) {
                return context -> {
                    led.run();
                    return context.poseOf(anchor.around())
                            .map(pose -> new Pose(pose.position(), turned, Vec3d.ZERO, Vec3d.ZERO)).orElse(null);
                };
            }
        });
        event.eventType(new SpaceEventType() {
            @Override
            public Id id() {
                return HALT;
            }

            @Override
            public double interval() {
                return 0;
            }

            @Override
            public double duration() {
                return 1;
            }

            @Override
            public Optional<Anchor> place(EventContext context) {
                return Optional.ofNullable(halt);
            }

            @Override
            public List<EventChain> onEnd(EventContext context, SpaceEvent ended, EndReason reason) {
                return entails ? List.of(new EventChain(HALT, THREE_HOURS).at(ended.anchor().orElseThrow())) : List.of();
            }
        });
        event.scenario(new Scenario(LATER, List.of(new Scenario.Step(HALT, YEARS))));
        event.scenario(new Scenario(TOUR, List.of(new Scenario.Step(HALT, 0),
                new Scenario.Step(HALT, YEARS).keepingPlace())));
    }

    private static SectorFiller filler(Id id) {
        return new SectorFiller() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public boolean fills(SectorKey sector, MinecraftServer server) {
                Rule rule = RULES.get(id).get(sector.frame());
                return rule != null && rule.wanted.test(sector);
            }

            @Override
            public void fill(SectorContext context) {
                Rule rule = RULES.get(id).get(context.sector().frame());
                rule.asked.add(context.sector());
                rule.ticks.add(context.server().getTickCount());
                rule.fill.accept(context);
            }

            @Override
            public boolean mayReclaim(SectorView sector) {
                Rule rule = RULES.get(id).get(sector.key().frame());
                return rule != null && rule.reclaim.test(sector);
            }
        };
    }

    /** Un système vide, ce que les remplisseurs y mettent et ceux qui y regardent ; tout s'en va avec lui. */
    private static final class Field {
        final GameTestHelper helper;
        final SpaceService space;
        final Id system;
        final Ref frame;
        final Rule rocks = new Rule();
        final List<String> changes = new ArrayList<>();
        private final List<Runnable> left = new ArrayList<>();
        private boolean closed;

        /** Portée d'un regard : le secteur où il est et ses six voisins. Un secteur quitté dort au tick suivant. */
        Field(GameTestHelper helper, String name) {
            Settings.reset();
            Settings.hold(SpaceConfig.SECTOR_ACTIVE_RADIUS, 1024.0);
            Settings.hold(SpaceConfig.SECTOR_IDLE_SECONDS, 0);
            this.helper = helper;
            this.space = SpaceApi.require(helper.getLevel().getServer());
            this.system = new Id(EriniumSpace.ID, "sector_" + name + "_" + ++fields);
            this.frame = Ref.system(system);
            space.bodies().putSystems(List.of(StarSystem.builder(system).build()));
            left.add(() -> space.bodies().removeSystem(system));
            rule(ROCKS, frame, rocks);
            rocks.fill = context -> rock(context, 0);
            emptied(frame);
            listen(SectorStateEvent.class, change -> {
                if (change.sector().key().frame().equals(frame)) {
                    SectorKey key = change.sector().key();
                    changes.add(key.x() + ": " + change.from() + " > " + change.to());
                }
            });
        }

        /** Le service d'aujourd'hui : un redémarrage en fait un autre. */
        SectorService sectors() {
            return space.sectors();
        }

        /** Les secteurs actifs de ce système : d'autres essais ont pu laisser les leurs. */
        Set<SectorKey> active() {
            return sectors().active().stream().map(SectorView::key).filter(key -> key.frame().equals(frame))
                    .collect(Collectors.toSet());
        }

        /** Rend à la fin tout ce qui est posé autour de ce repère. */
        void emptied(Ref around) {
            left.add(() -> space.objects().all().stream().filter(object -> object.anchor().around().equals(around))
                    .forEach(object -> space.objects().remove(object.id())));
        }

        void rule(Id filler, Ref around, Rule rule) {
            RULES.get(filler).put(around, rule);
            left.add(() -> RULES.get(filler).remove(around));
        }

        <T extends Event> void listen(Class<T> type, Consumer<T> listener) {
            Consumer<T> registered = listener::accept;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, registered);
            left.add(() -> MinecraftForge.EVENT_BUS.unregister(registered));
        }

        SectorKey key(long x) {
            return new SectorKey(frame, x, 0, 0);
        }

        /** Le milieu de ce secteur, dans son système. */
        SpacePos middle(long x) {
            return SpacePos.origin(system).plus(key(x).centre(EDGE));
        }

        Anchor still(long x) {
            Vec3d middle = key(x).centre(EDGE);
            return new Anchor(frame, Motion.fixed(middle.x(), middle.y(), middle.z()));
        }

        /** Un caillou de plus dans ce secteur. */
        SpaceObject rock(SectorContext context, double x) {
            Vec3d middle = context.sector().centre(context.size());
            return context.spawn(TestDeclarations.PROBE, new Anchor(context.sector().frame(),
                    Motion.fixed(middle.x() + x, middle.y(), middle.z())), new CompoundTag());
        }

        ServerPlayer visitor(long x) {
            ServerPlayer player = TestPlayers.connected(helper);
            left.add(() -> player.server.getPlayerList().remove(player));
            look(player, x);
            return player;
        }

        void look(ServerPlayer player, long x) {
            space.viewpoints().set(player, Pose.at(middle(x)));
        }

        UUID probe(Anchor at) {
            UUID id = space.objects().spawn(TestDeclarations.PROBE, at, new CompoundTag(), Double.POSITIVE_INFINITY).id();
            left.add(() -> space.objects().remove(id));
            return id;
        }

        SectorHold hold(Ref around, double radius) {
            SectorHold hold = sectors().hold(around, radius, SectorPriority.PLAYERS);
            left.add(hold::close);
            return hold;
        }

        /** Le seul objet que ce secteur a reçu. */
        UUID only(long x) {
            List<UUID> objects = sectors().view(key(x)).objects();
            same(1, objects.size(), "objects of sector " + x);
            return objects.get(0);
        }

        /** L'heure de l'univers avance d'autant d'heures, et les secteurs à reprendre sont cherchés. */
        void later(double hours) {
            UniverseClock clock = SpaceServer.get().simulation().clock();
            clock.advance(hours * 3600 / clock.rate());
            SpaceServer.get().reclaimSectors();
        }

        void state(SectorState expected, long x) {
            same(expected, sectors().view(key(x)).state(), "state of sector " + x);
        }

        void gone(long x) {
            same(List.of(), sectors().view(key(x)).objects(), "what is left in sector " + x);
            same(Set.of(), sectors().view(key(x)).filledBy(), "who filled sector " + x);
        }

        /** Ceux de ces secteurs qui ont été repris. */
        List<Long> taken(long... among) {
            return LongStream.of(among).filter(x -> sectors().view(key(x)).filledBy().isEmpty()).boxed().toList();
        }

        /**
         * Ces enregistrements de la sauvegarde deviennent ceux d'un moteur plus récent.
         *
         * @param restart relit cette table, comme un redémarrage
         * @return ce qui les remet comme ils étaient et les relit ; fait de toute façon à la fin
         */
        Runnable unreadable(String table, Predicate<String> which, Runnable restart) {
            CachedStore store = SpaceServer.get().simulation().store();
            Transaction before = new Transaction();
            Transaction newer = new Transaction();
            for (String shard : store.shards(table)) {
                store.readShard(table, shard).forEach((id, bytes) -> {
                    if (which.test(id)) {
                        before.put(new Key(table, shard, id), bytes);
                        newer.put(new Key(table, shard, id), new byte[] {0, 0, 0, 99});
                    }
                });
            }
            check(!before.isEmpty(), "no such record in " + table);
            store.commit(newer);
            boolean[] done = {false};
            Runnable back = () -> {
                if (!done[0]) {
                    done[0] = true;
                    store.commit(before);
                    restart.run();
                }
            };
            left.add(back);
            restart.run();
            return back;
        }

        /** Ces enregistrements de la sauvegarde se perdent, comme avec un fichier abîmé. */
        void lost(String table, Predicate<String> which) {
            CachedStore store = SpaceServer.get().simulation().store();
            Transaction gone = new Transaction();
            for (String shard : store.shards(table)) {
                store.readShard(table, shard).keySet().stream().filter(which)
                        .forEach(id -> gone.remove(new Key(table, shard, id)));
            }
            check(!gone.isEmpty(), "no such record in " + table);
            store.commit(gone);
        }

        void check(boolean right, String wrong) {
            helper.assertTrue(right, wrong);
        }

        void same(Object expected, Object found, String what) {
            helper.assertTrue(expected.equals(found), what + ": " + found + " instead of " + expected);
        }

        /** Une étape ; si elle échoue, tout est rendu avant qu'un autre essai ne commence. */
        Runnable step(Runnable work) {
            return () -> {
                try {
                    work.run();
                } catch (RuntimeException e) {
                    close();
                    throw e;
                }
            };
        }

        void close() {
            if (closed) {
                return;
            }
            closed = true;
            led = () -> {
            };
            halt = null;
            turned = Quat.IDENTITY;
            entails = false;
            for (int i = left.size() - 1; i >= 0; i--) {
                SpaceServer.guard("cleaning a sector test", left.get(i));
            }
            Settings.reset();
        }
    }

    private static boolean refused(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException e) {
            return e.getMessage() != null && !e.getMessage().isBlank();
        }
    }

    // Qui réveille un secteur, et quand il dort

    @GameTest(template = "empty", batch = "sectorWakes", timeoutTicks = 400)
    public static void aSectorWakesNearAPlayerAndSleepsAfter(GameTestHelper helper) {
        Field field = new Field(helper, "wakes");
        Settings.hold(SpaceConfig.SECTOR_IDLE_SECONDS, 1);
        field.rocks.wanted = key -> key.y() == 0 && key.z() == 0 && key.x() != -1;
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    field.same(field.key(0), field.sectors().at(field.middle(0)), "where it stands");
                    field.same(field.key(-1), field.sectors().at(SpacePos.origin(field.system).plus(new Vec3d(-1, 1, 1))),
                            "just before zero");
                    field.state(SectorState.ABSENT, 0);
                    player[0] = field.visitor(0);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.same(List.of(field.key(0), field.key(1)), field.rocks.asked, "filled, the nearest first");
                    field.state(SectorState.ACTIVE, 0);
                    field.state(SectorState.ACTIVE, 1);
                    field.state(SectorState.ACTIVE, -1);
                    field.state(SectorState.ABSENT, 2);
                    field.same(Set.of(ROCKS), field.sectors().view(field.key(0)).filledBy(), "who filled it");
                    field.only(0);
                    field.same(Set.of(field.key(0), field.key(1)), field.active(), "what is active");
                    field.same(List.of("0: KNOWN > ACTIVE", "1: KNOWN > ACTIVE"), field.changes, "what was told");
                    field.changes.clear();
                    field.look(player[0], 1000);
                }))
                .thenIdle(10)
                .thenExecute(field.step(() -> field.state(SectorState.ACTIVE, 0)))
                .thenIdle(20)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.IDLE, 0);
                    field.state(SectorState.IDLE, 1);
                    field.state(SectorState.ABSENT, -1);
                    field.same(List.of("0: ACTIVE > IDLE", "1: ACTIVE > IDLE"), field.changes.stream()
                            .filter(change -> !change.startsWith("1000") && !change.startsWith("1001")
                                    && !change.startsWith("999")).sorted().toList(), "what was told");
                    field.only(0);
                    field.look(player[0], 0);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.ACTIVE, 0);
                    field.check(field.changes.contains("0: IDLE > ACTIVE"), field.changes.toString());
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Une prise réveille sans personne, suit ce qu'elle tient, et se ferme quand il disparaît. */
    @GameTest(template = "empty", batch = "sectorHold", timeoutTicks = 200)
    public static void aHoldKeepsItActiveWithNobody(GameTestHelper helper) {
        Field field = new Field(helper, "hold");
        UUID[] beacon = new UUID[1];
        SectorHold[] hold = new SectorHold[1];
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    beacon[0] = field.probe(field.still(0));
                    hold[0] = field.hold(Ref.object(beacon[0]), 0);
                    field.state(SectorState.KNOWN, 0);
                    field.state(SectorState.ABSENT, 1);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.ACTIVE, 0);
                    field.same(List.of(field.key(0)), field.rocks.asked, "filled with nobody");
                    field.space.objects().move(beacon[0], field.still(7));
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(field.key(0), field.key(7)), field.rocks.asked, "it follows its thing");
                    field.state(SectorState.IDLE, 0);
                    field.state(SectorState.ACTIVE, 7);
                    hold[0].close();
                    field.check(!hold[0].isOpen(), "still open");
                    hold[0].close();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.IDLE, 7);
                    hold[0] = field.hold(Ref.object(beacon[0]), 1024);
                    field.state(SectorState.ACTIVE, 7);
                    field.space.objects().remove(beacon[0]);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.check(!hold[0].isOpen(), "it holds a thing that is gone");
                    field.state(SectorState.IDLE, 7);
                    for (double radius : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
                        field.check(refused(() -> field.hold(field.frame, radius)), "a radius of " + radius);
                    }
                    field.check(refused(() -> field.hold(Ref.object(beacon[0]), 1)), "a thing that is gone");
                    field.check(refused(() -> field.hold(Ref.system(new Id(EriniumSpace.ID, "nowhere")), 1)), "no system");
                    field.check(refused(() -> field.hold(Ref.level(new Id("minecraft", "overworld")), 1)), "a world");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Un lot abandonné ne laisse ni la prise qu'il a prise, ni la marque de ce qu'il a changé. */
    @GameTest(template = "empty", batch = "sectorAbandoned", timeoutTicks = 200)
    public static void anAbandonedBatchLeavesNoHoldAndNoTouch(GameTestHelper helper) {
        Field field = new Field(helper, "abandoned");
        SectorHold[] kept = new SectorHold[1];
        helper.startSequence()
                .thenExecute(field.step(() -> kept[0] = field.hold(field.frame, 0)))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    UUID rock = field.only(0);
                    SectorHold[] lost = new SectorHold[1];
                    try {
                        field.space.storage().batch(Durability.DEFERRED, batch -> {
                            lost[0] = field.hold(field.frame, 5000);
                            field.state(SectorState.KNOWN, 3);
                            field.space.objects().move(rock, field.still(9));
                            field.check(field.sectors().view(field.key(0)).touched(), "a change that does not count");
                            throw new IllegalStateException("not paid");
                        });
                    } catch (IllegalStateException expected) {
                        field.check(expected.getMessage().equals("not paid"), expected.getMessage());
                    }
                    field.check(!lost[0].isOpen(), "a hold of an abandoned batch");
                    field.check(kept[0].isOpen(), "the other hold is closed");
                    field.state(SectorState.ABSENT, 3);
                    field.check(!field.sectors().view(field.key(0)).touched(), "a change that did not happen");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** L'engin où quelqu'un est monté réveille ce qui l'entoure, même si ce joueur regarde d'ailleurs. */
    @GameTest(template = "empty", batch = "sectorCraft", timeoutTicks = 200)
    public static void aCraftWithSomeoneAboardWakesSectors(GameTestHelper helper) {
        Field field = new Field(helper, "craft");
        Settings.hold(SpaceConfig.SECTOR_ACTIVE_RADIUS, 1.0);
        UUID[] ship = new UUID[1];
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    ship[0] = field.space.vessels().request(TestDeclarations.SHIP).free(field.still(50)).create().id();
                    field.left.add(() -> field.space.vessels().remove(ship[0]));
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(), field.rocks.asked, "filled around a craft with nobody aboard");
                    ServerPlayer player = field.visitor(0);
                    field.check(field.space.vessels().board(ship[0], player, CrewMember.PASSENGER), "not aboard");
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(Set.of(field.key(0), field.key(50)),
                        Set.copyOf(field.rocks.asked), "around the player and around the craft")))
                .thenExecute(field::close).thenSucceed();
    }

    /** Un astre emporte sa grille ; près de lui, on réveille ce qu'il a déjà reçu, on ne remplit que chez qui domine. */
    @GameTest(template = "empty", batch = "sectorFrames", timeoutTicks = 200)
    public static void aPassingMoonWakesWithoutBeingFilled(GameTestHelper helper) {
        Field field = new Field(helper, "frames");
        Settings.hold(SpaceConfig.SECTOR_ACTIVE_RADIUS, 0.0);
        Id moon = new Id(EriniumSpace.ID, field.system.path() + "_moon");
        Ref around = Ref.body(moon);
        SectorKey first = new SectorKey(around, 0, 0, 0);
        SectorKey second = new SectorKey(around, 1, 0, 0);
        Rule wrecks = new Rule();
        ServerPlayer[] player = new ServerPlayer[1];
        Consumer<Double> place = x -> field.space.bodies().put(List.of(Body.builder(moon).system(field.system).radius(10)
                .sphereOfInfluence(400).motion(Motion.fixed(x, 512, 512)).build()));
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    place.accept(1e6);
                    field.left.add(() -> field.space.bodies().remove(moon, RemovalPolicy.REFUSE));
                    field.emptied(around);
                    wrecks.wanted = key -> key.equals(first);
                    wrecks.fill = context -> field.rock(context, 0);
                    field.rule(ROCKS, around, wrecks);
                    field.same(first, field.sectors().at(SpacePos.origin(field.system).plus(new Vec3d(1e6 + 10, 520, 520))),
                            "next to the moon");
                    field.same(field.frame, field.sectors().at(SpacePos.origin(field.system)
                            .plus(new Vec3d(1e6 + 401, 512, 512))).frame(), "out of its reach");
                    field.hold(around, 0);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(first), wrecks.asked, "filled around the moon");
                    field.left.remove(field.left.size() - 1).run();
                    wrecks.wanted = key -> true;
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(SectorState.IDLE, field.sectors().view(first).state(), "nobody near the moon");
                    Settings.hold(SpaceConfig.SECTOR_ACTIVE_RADIUS, 2048.0);
                    player[0] = field.visitor(0);
                }))
                .thenIdle(20)
                .thenExecute(field.step(() -> {
                    field.same(SectorState.IDLE, field.sectors().view(first).state(), "the moon is far");
                    // Elle passe à un kilomètre et demi : trop loin pour dominer là où est le joueur.
                    place.accept(1500.0);
                }))
                .thenIdle(20)
                .thenExecute(field.step(() -> {
                    field.same(field.frame, field.sectors().at(field.middle(0)).frame(), "who dominates the player");
                    field.same(SectorState.ACTIVE, field.sectors().view(first).state(), "a filled sector of a passing moon");
                    field.same(SectorState.ABSENT, field.sectors().view(second).state(), "an empty one");
                    field.same(List.of(first), wrecks.asked, "filled around a moon that only passes by");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** La loi d'un mod peut fermer la prise qu'on est en train d'installer : personne n'est guetté pour elle ensuite. */
    @GameTest(template = "empty", batch = "sectorLawCloses", timeoutTicks = 300)
    public static void aLawThatClosesTheHoldLeavesNothing(GameTestHelper helper) {
        Field field = new Field(helper, "law_closes");
        Settings.hold(SpaceConfig.SECTOR_ACTIVE_RADIUS, 0.0);
        Id moon = new Id(EriniumSpace.ID, field.system.path() + "_moon");
        Rule around = new Rule();
        around.fill = context -> field.rock(context, 0);
        SectorHold[] hold = new SectorHold[1];
        int[] before = new int[1];
        // Le moteur demande aussi les places pour d'autres raisons : la prise ne se ferme qu'ici, au milieu du travail.
        Runnable closing = () -> {
            if (StackWalker.getInstance().walk(calls -> calls.anyMatch(call -> call.getClassName()
                    .endsWith("SectorServiceImpl")))) {
                hold[0].close();
            }
        };
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    field.space.bodies().put(List.of(Body.builder(moon).system(field.system).radius(10)
                            .sphereOfInfluence(400).motion(new Motion(LED, "{}")).build()));
                    field.left.add(() -> field.space.bodies().remove(moon, RemovalPolicy.REFUSE));
                    field.emptied(Ref.body(moon));
                    field.rule(ROCKS, Ref.body(moon), around);
                    hold[0] = field.hold(Ref.body(moon), 0);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(1, around.asked.size(), "sectors filled around the moon");
                    hold[0].close();
                    before[0] = SpaceServer.sectorsWatched();
                    // Autour d'une chose que la loi place.
                    hold[0] = field.hold(Ref.object(field.probe(new Anchor(field.frame, new Motion(LED, "{}")))), 0);
                    field.same(before[0] + 1, SpaceServer.sectorsWatched(), "places watched for the hold");
                    led = closing;
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.check(!hold[0].isOpen(), "the law did not close it");
                    field.same(before[0], SpaceServer.sectorsWatched(), "places watched once it is closed");
                    led = () -> {
                    };
                    // À portée d'une lune que la loi place : elle n'est demandée qu'au passage des autres repères.
                    hold[0] = field.hold(field.frame, 1024);
                    field.same(before[0] + 2, SpaceServer.sectorsWatched(), "places watched for the hold and the moon");
                    led = closing;
                }))
                .thenIdle(12)
                .thenExecute(field.step(() -> {
                    field.check(!hold[0].isOpen(), "the law of the moon did not close it");
                    field.same(before[0], SpaceServer.sectorsWatched(), "places watched once it is closed");
                    led = () -> {
                    };
                    hold[0] = field.hold(field.frame, 1024);
                    field.same(SectorState.ACTIVE, field.sectors().view(new SectorKey(Ref.body(moon), 0, 0, 0)).state(),
                            "the sector of the moon");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Au bord d'un astre, deux grilles couvrent la même place : une seule est chez elle. */
    @GameTest(template = "empty", batch = "sectorDominates", timeoutTicks = 100)
    public static void aFrameDominatesTheMiddleOfItsSectors(GameTestHelper helper) {
        Field field = new Field(helper, "dominates");
        Id moon = new Id(EriniumSpace.ID, field.system.path() + "_moon");
        Ref around = Ref.body(moon);
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    field.space.bodies().put(List.of(Body.builder(moon).system(field.system).radius(10)
                            .sphereOfInfluence(2000).motion(Motion.fixed(512, 512, 512)).build()));
                    field.left.add(() -> field.space.bodies().remove(moon, RemovalPolicy.REFUSE));
                    SectorService sectors = field.sectors();
                    field.check(sectors.dominates(new SectorKey(around, 0, 0, 0)), "the moon next to itself");
                    field.check(sectors.dominates(new SectorKey(around, -1, -1, -1)), "the moon on its other side");
                    field.check(!sectors.dominates(new SectorKey(around, 2, 0, 0)), "the moon out of its reach");
                    field.check(!sectors.dominates(field.key(0)), "the system where the moon is");
                    field.check(!sectors.dominates(field.key(1)), "the system within the reach of the moon");
                    field.check(sectors.dominates(field.key(3)), "the system further away");
                    field.check(!sectors.dominates(new SectorKey(Ref.body(new Id(EriniumSpace.ID, "nowhere")), 0, 0, 0)),
                            "a body that does not exist");
                    field.check(!sectors.dominates(new SectorKey(Ref.system(new Id(EriniumSpace.ID, "nowhere")), 0, 0, 0)),
                            "a system that does not exist");
                    // Une lune qui tourne emporte sa grille : une autre, plus petite, est devant l'un de ses secteurs.
                    turned = Quat.axisAngle(new Vec3d(0, 0, 1), Math.PI);
                    Id small = new Id(EriniumSpace.ID, field.system.path() + "_small");
                    field.space.bodies().put(List.of(
                            Body.builder(moon).system(field.system).radius(10).sphereOfInfluence(2000)
                                    .motion(new Motion(LED, "{}")).build(),
                            Body.builder(small).system(field.system).radius(10).sphereOfInfluence(400)
                                    .motion(Motion.fixed(-512, -512, 512)).build()));
                    field.left.add(() -> field.space.bodies().remove(small, RemovalPolicy.REFUSE));
                    field.check(!sectors.dominates(new SectorKey(around, 0, 0, 0)), "the moon where the small one is");
                    field.check(sectors.dominates(new SectorKey(around, -1, -1, 0)), "the moon on the other side");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /**
     * Aucun mod ne s'en sert : personne n'est guetté, même un joueur dans l'espace. Un mod qui demande seulement qui est
     * actif reçoit quand même une réponse juste.
     */
    @GameTest(template = "empty", batch = "sectorUnused", timeoutTicks = 200)
    public static void nothingIsWatchedUntilSomeoneAsks(GameTestHelper helper) {
        Field field = new Field(helper, "unused");
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    field.left.add(() -> SpaceServer.get().restartSectors());
                    SpaceServer.get().restartSectors(nothingSaved(), List.of());
                    field.visitor(0);
                }))
                .thenIdle(15)
                .thenExecute(field.step(() -> {
                    field.same(0, SpaceServer.sectorsWatched(), "watched for nobody");
                    field.state(SectorState.ACTIVE, 1);
                    field.state(SectorState.ABSENT, 3);
                    field.same(Set.of(field.key(0)), field.active(),
                            "where someone stands");
                    field.check(SpaceServer.sectorsWatched() > 0, "nobody watched once asked");
                    field.same(List.of(), field.rocks.asked, "filled by nobody");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Une sauvegarde où aucun secteur n'a jamais été rempli. */
    private static Records nothingSaved() {
        return new Records() {
            @Override
            public Map<String, byte[]> readShard(String table, String shard) {
                return Map.of();
            }

            @Override
            public List<String> tables() {
                return List.of();
            }

            @Override
            public List<String> shards(String table) {
                return List.of();
            }

            @Override
            public void commit(Transaction transaction) {
                throw new IllegalStateException("something was written");
            }
        };
    }

    // Le remplissage

    @GameTest(template = "empty", batch = "sectorOnce", timeoutTicks = 300)
    public static void aSectorIsFilledOnce(GameTestHelper helper) {
        Field field = new Field(helper, "once");
        field.rocks.wanted = field.key(0)::equals;
        field.rocks.fill = context -> {
            for (int i = 0; i < 5; i++) {
                field.rock(context, i);
            }
        };
        Rule wrecks = new Rule();
        wrecks.wanted = field.key(0)::equals;
        wrecks.fill = context -> field.rock(context, -1);
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(field.step(() -> player[0] = field.visitor(0)))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.same(5, field.sectors().view(field.key(0)).objects().size(), "objects at first");
                    field.look(player[0], 100);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    // Changer l'arête en cours de partie déplacerait tout ce qui est déjà rempli.
                    Settings.hold(SpaceConfig.OBJECT_SECTOR_SIZE, 512);
                    SpaceServer.get().restartSectors();
                    SectorView again = field.sectors().view(field.key(0));
                    field.same(EDGE, field.sectors().size(), "the edge of the sectors of this world");
                    field.same(SectorState.LOADED, again.state(), "after a restart");
                    field.look(player[0], 0);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    SectorView again = field.sectors().view(field.key(0));
                    field.same(SectorState.ACTIVE, again.state(), "someone is back");
                    field.same(5, again.objects().size(), "objects after a restart");
                    field.same(1, field.rocks.asked.size(), "times it was filled");
                    // Un mod ajouté à une partie commencée.
                    field.rule(WRECKS, field.frame, wrecks);
                    field.look(player[0], 100);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> field.look(player[0], 0)))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    SectorView both = field.sectors().view(field.key(0));
                    field.same(Set.of(ROCKS, WRECKS), both.filledBy(), "who filled it");
                    field.same(6, both.objects().size(), "objects of both");
                    field.same(1, field.rocks.asked.size(), "times the first one filled it");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    @GameTest(template = "empty", batch = "sectorThrows", timeoutTicks = 300)
    public static void aFillerThatThrowsLeavesTheSectorKnown(GameTestHelper helper) {
        Field field = new Field(helper, "throws");
        // Le journal ne se tait plus sur ce qu’un essai précédent lui a fait dire.
        SpaceServer.get().restartSpatial();
        Logs logs = new Logs();
        field.left.add(logs::close);
        SectorContext[] kept = new SectorContext[1];
        field.rocks.wanted = field.key(0)::equals;
        field.rocks.fill = context -> {
            kept[0] = context;
            field.rock(context, 1);
            field.space.objects().spawn(TestDeclarations.PROBE, field.still(0), new CompoundTag(),
                    Double.POSITIVE_INFINITY);
            throw new IllegalStateException("this filler is broken on purpose");
        };
        Rule wrecks = new Rule();
        wrecks.wanted = field.key(1)::equals;
        field.rule(WRECKS, field.frame, wrecks);
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(field.step(() -> player[0] = field.visitor(0)))
                .thenIdle(40)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.KNOWN, 0);
                    field.gone(0);
                    field.check(field.space.objects().all().stream().noneMatch(object ->
                            object.anchor().around().equals(field.frame)), "it left something behind");
                    field.same(1, field.rocks.asked.size(), "times it was called while someone stays");
                    field.same(1, logs.count("this filler is broken on purpose"), "times it was said");
                    field.same(List.of(field.key(1)), wrecks.asked, "what the other filler did");
                    boolean closed = false;
                    try {
                        field.rock(kept[0], 0);
                    } catch (IllegalStateException expected) {
                        closed = true;
                    }
                    field.check(closed, "a context served after its call");
                    // Un pas de côté n'est pas une nouvelle approche.
                    field.look(player[0], 1);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.same(1, field.rocks.asked.size(), "times it was called without leaving");
                    field.look(player[0], 100);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.ABSENT, 0);
                    field.rocks.fill = context -> field.rock(context, 1);
                    field.look(player[0], 0);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.same(2, field.rocks.asked.size(), "times it was called in all");
                    field.only(0);
                    field.state(SectorState.ACTIVE, 0);
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Sorti de portée avant d'être rempli, un secteur attend la prochaine approche. */
    @GameTest(template = "empty", batch = "sectorFast", timeoutTicks = 200)
    public static void aFastTravellerFillsOnlyWhereItIs(GameTestHelper helper) {
        Field field = new Field(helper, "fast");
        Settings.hold(SpaceConfig.SECTOR_FILL_PER_TICK, 1);
        field.rocks.wanted = key -> key.x() < 50;
        ServerPlayer[] player = new ServerPlayer[1];
        int[] before = {0};
        helper.startSequence()
                .thenExecute(field.step(() -> player[0] = field.visitor(0)))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    before[0] = field.rocks.asked.size();
                    field.check(before[0] >= 2 && before[0] <= 4, "filled in three ticks: " + before[0]);
                    field.same(field.key(0), field.rocks.asked.get(0), "the nearest first");
                    for (int i = 1; i < before[0]; i++) {
                        field.check(!field.rocks.ticks.get(i).equals(field.rocks.ticks.get(i - 1)), "two in one tick");
                    }
                    field.look(player[0], 100);
                }))
                .thenIdle(10)
                .thenExecute(field.step(() -> {
                    field.check(field.rocks.asked.size() <= before[0] + 1, "filled behind it: " + field.rocks.asked);
                    field.look(player[0], 0);
                }))
                .thenIdle(12)
                .thenExecute(field.step(() -> {
                    field.same(7, field.rocks.asked.size(), "all of them in the end");
                    field.same(7, Set.copyOf(field.rocks.asked).size(), "each one once");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    // Les plafonds à zéro

    /** Tous dans le même tick : ni le nombre ni le temps ne comptent plus. */
    @GameTest(template = "empty", batch = "sectorNoCaps", timeoutTicks = 200)
    public static void zeroFillsWithoutLimit(GameTestHelper helper) {
        Field field = new Field(helper, "no_caps");
        Settings.hold(SpaceConfig.SECTOR_FILL_PER_TICK, 0);
        Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 0);
        helper.startSequence()
                .thenExecute(field.step(() -> field.hold(field.frame, 3 * EDGE)))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.same(123, field.rocks.asked.size(), "sectors at three edges or less");
                    field.same(1, Set.copyOf(field.rocks.ticks).size(), "ticks it took");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Presque pas de temps : un travail par tick, et rien de perdu. */
    @GameTest(template = "empty", batch = "sectorLittleTime", timeoutTicks = 200)
    public static void aShortBudgetSpreadsTheWork(GameTestHelper helper) {
        Field field = new Field(helper, "little_time");
        Settings.hold(SpaceConfig.SECTOR_FILL_PER_TICK, 0);
        Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 1);
        helper.startSequence()
                .thenExecute(field.step(() -> field.hold(field.frame, EDGE)))
                .thenIdle(20)
                .thenExecute(field.step(() -> {
                    field.same(7, field.rocks.asked.size(), "sectors at one edge or less");
                    field.same(7, Set.copyOf(field.rocks.ticks).size(), "ticks it took");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Un mod lent à dire ce qu'il veut ne prend pas tout le tick : l'heure est regardée entre deux questions. */
    @GameTest(template = "empty", batch = "sectorSlowQuestion", timeoutTicks = 200)
    public static void theTimeIsLookedAtBetweenTwoQuestions(GameTestHelper helper) {
        Field field = new Field(helper, "slow_question");
        Settings.hold(SpaceConfig.SECTOR_FILL_PER_TICK, 0);
        Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 1);
        MinecraftServer server = helper.getLevel().getServer();
        Map<Integer, Integer> questions = new HashMap<>();
        field.rocks.wanted = key -> {
            questions.merge(server.getTickCount(), 1, Integer::sum);
            return false;
        };
        helper.startSequence()
                .thenExecute(field.step(() -> field.hold(field.frame, 3 * EDGE)))
                .thenIdle(20)
                .thenExecute(field.step(() -> {
                    field.check(questions.size() > 5, "ticks with a question: " + questions);
                    field.same(Set.of(1), Set.copyOf(questions.values()), "questions in a tick");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Une prise de fond, derrière une autre qui a toujours à faire, finit par passer ; jamais si le réglage vaut 0. */
    @GameTest(template = "empty", batch = "sectorClimbs", timeoutTicks = 300)
    public static void aLowPriorityHoldIsServedInTheEnd(GameTestHelper helper) {
        Field field = new Field(helper, "climbs");
        Settings.hold(SpaceConfig.SECTOR_FILL_PER_TICK, 0);
        Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 1);
        Settings.hold(SpaceConfig.SECTOR_CLIMB_AFTER_TICKS, 0);
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    UUID far = field.probe(field.still(5000));
                    SectorHold low = field.sectors().hold(Ref.object(far), 0, SectorPriority.BACKGROUND);
                    field.left.add(low::close);
                    field.hold(field.frame, 1e6);
                }))
                .thenIdle(40)
                .thenExecute(field.step(() -> {
                    field.check(!field.rocks.asked.contains(field.key(5000)), "it climbed with 0");
                    Settings.hold(SpaceConfig.SECTOR_CLIMB_AFTER_TICKS, 2);
                }))
                .thenIdle(40)
                .thenExecute(field.step(() -> field.check(field.rocks.asked.contains(field.key(5000)), "it never ran")))
                .thenExecute(field::close).thenSucceed();
    }

    @GameTest(template = "empty", batch = "sectorNoRadius", timeoutTicks = 200)
    public static void aRadiusOfZeroLeavesPlayersOut(GameTestHelper helper) {
        Field field = new Field(helper, "no_radius");
        Settings.hold(SpaceConfig.SECTOR_ACTIVE_RADIUS, 0.0);
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    field.visitor(0);
                    field.hold(Ref.object(field.probe(field.still(20))), 0);
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.ABSENT, 0);
                    field.same(List.of(field.key(20)), field.rocks.asked, "only the hold counts");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    // Reprendre ce que personne n'a touché

    /** Remplit ces secteurs par des prises, puis les laisse dormir. */
    private static GameTestSequence filled(Field field, long... sectors) {
        return field.helper.startSequence()
                .thenExecute(field.step(() -> {
                    Settings.hold(SpaceConfig.SECTOR_RECLAIM_HOURS, 1.0);
                    Settings.hold(SpaceConfig.SECTOR_FILL_PER_TICK, 0);
                    Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 0);
                    List<SectorHold> holds = new ArrayList<>();
                    for (long x : sectors) {
                        holds.add(field.hold(Ref.object(field.probe(field.still(x))), 0));
                    }
                    field.left.add(() -> holds.forEach(SectorHold::close));
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(sectors.length, field.rocks.asked.size(), "sectors filled");
                    field.left.remove(field.left.size() - 1).run();
                }))
                .thenIdle(3);
    }

    @GameTest(template = "empty", batch = "sectorTouched", timeoutTicks = 300)
    public static void aTouchedSectorIsNeverReclaimed(GameTestHelper helper) {
        Field field = new Field(helper, "touched");
        List<Long> seeds = new ArrayList<>();
        field.rocks.fill = context -> {
            if (context.sector().equals(field.key(0))) {
                seeds.add(context.seed());
            }
            field.rock(context, 0);
            field.rock(context, 1);
            if (context.sector().equals(field.key(6))) {
                context.spawn(TestDeclarations.PROBE, field.still(6), new CompoundTag(), 60);
            }
        };
        filled(field, 0, 1, 2, 3, 4, 5, 6)
                .thenExecute(field.step(() -> {
                    var objects = field.space.objects();
                    objects.move(field.sectors().view(field.key(1)).objects().get(0), field.still(1));
                    objects.remove(field.sectors().view(field.key(2)).objects().get(0));
                    objects.setData(field.sectors().view(field.key(3)).objects().get(0), new CompoundTag());
                    objects.transfer(field.sectors().view(field.key(4)).objects().get(0), Owner.team("red"));
                    objects.setLifetime(field.sectors().view(field.key(5)).objects().get(0), 1e9);
                    field.check(!field.sectors().view(field.key(0)).touched(), "nobody touched it");
                    for (int x = 1; x <= 5; x++) {
                        field.check(field.sectors().view(field.key(x)).touched(), "touched: " + x);
                    }
                    field.later(0.5);
                }))
                .thenIdle(25)
                .thenExecute(field.step(() -> {
                    field.same(2, field.sectors().view(field.key(0)).objects().size(), "too early");
                    // L'un des siens est arrivé au bout de sa durée : c'était prévu, personne n'y a touché.
                    field.same(2, field.sectors().view(field.key(6)).objects().size(), "one of them has expired");
                    field.later(0.6);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.gone(0);
                    field.gone(6);
                    field.same(1, field.sectors().view(field.key(2)).objects().size(), "one was removed");
                    for (int x : new int[] {1, 3, 4, 5}) {
                        field.same(2, field.sectors().view(field.key(x)).objects().size(), "objects of sector " + x);
                    }
                    field.check(field.changes.containsAll(List.of("0: IDLE > REMOVABLE", "0: REMOVABLE > TO_COMPACT")),
                            field.changes.toString());
                    // Une écriture groupée a pu passer entre-temps.
                    field.check(Set.of(SectorState.TO_COMPACT, SectorState.ABSENT).contains(field.sectors().view(field.key(0))
                            .state()), "its content is gone");
                    field.space.storage().flush();
                }))
                .thenIdle(2)
                .thenExecute(field.step(() -> {
                    field.state(SectorState.ABSENT, 0);
                    field.check(field.changes.contains("0: TO_COMPACT > ABSENT"), field.changes.toString());
                    field.hold(field.frame, 0);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(2, field.sectors().view(field.key(0)).objects().size(), "made again");
                    field.check(seeds.size() == 2 && seeds.get(0).equals(seeds.get(1)), "the seeds: " + seeds);
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Un caillou abîmé ou réparé par un mod est un caillou changé : son secteur n'est plus repris ; ses points restent. */
    @GameTest(template = "empty", batch = "sectorHurt", timeoutTicks = 200)
    public static void aHurtRockKeepsItsSector(GameTestHelper helper) {
        Field field = new Field(helper, "hurt");
        IntegrityLayout layout = IntegrityLayout.builder().component("crust", 50).vital().build();
        Ref[] rocks = new Ref[3];
        filled(field, 0, 1, 2)
                .thenExecute(field.step(() -> {
                    for (int x = 0; x < 3; x++) {
                        rocks[x] = Ref.object(field.only(x));
                        IntegrityGameTests.dress(field.space, rocks[x], layout);
                    }
                    field.left.add(() -> List.of(rocks).forEach(rock -> IntegrityGameTests.dress(field.space, rock, null)));
                    field.space.integrity().damage(DamageRequest.builder(rocks[1], LED).points(20).build());
                    field.space.integrity().set(rocks[2], "crust", 10);
                    field.check(!field.sectors().view(field.key(0)).touched(), "nobody touched it");
                    field.check(field.sectors().view(field.key(1)).touched(), "a hit is not noted");
                    field.check(field.sectors().view(field.key(2)).touched(), "points that are set are not noted");
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(0L), field.taken(0, 1, 2), "taken back");
                    field.same(30.0, field.space.integrity().of(rocks[1]).orElseThrow(
                            () -> new GameTestAssertException("no points")).component("crust").orElseThrow().points(),
                            "what the hit left");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Ce qui tient à un objet du secteur, un secteur chacun ; puis tout s'en va, et ils sont repris. */
    @GameTest(template = "empty", batch = "sectorAnchored", timeoutTicks = 400)
    public static void somethingAnchoredPreventsReclaim(GameTestHelper helper) {
        Field field = new Field(helper, "anchored");
        List<Runnable> release = new ArrayList<>();
        long[] all = LongStream.rangeClosed(0, 13).toArray();
        filled(field, all)
                .thenExecute(field.step(() -> {
                    field.left.add(() -> release.forEach(Runnable::run));
                    SpaceService space = field.space;
                    LongFunction<Anchor> on =
                            x -> new Anchor(Ref.object(field.only(x)), Motion.fixed(0, 5000, 0));
                    UUID object = field.probe(on.apply(1));
                    release.add(() -> space.objects().remove(object));
                    UUID adrift = space.vessels().request(TestDeclarations.SHIP).free(on.apply(2)).create().id();
                    release.add(() -> space.vessels().remove(adrift));
                    UUID parked = space.vessels().request(TestDeclarations.SHIP).at(Destination.object(field.only(3)))
                            .create().id();
                    release.add(() -> space.vessels().remove(parked));
                    UUID region = space.regions().request(RegionGameTests.PLAIN)
                            .inSpace(new Id(EriniumSpace.ID, "test"), 1, 1).anchor(on.apply(4)).create().id();
                    release.add(() -> space.regions().remove(region));
                    UUID zone = space.zones().create(ZoneGameTests.COUNTING, on.apply(5), ZoneShapes.sphere(1),
                            new CompoundTag()).id();
                    release.add(() -> space.zones().remove(zone));
                    SpaceEvent carried = space.events().request(EventGameTests.STORM).anchor(on.apply(6))
                            .duration(Double.POSITIVE_INFINITY).ignoreConditions().start();
                    release.add(() -> space.events().end(carried.id()));
                    // Celui-là ne tient à rien du secteur : il s'y passe.
                    SpaceEvent there = space.events().request(EventGameTests.STORM).anchor(field.still(7))
                            .duration(Double.POSITIVE_INFINITY).ignoreConditions().start();
                    release.add(() -> space.events().end(there.id()));
                    // Quelqu’un regarde l’espace depuis une place accrochée à l’objet, trop loin pour réveiller son secteur.
                    ServerPlayer player = field.visitor(500);
                    space.viewpoints().follow(player, on.apply(8));
                    release.add(() -> field.look(player, 500));
                    SectorHold hold = field.hold(field.frame, 0);
                    release.add(hold::close);
                    // Un déroulement qui attend sa première étape, à la place qu’on lui a donnée.
                    space.events().startScenario(LATER, ScenarioStart.named("rock").at(on.apply(9)));
                    release.add(() -> space.events().stopScenario(LATER, "rock"));
                    // La suite d’un événement fini : elle part dans trois heures, et rien ne peut l’en empêcher.
                    entails = true;
                    space.events().end(space.events().request(HALT).anchor(on.apply(10)).ignoreConditions().start().id());
                    entails = false;
                    // Un autre qui a fini sa première étape, et garde sa place pour la seconde.
                    halt = on.apply(11);
                    space.events().startScenario(TOUR);
                    release.add(() -> space.events().stopScenario(TOUR));
                    release.add(space.spatial().watch(Ref.object(field.only(12)), 10, Set.of())::close);
                }))
                .thenIdle(65)
                .thenExecute(field.step(() -> {
                    halt = null;
                    field.check(SpaceServer.get().pendingEventChains() > 0, "nothing follows the event");
                    field.check(field.space.events().scenarios().stream().anyMatch(run -> run.scenario().equals(TOUR)
                            && run.step() == 1), "the second step does not wait: " + field.space.events().scenarios());
                    field.check(field.space.events().active().stream().noneMatch(event -> event.type().equals(HALT)),
                            "an event is still there");
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(13L), field.taken(all), "sectors taken back");
                    release.forEach(Runnable::run);
                    release.clear();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.later(2)))
                // Ce qui suivait l’événement est parti, et fini.
                .thenIdle(65)
                .thenExecute(field.step(() -> field.later(1)))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(LongStream.of(all).boxed().toList(), field.taken(all), "sectors taken back in the end");
                    for (long x : all) {
                        field.gone(x);
                    }
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Un événement dont la loi est en panne se passe on ne sait où dans son système : rien n'y est repris. */
    @GameTest(template = "empty", batch = "sectorLostEvent", timeoutTicks = 300)
    public static void anEventLostInItsSystemKeepsItsSectors(GameTestHelper helper) {
        Field field = new Field(helper, "lost_event");
        Id other = new Id(EriniumSpace.ID, field.system.path() + "_other");
        SectorKey elsewhere = new SectorKey(Ref.system(other), 0, 0, 0);
        field.space.bodies().putSystems(List.of(StarSystem.builder(other).build()));
        field.left.add(() -> field.space.bodies().removeSystem(other));
        field.emptied(elsewhere.frame());
        Rule rule = new Rule();
        rule.fill = context -> field.rock(context, 0);
        field.rule(ROCKS, elsewhere.frame(), rule);
        SectorHold[] hold = new SectorHold[1];
        filled(field, 0, 1)
                .thenExecute(field.step(() -> hold[0] = field.hold(elsewhere.frame(), 0)))
                .thenIdle(3)
                .thenExecute(field.step(() -> hold[0].close()))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    led = () -> {
                        throw new IllegalStateException("this led law is broken on purpose");
                    };
                    for (Anchor at : List.of(new Anchor(field.frame, new Motion(LED, "{}")),
                            // Celui d’un monde n’est nulle part dans l’espace : il ne retient rien.
                            new Anchor(Ref.level(new Id("minecraft", "overworld")), Motion.fixed(0, 64, 0)))) {
                        UUID event = field.space.events().request(EventGameTests.STORM).anchor(at)
                                .duration(Double.POSITIVE_INFINITY).ignoreConditions().start().id();
                        field.left.add(() -> field.space.events().end(event));
                    }
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(), field.taken(0, 1), "taken back in the system of a lost event");
                    field.same(Set.of(), field.sectors().view(elsewhere).filledBy(), "who filled the other system");
                    led = () -> {
                    };
                    SpaceServer.get().reclaimSectors();
                }))
                .thenIdle(3)
                // On sait de nouveau où il est : à l’origine, dans le premier secteur.
                .thenExecute(field.step(() -> field.same(List.of(1L), field.taken(0, 1), "taken back once it is known")))
                .thenExecute(field::close).thenSucceed();
    }

    /** Ce qui tient peut-être à un objet ne se lit pas : rien n'est repris, nulle part, et le moteur le dit. */
    @GameTest(template = "empty", batch = "sectorUnreadable", timeoutTicks = 300)
    public static void nothingIsTakenBackWhileARecordCannotBeRead(GameTestHelper helper) {
        Field field = new Field(helper, "unreadable");
        SpaceServer.get().restartSpatial();
        Logs logs = new Logs();
        field.left.add(logs::close);
        ServerPlayer[] player = new ServerPlayer[1];
        Runnable[] readable = new Runnable[1];
        filled(field, 0, 1)
                .thenExecute(field.step(() -> {
                    player[0] = field.visitor(500);
                    UUID zone = field.space.zones().create(ZoneGameTests.COUNTING, new Anchor(Ref.object(field.only(0)),
                            Motion.fixed(5000, 0, 0)), ZoneShapes.sphere(1), new CompoundTag()).id();
                    field.left.add(() -> field.space.zones().remove(zone));
                    readable[0] = field.unreadable("zones", zone.toString()::equals, SpaceServer.get()::restartZones);
                    field.check(field.space.zones().get(zone).isEmpty(), "this zone is still read");
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(SpaceServer.get()::reclaimSectors))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(), field.taken(0, 1), "taken back without knowing what holds them");
                    String said = ask(field, player[0], "space sector info");
                    field.check(said.contains("cannot be read") && said.contains("zones 1"), "not told: " + said);
                    field.same(1, logs.said("cannot be read"), "times the log said it");
                    readable[0].run();
                    SpaceServer.get().reclaimSectors();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(1L), field.taken(0, 1), "taken back once everything is read");
                    String said = ask(field, player[0], "space sector info");
                    field.check(!said.contains("cannot be read"), "still told: " + said);
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Son contenu ne se lit pas : ce secteur n'est pas vide, et le remplir de nouveau le mettrait en double. */
    @GameTest(template = "empty", batch = "sectorUnreadableContent", timeoutTicks = 300)
    public static void aSectorWhoseObjectsCannotBeReadIsNotMadeTwice(GameTestHelper helper) {
        Field field = new Field(helper, "unreadable_content");
        field.rocks.fill = context -> {
            for (int i = 0; i < 3; i++) {
                field.rock(context, i);
            }
        };
        Runnable[] readable = new Runnable[1];
        filled(field, 0)
                .thenExecute(field.step(() -> {
                    Set<String> made = field.sectors().view(field.key(0)).objects().stream().map(UUID::toString)
                            .collect(Collectors.toSet());
                    readable[0] = field.unreadable("objects", made::contains, SpaceServer.get()::restartObjects);
                    field.same(List.of(), field.sectors().view(field.key(0)).objects(), "objects it can read");
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.hold(field.frame, 0)))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    readable[0].run();
                    field.same(3, field.sectors().view(field.key(0)).objects().size(), "rocks once they are read again");
                    field.same(1, field.rocks.asked.size(), "times it was filled");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /**
     * Ce qui change dans un secteur qu'on ne sait pas lire est noté quand même : une fois relu, il n'est pas repris avec
     * ce que quelqu'un y a déplacé, ni avec ce qui reste d'un objet retiré.
     */
    @GameTest(template = "empty", batch = "sectorUnreadableMark", timeoutTicks = 300)
    public static void whatChangesInAnUnreadableSectorIsKept(GameTestHelper helper) {
        Field field = new Field(helper, "unreadable_mark");
        field.rocks.fill = context -> {
            field.rock(context, 0);
            field.rock(context, 1);
        };
        List<List<UUID>> made = new ArrayList<>();
        filled(field, 0, 1, 2)
                .thenExecute(field.step(() -> {
                    Runnable readable = field.unreadable("sectors", id -> id.matches("[012] 0 0 .*")
                            && id.endsWith(" " + field.frame.key()), SpaceServer.get()::restartSectors);
                    for (int x = 0; x <= 2; x++) {
                        SectorView lost = field.sectors().view(field.key(x));
                        field.same(Set.of(), lost.filledBy(), "who filled a sector it cannot read");
                        made.add(lost.objects());
                    }
                    field.space.objects().move(made.get(0).get(0), field.still(3));
                    field.space.objects().remove(made.get(1).get(0));
                    // Un redémarrage de plus avant qu'il ne se relise.
                    SpaceServer.get().restartSectors();
                    readable.run();
                    field.same(Set.copyOf(made.get(0)), Set.copyOf(field.sectors().view(field.key(0)).objects()),
                            "what was moved is still of it");
                    field.same(List.of(true, true, false), LongStream.rangeClosed(0, 2).mapToObj(x -> field.sectors()
                            .view(field.key(x)).touched()).toList(), "the sectors someone touched");
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(2L), field.taken(0, 1, 2), "taken back");
                    field.same(Set.copyOf(made.get(0)), Set.copyOf(field.sectors().view(field.key(0)).objects()),
                            "objects of the first");
                    field.same(made.get(1).subList(1, 2), field.sectors().view(field.key(1)).objects(), "what was left");
                    field.hold(field.frame, 1024);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(2, field.sectors().view(field.key(0)).objects().size(), "objects when someone is back");
                    field.same(1, field.sectors().view(field.key(1)).objects().size(), "nothing is made again");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /**
     * L'enregistrement d'un secteur s'est perdu avec un fichier abîmé, pas ce qu'il contient : rien n'est refait par-dessus,
     * et il n'est pas repris puisque plus personne ne sait si quelqu'un y avait touché.
     */
    @GameTest(template = "empty", batch = "sectorLost", timeoutTicks = 300)
    public static void aLostSectorIsNotMadeAgainOverWhatIsLeft(GameTestHelper helper) {
        Field field = new Field(helper, "lost");
        List<UUID> rocks = new ArrayList<>();
        SectorHold[] near = new SectorHold[1];
        filled(field, 0, 1, 2)
                .thenExecute(field.step(() -> {
                    LongStream.rangeClosed(0, 2).forEach(x -> rocks.add(field.only(x)));
                    field.space.objects().move(rocks.get(0), field.still(4));
                    field.lost("sectors", id -> id.matches("[01] 0 0 .*") && id.endsWith(" " + field.frame.key()));
                    SpaceServer.get().restartSectors();
                    near[0] = field.hold(field.frame, 1024);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(rocks, LongStream.rangeClosed(0, 2).mapToObj(field::only).toList(), "what they hold");
                    List<SectorView> seen = LongStream.rangeClosed(0, 2).mapToObj(x -> field.sectors()
                            .view(field.key(x))).toList();
                    field.same(List.of(true, true, false), seen.stream().map(SectorView::touched).toList(),
                            "the sectors someone may have touched");
                    field.same(Set.of(ROCKS), seen.get(0).filledBy(), "who filled the first");
                    near[0].close();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.later(2)))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(2L), field.taken(0, 1, 2), "taken back");
                    field.same(rocks.subList(0, 2), List.of(field.only(0), field.only(1)), "what is left");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** La clé d'un lieu écrite par une version à venir de son mod, ou du moteur : personne ne sait où va ce véhicule. */
    private static void boundForANewerPlace(GameTestHelper helper, String name, Id type) {
        Field field = new Field(helper, name);
        UUID[] ship = new UUID[1];
        filled(field, 0, 1)
                .thenExecute(field.step(() -> {
                    ship[0] = field.space.vessels().request(TestDeclarations.SHIP).free(field.still(400)).create().id();
                    field.left.add(() -> field.space.vessels().remove(ship[0]));
                    // Une clé d'aujourd'hui à la lire : c'est sa version qui dit qu'elle peut vouloir dire autre chose.
                    Destination place = new Destination(type, field.only(0).toString());
                    Fleet fleet = fleet(field);
                    FleetVessel vessel = fleet.get(ship[0]).orElseThrow();
                    // Ce que donne au chargement une clé d'une version plus récente : gardée, avec sa version.
                    fleet.update(new FleetVessel(vessel.id(), vessel.type(), vessel.owner(), vessel.name(),
                            new VesselState.Parked(place), vessel.crew(), vessel.data(), vessel.attachments(),
                            Map.of(place, 99), vessel.embodiment()));
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(), field.taken(0, 1), "taken back without knowing where a vessel goes");
                    field.space.vessels().remove(ship[0]);
                    SpaceServer.get().reclaimSectors();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(List.of(0L, 1L), field.taken(0, 1), "taken back without it")))
                .thenExecute(field::close).thenSucceed();
    }

    private static Fleet fleet(Field field) {
        try {
            java.lang.reflect.Field fleet = field.space.vessels().getClass().getDeclaredField("fleet");
            fleet.setAccessible(true);
            return (Fleet) fleet.get(field.space.vessels());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @GameTest(template = "empty", batch = "sectorNewerPlace", timeoutTicks = 300)
    public static void aVesselBoundForANewerPlaceKeepsEverything(GameTestHelper helper) {
        boundForANewerPlace(helper, "newer_place", TestDeclarations.GATE);
    }

    @GameTest(template = "empty", batch = "sectorNewerObject", timeoutTicks = 300)
    public static void aVesselBoundForAnObjectOfANewerEngineKeepsEverything(GameTestHelper helper) {
        boundForANewerPlace(helper, "newer_object", Destination.OBJECT);
    }

    /** Un fichier de la sauvegarde s'est abîmé : ce qu'il a perdu tenait peut-être à un objet. */
    @GameTest(template = "empty", batch = "sectorDamagedFile", timeoutTicks = 300)
    public static void nothingIsTakenBackUntilADamagedFileIsDealtWith(GameTestHelper helper) {
        Field field = new Field(helper, "damaged_file");
        Path data = helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve(EriniumSpace.ID)
                .resolve("data").resolve("t_damaged");
        CachedStore store = SpaceServer.get().simulation().store();
        Key first = new Key("damaged", "a", "first");
        Key second = new Key("damaged", "a", "second");
        field.left.add(() -> {
            store.commit(new Transaction().remove(first).remove(second));
            store.flush();
            files(data).forEach(SectorGameTests::delete);
        });
        ServerPlayer[] player = new ServerPlayer[1];
        filled(field, 0)
                .thenExecute(field.step(() -> {
                    player[0] = field.visitor(500);
                    store.commit(new Transaction().put(first, new byte[] {1}));
                    store.flush();
                    field.same(1, files(data).size(), "files of this table");
                    write(files(data).get(0), "not a file of records");
                    store.commit(new Transaction().put(second, new byte[] {2}));
                    store.flush();
                    field.same(2, files(data).size(), "the damaged file set aside, and the new one");
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(), field.taken(0), "taken back without knowing what was lost");
                    String said = ask(field, player[0], "space sector info");
                    field.check(said.contains("damaged files 1"), "not told: " + said);
                    files(data).stream().filter(file -> file.toString().contains(".corrupt-"))
                            .forEach(SectorGameTests::delete);
                    SpaceServer.get().reclaimSectors();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(List.of(0L), field.taken(0), "taken back once it is removed")))
                .thenExecute(field::close).thenSucceed();
    }

    private static List<Path> files(Path directory) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (var files = Files.list(directory)) {
            return files.toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path file, String content) {
        try {
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Ce à quoi un événement tenait n'existe plus, ou n'est pas dans l'espace : il n'y a lieu nulle part. */
    @GameTest(template = "empty", batch = "sectorVanishedAnchor", timeoutTicks = 300)
    public static void anEventWhoseAnchorIsGoneHoldsNothing(GameTestHelper helper) {
        Field field = new Field(helper, "vanished_anchor");
        Id other = new Id(EriniumSpace.ID, field.system.path() + "_other");
        field.space.bodies().putSystems(List.of(StarSystem.builder(other).build()));
        field.left.add(() -> field.space.bodies().removeSystem(other));
        UUID[] astray = new UUID[1];
        filled(field, 0, 1)
                .thenExecute(field.step(() -> {
                    SpaceService space = field.space;
                    UUID gone = field.probe(field.still(50));
                    Anchor on = new Anchor(Ref.object(gone), Motion.fixed(10, 0, 0));
                    UUID carried = field.probe(on);
                    UUID adrift = space.vessels().request(TestDeclarations.SHIP).free(on).create().id();
                    field.left.add(() -> space.vessels().remove(adrift));
                    UUID region = space.regions().request(RegionGameTests.PLAIN)
                            .inSpace(new Id(EriniumSpace.ID, "test"), 1, 1).create().id();
                    field.left.add(() -> space.regions().remove(region));
                    // Celui-là est toujours là, sans qu'on sache où.
                    led = () -> {
                        throw new IllegalStateException("this led law is broken on purpose");
                    };
                    astray[0] = field.probe(new Anchor(field.frame, new Motion(LED, "{}")));
                    for (Ref around : List.of(Ref.object(gone), Ref.object(carried), Ref.vessel(adrift),
                            Ref.region(region), Ref.system(other), Ref.object(astray[0]))) {
                        UUID event = space.events().request(EventGameTests.STORM)
                                .anchor(new Anchor(around, Motion.still())).duration(Double.POSITIVE_INFINITY)
                                .ignoreConditions().start().id();
                        field.left.add(() -> space.events().end(event));
                    }
                    space.objects().remove(gone);
                    space.bodies().removeSystem(other);
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(), field.taken(0, 1), "taken back while nobody knows where an event is");
                    field.space.objects().remove(astray[0]);
                    SpaceServer.get().reclaimSectors();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(List.of(0L, 1L), field.taken(0, 1), "taken back")))
                .thenExecute(field::close).thenSucceed();
    }

    /** Le repère d'un événement n'est pas du moteur, ou sa clé ne se lit pas : on ne sait pas où il a lieu, donc tout reste. */
    @GameTest(template = "empty", batch = "sectorUnreadableAnchor", timeoutTicks = 300)
    public static void anEventAtAPlaceItCannotReadKeepsEverySector(GameTestHelper helper) {
        Field field = new Field(helper, "unreadable_anchor");
        UUID[] event = new UUID[1];
        GameTestSequence sequence = filled(field, 0, 1);
        for (Ref around : List.of(new Ref(new Id("other", "station"), UUID.randomUUID().toString()),
                new Ref(Ref.OBJECT, "newer/7"), new Ref(Ref.BODY, "Newer 7"), new Ref(Ref.SYSTEM, "Newer 7"))) {
            sequence.thenExecute(field.step(() -> {
                UUID now = field.space.events().request(EventGameTests.STORM).anchor(new Anchor(around, Motion.still()))
                        .duration(Double.POSITIVE_INFINITY).ignoreConditions().start().id();
                event[0] = now;
                field.left.add(() -> field.space.events().end(now));
                field.later(2);
            })).thenIdle(3).thenExecute(field.step(() -> {
                field.same(List.of(), field.taken(0, 1), "taken back during an event around " + around);
                field.space.events().end(event[0]);
            })).thenIdle(1);
        }
        sequence.thenExecute(field.step(SpaceServer.get()::reclaimSectors)).thenIdle(3)
                .thenExecute(field.step(() -> field.same(List.of(0L, 1L), field.taken(0, 1), "taken back")))
                .thenExecute(field::close).thenSucceed();
    }

    /** Le remplissage est fini quand il est acquis : ce qu'un auditeur change juste après n'en fait plus partie. */
    @GameTest(template = "empty", batch = "sectorAfterFilling", timeoutTicks = 200)
    public static void aChangeRightAfterAFillingIsNoted(GameTestHelper helper) {
        Field field = new Field(helper, "after_filling");
        SectorContext[] kept = new SectorContext[1];
        UUID[] rocks = new UUID[2];
        List<String> late = new ArrayList<>();
        field.rocks.fill = context -> {
            kept[0] = context;
            rocks[0] = field.rock(context, 0).id();
            rocks[1] = field.rock(context, 1).id();
            field.space.objects().remove(rocks[0]);
        };
        field.listen(ObjectRemovedEvent.class, event -> {
            if (field.closed || !event.object().id().equals(rocks[0])) {
                return;
            }
            field.space.objects().move(rocks[1], field.still(0));
            try {
                field.rock(kept[0], 2);
                late.add("made one more");
            } catch (IllegalStateException e) {
                late.add("refused");
            }
        });
        filled(field, 0)
                .thenExecute(field.step(() -> {
                    field.same(List.of("refused"), late, "a rock added once the filling is done");
                    field.check(field.sectors().view(field.key(0)).touched(), "what a listener moved is not noted");
                    field.same(rocks[1], field.only(0), "what is left");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Des secteurs dont plus aucun ne se lit : leur arête ne se sait plus, mais elle ne change pas pour autant. */
    @GameTest(template = "empty", batch = "sectorUnreadableEdge", timeoutTicks = 300)
    public static void theEdgeStaysWhileASectorCannotBeRead(GameTestHelper helper) {
        Field field = new Field(helper, "unreadable_edge");
        filled(field, 0)
                .thenExecute(field.step(() -> {
                    field.unreadable("sectors", id -> true, SpaceServer.get()::restartSectors);
                    field.same(EDGE, field.sectors().size(), "the edge after a restart");
                    Settings.hold(SpaceConfig.OBJECT_SECTOR_SIZE, 512);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(EDGE, field.sectors().size(), "the edge of what is there")))
                .thenExecute(field::close).thenSucceed();
    }

    /** Le mod d'un remplisseur peut poser l'objet d'un autre mod, retiré depuis : personne ne peut dire oui pour lui. */
    @GameTest(template = "empty", batch = "sectorMissingType", timeoutTicks = 300)
    public static void anObjectOfAMissingModPreventsReclaim(GameTestHelper helper) {
        Field field = new Field(helper, "missing_type");
        filled(field, 0, 1)
                .thenExecute(field.step(() -> {
                    ObjectRegistry saved = new ObjectRegistry(SpaceServer.get().simulation().store(), law -> 0);
                    FreeObject rock = saved.get(field.only(0)).orElseThrow();
                    saved.update(new FreeObject(rock.id(), new Id("gone", "rock"), rock.anchor(), rock.owner(), rock.data(),
                            rock.expiresAt(), rock.origin()));
                    SpaceServer.get().restartObjects();
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(List.of(1L), field.taken(0, 1), "taken back")))
                .thenExecute(field::close).thenSucceed();
    }

    /** Changer tous les objets d'un secteur dans un même lot n'en recopie aucun, au remplissage comme après. */
    @GameTest(template = "empty", batch = "sectorBatch", timeoutTicks = 200)
    public static void aBatchOfChangesCopiesNothing(GameTestHelper helper) {
        Field field = new Field(helper, "batch");
        CachedStore store = SpaceServer.get().simulation().store();
        List<Long> copied = new ArrayList<>();
        Consumer<Runnable> count = work -> {
            long before = store.copied();
            work.run();
            copied.add(store.copied() - before);
        };
        field.rocks.fill = context -> count.accept(() -> {
            for (int i = 0; i < 200; i++) {
                field.space.objects().transfer(field.rock(context, i).id(), Owner.team("red"));
            }
        });
        filled(field, 0)
                .thenExecute(field.step(() -> {
                    List<UUID> rocks = field.sectors().view(field.key(0)).objects();
                    field.check(!field.sectors().view(field.key(0)).touched(), "touched by its own filler");
                    for (int pass = 0; pass < 2; pass++) {
                        double x = pass;
                        count.accept(() -> field.space.storage().batch(Durability.DEFERRED, batch -> rocks.forEach(id ->
                                field.space.objects().move(id, new Anchor(field.frame, Motion.fixed(x, 0, 0))))));
                        field.check(field.sectors().view(field.key(0)).touched(), "nobody touched it");
                    }
                    count.accept(() -> field.space.storage().batch(Durability.DEFERRED, batch -> rocks.forEach(
                            field.space.objects()::remove)));
                    field.same(List.of(0L, 0L, 0L, 0L), copied, "writes copied by the fill, each change and the removal");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Ce qui retient les secteurs est relevé une fois, pas une fois par secteur : quarante refus coûtent un regard. */
    @GameTest(template = "empty", batch = "sectorSurvey", timeoutTicks = 200)
    public static void manyHeldSectorsCostOneLook(GameTestHelper helper) {
        Field field = new Field(helper, "survey");
        long[] all = LongStream.range(0, 40).toArray();
        long[] before = new long[1];
        filled(field, all)
                .thenExecute(field.step(() -> {
                    for (long x : all) {
                        UUID ship = field.space.vessels().request(TestDeclarations.SHIP)
                                .free(new Anchor(Ref.object(field.only(x)), Motion.still())).create().id();
                        field.left.add(() -> field.space.vessels().remove(ship));
                    }
                    before[0] = SpaceServer.get().reclaimLooked();
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(), field.taken(all), "taken back although a vessel is there");
                    long looked = SpaceServer.get().reclaimLooked() - before[0];
                    long things = field.space.objects().all().size() + field.space.vessels().all().size()
                            + field.space.regions().all().size() + field.space.zones().all().size()
                            + field.space.events().active().size();
                    field.check(looked >= all.length, "not even one look at each: " + looked);
                    field.check(looked <= 3 * things, looked + " things looked at, when there are " + things);
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Sans limite de temps, un tick a quand même une fin : la suite passe au suivant, et tout y passe. */
    @GameTest(template = "empty", batch = "sectorGuard", timeoutTicks = 300)
    public static void aTickEndsEvenWithoutATimeLimit(GameTestHelper helper) {
        Field field = new Field(helper, "guard");
        long[] all = LongStream.range(0, 7).toArray();
        field.left.add(() -> SpaceServer.get().restartSectors());
        SpaceServer.get().restartSectors(3);
        int[] taken = new int[1];
        helper.startSequence()
                .thenExecute(field.step(() -> {
                    Settings.hold(SpaceConfig.SECTOR_RECLAIM_HOURS, 1.0);
                    Settings.hold(SpaceConfig.SECTOR_FILL_PER_TICK, 0);
                    Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 0);
                    List<SectorHold> holds = LongStream.of(all).mapToObj(x ->
                            field.hold(Ref.object(field.probe(field.still(x))), 0)).toList();
                    field.left.add(() -> holds.forEach(SectorHold::close));
                }))
                .thenIdle(12)
                .thenExecute(field.step(() -> {
                    field.same(all.length, field.rocks.asked.size(), "sectors filled");
                    field.check(Set.copyOf(field.rocks.ticks).size() > 1, "all in one tick");
                    field.left.remove(field.left.size() - 1).run();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.later(2)))
                .thenIdle(1)
                .thenExecute(field.step(() -> {
                    taken[0] = field.taken(all).size();
                    field.check(taken[0] < all.length, "all taken back in one tick");
                }))
                .thenIdle(100)
                .thenExecute(field.step(() -> field.same(all.length, field.taken(all).size(), "taken back in the end")))
                .thenExecute(field::close).thenSucceed();
    }

    /** À zéro, un secteur est repris dès que son heure est venue, sans attendre la prochaine recherche. */
    @GameTest(template = "empty", batch = "sectorAtOnce", timeoutTicks = 200)
    public static void zeroSearchesAtEveryTick(GameTestHelper helper) {
        Field field = new Field(helper, "at_once");
        filled(field, 0, 1)
                .thenExecute(field.step(() -> {
                    Settings.hold(SpaceConfig.SECTOR_RECLAIM_CHECK_SECONDS, 0);
                    UniverseClock clock = SpaceServer.get().simulation().clock();
                    clock.advance(2 * 3600 / clock.rate());
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(List.of(0L, 1L), field.taken(0, 1), "taken back")))
                .thenExecute(field::close).thenSucceed();
    }

    /**
     * Un mod perd ses données si on lui annonce un retrait qui n'a pas lieu : une seule question pour tout le secteur,
     * puis chaque objet parti est dit, une fois, quand il l'est vraiment.
     */
    @GameTest(template = "empty", batch = "sectorOneQuestion", timeoutTicks = 300)
    public static void oneQuestionThenEachObjectIsTold(GameTestHelper helper) {
        Field field = new Field(helper, "one_question");
        field.rocks.fill = context -> {
            for (int i = 0; i < 10; i++) {
                field.rock(context, i);
            }
        };
        List<Long> asked = new ArrayList<>();
        List<UUID> before = new ArrayList<>();
        Map<UUID, ObjectRemovedEvent.Cause> after = new HashMap<>();
        List<String> wrong = new ArrayList<>();
        Map<Long, List<UUID>> made = new HashMap<>();
        UUID[] extra = new UUID[2];
        field.listen(ObjectRemoveEvent.class, event -> before.add(event.object().id()));
        field.listen(SectorReclaimEvent.class, event -> {
            SectorKey sector = event.sector().key();
            if (!sector.frame().equals(field.frame) || field.closed) {
                return;
            }
            asked.add(sector.x());
            if (!event.objects().stream().map(SpaceObject::id).toList().equals(made.get(sector.x()))
                    || !event.sector().objects().equals(made.get(sector.x()))) {
                wrong.add("asked about " + event.objects());
            }
            event.setCanceled(sector.x() == 0);
        });
        field.listen(ObjectRemovedEvent.class, event -> {
            UUID id = event.object().id();
            if (field.closed || !event.object().anchor().around().equals(field.frame)) {
                return;
            }
            if (after.put(id, event.cause()) != null) {
                wrong.add("told twice: " + id);
            }
            if (field.space.objects().get(id).isPresent()) {
                wrong.add("told before it is gone: " + id);
            }
            if (event.cause() == ObjectRemovedEvent.Cause.RECLAIMED) {
                SectorView sector = field.sectors().view(field.key(1));
                if (!sector.objects().isEmpty() || !sector.filledBy().isEmpty()
                        || sector.state() != SectorState.TO_COMPACT) {
                    wrong.add("told in the middle: " + sector);
                }
                if (extra[0] != null) {
                    // Un auditeur retire et crée à son tour.
                    UUID gone = extra[0];
                    extra[0] = null;
                    field.space.objects().remove(gone);
                    extra[1] = field.probe(field.still(200));
                }
            }
        });
        filled(field, 0, 1)
                .thenExecute(field.step(() -> {
                    made.put(0L, field.sectors().view(field.key(0)).objects());
                    made.put(1L, field.sectors().view(field.key(1)).objects());
                    extra[0] = field.probe(field.still(100));
                    before.clear();
                    after.clear();
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(List.of(0L, 1L), asked, "sectors asked about");
                    field.same(List.of(), wrong, "what went wrong");
                    field.same(made.get(0L), field.sectors().view(field.key(0)).objects(), "what the mod keeps");
                    field.gone(1);
                    field.same(11, after.size(), "objects told");
                    for (UUID id : made.get(1L)) {
                        field.same(ObjectRemovedEvent.Cause.RECLAIMED, after.get(id), "why it is gone");
                    }
                    field.same(1, before.size(), "removals announced: only the one the listener asked for");
                    field.check(extra[1] != null && field.space.objects().get(extra[1]).isPresent(), "what it made");
                }))
                .thenIdle(5)
                .thenExecute(field.step(() -> {
                    field.same(List.of(0L, 1L), asked, "sectors asked about before the next search");
                    SpaceServer.get().reclaimSectors();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> field.same(List.of(0L, 1L, 0L), asked, "asked again at the next search")))
                .thenExecute(field::close).thenSucceed();
    }

    @GameTest(template = "empty", batch = "sectorAsksMod", timeoutTicks = 300)
    public static void reclaimAsksTheMod(GameTestHelper helper) {
        Field field = new Field(helper, "asks_mod");
        boolean[] agreed = {false};
        List<SectorState> seen = new ArrayList<>();
        UUID[] third = new UUID[1];
        List<Long> questions = new ArrayList<>();
        field.rocks.reclaim = sector -> {
            if (agreed[0] || sector.key().x() >= 3) {
                return true;
            }
            seen.add(sector.state());
            if (sector.key().x() == 1) {
                throw new IllegalStateException("this refusal is broken on purpose");
            }
            if (sector.key().x() == 2) {
                // Un mod qui dit oui en changeant tout.
                field.space.objects().move(field.only(2), field.still(2));
                return true;
            }
            return false;
        };
        field.listen(SectorReclaimEvent.class, asked -> {
            if (asked.sector().key().frame().equals(field.frame) && !agreed[0] && !field.closed) {
                questions.add(asked.sector().key().x());
                asked.setCanceled(asked.objects().stream().anyMatch(object -> object.id().equals(third[0])));
                if (asked.sector().key().x() == 5) {
                    // Un mod qui ne dit pas non, mais accroche quelque chose à ce qu'on allait retirer.
                    field.probe(new Anchor(Ref.object(field.only(5)), Motion.fixed(0, 5000, 0)));
                }
            }
        });
        filled(field, 0, 1, 2, 3, 4, 5)
                .thenExecute(field.step(() -> {
                    third[0] = field.only(3);
                    field.later(2);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    for (int x = 0; x <= 3; x++) {
                        field.only(x);
                    }
                    field.gone(4);
                    field.only(5);
                    field.same(List.of(SectorState.REMOVABLE, SectorState.REMOVABLE, SectorState.REMOVABLE), seen,
                            "what the mod was shown");
                    field.same(List.of(3L, 4L, 5L), questions, "sectors every mod was asked about");
                    field.check(field.sectors().view(field.key(2)).touched(), "the mod touched it");
                    field.state(SectorState.REMOVABLE, 0);
                    agreed[0] = true;
                    SpaceServer.get().reclaimSectors();
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.gone(0);
                    field.gone(1);
                    field.only(2);
                    field.gone(3);
                    field.only(5);
                }))
                .thenExecute(field::close).thenSucceed();
    }

    /** Sans le réglage, rien n'est jamais retiré, si longtemps qu'on parte et même après un redémarrage. */
    @GameTest(template = "empty", batch = "sectorKept", timeoutTicks = 300)
    public static void unloadingNeverDeletes(GameTestHelper helper) {
        Field field = new Field(helper, "kept");
        UUID[] rock = new UUID[1];
        filled(field, 0)
                .thenExecute(field.step(() -> {
                    Settings.hold(SpaceConfig.SECTOR_RECLAIM_HOURS, 0.0);
                    rock[0] = field.only(0);
                    field.state(SectorState.IDLE, 0);
                    field.later(1_000);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    field.same(rock[0], field.only(0), "what was there");
                    field.state(SectorState.IDLE, 0);
                    SpaceServer.get().restartSectors();
                    field.later(1_000);
                }))
                .thenIdle(3)
                .thenExecute(field.step(() -> {
                    SectorView again = field.sectors().view(field.key(0));
                    field.same(List.of(rock[0]), again.objects(), "after a restart");
                    field.same(SectorState.LOADED, again.state(), "after a restart");
                    field.check(field.space.objects().get(rock[0]).isPresent(), "it is gone");
                }))
                .thenExecute(field::close).thenSucceed();
    }

    // Les commandes

    private static String ask(Field field, ServerPlayer player, String command) {
        List<String> said = new ArrayList<>();
        MinecraftServer server = field.helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(new CommandSourceStack(new CommandSource() {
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
        }, Vec3.ZERO, Vec2.ZERO, server.overworld(), 2, "sectors", Component.literal("sectors"), server, player), command);
        return String.join("\n", said);
    }

    @GameTest(template = "empty", batch = "sectorCommands", timeoutTicks = 200)
    public static void theCommandsTellTheSectors(GameTestHelper helper) {
        Field field = new Field(helper, "commands");
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(field.step(() -> player[0] = field.visitor(-3)))
                .thenIdle(6)
                .thenExecute(field.step(() -> {
                    String here = ask(field, player[0], "space sector info");
                    for (String part : List.of("-3 0 0", field.system.toString(), "active", ROCKS.toString())) {
                        field.check(here.contains(part), "no " + part + " in: " + here);
                    }
                    String all = ask(field, player[0], "space stats");
                    field.check(all.contains("active 7"), "no active sectors in: " + all);
                }))
                .thenExecute(field::close).thenSucceed();
    }
}
