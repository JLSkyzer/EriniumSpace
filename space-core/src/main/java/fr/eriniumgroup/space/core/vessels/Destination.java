package fr.eriniumgroup.space.core.vessels;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.UUID;

/**
 * Un lieu où un véhicule peut se rendre ou se tenir. Le type de destination du même identifiant comprend la clé ; les
 * mods ajoutent les leurs.
 *
 * @param type le type de destination
 * @param key  la clé du lieu pour ce type
 */
public record Destination(Id type, String key) {
    /** En orbite basse d'un astre ; la clé est son identifiant. */
    public static final Id ORBIT = new Id("eriniumspace", "orbit");
    /** Sur une surface d'un astre ; la clé est {@code astre#surface}. */
    public static final Id SURFACE = new Id("eriniumspace", "surface");
    /** Auprès d'un autre véhicule, où qu'il soit ; la clé est son UUID. */
    public static final Id VESSEL = new Id("eriniumspace", "vessel");
    /** Auprès d'un objet libre ; la clé est son UUID. */
    public static final Id OBJECT = new Id("eriniumspace", "object");
    /** Auprès d'une région ancrée dans l'espace, comme une station ; la clé est son UUID. */
    public static final Id REGION = new Id("eriniumspace", "region");

    /**
     * Vérifie que la clé existe.
     *
     * @param type le type de destination
     * @param key  la clé du lieu pour ce type
     * @throws IllegalArgumentException si la clé est vide
     */
    public Destination {
        Objects.requireNonNull(type, "type");
        if (key.isEmpty()) {
            throw new IllegalArgumentException("a destination needs a key");
        }
    }

    /**
     * {@return l'orbite basse d'un astre}
     *
     * @param body l'astre
     */
    public static Destination orbit(Id body) {
        return new Destination(ORBIT, body.toString());
    }

    /**
     * {@return une surface d'un astre}
     *
     * @param body    l'astre
     * @param surface la surface
     */
    public static Destination surface(Id body, Id surface) {
        return new Destination(SURFACE, body + "#" + surface);
    }

    /**
     * {@return les abords d'un véhicule}
     *
     * @param id le véhicule
     */
    public static Destination vessel(UUID id) {
        return new Destination(VESSEL, id.toString());
    }

    /**
     * {@return les abords d'un objet libre}
     *
     * @param id l'objet
     */
    public static Destination object(UUID id) {
        return new Destination(OBJECT, id.toString());
    }

    /**
     * {@return les abords d'une région}
     *
     * @param id la région
     */
    public static Destination region(UUID id) {
        return new Destination(REGION, id.toString());
    }
}
