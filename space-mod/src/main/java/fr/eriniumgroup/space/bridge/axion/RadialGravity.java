package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import net.minecraft.world.phys.Vec3;

/**
 * La pesanteur d'un astre sur un engin en vol : une force poussée à chaque tick vers son centre, AxionEngine n'ayant pas
 * de champ radial. Un monde de vol est à l'échelle des distances, qui ne change ni les vitesses ni les forces : la
 * pesanteur vraie fait le chemin vrai dans l'univers.
 */
@Temporary(until = "AxionEngine CAP-66 : gravité centrée sur un astre",
        reason = "applyForce vers l'astre à chaque tick, faute de champ radial")
final class RadialGravity {
    private RadialGravity() {
    }

    /**
     * Donne à cet engin, pour ce tick, une accélération dans le repère du monde.
     *
     * @return faux si elle n'est pas donnée : engin parti, immobilisé ou sans masse connue
     */
    static boolean pull(Assembly assembly, Vec3d acceleration) {
        if (!assembly.isValid() || assembly.isFrozen()) {
            return false;
        }
        return assembly.massProperties().map(properties -> {
            double mass = properties.mass();
            assembly.applyForce(new Vec3(acceleration.x() * mass, acceleration.y() * mass, acceleration.z() * mass),
                    null);
            return true;
        }).orElse(false);
    }
}
