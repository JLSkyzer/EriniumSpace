package fr.eriniumgroup.space.example.skiff;

/**
 * The skiff's flight rules as plain arithmetic: what the craft asks of the physics engine, given what it reads.
 *
 * <p>Kept free of Minecraft and AxionEngine classes so that it is tested without a game ({@code SkiffFlightTest}).
 * {@link SkiffController} is the thin adapter that feeds it from AxionEngine's {@code VehicleView} and writes the
 * answer to its {@code ControllerOutput}.
 *
 * <p>The rules, in the order of the code:
 * <ul>
 *   <li><strong>Attitude</strong>: the pilot's pitch, roll and yaw (and steering, which is yaw) ask for turn rates; a
 *       torque follows the rate it wants, so a released stick stops the turn.</li>
 *   <li><strong>Under gravity</strong>, in the air (or on the ground once the pilot asks for thrust or pitch, which
 *       lifts the skiff off): the weight is carried (hover), a climb or a sink is damped when the
 *       throttle is released (altitude hold), and the brake settles the craft on a gentle descent.</li>
 *   <li><strong>Without gravity</strong>: nothing moves an idle craft; the brake damps the whole velocity.</li>
 *   <li>A governor keeps the speed under {@link #CRUISE} in any case.</li>
 * </ul>
 * With a flat battery the craft is a plain thruster: no assist at all.
 *
 * <p>Frames: the force is in the world frame (newtons); the torque and the spin are in the craft frame (the model's:
 * front is -Z, right is +X, up is +Y). Pitch up turns about +X, roll right about -Z, yaw right about -Y.
 */
public final class SkiffFlight {
    /** The turn rates the full stick asks for, in rad/s. */
    static final double PITCH_RATE = 1.2;
    static final double ROLL_RATE = 2.0;
    static final double YAW_RATE = 1.0;
    /** How fast the craft follows a wanted rate (1/s) and the most it accelerates its turn (rad/s²). */
    static final double ATTITUDE_GAIN = 6.0;
    static final double MAX_TURN_ACCELERATION = 8.0;
    /** The craft's inertia is taken as {@code mass * RADIUS_SQUARED}: a craft of about a metre. */
    static final double RADIUS_SQUARED = 0.8;
    /** Under gravity: how fast an idle craft stops climbing or sinking (1/s), and the most it pushes for it (m/s²). */
    static final double HOLD_GAIN = 0.4;
    static final double HOLD_LIMIT = 8.0;
    /** The brake: its gain (1/s), the most it pushes (m/s²) and the descent it settles on under gravity (m/s). */
    static final double BRAKE_GAIN = 1.5;
    static final double BRAKE_LIMIT = 30.0;
    static final double DESCENT = 3.0;
    /**
     * The speed the governor holds the craft under (m/s), just below the definition's top speed (680), its gain (1/s)
     * and its limit (m/s²).
     */
    static final double CRUISE = 650.0;
    static final double GOVERNOR_GAIN = 2.0;
    static final double GOVERNOR_LIMIT = 50.0;
    /** Below this, a lever is released. */
    private static final double DEAD_ZONE = 0.05;
    /** Under this gravity (m/s²) a craft is in space. */
    private static final double SPACE = 0.01;
    /**
     * L'assistance près du sol : la part de sa vitesse que le skiff perd par seconde, comme dans de l'air. Dans l'espace
     * il n'y en a pas, rien n'y ralentit : la définition ne pose donc aucun amortissement.
     */
    static final double ASSIST = 0.02;
    /** La traînée dans un gaz, coefficient fois surface en m2 : celle d'une nébuleuse, là où aucune pesanteur ne règne. */
    static final double DRAG_AREA = 4.0;
    /**
     * Le plus que la traînée d'un gaz retire au skiff, en m/s² : sous la poussée de son propulseur (4 000 N pour moins de
     * 200 kg), pour qu'il sorte de l'atmosphère d'une planète, qui freine aussi en vol. Il y tombe toujours doucement.
     */
    static final double DRAG_LIMIT = 10.0;

    private SkiffFlight() {
    }

    /**
     * What the controller reads from the craft at the start of a tick.
     *
     * @param mass            the craft's mass in kg
     * @param gravity         gravity in m/s², world frame; zero in space
     * @param velocity        velocity in m/s, world frame
     * @param angularVelocity spin in rad/s, craft frame
     * @param onGround        whether it touches the ground
     * @param battery         the battery's charge, 0 to 1
     * @param throttle        the pilot's levers, 0 to 1
     * @param brake           the brake lever, 0 to 1
     * @param steer           steering, -1 to 1, taken as yaw
     * @param pitch           pitch, -1 to 1, positive nose up
     * @param roll            roll, -1 to 1, positive right side down
     * @param yaw             yaw, -1 to 1, positive to the right
     */
    public record Reading(double mass, double[] gravity, double[] velocity, double[] angularVelocity,
            boolean onGround, double battery, double throttle, double brake, double steer, double pitch, double roll,
            double yaw, double airDensity) {

        /** Hors de tout gaz. */
        public Reading(double mass, double[] gravity, double[] velocity, double[] angularVelocity, boolean onGround,
                double battery, double throttle, double brake, double steer, double pitch, double roll, double yaw) {
            this(mass, gravity, velocity, angularVelocity, onGround, battery, throttle, brake, steer, pitch, roll, yaw,
                    0);
        }
    }

