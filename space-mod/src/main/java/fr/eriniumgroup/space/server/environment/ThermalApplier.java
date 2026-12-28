package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Hazard;
import fr.eriniumgroup.space.config.ApplyMode;
import java.util.function.BiConsumer;

/** Le froid et la chaleur d'un lieu : de combien sa température sort des seuils. */
public final class ThermalApplier {
    private ThermalApplier() {
    }

    public static void expose(Reading reading, ApplyMode mode, double coldBelow, double heatAbove,
            BiConsumer<Hazard, Double> found) {
        if (!reading.applies(mode, Contribution.TEMPERATURE)) {
            return;
        }
        double kelvins = reading.environment().temperature();
        if (kelvins < coldBelow) {
            found.accept(Hazard.COLD, coldBelow - kelvins);
        } else if (kelvins > heatAbove) {
            found.accept(Hazard.HEAT, kelvins - heatAbove);
        }
    }
}
