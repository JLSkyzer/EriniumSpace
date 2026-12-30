package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Mirror;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une pose à faire : un plan dans un monde. Donner où ({@link #at}), éventuellement comment (ancre, rotation, miroir,
 * rythme), puis {@link #submit}. Ne sert qu'une fois.
 */
public interface PlacementRequest {

    /**
     * {@return cette demande} Où poser : par défaut le coin minimal du plan (une fois tourné et retourné) tombe sur ce bloc ;
     * avec {@link #anchor}, c'est l'ancre qui y tombe.
     *
     * @param dimension le monde
     * @param at        le bloc
     */
    PlacementRequest at(Id dimension, BlockPos at);

    /**
     * {@return cette demande} Fait tomber l'ancre de ce nom du plan sur le bloc de {@link #at}, au lieu de son coin minimal.
     *
     * @param name le nom d'une ancre du plan
     */
    PlacementRequest anchor(String name);

    /**
     * {@return cette demande} Tourne le plan autour de l'axe vertical, dans le sens des aiguilles d'une montre vu d'en haut,
     * après le miroir. Les blocs et les entités qui ont une direction (portes, escaliers, cadres, porte-armures) tournent
     * avec lui. Zéro par défaut.
     *
     * @param quarterTurns le nombre de quarts de tour ; tout entier est accepté (4 vaut 0, −1 vaut 3)
     */
    PlacementRequest rotation(int quarterTurns);

    /**
     * {@return cette demande} Retourne le plan, avant la rotation. Aucun par défaut.
     *
     * @param mirror le retournement
     */
    PlacementRequest mirror(Mirror mirror);

    /**
     * {@return cette demande} Fait de la pose un chantier visible qui avance à ce rythme au plus, au lieu d'aller aussi vite
     * que le budget du serveur le permet. Le budget ({@code structures.nanosPerTick}, {@code structures.blocksPerTick})
     * reste le plafond.
     *
     * @param blocksPerSecond des blocs par seconde, 0 pour suivre le budget seul (par défaut)
     * @throws IllegalArgumentException si le rythme est négatif
     */
    PlacementRequest pace(int blocksPerSecond);

    /**
     * {@return cette demande} Permet de poser sur des blocs qui ne sont pas de l'air. Faux par défaut : la pose est refusée
     * ({@code OVERLAP}) si une place où le plan pose un bloc n'est pas libre (air, ou un bloc que Minecraft remplace de
     * lui-même : herbe, neige, eau, lave), et les places d'air du plan <em>ne creusent pas</em> (elles laissent le monde
     * tel qu'il est). Vrai : le plan remplace tout ce qu'il écrit, ses places d'air comprises.
     *
     * @param replace vrai pour remplacer
     */
    PlacementRequest replaceNonAir(boolean replace);

    /**
     * {@return cette demande} Qui demande : ses droits de bâtir sont jugés sur chaque région que la pose touche
     * ({@code RegionType.mayModify}, cause {@link StructureService#JOB}), un opérateur passe ; le nombre de travaux d'un
     * même demandeur est borné ({@code structures.jobsPerOwner}). Sans demandeur, c'est du code de mod ou du serveur, de
     * confiance.
     *
     * @param player le joueur, ou {@code null}
     */
    PlacementRequest actor(@Nullable ServerPlayer player);

    /**
     * {@return cette demande} Une fois tout écrit, met à jour les blocs écrits et leurs voisins, comme Minecraft après une
     * structure : formes raccordées (clôtures, escaliers), redstone, fluides qui coulent, torches sans support qui
     * disparaissent. Étalé sur plusieurs ticks. Non par défaut : ce qui est posé reste tel quel jusqu'à ce qu'un joueur y
     * touche.
     *
     * @param update vrai pour mettre à jour
     */
    PlacementRequest updateNeighbors(boolean update);

    /**
     * {@return cette demande} Fait passer chaque bloc et chaque entité par ce traitement ; voir {@link StructureProcessor}.
     *
     * @param processor le traitement
     */
    PlacementRequest processor(StructureProcessor processor);

    /**
     * {@return cette demande} N'exige pas que les chunks soient chargés à la demande : le moteur les tient et le travail les
     * attend ({@code structures.chunkWaitTicks}). Ce qui ne peut se vérifier que sur des chunks chargés (engins d'AxionEngine,
     * nombre d'entités, places libres) l'est alors par le travail, qui échoue au lieu d'être refusé. Non par défaut.
     *
     * @param load vrai pour les charger
     */
    PlacementRequest loadChunks(boolean load);

    /**
     * {@return le travail} Tout ce qui peut être refusé l'est <em>ici</em>, avant que rien ne soit écrit, verrouillé ni tenu :
     * la pose s'étale ensuite sur plusieurs ticks, journalisée. Un échec en route, une annulation, ou un arrêt brutal
     * remettent le monde dans l'état d'avant.
     *
     * @throws IllegalStateException                           si la place manque, si la demande a déjà servi, ou hors du fil du
     *                                                         serveur
     * @throws IllegalArgumentException                        si l'ancre n'existe pas dans le plan
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code UNREACHABLE} si le plan n'existe pas, si le monde n'est
     *                                                         pas chargé, si la pose sort du monde ou touche un chunk non
     *                                                         chargé ; {@code UNREADABLE} si le fichier du plan est abîmé ;
     *                                                         {@code TOO_LARGE} si la pose dépasse
     *                                                         {@code structures.maxVolume} ou la hauteur du monde ;
     *                                                         {@code NOT_ALLOWED} si le demandeur n'a pas le droit ;
     *                                                         {@code IN_USE} si un engin d'AxionEngine est dans la zone ;
     *                                                         {@code OVERLAP} si un autre travail occupe la zone, ou si une
     *                                                         place n'est pas libre (sans {@link #replaceNonAir}) ;
     *                                                         {@code LIMIT_REACHED} si trop de travaux sont en cours, si les
     *                                                         chunks ne peuvent plus être tenus, ou si le disque n'a pas la
     *                                                         place du journal ; {@code CANCELLED} si un écouteur de
     *                                                         {@link StructureStartEvent} l'a annulée
     */
    StructureJob<StructureResult> submit();
}
