package fr.eriniumgroup.space.core.legacy.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.orbits.OrbitElements;

/**
 * Un astre. {@code parent} et {@code orbit} sont nuls pour la racine seulement ; {@code atmosphere} et
 * {@code surface} sont facultatifs. Les deux couleurs peignent sa surface.
 */
public record Body(Id id, String name, BodyType type, Id parent, OrbitElements orbit, double radius,
        double surfaceGravity, double sphereOfInfluence, double rotationPeriod, Atmosphere atmosphere,
        Surface surface, int color, int secondaryColor) {

    Body withoutSurface() {
        return new Body(id, name, type, parent, orbit, radius, surfaceGravity, sphereOfInfluence, rotationPeriod,
                atmosphere, null, color, secondaryColor);
    }
}
