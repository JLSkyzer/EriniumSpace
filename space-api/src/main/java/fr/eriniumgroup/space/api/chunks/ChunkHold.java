package fr.eriniumgroup.space.api.chunks;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.UUID;

/**
 * Une prise de chunks : un rectangle de chunks d'un monde que le moteur tient chargés sans qu'aucun joueur ne soit près,
 * jusqu'à ce qu'elle soit relâchée ou qu'elle arrive à échéance. Les coordonnées sont celles des <b>chunks</b>
 * (bloc ÷ 16), bornes comprises.
 *
 * @param id        l'identifiant de la prise, aussi le propriétaire des billets de {@code ForgeChunkManager}
 * @param owner     à qui elle est : ce que le demandeur a donné (un joueur, une machine, l'identifiant d'une région pour
 *                  {@code RegionService.keepLoaded}) ; les plafonds se comptent par propriétaire
 * @param dimension le monde
 * @param minX      plus petit x de chunk compris
 * @param minZ      plus petit z de chunk compris
 * @param maxX      plus grand x de chunk compris
 * @param maxZ      plus grand z de chunk compris
 * @param ticking   vrai : Forge leur donne leurs ticks de chunk complets (ticks aléatoires, apparitions) même sans joueur
 *                  près ; faux : ils sont seulement tenus chargés, comme ceux d'un {@code /forceload}
 * @param expiresAt l'heure du <b>monde réel</b> (secondes depuis 1970) à laquelle la prise se relâche,
 *                  {@link Double#POSITIVE_INFINITY} pour jamais ; ni l'accélération de l'horloge de l'univers ni un saut
 *                  de son heure ne la changent
 * @param reason    ce que le demandeur en dit, pour qui lit {@code /space holds} (256 caractères au plus)
 */
public record ChunkHold(UUID id, UUID owner, Id dimension, int minX, int minZ, int maxX, int maxZ, boolean ticking,
        double expiresAt, String reason) {

    /** Plus longue raison acceptée, en caractères. */
    public static final int MAX_REASON = 256;

    /**
     * Vérifie les valeurs.
     *
     * @param id        l'identifiant de la prise
     * @param owner     son propriétaire
     * @param dimension le monde
     * @param minX      plus petit x de chunk compris
     * @param minZ      plus petit z de chunk compris
     * @param maxX      plus grand x de chunk compris
     * @param maxZ      plus grand z de chunk compris
     * @param ticking   vrai si les chunks reçoivent leurs ticks complets sans joueur près
     * @param expiresAt l'heure du monde réel (secondes depuis 1970) où elle se relâche
     * @param reason    ce que le demandeur en dit
     * @throws IllegalArgumentException si une borne basse dépasse la borne haute, si l'échéance n'est pas un nombre ou si
     *                                  la raison dépasse {@link #MAX_REASON} caractères
     */
    public ChunkHold {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(reason, "reason");
        if (minX > maxX || minZ > maxZ) {
            throw new IllegalArgumentException("an empty hold: a minimum is above its maximum");
        }
        if (Double.isNaN(expiresAt)) {
            throw new IllegalArgumentException("an expiry cannot be NaN");
        }
        if (reason.length() > MAX_REASON) {
            throw new IllegalArgumentException("a reason is " + MAX_REASON + " characters at most, got " + reason.length());
        }
    }

    /** {@return le nombre de chunks de la prise} */
    public long chunkCount() {
        return (long) (maxX - minX + 1) * (maxZ - minZ + 1);
    }

    /**
     * {@return vrai si ce chunk est dans la prise}
     *
     * @param chunkX x du chunk
     * @param chunkZ z du chunk
     */
    public boolean contains(int chunkX, int chunkZ) {
        return chunkX >= minX && chunkX <= maxX && chunkZ >= minZ && chunkZ <= maxZ;
    }

    /** {@return vrai si la prise a une échéance} */
    public boolean expires() {
        return expiresAt != Double.POSITIVE_INFINITY;
    }
}
