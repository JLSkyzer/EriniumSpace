package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.BuiltinSkyVisibility;
import fr.eriniumgroup.space.example.common.SkyFrame;
import org.junit.jupiter.api.Test;

class SkyFrameTest {

    private static void assertNear(Vec3d expected, Vec3d actual, String message) {
        assertEquals(0, expected.minus(actual).length(), 1e-9, message + ": " + actual + ", expected " + expected);
    }

    /** Là où le jeu dessine son soleil : (−sin θ, cos θ, 0), θ la part de jour en radians. */
    @Test
    void theStarIsWhereTheGameDrawsItsSun() {
        for (double azimuth : new double[] {0, 1, Math.PI, -2.5}) {
            Vec3d star = new Vec3d(Math.cos(azimuth), 0, Math.sin(azimuth));
            for (double time : new double[] {0, 0.125, 0.25, 0.5, 0.75, 0.9}) {
                double angle = time * 2 * Math.PI;
                Vec3d seen = SkyFrame.of(star, time).local(star);
                assertNear(new Vec3d(-Math.sin(angle), Math.cos(angle), 0), seen, "star " + azimuth + " at " + time);
                // Sa hauteur est celle que le moteur dit pour la visibilité.
                assertEquals(BuiltinSkyVisibility.elevation(time), Math.asin(Math.max(-1, Math.min(1, seen.y()))),
                        1e-6, "elevation at " + time);
            }
        }
    }

    @Test
    void theSkyIsTurnedNeverMirrored() {
        SkyFrame frame = SkyFrame.of(new Vec3d(0.6, 0, -0.8), 0.3);
        Vec3d x = frame.local(new Vec3d(1, 0, 0));
        Vec3d y = frame.local(new Vec3d(0, 1, 0));
        Vec3d z = frame.local(new Vec3d(0, 0, 1));
        assertEquals(1, x.length(), 1e-12);
        assertEquals(1, y.length(), 1e-12);
        assertEquals(1, z.length(), 1e-12);
        // Trois axes directs le restent : x × y = z.
        assertNear(z, new Vec3d(x.y() * y.z() - x.z() * y.y(), x.z() * y.x() - x.x() * y.z(),
                x.x() * y.y() - x.y() * y.x()), "handedness");
    }

    /** Une chose opposée à l'étoile est au zénith à minuit et sous les pieds à midi. */
    @Test
    void whatIsOppositeTheStarIsUpAtMidnight() {
        Vec3d star = new Vec3d(-1, 0, 0);
        Vec3d opposite = new Vec3d(1, 0, 0);
        assertNear(new Vec3d(0, -1, 0), SkyFrame.of(star, 0).local(opposite), "noon");
        assertNear(new Vec3d(0, 1, 0), SkyFrame.of(star, 0.5).local(opposite), "midnight");
    }
}
