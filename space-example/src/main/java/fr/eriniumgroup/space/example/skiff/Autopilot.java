package fr.eriniumgroup.space.example.skiff;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;

/**
 * Flies a skiff to a body with no one at the wheel, using only what a pilot has: the stick (through
 * {@link SkiffDrive}) and the public view of the universe. It is the example's way to show a whole trip: lift off, climb
 * out of the atmosphere, cross the flight zone, drop into the sky of the target and settle on its ground.
 *
 * <p>The target is kept in the vessel's data (it survives a restart) and a trip is only: {@code /space skiff goto}.
 * A player who takes the wheel ends it simply by driving: the autopilot never fights a human.
 */
public final class Autopilot {
    /** In the vessel's data: the body it flies to, as an identifier. */
    static final String TARGET = "AutopilotTarget";
    /**
     * Closing speed on the target, in m/s, relative to it. The target moves too (the Moon at 314 m/s), so this is what
     * keeps the craft's own speed under the governor of {@link SkiffFlight#CRUISE}.
     */
    static final double CLOSING = 350;
    /** Sous cet écart de vitesse, en m/s, le pilote laisse filer : sans amortissement, rien ne l'éloigne de sa route. */
    private static final double COASTING = 5;
    /** Slower than this, on the ground, the craft has arrived. */
    private static final double STILL = 0.5;
    private static final double[] UP = {0, 1, 0};

    /** {@return the body this vessel is flying to, if any} */
    public static Optional<Id> target(Vessel vessel) {
        return vessel.data().contains(TARGET) ? Optional.of(Id.parse(vessel.data().getString(TARGET)))
                : Optional.empty();
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !ModList.get().isLoaded("axion")) {
            return;
        }
        MinecraftServer server = event.getServer();
        SpaceService space = SpaceApi.of(server).orElse(null);
        if (space == null) {
            return;
        }
        for (Vessel vessel : space.vessels().all()) {
            if (vessel.type().equals(Ids.SKIFF) && target(vessel).isPresent()) {
                follow(space, vessel, target(vessel).get());
            }
        }
    }

    private static void follow(SpaceService space, Vessel vessel, Id target) {
        VesselBody body = space.vessels().bodyOf(vessel.id()).orElse(null);
        if (!(body instanceof PilotableBody craft) || !body.valid() || !body.ready()) {
            return;
        }
        UUID key = body.key().orElse(null);
        if (key == null) {
            return;
        }
        if (vessel.state() instanceof VesselState.Landed landed) {
            if (!landed.body().equals(target)) {
                // On a surface that is not the target's: straight up, until the atmosphere ends.
                SkiffDrive.drive(key, UP, false);
            } else if (craft.grounded() && still(craft)) {
                arrived(space, vessel, key);
            } else {
                // Over the target's ground: the brake settles the craft on a gentle descent.
                SkiffDrive.drive(key, null, true);
            }
        } else if (vessel.state() instanceof VesselState.Flying flying) {
            // Sans poussée à donner, les commandes reviennent au repos : les dernières ne restent pas enfoncées.
            SkiffDrive.drive(key, burn(space, vessel, flying, target), false);
        }
    }

    /** Lets go of the stick: the last input of a craft holds until the next, so the autopilot ends on the brake. */
    static void release(SpaceService space, Vessel vessel) {
        if (!ModList.get().isLoaded("axion")) {
            return;
        }
        space.vessels().bodyOf(vessel.id()).flatMap(VesselBody::key).ifPresent(key -> SkiffDrive.drive(key, null, true));
    }

    private static boolean still(PilotableBody craft) {
        Vec3d v = craft.velocity();
        return v.length() < STILL;
    }

    private static void arrived(SpaceService space, Vessel vessel, UUID key) {
        SkiffDrive.drive(key, null, true);
        CompoundTag data = vessel.data().copy();
        data.remove(TARGET);
        space.vessels().setData(vessel.id(), data);
    }

    /**
     * The direction to burn toward in the flight zone: the one that brings the craft's velocity, relative to the target,
     * onto the line to it at {@link #CLOSING}. The zone's axes are the universe's, so a direction in space is a direction there.
     */
    private static double[] burn(SpaceService space, Vessel vessel, VesselState.Flying flying, Id target) {
        double now = space.time();
        Pose craft = space.poseOf(Ref.vessel(vessel.id())).orElse(null);
        Pose around = space.poseOf(flying.around()).orElse(null);
        Pose there = space.poseOf(Ref.body(target), now).orElse(null);
        if (craft == null || around == null || there == null) {
            return null;
        }
        // In the target's own frame it stands still: the way to it is a straight line from where it is now, and the craft
        // closes on it at CLOSING relative to it (no lead to aim at: the target's own motion is taken out of the velocity).
        Vec3d toTarget = there.position().relativeTo(craft.position());
        // The target's velocity relative to what the craft's own is counted from: two positions a second apart.
        Pose later = space.poseOf(Ref.body(target), now + 1).orElse(there);
        Pose aroundLater = space.poseOf(flying.around(), now + 1).orElse(around);
        Vec3d targetMoves = later.position().relativeTo(aroundLater.position())
                .minus(there.position().relativeTo(around.position()));
        Vec3d relative = flying.velocity().minus(targetMoves);
        double distance = toTarget.length();
        if (distance > 0 && toTarget.scale(CLOSING / distance).minus(relative).length() < COASTING) {
            return null;
        }
        return Guidance.burn(new double[] {toTarget.x(), toTarget.y(), toTarget.z()},
                new double[] {relative.x(), relative.y(), relative.z()}, CLOSING);
    }

    /** {@return how far the craft is from the body it flies to, in metres, if it is in space} */
    public static Optional<Double> distance(SpaceService space, Vessel vessel, Id target) {
        SpacePos craft = space.poseOf(Ref.vessel(vessel.id())).map(Pose::position).orElse(null);
        SpacePos there = space.poseOf(Ref.body(target)).map(Pose::position).orElse(null);
        return craft == null || there == null ? Optional.empty() : Optional.of(there.distanceTo(craft));
    }
}
