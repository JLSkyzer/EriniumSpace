package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import java.util.Objects;

/**
 * La protection d'une région vient de décider d'une action ; ce dernier mot peut la renverser. Pas publié pour un
 * opérateur, qui passe toujours.
 */
public class RegionProtectionEvent extends RegionEvent {

    private final Access access;
    private boolean allowed;

    /**
     * Construit par le moteur.
     *
     * @param region  la région, la plus intérieure à cet endroit
     * @param access  ce qui est tenté
     * @param allowed la réponse du type de région
     */
    public RegionProtectionEvent(Region region, Access access, boolean allowed) {
        super(region);
        this.access = Objects.requireNonNull(access, "access");
        this.allowed = allowed;
    }

    /** {@return ce qui est tenté} */
    public Access access() {
        return access;
    }

    /** {@return si l'action aura lieu} */
    public boolean allowed() {
        return allowed;
    }

    /**
     * Change la réponse.
     *
     * @param value vrai pour laisser faire
     */
    public void setAllowed(boolean value) {
        allowed = value;
    }
}
