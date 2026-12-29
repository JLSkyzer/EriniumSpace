package fr.eriniumgroup.space.core.bodies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import org.junit.jupiter.api.Test;

/** L'axe penché d'un astre et son tour sur lui-même, à l'endroit et à l'envers ; les astres qui repoussent. */
class BodySpinTest {
    private static final double QUARTER = Math.PI / 2;

    private static Body.Builder body() {
        return Body.builder(Id.parse("t:planet")).radius(10);
    }

    private static void same(Vec3d expected, Vec3d found) {
        assertEquals(0, found.minus(expected).length(), 1e-9, expected + " expected, got " + found);
    }

    @Test
    void aBodyTurnsAboutItsAxisEitherWay() {
        Vec3d east = new Vec3d(1, 0, 0);
        Body forward = body().rotationPeriod(100).build();
        same(new Vec3d(0, 0, -1), BodySpin.orientation(forward, 25).rotate(east));
        same(east, BodySpin.orientation(forward, 100).rotate(east));
        // Une période négative : le même astre tourne à l'envers, à la même vitesse.
        Body backward = body().rotationPeriod(-100).build();
        same(new Vec3d(0, 0, 1), BodySpin.orientation(backward, 25).rotate(east));
        same(east, BodySpin.orientation(body().build(), 1234).rotate(east));
        // Une date énorme garde sa précision.
        same(new Vec3d(0, 0, -1), BodySpin.orientation(forward, 1e12 + 25).rotate(east));
    }

    @Test
    void aTiltedAxisStaysWhereItPoints() {
        Body tilted = body().rotationPeriod(100)
                .component(AxialTilt.COMPONENT, new AxialTilt(QUARTER, 0).toJson()).build();
        // Penché d'un quart de tour autour de x : l'axe y passe sur z.
        same(new Vec3d(0, 0, 1), BodySpin.axis(tilted));
        same(new Vec3d(0, 0, 1), BodySpin.orientation(tilted, 37).rotate(new Vec3d(0, 1, 0)));
        same(new Vec3d(0, 1, 0), BodySpin.axis(body().build()));
        assertEquals(0, AxialTilt.parse("{}").tilt());
        assertThrows(IllegalArgumentException.class, () -> AxialTilt.parse("{\"angle\":1}"));
        assertThrows(IllegalArgumentException.class, () -> AxialTilt.parse("{\"tilt\":\"a\"}"));
    }

    @Test
    void gravityAndRotationMayBeNegativeButNotTheRest() {
        Body odd = body().gravity(-3).rotationPeriod(-40).build();
        assertEquals(-3, odd.gravity());
        assertEquals(-40, odd.rotationPeriod());
        assertThrows(IllegalArgumentException.class, () -> body().gravity(Double.NaN).build());
        assertThrows(IllegalArgumentException.class, () -> body().rotationPeriod(Double.POSITIVE_INFINITY).build());
        assertThrows(IllegalArgumentException.class, () -> body().luminosity(-1).build());
        assertThrows(IllegalArgumentException.class, () -> body().sphereOfInfluence(-1).build());
    }
}
