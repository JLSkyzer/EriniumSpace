package fr.eriniumgroup.space.api.vessels;

import java.util.List;
import java.util.Objects;

/** Les réserves d'énergie d'un corps, lues à un moment donné. */
public interface EnergyReading {

    /** {@return ses réserves} */
    List<Store> stores();

    /**
     * Une réserve.
     *
     * @param name     son nom dans le corps, {@code "fuel"} ou {@code "battery"} par exemple
     * @param carrier  ce qu'elle contient, vide s'il n'est pas dit
     * @param amount   la quantité présente, dans l'unité du corps
     * @param capacity la quantité qu'elle peut tenir
     */
    record Store(String name, String carrier, double amount, double capacity) {
        /**
         * Refuse les valeurs nulles.
         *
         * @param name     son nom dans le corps
         * @param carrier  ce qu'elle contient
         * @param amount   la quantité présente
         * @param capacity la quantité qu'elle peut tenir
         */
        public Store {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(carrier, "carrier");
        }
    }
}
