package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.UUID;

/**
 * Désigne une chose qui a une pose : astre, système, véhicule, objet, région.
 *
 * @param kind le genre de chose
 * @param key  sa clé dans ce genre
 */
public record Ref(Id kind, String key) {
    /** Un astre ; la clé est son identifiant. */
    public static final Id BODY = new Id("eriniumspace", "body");
    /** L'origine d'un système ; la clé est son identifiant. */
    public static final Id SYSTEM = new Id("eriniumspace", "system");
    /** Un véhicule ; la clé est son UUID. */
    public static final Id VESSEL = new Id("eriniumspace", "vessel");
    /** Un objet libre ; la clé est son UUID. */
    public static final Id OBJECT = new Id("eriniumspace", "object");
    /** Une région ; la clé est son UUID. */
    public static final Id REGION = new Id("eriniumspace", "region");

    /**
     * Vérifie que la clé existe.
     *
     * @param kind le genre de chose
     * @param key  sa clé dans ce genre
     * @throws IllegalArgumentException si la clé est vide
     */
    public Ref {
        Objects.requireNonNull(kind, "kind");
        if (key.isEmpty()) {
            throw new IllegalArgumentException("a reference needs a key");
        }
    }

    /**
     * {@return la référence d'un astre}
     *
     * @param id l'astre
     */
    public static Ref body(Id id) {
        return new Ref(BODY, id.toString());
    }

    /**
     * {@return la référence de l'origine d'un système}
     *
     * @param id le système
     */
    public static Ref system(Id id) {
        return new Ref(SYSTEM, id.toString());
    }

    /**
     * {@return la référence d'un véhicule}
     *
     * @param id le véhicule
     */
    public static Ref vessel(UUID id) {
        return new Ref(VESSEL, id.toString());
    }

    /**
     * {@return la référence d'un objet libre}
     *
     * @param id l'objet
     */
    public static Ref object(UUID id) {
        return new Ref(OBJECT, id.toString());
    }

    /**
     * {@return la référence d'une région}
     *
     * @param id la région
     */
    public static Ref region(UUID id) {
        return new Ref(REGION, id.toString());
    }
}
