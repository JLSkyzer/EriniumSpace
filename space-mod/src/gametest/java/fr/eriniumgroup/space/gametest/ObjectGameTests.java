package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.ObjectRemoveEvent;
import fr.eriniumgroup.space.api.event.ObjectSpawnEvent;
import fr.eriniumgroup.space.api.objects.ObjectService;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les objets libres par la seule API des mods. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ObjectGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");

    private static <T extends Event> Consumer<T> listen(Class<T> type, Consumer<T> listener) {
        Consumer<T> registered = listener::accept;
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, registered);
        return registered;
    }

    /** Loin de ce que les autres essais posent. */
    private static final SpacePos PLACE = SpacePos.origin(StarSystem.DEFAULT).plus(new Vec3d(0, 7.5e8, 0));

    private static Anchor at(double x) {
        return new Anchor(Ref.system(StarSystem.DEFAULT), Motion.fixed(x, 7.5e8, 0));
    }

    private static boolean sees(ObjectService objects, SpacePos centre, double radius, UUID id) {
        return objects.within(centre, radius, TestDeclarations.PROBE::equals).stream()
                .anyMatch(object -> object.id().equals(id));
    }

    @GameTest(template = "empty", batch = "objects")
    public static void objectsAreSpawnedFoundMovedAndFollowAVehicle(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        ObjectService objects = space.objects();
        CompoundTag data = new CompoundTag();
        data.putString("name", "one");
        SpaceObject probe = objects.spawn(TestDeclarations.PROBE, at(0), data, Double.POSITIVE_INFINITY);
        helper.assertTrue(probe.data().getString("name").equals("one") && probe.owner().isEmpty(), "wrong object");
        helper.assertTrue(sees(objects, PLACE, 100, probe.id()), "not found where it is");
        objects.move(probe.id(), at(5000));
        helper.assertTrue(!sees(objects, PLACE, 100, probe.id()), "still found where it was");
        helper.assertTrue(sees(objects, PLACE.plus(new Vec3d(5000, 0, 0)), 100, probe.id()), "not found after a move");

        Vessel ship = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
        SpaceObject towed = objects.spawn(TestDeclarations.PROBE, new Anchor(ship.ref(), Motion.still()),
                new CompoundTag(), Double.POSITIVE_INFINITY);
        space.vessels().drive(ship.id(), Pose.at(PLACE.plus(new Vec3d(0, 0, 2e6))));
        Pose pose = space.poseOf(towed.ref()).orElseThrow();
        helper.assertTrue(pose.position().distanceTo(space.poseOf(ship.ref()).orElseThrow().position()) < 1,
                "the object did not follow its vehicle");
        helper.assertTrue(sees(objects, pose.position(), 10, towed.id()), "not found next to its vehicle");

        boolean unknown = false;
        try {
            objects.spawn(Id.parse("nothing:here"), at(0), new CompoundTag(), 1);
        } catch (IllegalArgumentException e) {
            unknown = true;
        }
        helper.assertTrue(unknown, "an unknown type was spawned");
        objects.remove(probe.id());
        objects.remove(towed.id());
        space.vessels().remove(ship.id());
        helper.assertTrue(objects.get(probe.id()).isEmpty(), "not removed");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "objects_events")
    public static void aSpawnCanBeRefusedAndAnEndIsToldToItsType(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        ObjectService objects = space.objects();
        int before = objects.all().size();
        Consumer<ObjectSpawnEvent> veto = listen(ObjectSpawnEvent.class, e -> e.setCanceled(true));
        String refusal = "";
        try {
            objects.spawn(TestDeclarations.PROBE, at(0), new CompoundTag(), 10);
        } catch (SpaceRefusedException e) {
            refusal = e.reason().path();
        }
        MinecraftForge.EVENT_BUS.unregister(veto);
        helper.assertTrue(refusal.equals("cancelled") && objects.all().size() == before, "the veto was ignored");

        SpaceObject probe = objects.spawn(TestDeclarations.PROBE, at(0), new CompoundTag(), 10);
        List<Boolean> ends = new ArrayList<>();
        Consumer<ObjectRemoveEvent> keep = listen(ObjectRemoveEvent.class, e -> {
            if (e.object().id().equals(probe.id())) {
                ends.add(e.expired());
                e.setCanceled(true);
            }
        });
        boolean refused = false;
        try {
            objects.remove(probe.id());
        } catch (SpaceRefusedException e) {
            refused = true;
        }
        helper.assertTrue(refused && objects.get(probe.id()).isPresent(), "a cancelled removal happened");
        UniverseClock clock = SpaceServer.get().simulation().clock();
        clock.advance(11 / clock.rate() + 1);
        helper.runAfterDelay(25, () -> {
            MinecraftForge.EVENT_BUS.unregister(keep);
            helper.assertTrue(objects.get(probe.id()).isEmpty(), "it outlived its lifetime");
            helper.assertTrue(TestDeclarations.EXPIRED.contains(probe.id()), "its type was not told");
            helper.assertTrue(ends.equals(List.of(false, true)), "wrong removal events: " + ends);
            helper.succeed();
        });
    }
}
