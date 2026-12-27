package fr.eriniumgroup.space.core.holds;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.UUID;

/**
 * Une prise de chunks : un rectangle de chunks d'un monde que le moteur garde chargés, à qui il est, jusqu'à quand.
 *
 * @param id         l'identifiant de la prise
 * @param owner      à qui est la prise (un joueur, une région, une machine : le demandeur choisit)
 * @param dimension  le monde
 * @param minX       plus petit x de chunk
 * @param minZ       plus petit z de chunk
 * @param maxX       plus grand x de chunk
 * @param maxZ       plus grand z de chunk
 * @param ticking    vrai si les chunks tournent (entités, blocs, machines), faux s'ils sont seulement chargés
 * @param expiresAt  l'heure de la fin, en secondes du monde réel depuis 1970 (le registre ne compare qu'à l'heure qu'on lui
 *                   donne), {@link Double#POSITIVE_INFINITY} si elle dure ; un enregistrement écrit avant le 27/12/2026
 *                   portait une heure d'univers, qui n'a plus de sens ici (le plus souvent échue à la première vérification)
 * @param reason     pourquoi, pour ceux qui lisent la liste ({@value #MAX_REASON} caractères au plus)
 */
public record HoldRecord(UUID id, UUID owner, Id dimension, int minX, int minZ, int maxX, int maxZ, boolean ticking,
        double expiresAt, String reason) {
    /** La plus grande coordonnée de chunk acceptée : Minecraft borne le monde à 30 000 000 blocs. */
    public static final int MAX_COORD = 1_875_000;
    /** La plus longue raison, en caractères. */
    public static final int MAX_REASON = 256;

    /** Refuse ce qui ne peut pas être une prise. */
    public HoldRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(reason, "reason");
        if (minX > maxX || minZ > maxZ) {
            throw new IllegalArgumentException("a hold needs min <= max: x " + minX + ".." + maxX + ", z " + minZ + ".." + maxZ);
        }
        if (Math.abs((long) minX) > MAX_COORD || Math.abs((long) maxX) > MAX_COORD || Math.abs((long) minZ) > MAX_COORD
                || Math.abs((long) maxZ) > MAX_COORD) {
            throw new IllegalArgumentException("a hold stays within " + MAX_COORD + " chunks of the centre: x " + minX + ".."
                    + maxX + ", z " + minZ + ".." + maxZ);
        }
        if (Double.isNaN(expiresAt)) {
            throw new IllegalArgumentException("the expiry is not a number");
        }
        if (reason.length() > MAX_REASON) {
            throw new IllegalArgumentException("the reason is " + reason.length() + " characters, at most " + MAX_REASON);
        }
    }

    /** {@return le nombre de chunks, sans débordement (un monde entier ne tient pas dans un int)} */
    public long chunks() {
        return (long) (maxX - minX + 1) * (maxZ - minZ + 1);
    }

    /**
     * {@return vrai si ce chunk est dans le rectangle}
     *
     * @param chunkX x de chunk
     * @param chunkZ z de chunk
     */
    public boolean contains(int chunkX, int chunkZ) {
        return chunkX >= minX && chunkX <= maxX && chunkZ >= minZ && chunkZ <= maxZ;
    }

    /** {@return vrai si la prise a une fin} */
    public boolean expires() {
        return expiresAt != Double.POSITIVE_INFINITY;
    }

    /**
     * {@return la même prise, avec cette fin}
     *
     * @param value l'heure de la fin (monde réel)
     */
    public HoldRecord withExpiry(double value) {
        return new HoldRecord(id, owner, dimension, minX, minZ, maxX, maxZ, ticking, value, reason);
    }
}
