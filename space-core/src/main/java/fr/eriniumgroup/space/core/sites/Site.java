package fr.eriniumgroup.space.core.sites;

import fr.eriniumgroup.space.core.bodies.Anchor;

/**
 * Un lieu devenu réel parce qu'on y est allé : astéroïde visité, épave. Il a une parcelle de la dimension spatiale
 * et expire tant que personne n'y a rien changé.
 *
 * @param expiresAt date d'univers ; infinie dès qu'un joueur a miné, construit ou nommé quelque chose
 */
public record Site(String key, String name, Anchor anchor, int parcel, double createdAt, double expiresAt) {

    public boolean permanent() {
        return expiresAt == Double.POSITIVE_INFINITY;
    }
}
