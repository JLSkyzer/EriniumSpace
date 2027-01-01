package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Ce que les épaves coûtent au moteur, mesuré dans son paquet : il faut en écrire mille d'un coup. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class WreckInternalsGameTests {
    private static final int WRECKS = 1000;

    private WreckInternalsGameTests() {
    }

    /** Mille épaves dont l'engin est au loin, pas chargé : d'abord des engins du moteur, puis le corps d'un mod. */
    @GameTest(template = "empty", batch = "wreck_thousand", timeoutTicks = 400)
    public static void aThousandWrecksWhoseCraftIsAway(GameTestHelper helper) {
        double alone = micros();
        double axion = withWrecks(new Id(EriniumSpace.ID, "axion"));
        double mod = withWrecks(new Id(EriniumSpace.ID, "test_kept_drone"));
        EriniumSpace.LOGGER.info("[wreck] one look at the bodies: {} us alone, {} us with {} wrecks whose craft is of the engine, "
                + "{} us with as many whose body is of a mod", Math.round(alone), Math.round(axion), WRECKS, Math.round(mod));
        helper.succeed();
    }

    /** {@return ce que prend un tour des corps avec mille épaves de plus, en microsecondes} */
    private static double withWrecks(Id provider) {
        SpaceServer space = SpaceServer.get();
        Fleet fleet = new Fleet(space.simulation().store(), new Fleet.SaveRules() {
            @Override
            public int keyVersion(Id destinationType) {
                return -1;
            }

            @Override
            public String upgradeKey(Id destinationType, String key, int fromVersion) {
                return key;
            }

            @Override
            public int motionVersion(Id law) {
                return EriniumSpace.registrations().motions().type(law).map(MotionType::version).orElse(-1);
            }
        });
        List<FleetVessel> made = new ArrayList<>();
        for (int i = 0; i < WRECKS; i++) {
            FleetVessel wreck = FleetVessel.create(UUID.randomUUID(), new Id(EriniumSpace.ID, "test_kept_drone"), null,
                    Label.literal("wreck " + i), new VesselState.Free(new Anchor(Ref.system(StarSystem.DEFAULT),
                            Motion.fixed(i * 1000.0, 0, 0))), new Blob(0, new byte[0]))
                    .withBody(new Embodiment(provider, UUID.randomUUID(), new WorldPos(new Id("minecraft", "overworld"),
                            new Vec3d(100_000 + i * 64, 100, 100_000), Quat.IDENTITY), false).withWrecked(true));
            fleet.add(wreck, -1);
            made.add(wreck);
        }
        space.restartVessels();
        try {
            return micros();
        } finally {
            // Leurs engins n'existent pas : ils ne doivent rien laisser à suivre après eux.
            made.forEach(wreck -> {
                space.vessels().bodyDestroyed(wreck.id(), wreck.embodiment().key());
                space.vessels().remove(wreck.id());
            });
        }
    }

    private static double micros() {
        VesselServiceImpl vessels = SpaceServer.get().vessels();
        for (int i = 0; i < 100; i++) {
            vessels.tickBodies();
        }
        long began = System.nanoTime();
        for (int i = 0; i < 200; i++) {
            vessels.tickBodies();
        }
        return (System.nanoTime() - began) / 1000.0 / 200;
    }
}
