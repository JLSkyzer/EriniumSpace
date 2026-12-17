package fr.eriniumgroup.space.core.legacy.vessels;

import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import java.util.UUID;

/**
 * Un vaisseau. Aujourd'hui une cabine fixe dans une parcelle ({@code parcel}) ; {@code at} est le dernier lieu
 * atteint et {@code voyage} le trajet en cours, ou {@code null}.
 */
public record Vessel(UUID id, UUID owner, String name, int parcel, Destination at, Voyage voyage) {

    /** Un trajet : d'où et quand on est parti, où et quand on arrive. */
    public record Voyage(Destination to, double departure, double arrival, SpacePos start, SpacePos end) {

        /** La part du trajet faite, de 0 à 1. */
        public double progress(double time) {
            if (time >= arrival) {
                return 1;
            }
            return time <= departure ? 0 : (time - departure) / (arrival - departure);
        }

        /** Accélération puis freinage en douceur entre le départ et le point de rencontre. */
        public SpacePos position(double time) {
            double p = progress(time);
            double eased = p * p * (3 - 2 * p);
            return new SpacePos(start.x() + Math.round((end.x() - start.x()) * eased),
                    start.y() + Math.round((end.y() - start.y()) * eased),
                    start.z() + Math.round((end.z() - start.z()) * eased));
        }
    }

    public boolean travelling() {
        return voyage != null;
    }
}
