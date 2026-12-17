package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.storage.SpaceTable;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Un autre mod, avec la seule API : ce qu'il déclare au chargement se retrouve dans les services. */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class ApiGameTests {
    private static final Id FAR = new Id(EriniumSpaceExample.ID, "far");
    private static final Id ROCK = new Id(EriniumSpaceExample.ID, "rock");

    @Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Declarations {
        @SubscribeEvent
        public static void register(RegisterSpaceEvent event) {
            event.system(StarSystem.builder(FAR).position(new GalacticPos(4, 0, 0)).build());
            event.body(Body.builder(ROCK).system(FAR).radius(10).build());
        }
    }

    @GameTest(template = "empty")
    public static void declarationsReachTheServices(GameTestHelper helper) {
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        helper.assertTrue(service.universe().body(ROCK).isPresent(), "the declared body is in the universe");
        helper.assertTrue(service.poseOf(Ref.body(ROCK)).isPresent(), "and has a pose");

        SpaceTable table = service.storage().table(new Id(EriniumSpaceExample.ID, "notes"));
        CompoundTag note = new CompoundTag();
        note.putString("text", "hello");
        table.put("first", note);
        note.putString("text", "changed after writing");
        helper.assertTrue(table.get("first").orElseThrow().getString("text").equals("hello"), "values are copied");
        helper.assertTrue(table.keys().contains("first"), "keys");
        table.remove("first");
        helper.assertTrue(table.get("first").isEmpty(), "removed");
        helper.succeed();
    }
}
