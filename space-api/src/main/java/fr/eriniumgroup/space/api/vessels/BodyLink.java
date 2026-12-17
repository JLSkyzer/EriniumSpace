package fr.eriniumgroup.space.api.vessels;

import java.util.Objects;
import java.util.UUID;

/**
 * Un amarrage, vu d'un des deux véhicules.
 *
 * @param socket      la prise de ce véhicule
 * @param otherVessel l'autre véhicule
 * @param otherSocket sa prise
 */
public record BodyLink(String socket, UUID otherVessel, String otherSocket) {
    /**
     * Refuse les valeurs nulles.
     *
     * @param socket      la prise de ce véhicule
     * @param otherVessel l'autre véhicule
     * @param otherSocket sa prise
     */
    public BodyLink {
        Objects.requireNonNull(socket, "socket");
        Objects.requireNonNull(otherVessel, "otherVessel");
        Objects.requireNonNull(otherSocket, "otherSocket");
    }
}
