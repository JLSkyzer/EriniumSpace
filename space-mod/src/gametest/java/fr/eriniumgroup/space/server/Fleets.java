package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.motion.MotionType;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * La flotte telle qu'elle est gardée, pour ce qu'aucune demande de mod ne donne : mille épaves d'un coup, l'engin d'un monde
 * ou d'un mod qui n'est plus.
 */
public final class Fleets {
    private Fleets() {
    }

    /** {@return ce qui est gardé à cet instant} Ce qu'on y change, le serveur ne le sait qu'une fois la flotte relue. */
    public static Fleet kept() {
        return new Fleet(SpaceServer.get().simulation().store(), new Fleet.SaveRules() {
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
    }

    /**
     * Plus aucun engin laissé n'a de case dans la zone de vol des essais : un essai qui retire ses épaves ne fait pas arriver
     * ailleurs les véhicules des suivants.
     */
    public static void zoneEmptied() {
        SpaceServer.get().vessels().worldRemoved(new Id(EriniumSpace.ID, "test_zone"));
    }

    /** Change la fiche de ce véhicule, puis relit la flotte comme un redémarrage. */
    public static void rewrite(UUID id, UnaryOperator<FleetVessel> change) {
        Fleet fleet = kept();
        fleet.update(change.apply(fleet.get(id).orElseThrow()));
        SpaceServer.get().restartVessels();
    }
}
