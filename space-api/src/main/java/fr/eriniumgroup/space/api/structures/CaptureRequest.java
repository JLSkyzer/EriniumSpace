package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une capture à faire. Donner la zone ({@link #box} ou {@link #region}), puis {@link #submit}. Ne sert qu'une fois.
 */
public interface CaptureRequest {

    /**
     * {@return cette demande} La zone est ce pavé de blocs, bornes comprises.
     *
     * @param box le pavé, dans le monde de la demande
     */
    CaptureRequest box(Box box);

    /**
     * {@return cette demande} La zone est celle d'une région : le plus petit pavé qui contient ses boîtes, avec pour
     * masque les boîtes elles-mêmes. Les places du pavé qui ne sont dans aucune boîte restent <em>vides</em> dans le plan
     * (la pose n'y touchera pas, ce qui n'est pas de l'air).
     *
     * @param region la région, qui doit être dans le monde de la demande
     */
    CaptureRequest region(UUID region);

    /**
     * {@return cette demande} Avec ou sans les entités de la zone (cadres, porte-armures, objets au sol, créatures).
     * Jamais les joueurs, jamais un engin d'AxionEngine. Avec par défaut.
     *
     * @param entities vrai pour les prendre
     */
    CaptureRequest withEntities(boolean entities);

    /**
     * {@return cette demande} Nomme un bloc de la zone, pour que la pose puisse s'y accrocher.
     *
     * @param name le nom du repère
     * @param at   le bloc, dans la zone
     */
    CaptureRequest anchor(String name, BlockPos at);

    /**
     * {@return cette demande} Ajoute ce que l'auteur dit du plan (nom, auteur…).
     *
     * @param key   la clé
     * @param value la valeur
     */
    CaptureRequest meta(String key, String value);

    /**
     * {@return cette demande} Permet de remplacer un plan du même nom. Refusé par défaut ({@code IN_USE}).
     *
     * @param overwrite vrai pour remplacer
     */
    CaptureRequest overwrite(boolean overwrite);

    /**
     * {@return cette demande} Qui demande : ses droits sont jugés sur chaque région que la zone touche
     * ({@code RegionType.mayCapture}), un opérateur passe. Sans demandeur, c'est du code de mod ou du serveur, de confiance.
     *
     * @param player le joueur, ou {@code null}
     */
    CaptureRequest actor(@Nullable ServerPlayer player);

    /**
     * {@return cette demande} Fait passer chaque bloc et chaque entité par ce traitement ; voir {@link StructureProcessor}.
     *
     * @param processor le traitement
     */
    CaptureRequest processor(StructureProcessor processor);

    /**
     * {@return cette demande} N'exige pas que les chunks soient chargés à la demande : le moteur les tient et le travail les
     * attend ({@code structures.chunkWaitTicks}). Ce qui ne peut se vérifier que sur des chunks chargés (engins d'AxionEngine,
     * nombre d'entités, places libres) l'est alors par le travail, qui échoue au lieu d'être refusé. Non par défaut.
     *
     * @param load vrai pour les charger
     */
    CaptureRequest loadChunks(boolean load);

    /**
     * {@return le travail} Tout ce qui peut être refusé l'est <em>ici</em>, avant que rien ne soit fait ni verrouillé ; la
     * capture s'étale ensuite sur plusieurs ticks.
     *
     * @throws IllegalStateException                           si la zone manque, si la demande a déjà servi, ou hors du fil du
     *                                                         serveur
     * @throws IllegalArgumentException                        si un repère n'est pas dans la zone, ou si le nom du plan ne
     *                                                         peut pas être celui d'un fichier
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code TOO_LARGE} si la zone dépasse {@code structures.maxVolume}
     *                                                         ou a plus de {@code structures.maxEntities} entités,
     *                                                         {@code UNREACHABLE} si le monde n'est pas chargé, si la zone
     *                                                         sort du monde ou touche un chunk non chargé,
     *                                                         {@code NOT_ALLOWED} si le demandeur n'a pas le droit,
     *                                                         {@code IN_USE} si un plan porte déjà ce nom (sans
     *                                                         {@link #overwrite}) ou si un engin d'AxionEngine est dans la
     *                                                         zone (AxionEngine ne sait pas encore les copier),
     *                                                         {@code BUSY} si une autre capture est en train d'écrire ce plan,
     *                                                         {@code LIMIT_REACHED} si les chunks de la zone ne peuvent plus
     *                                                         être tenus
     */
    StructureJob<BlueprintInfo> submit();
}
