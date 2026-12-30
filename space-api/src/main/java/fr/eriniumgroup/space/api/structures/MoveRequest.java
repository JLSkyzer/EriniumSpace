package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Mirror;
import fr.eriniumgroup.space.core.coordinates.Box;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * Un déplacement à faire : une zone d'un monde prend la place d'une autre, la source est vidée. Donner d'où
 * ({@link #from}) et où ({@link #to}), puis {@link #submit}. Ne sert qu'une fois.
 *
 * <p>Le moteur lit la source, la pose à la cible (journalisée), <b>puis seulement</b> efface la source (journalisée) : après
 * un arrêt brutal ou un échec, le monde est comme avant le déplacement (la source, entière, et rien à la cible), jamais
 * « ni l'un ni l'autre » ni « les deux ».
 */
public interface MoveRequest {

    /**
     * {@return cette demande} Ce qu'on déplace : tout ce que ce pavé contient, blocs, données de blocs et entités (jamais les
     * joueurs).
     *
     * @param dimension le monde de la source
     * @param source    le pavé, bornes comprises
     */
    MoveRequest from(Id dimension, Box source);

    /**
     * {@return cette demande} Où va le pavé : son coin minimal (une fois tourné et retourné) tombe sur ce bloc.
     *
     * @param dimension le monde de la cible
     * @param at        le bloc
     */
    MoveRequest to(Id dimension, BlockPos at);

    /**
     * {@return cette demande} Tourne ce qu'on déplace ; voir {@link PlacementRequest#rotation}.
     *
     * @param quarterTurns le nombre de quarts de tour
     */
    MoveRequest rotation(int quarterTurns);

    /**
     * {@return cette demande} Retourne ce qu'on déplace, avant la rotation.
     *
     * @param mirror le retournement
     */
    MoveRequest mirror(Mirror mirror);

    /**
     * {@return cette demande} Fait du déplacement un chantier qui avance à ce rythme au plus ; voir
     * {@link PlacementRequest#pace}. Le rythme vaut pour chacune des deux phases (poser, puis effacer).
     *
     * @param blocksPerSecond des blocs par seconde, 0 pour suivre le budget seul
     */
    MoveRequest pace(int blocksPerSecond);

    /**
     * {@return cette demande} Permet de poser sur des blocs qui ne sont pas de l'air ; voir
     * {@link PlacementRequest#replaceNonAir}.
     *
     * @param replace vrai pour remplacer
     */
    MoveRequest replaceNonAir(boolean replace);

    /**
     * {@return cette demande} Qui demande : ses droits de bâtir sont jugés sur les régions que touchent la source <em>et</em>
     * la cible ; voir {@link PlacementRequest#actor}.
     *
     * @param player le joueur, ou {@code null}
     */
    MoveRequest actor(@Nullable ServerPlayer player);

    /**
     * {@return cette demande} Une fois tout écrit, met à jour les blocs écrits et leurs voisins, comme Minecraft après une
     * structure : formes raccordées (clôtures, escaliers), redstone, fluides qui coulent, torches sans support qui
     * disparaissent. Étalé sur plusieurs ticks. Non par défaut : ce qui est posé reste tel quel jusqu'à ce qu'un joueur y
     * touche.
     *
     * @param update vrai pour mettre à jour
     */
    MoveRequest updateNeighbors(boolean update);

    /**
     * {@return cette demande} Fait passer chaque bloc et chaque entité par ce traitement ; voir {@link StructureProcessor}.
     *
     * @param processor le traitement
     */
    MoveRequest processor(StructureProcessor processor);

    /**
     * {@return cette demande} N'exige pas que les chunks soient chargés à la demande : le moteur les tient et le travail les
     * attend ({@code structures.chunkWaitTicks}). Ce qui ne peut se vérifier que sur des chunks chargés (engins d'AxionEngine,
     * nombre d'entités, places libres) l'est alors par le travail, qui échoue au lieu d'être refusé. Non par défaut.
     *
     * @param load vrai pour les charger
     */
    MoveRequest loadChunks(boolean load);

    /**
     * {@return le travail} Tout ce qui peut être refusé l'est <em>ici</em>, avant que rien ne soit écrit ni verrouillé. Les
     * raisons sont celles de {@link PlacementRequest#submit}, plus {@code OVERLAP} si la source et la cible se recouvrent
     * dans le même monde (un déplacement ne se fait pas sur lui-même), et {@code IN_USE} si un engin d'AxionEngine est dans la
     * source ou la cible : il n'est jamais déplacé à moitié.
     *
     * @throws IllegalStateException    si la source ou la cible manque, si la demande a déjà servi, ou hors du fil du serveur
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException voir ci-dessus
     */
    StructureJob<StructureResult> submit();
}
