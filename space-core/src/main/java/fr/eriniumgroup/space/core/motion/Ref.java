package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.UUID;

/**
 * Désigne une chose qui a une pose : astre, système, véhicule, objet, région, zone ; ou un monde de Minecraft, pour les
 * zones.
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
    /** Une zone ; la clé est son UUID. Celle d'un monde n'a pas de place dans l'univers. */
    public static final Id ZONE = new Id("eriniumspace", "zone");
    /**
     * Un monde de Minecraft, pour les zones : la clé est l'identifiant de sa dimension et les décalages sont des blocs.
     * Ce monde n'a pas de place dans l'univers : rien d'autre qu'une zone ne s'y ancre.
     */
    public static final Id LEVEL = new Id("eriniumspace", "level");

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

    /**
     * {@return la référence d'une zone}
     *
     * @param id la zone
     */
    public static Ref zone(UUID id) {
        return new Ref(ZONE, id.toString());
    }

    /**
     * {@return la référence d'un monde, pour les zones}
     *
     * @param dimension sa dimension
     */
    public static Ref level(Id dimension) {
        return new Ref(LEVEL, dimension.toString());
    }
}
