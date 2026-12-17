package fr.eriniumgroup.space.api.vessels;

import java.util.List;
import java.util.Objects;

/** Les réserves d'énergie d'un corps, lues à un moment donné. */
public interface EnergyReading {

    /** {@return ses réserves} */
    List<Store> stores();

    /** Une réserve. Des informations pourront s'y ajouter, toujours avec une valeur par défaut. */
    interface Store {

        /** {@return son nom dans le corps, {@code "fuel"} ou {@code "battery"} par exemple} */
        String name();

        /** {@return ce qu'elle contient ({@code "axion:diesel"} par exemple), vide s'il n'est pas dit} */
        default String carrier() {
            return "";
        }

        /** {@return la quantité présente, dans l'unité du corps} */
        double amount();

        /** {@return la quantité qu'elle peut tenir} */
        double capacity();

        /**
         * {@return une réserve, pour un corps fourni par un mod}
         *
         * @param name     son nom dans le corps
         * @param carrier  ce qu'elle contient, vide s'il n'est pas dit
         * @param amount   la quantité présente
         * @param capacity la quantité qu'elle peut tenir
         */
        static Store of(String name, String carrier, double amount, double capacity) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(carrier, "carrier");
            record Plain(String name, String carrier, double amount, double capacity) implements Store {
            }
            return new Plain(name, carrier, amount, capacity);
        }
    }
}
