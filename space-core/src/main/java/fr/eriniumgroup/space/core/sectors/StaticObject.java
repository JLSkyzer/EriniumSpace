package fr.eriniumgroup.space.core.sectors;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.UUID;

/**
 * Objet immobile dans le repère d'un astre. {@code expiresAt} est une date en temps universel, {@code NaN} pour ce
 * qui n'expire jamais. {@code data} appartient au type de l'objet.
 */
public record StaticObject(UUID id, Id type, Vec3d position, double expiresAt, byte[] data) {
}
