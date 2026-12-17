package fr.eriniumgroup.space.core;

import java.util.Objects;
import java.util.UUID;

/**
 * À qui appartient quelque chose : un joueur, une équipe, ou tout groupe qu'un mod définit. Le fournisseur dit qui en
 * est membre et ce que chacun peut.
 *
 * @param provider le fournisseur de propriété qui comprend la clé
 * @param key      la clé du propriétaire chez ce fournisseur
 */
public record Owner(Id provider, String key) {
    /** Le fournisseur intégré des joueurs : la clé est leur UUID. */
    public static final Id PLAYER = new Id("eriniumspace", "player");
    /** Le fournisseur intégré des équipes de Minecraft : la clé est le nom de l'équipe. */
    public static final Id TEAM = new Id("eriniumspace", "team");

    /**
     * Vérifie que la clé existe.
     *
     * @param provider le fournisseur de propriété qui comprend la clé
     * @param key      la clé du propriétaire chez ce fournisseur
     * @throws IllegalArgumentException si la clé est vide
     */
    public Owner {
        Objects.requireNonNull(provider, "provider");
        if (key.isEmpty()) {
            throw new IllegalArgumentException("an owner needs a key");
        }
    }

    /**
     * {@return le propriétaire qui est ce joueur}
     *
     * @param player l'identifiant du joueur
     */
    public static Owner player(UUID player) {
        return new Owner(PLAYER, player.toString());
    }

    /**
     * {@return le propriétaire qui est cette équipe}
     *
     * @param name le nom de l'équipe
     */
    public static Owner team(String name) {
        return new Owner(TEAM, name);
    }
}
