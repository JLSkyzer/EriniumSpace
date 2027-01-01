package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Notice;
import java.util.function.Predicate;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.damage.DamageReport;
import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.api.damage.Integrity;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.dimensions.Seeds;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.sectors.SectorView;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.ScenarioProgress;
import fr.eriniumgroup.space.api.spaceevents.ScenarioStart;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.Notices;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.LeftBody;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.generation.GalaxyGrid;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.time.UniverseClock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** {@code /space …} : consultation pour tous, réglages et entretien pour les opérateurs. */
public final class SpaceCommands {
    /** Les zones, les occupants ou les engins laissés que dit un seul message. */
    private static final int ZONES_PER_PAGE = 10;

    private SpaceCommands() {
    }

    public static final class Events {
        @SubscribeEvent
        public void register(RegisterCommandsEvent event) {
            SpaceCommands.register(event.getDispatcher());
        }
    }

    /** Faux pour ce que le réglage {@code permissions.disabled_commands} retire. */
    private static boolean enabled(String command) {
        // Les fonctions des packs de données sont lues avant que les réglages du serveur existent.
        if (!SpaceConfig.SPEC.isLoaded()) {
            return true;
        }
        return !SpaceConfig.COMMANDS_DISABLED.get().contains(command);
    }

    private static Predicate<CommandSourceStack> gate(String command, Predicate<CommandSourceStack> allowed) {
        return source -> enabled(command) && allowed.test(source);
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // Moteur endormi : la commande n'existe pas.
        dispatcher.register(Commands.literal("space").requires(source -> !SpaceServer.dormant() && enabled("*"))
                .then(Commands.literal("bodies").requires(source -> enabled("bodies")).executes(context -> run(context, SpaceCommands::bodies)))
                .then(Commands.literal("body").requires(source -> enabled("body")).then(Commands.argument("id", ResourceLocationArgument.id())
                        .suggests((context, builder) -> {
                            suggestBodies(context.getSource(), builder);
                            return builder.buildFuture();
                        })
                        .executes(context -> run(context, SpaceCommands::body))))
                .then(Commands.literal("environment").requires(source -> enabled("environment"))
                        .executes(context -> run(context, (command, space) -> environment(command, space,
                                BlockPos.containing(command.getSource().getPosition()))))
                        // Sonder un autre bloc dirait l'air d'une base ennemie : réservé comme le reste.
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .requires(Permissions.command("environment", 0))
                                .executes(context -> run(context, (command, space) -> environment(command, space,
                                        BlockPosArgument.getBlockPos(command, "pos"))))))
                .then(Commands.literal("sector").requires(gate("sector", Permissions.command("sector", 0)))
                        .then(Commands.literal("info").executes(context -> run(context, SpaceCommands::sectorInfo))))
                .then(Commands.literal("zone").requires(gate("zone", Permissions.command("zone", 0)))
                        .then(Commands.literal("list")
                                .executes(context -> run(context, (command, space) -> zones(command, space, 1)))
                                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(context -> run(context, (command, space) -> zones(command, space,
                                                IntegerArgumentType.getInteger(command, "page"))))))
                        .then(Commands.literal("info").then(zone("id")
                                .executes(context -> run(context, SpaceCommands::zoneInfo))))
                        .then(Commands.literal("create").requires(Permissions.command("zone", 3))
                                .then(Commands.argument("type", ResourceLocationArgument.id())
                                        .suggests((context, builder) -> {
                                            EriniumSpace.registrations().zoneTypes.all()
                                                    .forEach(type -> builder.suggest(type.id().toString()));
                                            return builder.buildFuture();
                                        })
                                        .then(Commands.literal("sphere").then(Commands.argument("radius",
                                                DoubleArgumentType.doubleArg(0)).executes(context -> run(context,
                                                        SpaceCommands::createSphere))))
                                        .then(Commands.literal("box")
                                                .then(Commands.argument("x", DoubleArgumentType.doubleArg(0))
                                                        .then(Commands.argument("y", DoubleArgumentType.doubleArg(0))
                                                                .then(Commands.argument("z",
                                                                        DoubleArgumentType.doubleArg(0))
                                                                        .executes(context -> run(context,
                                                                                SpaceCommands::createBox))))))))
                        .then(Commands.literal("remove").requires(Permissions.command("zone", 3)).then(zone("id")
                                .executes(context -> run(context, SpaceCommands::removeZone))))
                        .then(Commands.literal("restore").requires(Permissions.command("zone", 3)).then(zone("id")
                                .executes(context -> run(context, SpaceCommands::restoreZone))))
                        .then(Commands.literal("move").requires(Permissions.command("zone", 3)).then(zone("id")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(context -> run(context, SpaceCommands::moveZone))))))
                .then(Commands.literal("event").requires(gate("event", Permissions.command("event", 0)))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::events)))
                        .then(Commands.literal("start").then(Commands.argument("type", ResourceLocationArgument.id())
                                .suggests((context, builder) -> {
                                    EriniumSpace.registrations().eventTypes.all()
                                            .forEach(type -> builder.suggest(type.id().toString()));
                                    return builder.buildFuture();
                                })
                                .executes(context -> run(context, SpaceCommands::startEvent)))))
                .then(Commands.literal("scenario").requires(gate("scenario", Permissions.command("event", 0)))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::scenarios)))
                        .then(Commands.literal("start").then(Commands.argument("id", ResourceLocationArgument.id())
                                .suggests((context, builder) -> {
                                    Stream.concat(Definitions.scenarios().keySet().stream(),
                                            EriniumSpace.registrations().scenarios.all().stream().map(Scenario::id))
                                            .map(Id::toString).distinct().forEach(builder::suggest);
                                    return builder.buildFuture();
                                })
                                .executes(context -> run(context, SpaceCommands::startScenario))
                                .then(Commands.argument("instance", StringArgumentType.word())
                                        .executes(context -> run(context, SpaceCommands::startNamedScenario)))))
                        .then(Commands.literal("stop").then(Commands.argument("id", ResourceLocationArgument.id())
                                .executes(context -> run(context, SpaceCommands::stopScenario))
                                .then(Commands.argument("instance", StringArgumentType.word())
                                        .executes(context -> run(context, SpaceCommands::stopNamedScenario))))))
                .then(Commands.literal("time").requires(source -> enabled("time")).executes(context -> run(context, SpaceCommands::time))
                        .then(Commands.literal("set").requires(Permissions.command("time", 0))
                                .then(Commands.argument("seconds", DoubleArgumentType.doubleArg())
                                        .executes(context -> run(context, SpaceCommands::setTime))))
                        .then(Commands.literal("add").requires(Permissions.command("time", 0))
                                .then(Commands.argument("seconds", DoubleArgumentType.doubleArg())
                                        .executes(context -> run(context, SpaceCommands::addTime))))
                        .then(Commands.literal("rate").requires(Permissions.command("time", 0))
                                .then(Commands.argument("rate", DoubleArgumentType.doubleArg(0))
                                        .executes(context -> run(context, SpaceCommands::rate)))))
                .then(Commands.literal("dimension").requires(gate("dimension", Permissions.command("dimension", 3)))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::dimensions)))
                        .then(Commands.literal("info").then(world("key")
                                .executes(context -> run(context, SpaceCommands::dimensionInfo))))
                        .then(Commands.literal("clock").then(world("key")
                                .then(Commands.literal("clear").executes(context -> run(context, SpaceCommands::clearClock)))
                                .then(law("law", true).executes(context -> run(context, SpaceCommands::setClock))
                                        .then(Commands.argument("params", CompoundTagArgument.compoundTag())
                                                .executes(context -> run(context, SpaceCommands::setClock))))))
                        .then(Commands.literal("weather").then(world("key")
                                .then(Commands.literal("clear").executes(context -> run(context, SpaceCommands::clearWeather)))
                                .then(law("law", false).executes(context -> run(context, SpaceCommands::setWeather))
                                        .then(Commands.argument("params", CompoundTagArgument.compoundTag())
                                                .executes(context -> run(context, SpaceCommands::setWeather))))))
                        .then(Commands.literal("seed").then(world("key").then(Commands.argument("seed",
                                StringArgumentType.word()).executes(context -> run(context, SpaceCommands::setSeed)))))
                        .then(Commands.literal("create").then(Commands.argument("key", ResourceLocationArgument.id())
                                .then(Commands.argument("template", ResourceLocationArgument.id())
                                        .suggests((context, builder) -> {
                                            context.getSource().registryAccess().registryOrThrow(Registries.LEVEL_STEM)
                                                    .keySet().forEach(name -> builder.suggest(name.toString()));
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> run(context, SpaceCommands::createWorld))
                                        .then(Commands.argument("seed", StringArgumentType.word())
                                                .executes(context -> run(context, SpaceCommands::createWorld))))))
                        .then(Commands.literal("load").then(world("key")
                                .executes(context -> run(context, SpaceCommands::loadWorld))))
                        .then(Commands.literal("unload").then(world("key")
                                .executes(context -> run(context, SpaceCommands::unloadWorld))))
                        .then(Commands.literal("remove").then(world("key")
                                .executes(context -> run(context, SpaceCommands::removeWorld)))))
                .then(Commands.literal("surface").requires(gate("surface", Permissions.command("surface", 3)))
                        .executes(context -> run(context, SpaceCommands::surfaces))
                        .then(Commands.literal("prepare").then(Commands.argument("body", ResourceLocationArgument.id())
                                .then(Commands.argument("surface", ResourceLocationArgument.id())
                                        .executes(context -> run(context, SpaceCommands::prepareSurface)))))
                        .then(Commands.literal("unload").then(Commands.argument("body", ResourceLocationArgument.id())
                                .then(Commands.argument("surface", ResourceLocationArgument.id())
                                        .executes(context -> run(context, SpaceCommands::unloadSurface))))))
                .then(Commands.literal("holds").requires(gate("holds", Permissions.command("holds", 3)))
                        .executes(context -> run(context, SpaceCommands::holds))
                        .then(Commands.literal("release").then(Commands.argument("id", UuidArgument.uuid())
                                .executes(context -> run(context, SpaceCommands::releaseHold)))))
                .then(Commands.literal("craft").requires(gate("craft", Permissions.command("craft", 3)))
                        .then(Commands.literal("list")
                                .executes(context -> run(context, (command, space) -> leftBodies(command, space, 1)))
                                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(context -> run(context, (command, space) -> leftBodies(command, space,
                                                IntegerArgumentType.getInteger(command, "page"))))))
                        .then(Commands.literal("free")
                                .then(Commands.literal("all").executes(context -> run(context, SpaceCommands::freeBodies)))
                                .then(leftBody("key")
                                        .executes(context -> run(context, (command, space) -> freeBody(command, space, false)))
                                        .then(world("world").executes(context -> run(context,
                                                (command, space) -> freeBody(command, space, true))))))
                        .then(Commands.literal("forget")
                                .then(Commands.literal("all").executes(context -> run(context, SpaceCommands::forgetBodies)))
                                .then(leftBody("key")
                                        .executes(context -> run(context, (command, space) -> forgetBody(command, space, false)))
                                        .then(world("world").executes(context -> run(context,
                                                (command, space) -> forgetBody(command, space, true)))))))
                .then(Commands.literal("procedural").requires(gate("procedural", Permissions.command("procedural", 3)))
                        .executes(context -> run(context, SpaceCommands::procedural))
                        .then(Commands.literal("realize").then(Commands.argument("x", DoubleArgumentType.doubleArg())
                                .then(Commands.argument("y", DoubleArgumentType.doubleArg())
                                        .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                                .then(Commands.argument("radius",
                                                        IntegerArgumentType.integer(0, GalaxyGrid.MAX_RADIUS))
                                                        .executes(context -> run(context, SpaceCommands::realizeCells)))))))
                        .then(Commands.literal("materialize").then(Commands.argument("body", ResourceLocationArgument.id())
                                .executes(context -> run(context, SpaceCommands::materializeBody)))))
                .then(Commands.literal("meteor").requires(gate("meteor", Permissions.command("meteor", 3)))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::meteors)))
                        .then(Commands.literal("clear").executes(context -> run(context, SpaceCommands::clearMeteors)))
                        .then(Commands.literal("spawn").then(Commands.argument("entry", Vec3Argument.vec3(false))
                                .then(Commands.argument("vx", DoubleArgumentType.doubleArg())
                                        .then(Commands.argument("vy", DoubleArgumentType.doubleArg())
                                                .then(Commands.argument("vz", DoubleArgumentType.doubleArg())
                                                        .then(Commands.argument("mass", DoubleArgumentType.doubleArg(0))
                                                                .then(Commands.argument("radius",
                                                                        DoubleArgumentType.doubleArg(0))
                                                                        .then(Commands.argument("block",
                                                                                ResourceLocationArgument.id())
                                                                                .executes(context -> run(context,
                                                                                        SpaceCommands::spawnMeteor)))))))))))
                .then(Commands.literal("structure").requires(gate("structure", Permissions.command("structure", 3)))
                        .then(Commands.literal("list").executes(context -> run(context, SpaceCommands::plans)))
                        .then(Commands.literal("jobs").executes(context -> run(context, SpaceCommands::structureJobs)))
                        .then(Commands.literal("capture").then(Commands.argument("id", ResourceLocationArgument.id())
                                .then(Commands.argument("from", BlockPosArgument.blockPos())
                                        .then(Commands.argument("to", BlockPosArgument.blockPos())
                                                .executes(context -> run(context, SpaceCommands::capture))
                                                .then(Commands.literal("overwrite")
                                                        .executes(context -> run(context, SpaceCommands::capture)))))))
                        .then(Commands.literal("delete").then(Commands.argument("id", ResourceLocationArgument.id())
                                .suggests(SpaceCommands::suggestPlans)
                                .executes(context -> run(context, SpaceCommands::deletePlan))))
                        .then(Commands.literal("import").then(Commands.argument("structure", ResourceLocationArgument.id())
                                .executes(context -> run(context, SpaceCommands::importStructure))))
                        .then(Commands.literal("export").then(Commands.argument("id", ResourceLocationArgument.id())
                                .suggests(SpaceCommands::suggestPlans)
                                .executes(context -> run(context, SpaceCommands::exportPlan))))
                        .then(Commands.literal("cancel").then(Commands.argument("job", UuidArgument.uuid())
                                .executes(context -> run(context, SpaceCommands::cancelJob)))))
                .then(Commands.literal("stats").requires(gate("stats", Permissions.command("stats", 0)))
                        .executes(context -> run(context, SpaceCommands::stats)))
                .then(Commands.literal("check").requires(gate("check", Permissions.command("check", 0)))
                        .executes(context -> run(context, SpaceCommands::check)))
                .then(Commands.literal("backup").requires(gate("backup", Permissions.command("backup", 3)))
                        .executes(context -> run(context, SpaceCommands::backup)))
                .then(Commands.literal("dock").requires(gate("dock", Permissions.command("dock", 0)))
                        .then(vessel("vessel").then(Commands.argument("socket", StringArgumentType.word())
                                .then(vessel("other").then(Commands.argument("otherSocket", StringArgumentType.word())
                                        .executes(context -> run(context, SpaceCommands::dock)))))))
                .then(Commands.literal("undock").requires(gate("undock", Permissions.command("undock", 0)))
                        .then(vessel("vessel").then(Commands.argument("socket", StringArgumentType.word())
                                .executes(context -> run(context, SpaceCommands::undock)))))
                .then(Commands.literal("links").requires(gate("links", Permissions.command("links", 0)))
                        .then(vessel("vessel").executes(context -> run(context, SpaceCommands::links))))
                .then(Commands.literal("energy").requires(gate("energy", Permissions.command("energy", 0)))
                        .then(vessel("vessel").executes(context -> run(context, SpaceCommands::energy))))
                .then(integrity()));
    }

    /** Les points des choses : {@code /space integrity <genre> <id> [damage|repair|reset]}. */
    private static LiteralArgumentBuilder<CommandSourceStack> integrity() {
        LiteralArgumentBuilder<CommandSourceStack> integrity = Commands.literal("integrity")
                .requires(gate("integrity", Permissions.command("integrity", 3)));
        for (Id kind : List.of(Ref.VESSEL, Ref.OBJECT, Ref.REGION, Ref.ZONE, Ref.BODY)) {
            RequiredArgumentBuilder<CommandSourceStack, ?> thing = kind.equals(Ref.BODY)
                    ? Commands.argument("id", ResourceLocationArgument.id()) : Commands.argument("id", UuidArgument.uuid());
            thing.suggests((context, builder) -> {
                SpaceServer space = SpaceServer.get();
                if (space != null) {
                    space.feeder().all().stream().filter(ref -> ref.kind().equals(kind))
                            .forEach(ref -> builder.suggest(ref.key()));
                }
                return builder.buildFuture();
            });
            Function<CommandContext<CommandSourceStack>, Ref> named = context -> new Ref(kind, kind.equals(Ref.BODY)
                    ? Convert.id(ResourceLocationArgument.getId(context, "id")).toString()
                    : UuidArgument.getUuid(context, "id").toString());
            integrity.then(Commands.literal(kind.path()).then(thing
                    .executes(context -> run(context, (command, space) -> points(command, space, named.apply(command))))
                    .then(Commands.literal("damage").then(Commands.argument("points", DoubleArgumentType.doubleArg(0))
                            .then(Commands.argument("type", ResourceLocationArgument.id())
                                    .executes(context -> run(context, (command, space) -> damage(command, space,
                                            named.apply(command), null)))
                                    .then(Commands.argument("component", StringArgumentType.string())
                                            .executes(context -> run(context, (command, space) -> damage(command, space,
                                                    named.apply(command),
                                                    StringArgumentType.getString(command, "component"))))))))
                    .then(Commands.literal("repair").then(Commands.argument("component", StringArgumentType.string())
                            .then(Commands.argument("points", DoubleArgumentType.doubleArg(0))
                                    .executes(context -> run(context, (command, space) -> mend(command, space,
                                            named.apply(command)))))))
                    .then(Commands.literal("reset").executes(context -> run(context, (command, space) -> intact(command,
                            space, named.apply(command)))))));
        }
        return integrity;
    }

    /** Un monde par sa clé, proposés ceux qui sont chargés. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> world(
            String name) {
        return Commands.argument(name, ResourceLocationArgument.id()).suggests((context, builder) -> {
            context.getSource().getServer().getAllLevels()
                    .forEach(level -> builder.suggest(level.dimension().location().toString()));
            return builder.buildFuture();
        });
    }

    /** Une loi du jour ou du temps, proposées celles qui sont déclarées. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> law(
            String name, boolean clock) {
        return Commands.argument(name, ResourceLocationArgument.id()).suggests((context, builder) -> {
            if (clock) {
                EriniumSpace.registrations().levelClocks.all().forEach(law -> builder.suggest(law.id().toString()));
            } else {
                EriniumSpace.registrations().levelWeathers.all().forEach(law -> builder.suggest(law.id().toString()));
            }
            return builder.buildFuture();
        });
    }

    /** Une zone par son identifiant, proposées celles qui existent. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, UUID> zone(String name) {
        return Commands.argument(name, UuidArgument.uuid()).suggests((context, builder) -> {
            SpaceServer space = SpaceServer.get();
            if (space != null) {
                space.zones().all().forEach(zone -> builder.suggest(zone.id().toString()));
            }
            return builder.buildFuture();
        });
    }

    /** Une page à la fois : des milliers de zones feraient un message que le client refuse. */
    private static int zones(CommandContext<CommandSourceStack> context, SpaceServer space, int page) {
        List<Zone> zones = List.copyOf(space.zones().all());
        int pages = Math.max(1, (zones.size() + ZONES_PER_PAGE - 1) / ZONES_PER_PAGE);
        int shown = Math.min(page, pages);
        zones.stream().skip((long) (shown - 1) * ZONES_PER_PAGE).limit(ZONES_PER_PAGE)
                .forEach(zone -> reply(context, said(space, zone)));
        reply(context, Say.of("zone.count", "%1$s zones, page %2$s of %3$s", zones.size(), shown, pages)
                .append(shown < pages ? Component.literal(" (/space zone list " + (shown + 1) + ")")
                        : Component.empty()));
        return zones.size();
    }

    private static MutableComponent said(SpaceServer space, Zone zone) {
        MutableComponent line = Say.of("zone.line", "%1$s %2$s %3$s %4$s around %5$s %6$s", zone.id(), zone.type(),
                zone.shape().type(), summary(zone.shape()), zone.anchor().around().kind(),
                zone.anchor().around().key());
        if (space.zones().fromPack(zone.id())) {
            line.append(space.zones().changedPack(zone.id()) ? Say.of("zone.pack_changed", " (data pack, changed)")
                    : Say.of("zone.pack", " (data pack)"));
        }
        if (zone.priority() != 0) {
            line.append(Say.of("zone.priority", " priority %1$s", zone.priority()));
        }
        if (EriniumSpace.registrations().zoneTypes.get(zone.type()).isEmpty()) {
            line.append(Say.of("zone.unknown_type", " (unknown type: no effect)"));
        }
        return line;
    }

    /** Les paramètres d'une forme s'ils sont courts ; sinon le nombre de ses cellules, ou leur longueur. */
    private static Object summary(ZoneShape shape) {
        if (shape.type().equals(ZoneShapes.CELLS)) {
            int[] runs = VolumeServiceImpl.runs(shape.params());
            long cells = 0;
            for (int i = 3; i < runs.length; i += 4) {
                cells += runs[i];
            }
            return Say.of("zone.cells", "%1$s cells", cells);
        }
        return cut(shape.params(), 100);
    }

    /** Ce texte, coupé à cette longueur en disant ce qui manque. */
    private static Object cut(String text, int most) {
        return text.length() <= most ? text
                : Say.of("cut", "%1$s... (%2$s characters)", text.substring(0, most), text.length());
    }

    private static int zoneInfo(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UUID id = UuidArgument.getUuid(context, "id");
        Zone zone = space.zones().get(id).orElse(null);
        if (zone == null) {
            return fail(context, Say.of("zone.missing", "No zone %1$s", id));
        }
        reply(context, said(space, zone));
        reply(context, Say.of("zone.motion", "motion %1$s %2$s", zone.anchor().motion().type(),
                cut(zone.anchor().motion().params(), 200)));
        zone.owner().ifPresent(owner -> reply(context,
                Say.of("zone.owner", "owner %1$s %2$s", owner.provider(), owner.key())));
        reply(context, Say.of("zone.data", "data %1$s (version %2$s)", cut(zone.data().toString(), 800),
                zone.dataVersion()));
        Set<UUID> inside = space.zones().occupants(zone);
        reply(context, Say.of("zone.inside", "inside %1$s %2$s", inside.size(),
                inside.stream().limit(ZONES_PER_PAGE).toList()));
        return 1;
    }

    /** Le secteur où se tient un joueur, sinon celui de l'endroit d'où vient la commande. */
    private static int sectorInfo(CommandContext<CommandSourceStack> context, SpaceServer space) {
        CommandSourceStack source = context.getSource();
        Optional<Pose> here = source.getEntity() instanceof ServerPlayer player ? space.viewpoints().now(player)
                : space.viewpoints().positionOf(source.getLevel(), BlockPos.containing(source.getPosition()));
        if (here.isEmpty()) {
            return fail(context, Say.of("sector.nowhere", "This place is not in space"));
        }
        SectorView sector = space.sectors().view(space.sectors().at(here.get().position()));
        SectorKey key = sector.key();
        reply(context, Say.of("sector.place", "sector %1$s %2$s %3$s of %4$s %5$s, %6$s m wide: %7$s", key.x(), key.y(),
                key.z(), key.frame().kind(), key.frame().key(), sector.size(), Say.word(sector.state())));
        if (!sector.filledBy().isEmpty()) {
            reply(context, Say.of("sector.content", "filled by %1$s; %2$s object(s) of it left; %3$s", sector.filledBy(),
                    sector.objects().size(), sector.touched() ? Say.of("sector.touched", "changed since, never taken back")
                            : Say.of("sector.untouched", "nobody changed it")));
        }
        Map<String, Integer> unreadable = space.sectors().unreadableRecords();
        if (!unreadable.isEmpty()) {
            reply(context, Say.of("sector.unreadable", "nothing is taken back while these records cannot be read: %1$s",
                    SectorReclaim.said(unreadable)));
        }
        return 1;
    }

    private static int createSphere(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return createZone(context, space, () -> ZoneShapes.sphere(DoubleArgumentType.getDouble(context, "radius")));
    }

    private static int createBox(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return createZone(context, space, () -> ZoneShapes.box(DoubleArgumentType.getDouble(context, "x"),
                DoubleArgumentType.getDouble(context, "y"), DoubleArgumentType.getDouble(context, "z")));
    }

    /** Là où se trouve la source, fixée à son monde. */
    private static int createZone(CommandContext<CommandSourceStack> context, SpaceServer space,
            java.util.function.Supplier<ZoneShape> shape) {
        CommandSourceStack source = context.getSource();
        Id type = Convert.id(ResourceLocationArgument.getId(context, "type"));
        Vec3 at = source.getPosition();
        return changeZone(context, () -> Say.of("zone.created", "Zone %1$s created", space.zones().create(type,
                new Anchor(Ref.level(Convert.dimension(source.getLevel())), Motion.fixed(at.x, at.y, at.z)),
                shape.get(), new CompoundTag()).id()));
    }

    private static int moveZone(CommandContext<CommandSourceStack> context, SpaceServer space) {
        BlockPos pos = BlockPosArgument.getBlockPos(context, "pos");
        Id dimension = Convert.dimension(context.getSource().getLevel());
        UUID id = UuidArgument.getUuid(context, "id");
        return changeZone(context, () -> {
            space.zones().move(id, new Anchor(Ref.level(dimension),
                    Motion.fixed(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)));
            return Say.of("zone.moved", "Zone %1$s moved", id);
        });
    }

    private static int removeZone(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UUID id = UuidArgument.getUuid(context, "id");
        return changeZone(context, () -> {
            space.zones().remove(id);
            return Say.of("zone.removed", "Zone %1$s removed", id);
        });
    }

    private static int restoreZone(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UUID id = UuidArgument.getUuid(context, "id");
        return changeZone(context, () -> {
            space.zones().restore(id);
            return Say.of("zone.restored", "Zone %1$s restored from its data pack", id);
        });
    }

    private static int changeZone(CommandContext<CommandSourceStack> context,
            java.util.function.Supplier<Component> change) {
        try {
            reply(context, change.get());
            return 1;
        } catch (IllegalArgumentException | SpaceRefusedException e) {
            return fail(context, Say.refused(e));
        }
    }

    /** Un véhicule par son identifiant, proposés ceux de la flotte. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, UUID> vessel(String name) {
        return Commands.argument(name, UuidArgument.uuid()).suggests((context, builder) -> {
            SpaceServer space = SpaceServer.get();
            if (space != null) {
                space.vessels().all().forEach(vessel -> builder.suggest(vessel.id().toString()));
            }
            return builder.buildFuture();
        });
    }

    private static int meteors(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Collection<Meteor> flying = space.meteors().active();
        flying.forEach(meteor -> reply(context, Say.of("meteor.line", "%1$s %2$s in %3$s at %4$s, %5$s m/s, %6$s kg, %7$s",
                meteor.id(), meteor.spec().kind(), meteor.dimension(),
                String.format(Locale.ROOT, "%.1f %.1f %.1f", meteor.position().x(), meteor.position().y(),
                        meteor.position().z()),
                String.format(Locale.ROOT, "%.0f", meteor.velocity().length()),
                String.format(Locale.ROOT, "%.1f", meteor.mass()), Say.word(meteor.state()))));
        space.meteors().awaitingCrater().forEach(meteor -> meteor.craterProblem().ifPresent(problem -> reply(context,
                Say.of("meteor.crater_waiting", "%1$s %2$s in %3$s: its crater waits: %4$s", meteor.id(),
                        meteor.spec().kind(), meteor.dimension(), Notices.component(problem.message())))));
        reply(context, Say.of("meteor.count", "%1$s meteor(s) in flight; since start: %2$s", flying.size(),
                Say.join(Stream.of(Meteor.State.IMPACTED, Meteor.State.BURNED, Meteor.State.ABANDONED,
                        Meteor.State.CANCELLED).map(state -> Say.of("meteor.since", "%1$s %2$s",
                                space.meteors().count(state), Say.word(state))).toList(), ", ")));
        return flying.size();
    }

    private static int clearMeteors(CommandContext<CommandSourceStack> context, SpaceServer space) {
        int cleared = space.meteors().clear();
        reply(context, Say.of("meteor.cleared", "%1$s meteor(s) cancelled", cleared));
        return cleared;
    }

    private static int spawnMeteor(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Vec3 entry = Vec3Argument.getVec3(context, "entry");
        try {
            MeteorSpec spec = MeteorSpec.builder(new Id(EriniumSpace.ID, "command"),
                    new Vec3d(entry.x, entry.y, entry.z),
                    new Vec3d(DoubleArgumentType.getDouble(context, "vx"), DoubleArgumentType.getDouble(context, "vy"),
                            DoubleArgumentType.getDouble(context, "vz")),
                    DoubleArgumentType.getDouble(context, "mass"), DoubleArgumentType.getDouble(context, "radius"))
                    .block(ResourceLocationArgument.getId(context, "block").toString()).build();
            Meteor meteor = space.meteors().spawn(context.getSource().getLevel(), spec);
            reply(context, Say.of("meteor.spawned", "meteor %1$s spawned", meteor.id()));
            return 1;
        } catch (IllegalArgumentException | SpaceRefusedException e) {
            return fail(context, Say.refused(e));
        }
    }

    private static int run(CommandContext<CommandSourceStack> context,
            ToIntBiFunction<CommandContext<CommandSourceStack>, SpaceServer> action) {
        SpaceServer space = SpaceServer.get();
        if (space == null) {
            context.getSource().sendFailure(Say.of("disabled", "Erinium Space is disabled on this server"));
            return 0;
        }
        return action.applyAsInt(context, space);
    }

    private static void reply(CommandContext<CommandSourceStack> context, Component text) {
        context.getSource().sendSuccess(() -> text, false);
    }

    private static int fail(CommandContext<CommandSourceStack> context, Component text) {
        context.getSource().sendFailure(text);
        return 0;
    }

    /** La console, les blocs de commande et les opérateurs voient tout ; un joueur, ce que les mods lui montrent. */
    private static boolean everything(CommandSourceStack source, SpaceServer space) {
        return !(source.getEntity() instanceof ServerPlayer player)
                || source.hasPermission(SpaceConfig.OPERATOR_LEVEL.get()) || space.ownership().isOperator(player);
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

    /** Qui dit quoi en ce bloc, puis ce qu'il en est. */
    private static int environment(CommandContext<CommandSourceStack> context, SpaceServer space, BlockPos pos) {
        ServerLevel level = context.getSource().getLevel();
        List<Contribution> layers = space.environment().explain(level, pos);
        layers.forEach(layer -> reply(context, Say.of("env.layer", "%1$s: %2$s", layer.source(), said(layer.after(), layer.changed()))));
        Environment here = space.environment().at(level, pos);
        Set<Id> all = new LinkedHashSet<>(List.of(Contribution.GRAVITY, Contribution.PRESSURE,
                Contribution.TEMPERATURE, Contribution.RADIATION, Contribution.COMPOSITION));
        all.addAll(here.valueKeys());
        reply(context, Say.of("env.at", "environment at %1$s %2$s %3$s: %4$s", pos.getX(), pos.getY(), pos.getZ(),
                said(here, all)));
        space.axionEnvironments().describe(level).ifPresent(line -> reply(context, line));
        return layers.size();
    }

    private static MutableComponent said(Environment environment, Set<Id> quantities) {
        return Say.join(quantities.stream().map(quantity -> {
            if (quantity.equals(Contribution.GRAVITY)) {
                return Say.of("env.gravity", "gravity %1$s m/s2",
                        String.format(Locale.ROOT, "%.2f", environment.gravity()));
            }
            if (quantity.equals(Contribution.PRESSURE)) {
                return Say.of("env.pressure", "pressure %1$s kPa",
                        String.format(Locale.ROOT, "%.2f", environment.pressure()));
            }
            if (quantity.equals(Contribution.TEMPERATURE)) {
                return Say.of("env.temperature", "temperature %1$s K",
                        String.format(Locale.ROOT, "%.1f", environment.temperature()));
            }
            if (quantity.equals(Contribution.RADIATION)) {
                return Say.of("env.radiation", "radiation %1$s Sv/h",
                        String.format(Locale.ROOT, "%.3g", environment.radiation()));
            }
            if (quantity.equals(Contribution.COMPOSITION)) {
                return Say.of("env.air", "air %1$s", environment.composition());
            }
            return Say.of("env.value", "%1$s %2$s", quantity, environment.value(quantity).orElse(0));
        }).toList(), ", ");
    }

    private static int bodies(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<Body> bodies = visibleBodies(context.getSource(), space);
        bodies.forEach(body -> reply(context, Say.of("body.line", "%1$s - %2$s (%3$s)", body.id(), name(body),
                body.type()).append(body.surfaces().isEmpty() ? Component.empty() : Say.of("body.landable", " landable"))));
        // Les défauts des data packs nomment des astres : ils ne regardent que les opérateurs.
        if (everything(context.getSource(), space)) {
            Definitions.problems().forEach(problem -> context.getSource().sendFailure(problem(problem)));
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
            context.getSource().sendFailure(Say.of("body.missing", "Unknown body %1$s", id));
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
        reply(context, Say.of("body.about", "%1$s: radius %2$s, gravity %3$s m/s2, position %4$s", name(body),
                String.format(Locale.ROOT, "%.0f", body.radius()), String.format(Locale.ROOT, "%.2f", body.gravity()),
                position == null ? Say.of("unknown", "unknown")
                        : position.x() + " " + position.y() + " " + position.z()));
        return 1;
    }

    private static int time(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UniverseClock clock = space.simulation().clock();
        reply(context, Say.of("time", "Universe time %1$s s, rate x%2$s",
                String.format(Locale.ROOT, "%.0f", clock.time()), clock.rate()));
        return (int) Math.min(Integer.MAX_VALUE, clock.time());
    }

    private static int setTime(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return jump(context, space, DoubleArgumentType.getDouble(context, "seconds"));
    }

    private static int addTime(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return jump(context, space,
                space.simulation().clock().time() + DoubleArgumentType.getDouble(context, "seconds"));
    }

    private static int jump(CommandContext<CommandSourceStack> context, SpaceServer space, double to) {
        try {
            space.setTime(to);
        } catch (IllegalArgumentException e) {
            return fail(context, Say.refused(e));
        }
        return time(context, space);
    }

    private static int rate(CommandContext<CommandSourceStack> context, SpaceServer space) {
        try {
            space.setTimeRate(DoubleArgumentType.getDouble(context, "rate"));
        } catch (IllegalArgumentException e) {
            return fail(context, Say.refused(e));
        }
        return time(context, space);
    }

    private static int events(CommandContext<CommandSourceStack> context, SpaceServer space) {
        double now = space.simulation().clock().time();
        List<SpaceEventImpl> active = space.events().running();
        for (SpaceEventImpl event : active) {
            Component left = event.end() == Double.POSITIVE_INFINITY ? Say.of("event.lasting", "lasting")
                    : Say.of("event.ends", "ends in %1$s universe seconds", Math.round(event.end() - now));
            Component where = event.anchor() == null ? Say.of("event.nowhere", "nowhere in particular")
                    : Say.of("event.around", "around %1$s", event.anchor().around().key());
            reply(context, Say.of("event.line", "%1$s, %2$s, %3$s", event.type(), left, where));
        }
        int past = space.events().finished();
        int waiting = space.events().pendingChains();
        reply(context, Say.of("event.count", "%1$s active, %2$s in history, %3$s chained waiting", active.size(),
                past, waiting));
        return active.size();
    }

    private static int startEvent(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceLocation id = ResourceLocationArgument.getId(context, "type");
        Id type = new Id(id.getNamespace(), id.getPath());
        if (EriniumSpace.registrations().eventTypes.get(type).isEmpty()) {
            context.getSource().sendFailure(Say.of("event.unknown_type", "Unknown event type %1$s", id));
            return 0;
        }
        try {
            space.events().start(type);
        } catch (SpaceRefusedException e) {
            return fail(context, Say.refused(e));
        }
        context.getSource().sendSuccess(() -> Say.of("event.started", "Started %1$s", id), true);
        return 1;
    }

    private static int scenarios(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Collection<ScenarioProgress> running = space.events().scenarios();
        for (ScenarioProgress progress : running) {
            Component where = progress.steps() == 0 ? Say.of("scenario.suspended", "suspended, nothing declares it")
                    : Say.of("scenario.step", "step %1$s of %2$s", progress.step() + 1, progress.steps())
                            .append(progress.event().isPresent() ? Say.of("scenario.running", ", running")
                                    : Say.of("scenario.waiting", ", waiting"));
            String name = progress.instance().isEmpty() ? "" : " " + progress.instance();
            reply(context, Say.of("scenario.line", "%1$s%2$s, %3$s", progress.scenario(), name, where));
        }
        reply(context, Say.of("scenario.count", "%1$s scenario(s)", running.size()));
        return running.size();
    }

    private static int startScenario(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return startScenario(context, space, "");
    }

    private static int startNamedScenario(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return startScenario(context, space, StringArgumentType.getString(context, "instance"));
    }

    private static int startScenario(CommandContext<CommandSourceStack> context, SpaceServer space, String instance) {
        ResourceLocation id = ResourceLocationArgument.getId(context, "id");
        try {
            space.events().startScenario(new Id(id.getNamespace(), id.getPath()), ScenarioStart.named(instance));
        } catch (SpaceRefusedException | IllegalArgumentException e) {
            return fail(context, Say.refused(e));
        }
        context.getSource().sendSuccess(() -> Say.of("scenario.started", "Started scenario %1$s%2$s", id,
                instance.isEmpty() ? "" : " " + instance), true);
        return 1;
    }

    private static int stopScenario(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceLocation id = ResourceLocationArgument.getId(context, "id");
        return stopped(context, id, space.events().stopScenario(new Id(id.getNamespace(), id.getPath())));
    }

    private static int stopNamedScenario(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceLocation id = ResourceLocationArgument.getId(context, "id");
        return stopped(context, id, space.events().stopScenario(new Id(id.getNamespace(), id.getPath()),
                StringArgumentType.getString(context, "instance")));
    }

    private static int stopped(CommandContext<CommandSourceStack> context, ResourceLocation id, boolean stopped) {
        if (!stopped) {
            context.getSource().sendFailure(Say.of("scenario.not_running", "Scenario %1$s is not running", id));
            return 0;
        }
        context.getSource().sendSuccess(() -> Say.of("scenario.stopped", "Stopped scenario %1$s", id), true);
        return 1;
    }

    // Mondes : jour, météo, graine

    private static ResourceKey<Level> worldKey(CommandContext<CommandSourceStack> context) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocationArgument.getId(context, "key"));
    }

    private static Component describe(DimensionInfo info) {
        return Say.of("world.line", "%1$s: %2$s, %3$s, seed %4$s, clock %5$s, weather %6$s", info.key().location(),
                Say.word(info.origin()), Say.word(info.phase()), info.seed(),
                info.clock().map(Id::toString).orElse("minecraft"),
                info.weather().map(Id::toString).orElse("minecraft"));
    }

    private static int dimensions(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<DimensionInfo> all = space.levels().all();
        all.forEach(info -> reply(context, describe(info)));
        return all.size();
    }

    private static int dimensionInfo(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        Optional<DimensionInfo> info = space.levels().info(key);
        if (info.isEmpty()) {
            context.getSource().sendFailure(Say.of("world.missing", "Unknown world %1$s", key.location()));
            return 0;
        }
        reply(context, describe(info.get()));
        return 1;
    }

    private static CompoundTag paramsOf(CommandContext<CommandSourceStack> context) {
        try {
            return CompoundTagArgument.getCompoundTag(context, "params");
        } catch (IllegalArgumentException e) {
            return new CompoundTag();
        }
    }

    private static Id lawOf(CommandContext<CommandSourceStack> context) {
        ResourceLocation law = ResourceLocationArgument.getId(context, "law");
        return new Id(law.getNamespace(), law.getPath());
    }

    private static int setting(CommandContext<CommandSourceStack> context, SpaceServer space, Runnable change) {
        try {
            change.run();
        } catch (IllegalArgumentException | IllegalStateException e) {
            return fail(context, Say.refused(e));
        }
        return dimensionInfo(context, space);
    }

    private static int setClock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space,
                () -> space.levels().setClock(worldKey(context), lawOf(context), paramsOf(context)));
    }

    private static int clearClock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space, () -> space.levels().setClock(worldKey(context), null, new CompoundTag()));
    }

    private static int setWeather(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space,
                () -> space.levels().setWeather(worldKey(context), lawOf(context), paramsOf(context)));
    }

    private static int clearWeather(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return setting(context, space, () -> space.levels().setWeather(worldKey(context), null, new CompoundTag()));
    }

    private static int setSeed(CommandContext<CommandSourceStack> context, SpaceServer space) {
        int done = setting(context, space, () -> space.levels().setSeed(worldKey(context),
                Seeds.parse(StringArgumentType.getString(context, "seed")), false));
        if (done > 0) {
            reply(context, Say.of("world.seed_kept", "The seed is kept for the next start: a world is built with its seed"));
        }
        return done;
    }

    /** Dit le résultat d'une demande de monde quand elle s'achève, à la fin du tick. */
    private static <T> void answer(CommandContext<CommandSourceStack> context,
            java.util.concurrent.CompletableFuture<T> future, java.util.function.Function<T, Component> success) {
        CommandSourceStack source = context.getSource();
        future.whenComplete((result, error) -> {
            if (error != null) {
                source.sendFailure(Say.refused(error));
            } else {
                source.sendSuccess(() -> success.apply(result), true);
            }
        });
    }

    private static int createWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        ResourceLocation template = ResourceLocationArgument.getId(context, "template");
        LevelStem stem = context.getSource().registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(template);
        if (stem == null) {
            context.getSource().sendFailure(Say.of("world.no_template",
                    "No world template %1$s: it is a dimension a data pack or a mod declares", template));
            return 0;
        }
        long seed;
        try {
            seed = Seeds.parse(StringArgumentType.getString(context, "seed"));
        } catch (IllegalArgumentException absent) {
            seed = Seeds.derive(space.simulation().worldSeed(), Convert.id(key.location()));
        }
        long chosen = seed;
        try {
            answer(context, space.dimensions().create(key, stem, seed),
                    level -> Say.of("world.ready", "World %1$s is ready (seed %2$s)", key.location(), chosen));
        } catch (IllegalArgumentException e) {
            return fail(context, Say.refused(e));
        }
        reply(context, Say.of("world.creating", "Creating %1$s at the end of the tick", key.location()));
        return 1;
    }

    private static int loadWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        answer(context, space.dimensions().load(key), level -> level.isPresent()
                ? Say.of("world.loaded", "World %1$s is loaded", key.location())
                : Say.of("world.nothing_to_load", "No world %1$s to load", key.location()));
        return 1;
    }

    private static int unloadWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        answer(context, space.dimensions().unload(key), done -> done
                ? Say.of("world.unloaded", "World %1$s is unloaded", key.location())
                : Say.of("world.stays", "World %1$s stays: the log of the server says what keeps it, or it is not a created world",
                        key.location()));
        return 1;
    }

    private static int removeWorld(CommandContext<CommandSourceStack> context, SpaceServer space) {
        ResourceKey<Level> key = worldKey(context);
        answer(context, space.dimensions().remove(key), done -> done
                ? Say.of("world.removed", "World %1$s is removed; its folder is set aside under eriniumspace/removed",
                        key.location())
                : Say.of("world.nothing_to_remove", "No created world %1$s to remove", key.location()));
        return 1;
    }

    private static int surfaces(CommandContext<CommandSourceStack> context, SpaceServer space) {
        space.surfaces().describe().forEach(line -> reply(context, line));
        return 1;
    }

    private static int prepareSurface(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Id body = Convert.id(ResourceLocationArgument.getId(context, "body"));
        Id surface = Convert.id(ResourceLocationArgument.getId(context, "surface"));
        try {
            answer(context, space.surfaces().prepare(body, surface), level -> Say.of("surface.world",
                    "The world of %1$s %2$s is %3$s", body, surface, level.dimension().location()));
        } catch (IllegalArgumentException e) {
            return fail(context, Say.refused(e));
        }
        return 1;
    }

    private static int unloadSurface(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Id body = Convert.id(ResourceLocationArgument.getId(context, "body"));
        Id surface = Convert.id(ResourceLocationArgument.getId(context, "surface"));
        try {
            answer(context, space.surfaces().unload(body, surface), done -> done
                    ? Say.of("surface.unloaded", "The world of %1$s %2$s is unloaded", body, surface)
                    : Say.of("surface.stays", "The world of %1$s %2$s stays: something holds it, it is keep_loaded, or "
                            + "the engine did not create it", body, surface));
        } catch (IllegalArgumentException e) {
            return fail(context, Say.refused(e));
        }
        return 1;
    }

    private static int holds(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<ChunkHold> all = space.holds().all();
        all.forEach(hold -> {
            MutableComponent line = Say.of("hold.line", "%1$s: %2$s chunks x %3$s..%4$s z %5$s..%6$s, %7$s, owner %8$s",
                    hold.id(), hold.dimension(), hold.minX(), hold.maxX(), hold.minZ(), hold.maxZ(),
                    hold.ticking() ? Say.of("hold.ticking", "ticking") : Say.of("hold.loaded", "loaded"), hold.owner());
            if (hold.expires()) {
                line.append(Say.of("hold.ends", ", ends in %1$s s", String.format(Locale.ROOT, "%.0f",
                        Math.max(0, hold.expiresAt() - System.currentTimeMillis() / 1000.0))));
            }
            if (!hold.reason().isEmpty()) {
                line.append(", " + hold.reason());
            }
            reply(context, line);
        });
        reply(context, Say.of("hold.count", "%1$s hold(s), %2$s chunk(s) held", all.size(),
                space.chunkLedger().chunksTotal()));
        return all.size();
    }

    private static int releaseHold(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UUID id = UuidArgument.getUuid(context, "id");
        if (space.holds().get(id).isEmpty()) {
            context.getSource().sendFailure(Say.of("hold.missing", "No chunk hold %1$s", id));
            return 0;
        }
        space.holds().release(id);
        reply(context, Say.of("hold.released", "Released the chunk hold %1$s", id));
        return 1;
    }

    // Engins laissés dans les mondes

    /** Un corps que plus aucun véhicule ne mène, par sa clé, proposés ceux que le moteur connaît. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, UUID> leftBody(String name) {
        return Commands.argument(name, UuidArgument.uuid()).suggests((context, builder) -> {
            SpaceServer space = SpaceServer.get();
            if (space != null) {
                space.vessels().leftBodies().forEach(body -> builder.suggest(body.key().toString()));
            }
            return builder.buildFuture();
        });
    }

    private static int leftBodies(CommandContext<CommandSourceStack> context, SpaceServer space, int page) {
        List<LeftBody> left = space.vessels().leftBodies();
        int pages = Math.max(1, (left.size() + ZONES_PER_PAGE - 1) / ZONES_PER_PAGE);
        int shown = Math.min(page, pages);
        left.stream().skip((long) (shown - 1) * ZONES_PER_PAGE).limit(ZONES_PER_PAGE).forEach(body -> {
            Vec3d at = body.at().position();
            reply(context, Say.of("craft.line", "%1$s in %2$s at %3$s, %4$s, %5$s", body.key(), body.at().dimension(),
                    String.format(Locale.ROOT, "%.1f %.1f %.1f", at.x(), at.y(), at.z()),
                    body.loaded() ? Say.of("craft.loaded", "loaded") : Say.of("craft.not_loaded", "not loaded"),
                    body.heldBy().map(cause -> Say.of("craft.held", "held (%1$s)", cause))
                            .orElseGet(() -> Say.of("craft.free", "free"))));
        });
        reply(context, Say.of("craft.count", "%1$s craft left behind, page %2$s of %3$s", left.size(), shown, pages)
                .append(shown < pages ? Component.literal(" (/space craft list " + (shown + 1) + ")") : Component.empty()));
        return left.size();
    }

    /** {@return le corps que nomme la commande} Vide, et la raison est dite, s'il n'y en a pas ou s'il faut dire le monde. */
    private static Optional<LeftBody> namedLeftBody(CommandContext<CommandSourceStack> context, SpaceServer space,
            boolean inWorld) {
        UUID key = UuidArgument.getUuid(context, "key");
        Id world = inWorld ? Convert.id(ResourceLocationArgument.getId(context, "world")) : null;
        List<LeftBody> named = space.vessels().leftBodies().stream().filter(body -> body.key().equals(key)
                && (world == null || body.at().dimension().equals(world))).toList();
        if (named.isEmpty()) {
            fail(context, world == null ? Say.of("craft.missing", "No craft %1$s is left behind", key)
                    : Say.of("craft.missing_in", "No craft %1$s is left behind in %2$s", key, world));
            return Optional.empty();
        }
        if (named.size() > 1) {
            fail(context, Say.of("craft.several", "Craft %1$s is in several worlds: say which one (%2$s)", key,
                    named.stream().map(body -> body.at().dimension().toString()).collect(Collectors.joining(", "))));
            return Optional.empty();
        }
        return Optional.of(named.get(0));
    }

    private static int freeBody(CommandContext<CommandSourceStack> context, SpaceServer space, boolean inWorld) {
        LeftBody body = namedLeftBody(context, space, inWorld).orElse(null);
        if (body == null || !space.vessels().freeBody(body.key(), body.at().dimension())) {
            return 0;
        }
        reply(context, Say.of("craft.freed", "Craft %1$s in %2$s is free", body.key(), body.at().dimension()));
        return 1;
    }

    private static int freeBodies(CommandContext<CommandSourceStack> context, SpaceServer space) {
        int freed = (int) space.vessels().leftBodies().stream().filter(body -> body.heldBy().isPresent()
                && space.vessels().freeBody(body.key(), body.at().dimension())).count();
        reply(context, Say.of("craft.freed_all", "%1$s craft freed", freed));
        return freed;
    }

    private static int forgetBody(CommandContext<CommandSourceStack> context, SpaceServer space, boolean inWorld) {
        LeftBody body = namedLeftBody(context, space, inWorld).orElse(null);
        if (body == null) {
            return 0;
        }
        if (!space.vessels().forgetBody(body.key(), body.at().dimension())) {
            return fail(context, Say.of("craft.there", "Craft %1$s is there, in %2$s: it is not forgotten", body.key(),
                    body.at().dimension()));
        }
        reply(context, Say.of("craft.forgotten", "Craft %1$s in %2$s is forgotten", body.key(), body.at().dimension()));
        return 1;
    }

    private static int forgetBodies(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<LeftBody> left = space.vessels().leftBodies();
        int forgotten = (int) left.stream().filter(body -> space.vessels().forgetBody(body.key(), body.at().dimension()))
                .count();
        reply(context, Say.of("craft.forgotten_all", "%1$s craft forgotten, %2$s kept: they are there", forgotten,
                left.size() - forgotten));
        return forgotten;
    }

    // Univers procédural

    private static int procedural(CommandContext<CommandSourceStack> context, SpaceServer space) {
        reply(context, space.procedural().describe());
        return 1;
    }

    private static int realizeCells(CommandContext<CommandSourceStack> context, SpaceServer space) {
        try {
            GalacticPos centre = new GalacticPos(DoubleArgumentType.getDouble(context, "x"),
                    DoubleArgumentType.getDouble(context, "y"), DoubleArgumentType.getDouble(context, "z"));
            answer(context, space.procedural().realize(centre, IntegerArgumentType.getInteger(context, "radius")),
                    count -> Say.of("procedural.realized", "%1$s cell(s) realized", count));
        } catch (IllegalArgumentException e) {
            return fail(context, Say.refused(e));
        }
        return 1;
    }

    private static int materializeBody(CommandContext<CommandSourceStack> context, SpaceServer space) {
        Id body = Convert.id(ResourceLocationArgument.getId(context, "body"));
        if (!space.procedural().materialize(body)) {
            context.getSource().sendFailure(Say.of("procedural.not_generated",
                    "%1$s is not a generated body that nobody has kept yet", body));
            return 0;
        }
        reply(context, Say.of("procedural.kept", "%1$s is kept: the generator no longer changes it", body));
        return 1;
    }

    // Constructions

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestPlans(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        SpaceServer space = SpaceServer.get();
        if (space != null) {
            space.structures().blueprints().forEach(plan -> builder.suggest(plan.id().toString()));
        }
        return builder.buildFuture();
    }

    private static Id planId(CommandContext<CommandSourceStack> context, String name) {
        ResourceLocation location = ResourceLocationArgument.getId(context, name);
        return new Id(location.getNamespace(), location.getPath());
    }

    /** Refus et mauvaises demandes se disent à celui qui a tapé la commande, sans trace dans le journal. */
    private static int structureCall(CommandContext<CommandSourceStack> context,
            java.util.function.IntSupplier call) {
        try {
            return call.getAsInt();
        } catch (SpaceRefusedException | IllegalArgumentException | IllegalStateException e) {
            context.getSource().sendFailure(Say.refused(e));
        }
        return 0;
    }

    private static int plans(CommandContext<CommandSourceStack> context, SpaceServer space) {
        var all = space.structures().blueprints();
        all.forEach(plan -> reply(context, Say.of("plan.line",
                "%1$s: %2$s x %3$s x %4$s, %5$s block(s), %6$s entit(ies), %7$s bytes", plan.id(), plan.sizeX(),
                plan.sizeY(), plan.sizeZ(), plan.blocks(), plan.entities(), plan.bytes())
                .append(plan.meta().isEmpty() ? "" : ", " + plan.meta())));
        reply(context, Say.of("plan.count", "%1$s plan(s)", all.size()));
        return all.size();
    }

    private static int structureJobs(CommandContext<CommandSourceStack> context, SpaceServer space) {
        var all = space.structures().jobs();
        all.forEach(job -> reply(context, Say.of("job.line", "%1$s: %2$s %3$s%%", job.id(), Say.word(job.state()),
                String.format(Locale.ROOT, "%.0f", 100 * job.progress()))
                .append(job.failure().map(failure -> Component.literal(", ").append(Notices.component(failure)))
                        .orElseGet(Component::empty))));
        space.structures().problems().forEach(problem -> reply(context, problem(problem)));
        int waiting = space.structures().pendingJournals();
        if (waiting > 0) {
            reply(context, Say.of("job.journals",
                    "%1$s finished job(s) keep their undo journal until their worlds are saved", waiting));
        }
        reply(context, Say.of("job.count", "%1$s job(s)", all.size()));
        return all.size();
    }

    private static int capture(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return structureCall(context, () -> {
            net.minecraft.core.BlockPos from;
            net.minecraft.core.BlockPos to;
            try {
                from = BlockPosArgument.getLoadedBlockPos(context, "from");
                to = BlockPosArgument.getLoadedBlockPos(context, "to");
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                throw new IllegalArgumentException(e.getMessage());
            }
            boolean overwrite = context.getNodes().stream().anyMatch(node -> node.getNode().getName().equals("overwrite"));
            CommandSourceStack source = context.getSource();
            Id id = planId(context, "id");
            var job = space.structures().capture(id, Convert.dimension(source.getLevel()))
                    .box(fr.eriniumgroup.space.core.coordinates.Box.between(from.getX(), from.getY(), from.getZ(),
                            to.getX(), to.getY(), to.getZ()))
                    .overwrite(overwrite).actor(source.getEntity() instanceof ServerPlayer player ? player : null).submit();
            reply(context, Say.of("capture.started", "Capturing %1$s: job %2$s (see /space structure jobs)", id, job.id()));
            job.result().whenComplete((info, error) -> {
                job.notes().forEach(note -> source.sendSuccess(() -> Component.literal("  ")
                        .append(Notices.component(note)), false));
                if (error == null) {
                    source.sendSuccess(() -> Say.of("capture.done",
                            "Captured %1$s: %2$s block(s), %3$s entit(ies), %4$s bytes", info.id(), info.blocks(),
                            info.entities(), info.bytes()), true);
                } else if (!(error instanceof java.util.concurrent.CancellationException)) {
                    source.sendFailure(Say.of("capture.failed", "The capture of %1$s failed: %2$s", id,
                            job.failure().map(Notices::component).orElseGet(() -> Component.literal(String.valueOf(error)))));
                }
            });
            return 1;
        });
    }

    private static int deletePlan(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return structureCall(context, () -> {
            Id id = planId(context, "id");
            if (space.structures().blueprint(id).isEmpty()) {
                context.getSource().sendFailure(Say.of("plan.missing", "No plan named %1$s", id));
                return 0;
            }
            space.structures().delete(id);
            reply(context, Say.of("plan.deleted", "Deleted the plan %1$s", id));
            return 1;
        });
    }

    private static int importStructure(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return structureCall(context, () -> {
            Id id = space.structures().importResource(planId(context, "structure"));
            reply(context, Say.of("plan.imported", "Imported the structure as the plan %1$s", id));
            return 1;
        });
    }

    private static int exportPlan(CommandContext<CommandSourceStack> context, SpaceServer space) {
        return structureCall(context, () -> {
            Id id = planId(context, "id");
            java.nio.file.Path file = space.structures().exportPath(id);
            space.structures().exportVanilla(id, file);
            reply(context, Say.of("plan.exported", "Wrote %1$s", file));
            return 1;
        });
    }

    private static int cancelJob(CommandContext<CommandSourceStack> context, SpaceServer space) {
        UUID id = UuidArgument.getUuid(context, "job");
        var job = space.structures().job(id);
        if (job.isEmpty()) {
            context.getSource().sendFailure(Say.of("job.missing", "No job %1$s", id));
            return 0;
        }
        job.get().cancel();
        reply(context, Say.of("job.state", "Job %1$s: %2$s", id, Say.word(job.get().state())));
        return 1;
    }

    private static int stats(CommandContext<CommandSourceStack> context, SpaceServer space) {
        reply(context, Say.of("stats.load", "tick %1$s ms (average of the last second), free objects %2$s, bodies %3$s",
                String.format(Locale.ROOT, "%.3f", space.averageTickMillis()), space.objects().all().size(),
                space.universe().universe().bodies().size()));
        reply(context, Say.of("stats.content", "regions %1$s, vehicles %2$s (%3$s travelling), active events %4$s",
                space.regions().records().size(), space.vessels().all().size(),
                space.vessels().all().stream().filter(v -> v.state() instanceof VesselState.Travelling).count(),
                space.events().running().size()));
        List<MutableComponent> sectors = space.sectors().states().entrySet().stream()
                .map(entry -> Say.word(entry.getKey()).append(" " + entry.getValue())).toList();
        reply(context, Say.of("stats.sectors", "filled sectors: %1$s; works waiting: %2$s",
                sectors.isEmpty() ? Say.word("none") : Say.join(sectors, ", "), space.work().waiting()));
        return 1;
    }

    private static int check(CommandContext<CommandSourceStack> context, SpaceServer space) {
        List<Notice> problems = new ArrayList<>(space.simulation().verify());
        space.simulation().writeFailures().ifPresent(problems::add);
        problems.addAll(space.regions().problems());
        problems.addAll(space.structures().problems());
        problems.addAll(space.zoneProblems());
        problems.addAll(space.sectors().problems());
        problems.addAll(space.effects().problems());
        problems.addAll(space.integrity().problems());
        if (problems.isEmpty()) {
            reply(context, Say.of("check.clean", "Space data: no problem found"));
        }
        problems.forEach(problem -> context.getSource().sendFailure(problem(problem)));
        return problems.isEmpty() ? 1 : 0;
    }

    private static int backup(CommandContext<CommandSourceStack> context, SpaceServer space) {
        CommandSourceStack source = context.getSource();
        if (!space.simulation().canBackup()) {
            source.sendFailure(Say.of("backup.own", "The configured storage backend makes its own backups"));
            return 0;
        }
        space.backup().whenComplete((path, error) -> source.getServer().execute(() -> {
            if (error != null) {
                EriniumSpace.LOGGER.error("Space backup failed", error);
                source.sendFailure(Say.of("backup.failed", "Backup failed, see the log"));
            } else {
                source.sendSuccess(() -> Say.of("backup.written", "Backup written: %1$s", path.getFileName()), true);
            }
        }));
        return 1;
    }

    // Amarrage et énergie

    private static boolean known(CommandContext<CommandSourceStack> context, SpaceServer space, String name) {
        UUID id = UuidArgument.getUuid(context, name);
        if (space.vessels().get(id).isPresent()) {
            return true;
        }
        context.getSource().sendFailure(Say.of("vessel.missing", "Unknown vessel %1$s", id));
        return false;
    }

    private static int dock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel") || !known(context, space, "other")) {
            return 0;
        }
        ServerPlayer by = context.getSource().getEntity() instanceof ServerPlayer player ? player : null;
        DockResult result = space.vessels().dock(UuidArgument.getUuid(context, "vessel"),
                StringArgumentType.getString(context, "socket"), UuidArgument.getUuid(context, "other"),
                StringArgumentType.getString(context, "otherSocket"), by);
        if (DockResult.DOCKED.equals(result)) {
            reply(context, Say.of("dock.done", "Docked"));
            return 1;
        }
        context.getSource().sendFailure(Say.of("dock.refused", "Dock refused: %1$s",
                Say.of("dock." + result.reason().path(), result.reason().path().replace('_', ' ')))
                .append(DockResult.NO_BODY.equals(result)
                        ? Say.of("dock.no_body_hint", " (a vessel has no physical body, or AxionEngine is off)")
                        : Component.empty()));
        return 0;
    }

    private static int undock(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel")) {
            return 0;
        }
        ServerPlayer by = context.getSource().getEntity() instanceof ServerPlayer player ? player : null;
        String socket = StringArgumentType.getString(context, "socket");
        if (space.vessels().undock(UuidArgument.getUuid(context, "vessel"), socket, by)) {
            reply(context, Say.of("undock.done", "Undocked %1$s", socket));
            return 1;
        }
        context.getSource().sendFailure(Say.of("undock.nothing",
                "Nothing undocked at %1$s: the socket is free, the vessel has no body, or a mod refused", socket));
        return 0;
    }

    private static int links(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel")) {
            return 0;
        }
        List<BodyLink> links = space.vessels().links(UuidArgument.getUuid(context, "vessel"));
        if (links.isEmpty()) {
            reply(context, Say.of("links.none", "No link"));
        }
        links.forEach(link -> reply(context, Say.of("links.line", "%1$s -> %2$s", link.socket(),
                link.otherVessel().<Object>map(UUID::toString)
                        .or(() -> link.otherBody().map(id -> Say.of("links.body", "body %1$s", id)))
                        .orElseGet(() -> link.anchor()
                                .map(block -> Say.of("links.block", "block %1$s", block.toShortString()))
                                .orElse(Say.of("links.nothing", "nothing"))))
                .append(link.otherSocket().isEmpty() ? "" : " (" + link.otherSocket() + ")")));
        return links.size();
    }

    private static int energy(CommandContext<CommandSourceStack> context, SpaceServer space) {
        if (!known(context, space, "vessel")) {
            return 0;
        }
        UUID id = UuidArgument.getUuid(context, "vessel");
        Optional<EnergyReading> reading = space.vessels().pilotable(id).flatMap(PilotableBody::energy);
        if (reading.isEmpty()) {
            reply(context, Say.of("energy.none", "No energy: the vessel has no body that holds any"));
            return 0;
        }
        reading.get().stores().forEach(store -> reply(context, Component.literal(String.format(Locale.ROOT,
                "%s %s/%s%s", store.name(), trimmed(store.amount()), trimmed(store.capacity()),
                store.carrier().isEmpty() ? "" : " (" + store.carrier() + ")"))));
        return reading.get().stores().size();
    }

    /** Le nom d'un astre, traduit si un mod le traduit. */
    private static Component name(Body body) {
        return Component.translatableWithFallback(body.name().key(), body.name().fallback());
    }

    // Les points des choses

    private static int pointless(CommandContext<CommandSourceStack> context, Ref thing) {
        return fail(context, Say.of("integrity.none", "%1$s does not exist, or has no points", thing.key()));
    }

    private static int points(CommandContext<CommandSourceStack> context, SpaceServer space, Ref thing) {
        Integrity integrity = space.integrity().of(thing).orElse(null);
        if (integrity == null) {
            return pointless(context, thing);
        }
        integrity.components().forEach(component -> reply(context, Say.of("integrity.line", "%1$s: %2$s of %3$s",
                component.name(), trimmed(component.points()), trimmed(component.max()))
                .append(component.vital() ? Say.of("integrity.vital", " (vital)") : Component.empty())));
        return integrity.components().size();
    }

    private static int damage(CommandContext<CommandSourceStack> context, SpaceServer space, Ref thing,
            @Nullable String component) {
        DamageRequest.Builder request = DamageRequest.builder(thing,
                Convert.id(ResourceLocationArgument.getId(context, "type")))
                .points(DoubleArgumentType.getDouble(context, "points"));
        if (component != null) {
            request.component(component);
        }
        Entity author = context.getSource().getEntity();
        if (author != null) {
            request.author(author);
        }
        DamageReport report = space.integrity().damage(request.build());
        switch (report.status()) {
            case APPLIED -> reply(context, Say.of("integrity.hit", "%1$s points taken", trimmed(report.dealt())));
            case DESTROYED -> reply(context, Say.of("integrity.destroyed", "%1$s points taken: it is destroyed",
                    trimmed(report.dealt())));
            case CANCELLED -> {
                return fail(context, Say.of("integrity.refused", "This hit is refused: by a mod, or by damage.enabled"));
            }
            default -> {
                return pointless(context, thing);
            }
        }
        return 1;
    }

    private static int mend(CommandContext<CommandSourceStack> context, SpaceServer space, Ref thing) {
        String component = StringArgumentType.getString(context, "component");
        if (space.integrity().of(thing).flatMap(integrity -> integrity.component(component)).isEmpty()) {
            return fail(context, Say.of("integrity.no_component", "%1$s has no component %2$s", thing.key(), component));
        }
        reply(context, Say.of("integrity.repaired", "%1$s points given back",
                trimmed(space.integrity().repair(thing, component, DoubleArgumentType.getDouble(context, "points")))));
        return 1;
    }

    private static int intact(CommandContext<CommandSourceStack> context, SpaceServer space, Ref thing) {
        if (!space.integrity().reset(thing)) {
            return pointless(context, thing);
        }
        reply(context, Say.of("integrity.reset", "%1$s is intact", thing.key()));
        return 1;
    }

    /** Un défaut de données. */
    private static Component problem(Notice problem) {
        return Say.of("problem", "Problem: %1$s", Notices.component(problem));
    }

    private static String trimmed(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.2f", value);
    }
}
