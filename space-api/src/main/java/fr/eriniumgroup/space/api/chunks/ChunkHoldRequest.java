package fr.eriniumgroup.space.api.chunks;

import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.UUID;

/**
 * Une prise de chunks à faire. Donner la zone ({@link #chunks} ou {@link #box}) et le propriétaire ({@link #owner}),
 * puis {@link #hold}. Ne sert qu'une fois.
 */
public interface ChunkHoldRequest {

    /**
     * {@return cette demande} La prise couvre ce rectangle de chunks, bornes comprises.
     *
     * @param minX plus petit x de chunk
     * @param minZ plus petit z de chunk
     * @param maxX plus grand x de chunk
     * @param maxZ plus grand z de chunk
     * @throws IllegalArgumentException si une borne basse dépasse la borne haute, ou si la zone sort du monde (plus de
     *                                  1 875 000 chunks du centre)
     */
    ChunkHoldRequest chunks(int minX, int minZ, int maxX, int maxZ);

    /**
     * {@return cette demande} La prise couvre les chunks que cette boîte de blocs touche (la hauteur ne compte pas).
     *
     * @param box la boîte
     * @throws IllegalArgumentException si la zone sort du monde
     */
    ChunkHoldRequest box(Box box);

    /**
     * {@return cette demande} À qui est la prise : les plafonds se comptent par propriétaire
     * ({@code chunks.maxPerOwner}), et {@link ChunkHoldService#releaseAll} les relâche ensemble.
     *
     * @param owner un joueur, une machine, ce que le demandeur choisit
     */
    ChunkHoldRequest owner(UUID owner);

    /**
     * {@return cette demande} Donner aux chunks leurs ticks de chunk complets (ticks aléatoires, apparitions) même sans
     * joueur près, et non seulement les tenir chargés comme le fait {@code /forceload} (mesuré : un chunk tenu sans ces
     * ticks a quand même ses entités actives, {@code isPositionEntityTicking} est vrai). Faux par défaut ; refusé si
     * {@code chunks.allowTicking} est faux.
     *
     * @param ticking vrai pour les ticks complets
     */
    ChunkHoldRequest ticking(boolean ticking);

    /**
     * {@return cette demande}
     *
     * @param seconds la durée de la prise, comptée de maintenant, en secondes <b>réelles</b> (celles de la machine : une
     *                horloge d'univers accélérée, ou dont on saute l'heure, ne la raccourcit pas) ; sans limite par défaut
     * @throws IllegalArgumentException si la durée n'est pas positive
     */
    ChunkHoldRequest lifetime(double seconds);

    /**
     * {@return cette demande}
     *
     * @param reason ce que le demandeur en dit, montré par {@code /space holds} ({@link ChunkHold#MAX_REASON} caractères
     *               au plus)
     * @throws IllegalArgumentException si le texte est plus long
     */
    ChunkHoldRequest reason(String reason);

    /**
     * {@return la prise faite} Elle est écrite sur le disque avant le retour ; les chunks sont demandés à Minecraft dans
     * les ticks qui suivent, {@code chunks.laidPerTick} billets à la fois (Forge charge un chunk dès qu'on le tient).
     *
     * @throws IllegalStateException                           si la zone ou le propriétaire manque, si la demande a
     *                                                         déjà servi, ou hors du fil du serveur
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code LIMIT_REACHED} si {@code chunks.maxPerOwner} ou
     *                                                         {@code chunks.maxTotal} serait dépassé, {@code NOT_ALLOWED}
     *                                                         si la prise doit tourner et que {@code chunks.allowTicking}
     *                                                         est faux, {@code UNREACHABLE} si le monde n'est pas chargé
     */
    ChunkHold hold();
}