    /**
     * What it writes.
     *
     * @param force  a force in newtons, world frame, applied at the centre of mass
     * @param torque a torque in newton-metres, craft frame
     */
    public record Command(double[] force, double[] torque) {
    }

    /** {@return what the craft asks of the physics engine this tick} */
    public static Command command(Reading in) {
        double[] force = new double[3];
        double[] torque = new double[3];
        double pull = Math.sqrt(dot(in.gravity(), in.gravity()));
        boolean underGravity = pull > SPACE;
        // La traînée ne demande pas de batterie : c'est le gaz qui freine. Sous une pesanteur, l'assistance ci-dessous
        // en tient lieu, pour garder le vol près d'un sol tel qu'il était.
        if (!underGravity && in.airDensity() > 0) {
            drag(in, force);
        }
        if (in.battery() <= 0) {
            return new Command(force, torque);
        }
        attitude(in, torque);
        double[] up = underGravity ? scale(in.gravity(), -1 / pull) : new double[] {0, 1, 0};
        double[] v = in.velocity();
        // The weight is carried in the air, and on the ground as soon as the pilot touches the thruster or the pitch:
        // a skiff cannot raise its nose from the ground with a torque alone, the tail would dig in.
        boolean liftOff = in.throttle() > DEAD_ZONE || Math.abs(in.pitch()) > DEAD_ZONE;
        if (underGravity && (!in.onGround() || liftOff)) {
            add(force, scale(in.gravity(), -in.mass()));
        }
        if (in.brake() > DEAD_ZONE) {
            brake(in, underGravity, up, force);
        } else if (underGravity && !in.onGround() && in.throttle() < DEAD_ZONE) {
            double climb = dot(v, up);
            double accel = clamp(-HOLD_GAIN * climb, HOLD_LIMIT);
            add(force, scale(up, in.mass() * accel));
        }
        double speed = Math.sqrt(dot(v, v));
        if (underGravity) {
            add(force, scale(v, -in.mass() * ASSIST));
        }
        if (speed > CRUISE) {
            double accel = Math.min(GOVERNOR_LIMIT, GOVERNOR_GAIN * (speed - CRUISE));
            add(force, scale(v, -in.mass() * accel / speed));
        }
        return new Command(force, torque);
    }

    /** ½ρv²·C_dA contre la vitesse, jamais plus que {@link #DRAG_LIMIT} ni que ce qui l'arrêterait en un dixième de seconde. */
    private static void drag(Reading in, double[] force) {
        double[] v = in.velocity();
        double speed = Math.sqrt(dot(v, v));
        if (speed > 0) {
            double accel = Math.min(Math.min(10 * speed, DRAG_LIMIT),
                    0.5 * in.airDensity() * speed * speed * DRAG_AREA / in.mass());
            add(force, scale(v, -in.mass() * accel / speed));
        }
    }

    private static void attitude(Reading in, double[] torque) {
        double[] spin = in.angularVelocity();
        double[] wanted = {
                clamp(in.pitch(), 1) * PITCH_RATE,
                -clamp(in.yaw() + in.steer(), 1) * YAW_RATE,
                -clamp(in.roll(), 1) * ROLL_RATE};
        double inertia = in.mass() * RADIUS_SQUARED;
        for (int axis = 0; axis < 3; axis++) {
            torque[axis] = inertia * clamp(ATTITUDE_GAIN * (wanted[axis] - spin[axis]), MAX_TURN_ACCELERATION);
        }
    }

    /**
     * The brake wants no sideways speed, and under gravity a descent of {@link #DESCENT}; in the air only, for the
     * ground holds the craft up by itself. The weight is already carried: this is added to it.
     */
    private static void brake(Reading in, boolean underGravity, double[] up, double[] force) {
        double[] v = in.velocity();
        double[] wanted = new double[3];
        if (underGravity) {
            wanted = scale(up, in.onGround() ? dot(v, up) : -DESCENT);
        }
        double[] error = {wanted[0] - v[0], wanted[1] - v[1], wanted[2] - v[2]};
        double size = Math.sqrt(dot(error, error));
        if (size < 1e-9) {
            return;
        }
        double accel = Math.min(BRAKE_LIMIT * clamp(in.brake(), 1), BRAKE_GAIN * size);
        add(force, scale(error, in.mass() * accel / size));
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] scale(double[] a, double factor) {
        return new double[] {a[0] * factor, a[1] * factor, a[2] * factor};
    }

    private static void add(double[] into, double[] other) {
        into[0] += other[0];
        into[1] += other[1];
        into[2] += other[2];
    }

    private static double clamp(double value, double limit) {
        return Math.max(-limit, Math.min(limit, value));
    }
}
