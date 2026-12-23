package fr.eriniumgroup.space.example.skiff;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.vehicle.DriverInput;
import java.util.Optional;
import java.util.UUID;
import org.joml.Quaternionf;

/**
 * The autopilot's hands: it reads a craft's attitude from AxionEngine and sets its driver input, as a pilot would.
 * Only this class (with {@link SkiffController} and {@link SkiffContent}) talks to AxionEngine; load it only when
 * AxionEngine is there.
 */
final class SkiffDrive {
    private SkiffDrive() {
    }

    private static Optional<Assembly> craft(UUID key) {
        return AxionApi.getIfReady().flatMap(api -> api.assemblies().byId(key)).filter(Assembly::isValid);
    }

    /**
     * Drives the craft for this tick: points it along {@code want} (opening the thruster once it does) or, with no
     * direction, only holds the levers still; {@code brake} presses the brake.
     *
     * @return {@code false} if the craft is not there, or if a player holds the wheel
     */
    static boolean drive(UUID key, double[] want, boolean brake) {
        Assembly craft = craft(key).orElse(null);
        if (craft == null || craft.vehicle().isEmpty()) {
            return false;
        }
        Quaternionf q = craft.transform().rotation();
        Guidance.Stick stick = want == null ? new Guidance.Stick(0, 0, 0)
                : Guidance.aim(new double[] {q.x, q.y, q.z, q.w}, want);
        DriverInput input = new DriverInput(stick.throttle(), brake ? 1 : 0, 0, 0, 0, 0, stick.pitch(), 0,
                stick.yaw());
        try {
            craft.vehicle().get().drive(input);
            return true;
        } catch (IllegalStateException playerAtTheWheel) {
            return false;
        }
    }
}
