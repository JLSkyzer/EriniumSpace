package fr.eriniumgroup.space.core.vessels;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Un lieu où un véhicule peut se rendre ou se tenir. Le type de destination du même identifiant comprend la clé ; les
 * mods ajoutent les leurs.
 *
 * <p>La clé d'un type de mod peut changer de forme : le moteur écrit avec chaque clé qu'il sauvegarde la version de son
 * type, et la convertit par lui au chargement.
 *
 * @param type le type de destination
 * @param key  la clé du lieu pour ce type
 */
public record Destination(Id type, String key) {
    /** En orbite basse d'un astre ; la clé est son identifiant. */
    public static final Id ORBIT = new Id("eriniumspace", "orbit");
    /** Sur une surface d'un astre ; la clé est {@code astre#surface} ou {@code astre#surface@x,z}. */
    public static final Id SURFACE = new Id("eriniumspace", "surface");
    /** Auprès d'un autre véhicule, où qu'il soit ; la clé est son UUID. */
    public static final Id VESSEL = new Id("eriniumspace", "vessel");
    /** Auprès d'un objet libre ; la clé est son UUID. */
    public static final Id OBJECT = new Id("eriniumspace", "object");
    /** Auprès d'une région ancrée dans l'espace, comme une station ; la clé est son UUID. */
    public static final Id REGION = new Id("eriniumspace", "region");

    /**
     * La clé d'une destination {@link #SURFACE}, lue.
     *
     * @param body    l'astre
     * @param surface la surface
     * @param x       le x visé, vide pour le point d'arrivée de la surface
     * @param z       le z visé, présent quand x l'est
     */
    public record SurfacePoint(Id body, Id surface, OptionalInt x, OptionalInt z) {

        /**
         * Vérifie que x et z vont ensemble.
         *
         * @param body    l'astre
         * @param surface la surface
         * @param x       le x visé, vide pour le point d'arrivée de la surface
         * @param z       le z visé, présent quand x l'est
         * @throws IllegalArgumentException si un seul des deux est donné
         */
        public SurfacePoint {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(surface, "surface");
            if (x.isPresent() != z.isPresent()) {
                throw new IllegalArgumentException("a surface point needs both x and z, or neither");
            }
        }

        private String key() {
            return body + "#" + surface + (x.isPresent() ? "@" + x.getAsInt() + "," + z.getAsInt() : "");
        }

        private static SurfacePoint parse(String key) {
            int hash = key.indexOf('#');
            if (hash < 0) {
                throw malformed(key);
            }
            int at = key.indexOf('@', hash);
            Id body = Id.parse(key.substring(0, hash));
            Id surface = Id.parse(key.substring(hash + 1, at < 0 ? key.length() : at));
            if (at < 0) {
                return new SurfacePoint(body, surface, OptionalInt.empty(), OptionalInt.empty());
            }
            int comma = key.indexOf(',', at);
            if (comma < 0) {
                throw malformed(key);
            }
            return new SurfacePoint(body, surface, OptionalInt.of(Integer.parseInt(key.substring(at + 1, comma))),
                    OptionalInt.of(Integer.parseInt(key.substring(comma + 1))));
        }

        private static IllegalArgumentException malformed(String key) {
            return new IllegalArgumentException("a surface key is body#surface[@x,z]: " + key);
        }
    }

    /**
     * Vérifie la clé.
     *
     * @param type le type de destination
     * @param key  la clé du lieu pour ce type
     * @throws IllegalArgumentException si la clé est vide, mal formée pour une surface, ou n'est pas un UUID en
     *                                  minuscules pour un véhicule, un objet ou une région
     */
    public Destination {
        Objects.requireNonNull(type, "type");
        if (key.isEmpty()) {
            throw new IllegalArgumentException("a destination needs a key");
        }
        // Une seule écriture par lieu : deux destinations égales désignent le même endroit, et inversement.
        if (type.equals(SURFACE) && !SurfacePoint.parse(key).key().equals(key)) {
            throw SurfacePoint.malformed(key);
        }
        if ((type.equals(VESSEL) || type.equals(OBJECT) || type.equals(REGION))
                && !UUID.fromString(key).toString().equals(key)) {
            throw new IllegalArgumentException("not a lower case UUID: " + key);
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
     * {@return une surface d'un astre, à son point d'arrivée}
     *
     * @param body    l'astre
     * @param surface la surface
     */
    public static Destination surface(Id body, Id surface) {
        return new Destination(SURFACE,
                new SurfacePoint(body, surface, OptionalInt.empty(), OptionalInt.empty()).key());
    }

    /**
     * {@return un point d'une surface d'un astre}
     *
     * @param body    l'astre
     * @param surface la surface
     * @param x       x du bloc visé
     * @param z       z du bloc visé
     */
    public static Destination surface(Id body, Id surface, int x, int z) {
        return new Destination(SURFACE, new SurfacePoint(body, surface, OptionalInt.of(x), OptionalInt.of(z)).key());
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

    /** {@return l'astre, la surface et le point visés, vide si ce n'est pas une destination {@link #SURFACE}} */
    public Optional<SurfacePoint> asSurface() {
        return type.equals(SURFACE) ? Optional.of(SurfacePoint.parse(key)) : Optional.empty();
    }
}
