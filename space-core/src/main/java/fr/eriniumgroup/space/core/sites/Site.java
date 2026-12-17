package fr.eriniumgroup.space.core.sites;

import fr.eriniumgroup.space.core.legacy.bodies.Anchor;

/**
 * Un lieu devenu réel parce qu'on y est allé : astéroïde visité, épave. Il a une parcelle de la dimension spatiale
 * et expire tant que personne n'y a rien changé.
 *
 * @param expiresAt date d'univers ; infinie dès qu'un joueur a miné, construit ou nommé quelque chose
 * @param pad le pas de tir une fois le lieu bâti ; {@code null} tant qu'il ne l'est pas. Un lieu bâti n'est jamais
 *            rebâti : ce qu'on y a miné reste miné
 */
public record Site(String key, String name, Anchor anchor, int parcel, double createdAt, double expiresAt, Spot pad) {

    /** Un bloc de la dimension spatiale. */
    public record Spot(int x, int y, int z) {
    }

    public boolean permanent() {
        return expiresAt == Double.POSITIVE_INFINITY;
    }
}
