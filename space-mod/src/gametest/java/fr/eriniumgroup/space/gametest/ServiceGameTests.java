package fr.eriniumgroup.space.gametest;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.event.BodyRemoveEvent;
import fr.eriniumgroup.space.api.event.UniverseChangedEvent;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.storage.SpaceTable;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.motion.Ref;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les services de l'API, par le moteur en marche. Chaque essai tient dans un tick et défait ce qu'il a changé : les
 * autres essais comptent sur l'univers livré.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ServiceGameTests {
    private static final Id FAR = new Id("essai", "far");
    private static final Id ROCK = new Id("essai", "rock");
    private static final Id PEBBLE = new Id("essai", "pebble");

    private static StarSystem farSystem() {
        return StarSystem.builder(FAR).position(new GalacticPos(4, 0, 0)).build();
    }

    private static SpaceRefusedException refused(GameTestHelper helper, Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            return e;
        }
        helper.fail("expected a refusal");
        return null;
    }

    @GameTest(template = "empty")
    public static void servicesBelongToTheServerThread(GameTestHelper helper) {
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        boolean thrown = CompletableFuture.supplyAsync(() -> {
            try {
                service.time();
                return false;
            } catch (IllegalStateException e) {
                return !service.universe().bodies().isEmpty(); // L'instantané, lui, se lit d'où l'on veut.
            }
        }).join();
        helper.assertTrue(thrown, "a service call off the server thread must throw");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bodiesAndStorageWorkTogether(GameTestHelper helper) {
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        service.bodies().putSystems(List.of(farSystem()));
        service.bodies().put(Body.builder(ROCK).system(FAR).radius(10).build());
        helper.assertTrue(service.poseOf(Ref.body(ROCK)).isPresent(), "the new body has a pose");

        Consumer<BodyRemoveEvent> veto = event -> event.setCanceled(true);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, BodyRemoveEvent.class, veto);
        try {
            SpaceRefusedException refusal = refused(helper, () -> service.bodies().remove(ROCK, RemovalPolicy.REFUSE));
            helper.assertTrue(refusal.reason().equals(SpaceRefusedException.CANCELLED), "cancelled, not " + refusal);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(veto);
        }

        SpaceTable table = service.storage().table(new Id("essai", "shop"));
        CompoundTag paid = new CompoundTag();
        paid.putInt("price", 12);
        try {
            service.storage().batch(Durability.IMMEDIATE, batch -> {
                batch.table(new Id("essai", "shop")).put("order", paid);
                service.bodies().remove(ROCK, RemovalPolicy.REFUSE);
                throw new IllegalArgumentException("not paid");
            });
            helper.fail("the batch exception must come out");
        } catch (IllegalArgumentException expected) {
            helper.assertTrue(table.get("order").isEmpty(), "nothing is written by an abandoned batch");
            helper.assertTrue(service.universe().body(ROCK).isPresent(), "nor removed");
        }
        service.storage().batch(Durability.IMMEDIATE, batch -> batch.table(new Id("essai", "shop")).put("order", paid));
        helper.assertTrue(table.get("order").orElseThrow().getInt("price") == 12, "read back");
        table.remove("order");

        helper.assertTrue(refused(helper, () -> service.bodies().removeSystem(FAR)).reason()
                .equals(SpaceRefusedException.IN_USE), "a system with bodies stays");
        helper.assertTrue(service.bodies().remove(ROCK, RemovalPolicy.REFUSE), "removed");
        helper.assertTrue(service.bodies().removeSystem(FAR), "system removed");
        service.bodies().reset(ROCK);
        service.bodies().resetSystem(FAR);

        try {
            service.setTimeRate(SpaceConfig.MAX_CLOCK_RATE.get() * 2);
            helper.fail("above the configured maximum");
        } catch (IllegalArgumentException expected) {
            helper.succeed();
        }
    }

    @GameTest(template = "empty", batch = "reload", timeoutTicks = 200)
    public static void reloadPublishesChangesAndKeepsWhatCodePosed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SpaceService service = SpaceApi.require(server);
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("essai_reload");
        Path body = pack.resolve("data/essai/eriniumspace/bodies/pebble.json");
        List<UniverseChangedEvent> heard = new ArrayList<>();
        Consumer<UniverseChangedEvent> listener = heard::add;
        List<String> usual = new ArrayList<>(server.getPackRepository().getSelectedIds());

        service.bodies().putSystems(List.of(farSystem()));
        service.bodies().put(Body.builder(ROCK).system(FAR).radius(10).build());
        // La classe est dite : d'une référence de méthode, le bus ne la devine pas.
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, UniverseChangedEvent.class, listener);
        try {
            write(pack.resolve("pack.mcmeta"), "{\"pack\": {\"pack_format\": 15, \"description\": \"essai\"}}");
            write(body, "{\"format\": 1, \"system\": \"essai:far\", \"radius\": 5}");
            server.getPackRepository().reload();
            List<String> with = new ArrayList<>(usual);
            with.add("file/essai_reload");
            server.reloadResources(with).join();
            helper.assertTrue(service.universe().body(PEBBLE).isPresent(), "the data pack body is there");
            helper.assertTrue(heard.stream().anyMatch(event -> event.added().contains(Ref.body(PEBBLE))),
                    "its arrival is published");
            helper.assertTrue(service.universe().body(ROCK).isPresent(), "what code posed stays");

            heard.clear();
            server.reloadResources(usual).join();
            helper.assertTrue(service.universe().body(PEBBLE).isEmpty(), "gone with its pack");
            helper.assertTrue(heard.stream().anyMatch(event -> event.removed().contains(Ref.body(PEBBLE))),
                    "its removal is published");
            helper.assertTrue(service.universe().body(ROCK).isPresent(), "what code posed still stays");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
            service.bodies().remove(ROCK, RemovalPolicy.REFUSE);
            service.bodies().reset(ROCK);
            service.bodies().removeSystem(FAR);
            service.bodies().resetSystem(FAR);
            delete(body);
            delete(pack.resolve("pack.mcmeta"));
            server.getPackRepository().reload();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everySettingIsDocumented(GameTestHelper helper) {
        String documentation;
        try {
            documentation = Files.readString(Path.of(System.getProperty("eriniumspace.docs")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> keys = new ArrayList<>();
        keys(SpaceConfig.SPEC.getValues(), keys);
        helper.assertTrue(keys.size() > 10, "settings found: " + keys);
        List<String> missing = keys.stream().filter(key -> !documentation.contains("`" + key + "`")).toList();
        helper.assertTrue(missing.isEmpty(), "not in docs/CONFIGURATION.md: " + missing);
        helper.succeed();
    }

    private static void keys(UnmodifiableConfig values, List<String> into) {
        for (Map.Entry<String, Object> entry : values.valueMap().entrySet()) {
            if (entry.getValue() instanceof ForgeConfigSpec.ConfigValue<?> value) {
                into.add(String.join(".", value.getPath()));
            } else {
                keys((UnmodifiableConfig) entry.getValue(), into);
            }
        }
    }

    private static void write(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text);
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
}
