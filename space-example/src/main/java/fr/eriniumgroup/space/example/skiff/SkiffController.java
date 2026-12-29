package fr.eriniumgroup.space.example.skiff;

import dev.axion.api.assembly.Parameters;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.vehicle.BodyView;
import dev.axion.api.vehicle.ControllerOutput;
import dev.axion.api.vehicle.DriverInput;
import dev.axion.api.vehicle.VehicleController;
import dev.axion.api.vehicle.VehicleView;
import net.minecraft.world.phys.Vec3;

/**
 * The skiff's controller: AxionEngine calls it every physics tick, on the server and on the client that drives, and
 * it must answer from what it reads alone. All the thinking is in {@link SkiffFlight}; this class only moves numbers
 * between AxionEngine's views and that arithmetic.
 *
 * <p>The thrust is not here: the forward push, and the fuel it burns, belong to the {@code nozzle} thruster that the
 * definition declares ({@code axion/definitions/skiff.json}). A controller adds what a thruster cannot: attitude and
 * assists.
 */
final class SkiffController implements VehicleController {
    @Override
    public void control(VehicleView view, ControllerOutput out) {
        DriverInput input = view.input();
        BodyView body = view.body();
        DimensionEnvironment.Vector gravity = view.environment().gravity();
        SkiffFlight.Reading reading = new SkiffFlight.Reading(view.parameter(Parameters.MASS),
                new double[] {gravity.x(), gravity.y(), gravity.z()}, body.velocity(), body.localAngularVelocity(),
                body.onGround(), battery(view), input.throttle(), input.brake(), input.steer(), input.pitch(),
                input.roll(), input.yaw(), view.environment().airDensity());
        SkiffFlight.Command command = SkiffFlight.command(reading);
        double[] force = command.force();
        double[] torque = command.torque();
        out.force(null, new Vec3(force[0], force[1], force[2]), null, ControllerOutput.Frame.WORLD);
        out.torque(null, new Vec3(torque[0], torque[1], torque[2]), ControllerOutput.Frame.LOCAL);
    }

    /** The battery's charge, 0 to 1; a view that cannot read it is taken as charged. */
    private static double battery(VehicleView view) {
        try {
            double ratio = view.source("energy.battery.ratio");
            return Double.isNaN(ratio) ? 1 : ratio;
        } catch (IllegalArgumentException | UnsupportedOperationException unreadable) {
            return 1;
        }
    }
}
