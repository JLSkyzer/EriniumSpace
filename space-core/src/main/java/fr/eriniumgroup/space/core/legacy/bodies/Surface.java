package fr.eriniumgroup.space.core.legacy.bodies;

import fr.eriniumgroup.space.core.Id;

/** Surface posable : la dimension qui la porte et le point d'atterrissage. */
public record Surface(Id dimension, int landingX, int landingY, int landingZ) {
}
