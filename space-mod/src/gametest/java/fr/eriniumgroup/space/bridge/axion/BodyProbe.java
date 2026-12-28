package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.api.vessels.PilotableBody;

/**
 * Le corps que le moteur fait d'une assembly, pour les essais qui l'essaient hors d'une zone de vol : ses déplacements
 * sont ceux du recentrage. Jamais livré.
 */
public final class BodyProbe {
    private BodyProbe() {
    }

    public static PilotableBody of(Assembly assembly) {
        return new AxionBody(assembly, () -> null, pose -> {
        });
    }
}
