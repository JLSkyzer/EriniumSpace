package fr.eriniumgroup.space.api.dimensions;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;

/**
 * Le jour et le temps propres à chaque monde, ce que le moteur sait des mondes, et leur vie en cours de partie : créer,
 * décharger, recharger, retirer. Fil du serveur. Le moteur change l'heure et la météo d'un monde à chaque tick d'après sa
 * loi ({@code dimensions.clockTicks}, {@code dimensions.weatherTicks}) ; les mondes que le moteur ne connaît pas gardent
 * ceux de Minecraft.
 *
 * <p>L'Overworld garde l'heure et la météo du jeu tant qu'on ne lui donne pas de loi. Avec une loi, <b>tous les mondes
 * sans loi la suivent</b>, comme ils suivent sinon son heure et sa météo ; le moteur y écrit le jour après chacun de ses
 * ticks, si bien qu'un {@code /time set} ou une nuit dormie sont repris.
 *
 * <h2>Créer, décharger, recharger, retirer</h2>
 *
 * <p>Ces quatre appels rendent un {@link CompletableFuture} qui s'achève <b>à la fin du tick</b> (à
 * {@code ServerTickEvent}, phase de fin), jamais dans la pile de l'appelant : Minecraft parcourt la liste de ses mondes
 * pendant un tick, et la changer à cet instant la casserait. Deux demandes faites dans un même tick s'exécutent dans
 * l'ordre où elles ont été faites. <b>Un futur ne se {@code join()} jamais sur le fil du serveur</b> : il ne s'achèverait
 * qu'à la fin du tick que ce {@code join()} bloque. Un futur encore en attente à l'arrêt du serveur est annulé.
 *
 * <p><b>Où arrive une erreur.</b> Deux sortes, que le code distingue :
 * <ul>
 * <li><b>par une exception de l'appel</b>, tout de suite : ce qui est une erreur de programmation et ne dépend pas de
 * l'état du serveur, donc ne changera jamais en réessayant. {@link NullPointerException} (argument absent),
 * {@link IllegalArgumentException} (clé qui n'a pas de dossier à elle, type de dimension non déclaré, stem qui ne
 * s'écrit pas), {@link IllegalStateException} (appel hors du fil du serveur : ces quatre appels et leurs files ne sont
 * pas faits pour plusieurs fils). Rien n'est alors demandé ;</li>
 * <li><b>par le futur</b>, à la fin du tick : tout ce qui dépend de l'état du serveur à ce moment-là, un refus
 * ({@link fr.eriniumgroup.space.api.SpaceRefusedException}) ou un échec. Deux demandes d'un même tick se jugent chacune
 * sur l'état laissé par la précédente, ce qu'un appelant ne peut pas savoir d'avance.</li>
 * </ul>
 *
 * <p><b>Une clé est un dossier.</b> Un monde créé a son dossier sous {@code <monde>/dimensions/<espace de noms>/<chemin>} :
 * la clé ne peut donc avoir ni segment vide, ni {@code .} ni {@code ..}, ni segment qui finit par un point (Windows le
 * retire : {@code a.} et {@code a} seraient un même dossier), et son dossier ne peut ni contenir celui d'un autre monde ni
 * être dans le sien ({@code ns:a} et {@code ns:a/b}).
 *
 * <p>Seuls les mondes que le moteur a lui-même créés se déchargent et se retirent : un monde de data pack est inscrit
 * dans le fichier du monde de Minecraft, qui ne se relirait plus sans lui. Un monde créé garde son dossier de fichiers,
 * son type de dimension et son générateur d'une fois sur l'autre ; le moteur les réécrit à la sauvegarde.
 *
 * <p><b>Limites de Minecraft</b> (voir {@code docs/MODDING.md}) : un type de dimension, un biome ou un type de dégâts
 * nouveau ne se crée pas en cours de partie, les registres étant envoyés aux clients à la connexion ; un monde créé
 * réutilise des types déjà déclarés. Un monde créé n'entre pas dans le registre {@code LEVEL_STEM} : pour les
 * énumérer, {@link #all()}.
 */
public interface DimensionService {

    /**
     * Donne à un monde chargé, de data pack ou non, l'heure du jour d'une horloge déclarée. Sauvegardé : le monde la
     * retrouve au redémarrage. Tant que le mod de l'horloge manque, ou qu'elle lève, le monde suit l'heure de
     * Minecraft, et le réglage est conservé. Avec une horloge, dormir ne fait pas passer la nuit
     * ({@code dimensions.sleepSkipsClockedNights}).
     *
     * @param key    le monde
     * @param clock  une {@link LevelClock} déclarée, {@code null} pour revenir à l'heure de Minecraft
     * @param params ses paramètres, copiés
     * @throws IllegalArgumentException si le monde n'est pas chargé, ou si l'horloge n'est pas déclarée
     */
    void setClock(ResourceKey<Level> key, @Nullable Id clock, CompoundTag params);

    /**
     * Donne à un monde chargé le temps d'une météo déclarée, avec les mêmes règles que {@link #setClock}.
     *
     * @param key     le monde
     * @param weather une {@link LevelWeather} déclarée, {@code null} pour revenir à celle de Minecraft
     * @param params  ses paramètres, copiés
     * @throws IllegalArgumentException si le monde n'est pas chargé, si l'astre n'a pas de ciel
     *                                  (Minecraft ne fait pas de météo dans un monde sans ciel), ou si la météo n'est
     *                                  pas déclarée
     */
    void setWeather(ResourceKey<Level> key, @Nullable Id weather, CompoundTag params);

    /**
     * Donne à un monde chargé sa propre bordure. Elle part de celle que le monde avait et se règle par l'API de Minecraft
     * ({@code WorldBorder}) : taille, centre, rétrécissement, dégâts, avertissements. Le moteur la sauvegarde et l'envoie aux
     * joueurs de ce monde. Rappelé, il rend la même. Pas l'Overworld, dont la bordure se règle déjà par Minecraft.
     *
     * @param key le monde
     * @return sa bordure à lui
     * @throws IllegalArgumentException si le monde n'est pas chargé, ou si c'est l'Overworld
     */
    WorldBorder ownBorder(ResourceKey<Level> key);

    /**
     * Rend à un monde la bordure de l'Overworld, et oublie la sienne. Sans effet s'il n'en avait pas.
     *
     * @param key le monde
     * @throws IllegalArgumentException si le monde n'est pas chargé, ou si c'est l'Overworld
     */
    void shareBorder(ResourceKey<Level> key);

    /**
     * Donne à un monde chargé sa propre valeur d'une règle de jeu, sauvegardée ; les autres règles restent celles de
     * l'Overworld. Lue partout où Minecraft ou un mod lit {@code level.getGameRules()}. Les règles que le client connaît
     * ({@code reducedDebugInfo}, {@code doImmediateRespawn}, {@code doLimitedCrafting}) restent, côté client, celles du
     * serveur.
     *
     * @param key   le monde
     * @param rule  la règle
     * @param value sa valeur, comme à {@code /gamerule} ; {@code null} pour revenir à celle de l'Overworld
     * @throws IllegalArgumentException si le monde n'est pas chargé, si c'est l'Overworld, ou si la valeur ne convient pas
     *                                  à la règle
     */
    void setGameRule(ResourceKey<Level> key, GameRules.Key<?> rule, @Nullable String value);

    /**
     * Donne à un monde chargé sa propre difficulté, sauvegardée : les monstres qui y apparaissent, les dégâts, la faim la
     * suivent. Le client affiche toujours celle du serveur.
     *
     * @param key        le monde
     * @param difficulty la difficulté, {@code null} pour revenir à celle de l'Overworld
     * @throws IllegalArgumentException si le monde n'est pas chargé, ou si c'est l'Overworld
     */
    void setDifficulty(ResourceKey<Level> key, @Nullable Difficulty difficulty);

    /**
     * {@return le stem d'un monde : celui du registre {@code LEVEL_STEM} pour un monde de data pack, celui qui l'a créé pour
     * un monde créé ; vide pour une clé inconnue} Pour qui énumère les stems et ne trouve pas les mondes créés.
     *
     * @param key sa clé
     */
    Optional<LevelStem> stem(ResourceKey<Level> key);

    /**
     * {@return ce que le moteur sait de ce monde ; vide s'il n'est ni chargé ni connu}
     *
     * @param key sa clé
     */
    Optional<DimensionInfo> info(ResourceKey<Level> key);

    /** {@return tous les mondes chargés et tous ceux que le moteur connaît, par clé} */
    List<DimensionInfo> all();

    /**
     * Crée un monde en cours de partie, ou rouvre celui que le moteur a déjà créé sous cette clé avec ce stem et cette
     * graine. Le moteur, dans l'ordre : publie {@link fr.eriniumgroup.space.api.event.DimensionCreateEvent}, écrit sur
     * le disque que le monde se crée, construit et ajoute le monde, puis l'écrit chargé. Au redémarrage, un monde dont
     * la création a été interrompue est achevé, et un monde chargé est rouvert.
     *
     * <p>Le futur rend le monde, ou échoue avec :
     * <ul>
     * <li>{@code CANCELLED} : un écouteur a annulé l'événement, ou a levé ;</li>
     * <li>{@code IN_USE} : la clé est celle d'un monde de data pack, ou d'un monde créé avec un autre stem ou une autre
     * graine ; ou le monde est en cours de retrait ; ou son dossier est imbriqué avec celui d'un autre monde
     * ({@code ns:a} et {@code ns:a/b}) ou contient des fichiers que le moteur ne connaît pas ;</li>
     * <li>{@code LIMIT_REACHED} : {@code dimensions.maxCreated} ou {@code dimensions.maxLoaded} est atteint ;</li>
     * <li>une {@link IllegalStateException} si Minecraft refuse de construire le monde (le journal dit pourquoi) ; rien
     * n'est alors gardé et la clé reste libre.</li>
     * </ul>
     *
     * <p>Le moteur ne laisse rien derrière une création qui échoue : si Minecraft ou un écouteur de
     * {@code LevelEvent.Load} lève pendant l'ouverture, le monde est refermé, retiré de la liste des mondes, et sa clé
     * reste libre.
     *
     * <p>La graine se lit dans {@code ServerLevel.getSeed()}, que le terrain, les structures et les clients utilisent :
     * elle est propre à ce monde. Le monde reçoit un point d'apparition propre, {@code (0, niveau de la mer + 1, 0)}.
     *
     * <p>Le monde reçoit aussi les réglages de réapparition de créatures du serveur ({@code spawn-monsters},
     * {@code spawn-animals}, difficulté paisible), comme ceux du démarrage.
     *
     * @param key  la clé du monde, qui ne change plus
     * @param stem son type de dimension (déjà déclaré) et son générateur ; copié, il est écrit avec le codec de Minecraft
     * @param seed sa graine
     * @return un futur qui s'achève à la fin du tick
     * @throws NullPointerException     si un argument est absent
     * @throws IllegalArgumentException si la clé n'a pas de dossier à elle, si le type de dimension du stem n'est pas
     *                                  déclaré, ou si le stem ne s'écrit pas
     * @throws IllegalStateException    hors du fil du serveur
     */
    CompletableFuture<ServerLevel> create(ResourceKey<Level> key, LevelStem stem, long seed);

    /**
     * Recharge un monde créé qui a été déchargé (ou que le moteur n'a pas pu rouvrir au démarrage). Un monde déjà chargé
     * est rendu tel quel, un monde de data pack chargé aussi.
     *
     * <p>Le futur rend vide pour une clé inconnue ou retirée, échoue avec {@code LIMIT_REACHED} si
     * {@code dimensions.maxLoaded} est atteint.
     *
     * @param key sa clé
     * @return un futur qui s'achève à la fin du tick
     * @throws NullPointerException  si la clé est absente
     * @throws IllegalStateException hors du fil du serveur
     */
    CompletableFuture<Optional<ServerLevel>> load(ResourceKey<Level> key);

    /**
     * Change la graine d'un monde chargé. Elle vaut pour sa prochaine construction : au rechargement d'un monde créé
     * ({@link #unload} puis {@link #load}), au redémarrage pour un monde de data pack.
     *
     * @param key             sa clé
     * @param seed            la graine
     * @param evenWithTerrain vrai pour la changer même si le monde a déjà du terrain : les chunks à venir ne
     *                        raccorderont pas avec ceux qui existent, à vous de le vouloir
     * @throws IllegalArgumentException si le monde n'est pas chargé, ou est l'Overworld, dont la graine est celle de la
     *                                  partie (Minecraft la fixe à la création du monde)
     * @throws IllegalStateException    s'il a du terrain et que {@code evenWithTerrain} est faux, ou hors du fil du
     *                                  serveur
     */
    void setSeed(ResourceKey<Level> key, long seed, boolean evenWithTerrain);

    /**
     * Change le stem (type de dimension et générateur) d'un monde créé et déchargé, sans toucher à ses fichiers :
     * {@link #load} le rouvre avec le nouveau, ses blocs, ses entités, ses régions et ses véhicules à leur place. Un
     * générateur différent ne raccorde pas avec le terrain déjà fait.
     *
     * @param key                sa clé
     * @param stem               le nouveau stem, aux mêmes conditions qu'à {@link #create}
     * @param evenIfBlocksAreLost vrai pour accepter un type qui couvre moins de hauteur que l'ancien : ce qui est en
     *                            dehors est perdu au prochain enregistrement du chunk
     * @throws IllegalArgumentException si le monde n'est pas un monde créé et déchargé, ou si le stem ne peut pas
     *                                  s'écrire
     * @throws IllegalStateException    si le nouveau type couvre moins de hauteur et que {@code evenIfBlocksAreLost} est
     *                                  faux, ou hors du fil du serveur
     */
    void setStem(ResourceKey<Level> key, LevelStem stem, boolean evenIfBlocksAreLost);

    /**
     * Comme {@link #setSeed(ResourceKey, long, boolean)}, refusé si le monde a déjà du terrain.
     *
     * @param key  sa clé
     * @param seed la graine
     */
    default void setSeed(ResourceKey<Level> key, long seed) {
        setSeed(key, seed, false);
    }

    /**
     * Décharge un monde créé : le sauvegarde, dit {@code LevelEvent.Unload} (AxionEngine l'écoute), le ferme, et l'écrit
     * déchargé. Ses fichiers restent, {@link #load} le rouvre : blocs, entités et état propre (heure, point
     * d'apparition) sont rendus tels quels. Ses régions et ses véhicules posés restent à leur place, le monde étant
     * absent.
     *
     * <p>Le futur rend {@code false}, et le monde reste ouvert, s'il ne peut pas se décharger : un joueur y est, un
     * engin d'AxionEngine y est (ou AxionEngine ne sait pas dire s'il y en a : dans le doute, le monde reste), un passage
     * ({@code TransitService}) part du monde ou y arrive, une parcelle rendue y est en train d'être vidée, une entité s'y
     * trouve là où celles du disque ne se lisent pas (Minecraft n'écrit jamais ce morceau et l'attendrait sans fin ; le journal
     * la nomme ; celles d'une parcelle rendue sont d'abord retirées, et ce qu'elles laissent aussi, dix fois de suite au plus :
     * redemander continue là où on s'est arrêté), la clé est inconnue ou celle d'un monde de data pack
     * (jamais déchargé). Il rend {@code true} si le monde est déchargé après l'appel, y compris s'il l'était déjà. Si un
     * écouteur de {@code LevelEvent.Unload} lève, le monde est déchargé quand même, et le futur échoue avec son erreur.
     *
     * <p><b>Mémoire.</b> Décharger un monde l'ôte de la liste des mondes de Minecraft, et le moteur retire tout ce qu'il y
     * avait ajouté. Avec AxionEngine du 25/12 ou plus récent, le monde est libéré par le ramasse-miettes dans la seconde
     * qui suit, engin dedans ou non (mesuré : de 89 ms à 978 ms ; demande D8 de {@code docs/BESOINS-AXIONENGINE.md},
     * livrée). Les instantanés d'AxionEngine d'avant gardaient, dans un registre de leurs engins, un monde où un engin avait
     * volé : avec eux, un mod qui crée et décharge beaucoup de mondes peuplés d'engins devait compter avec ce coût en mémoire
     * ({@code dimensions.maxLoaded} ne borne que les mondes <i>chargés</i>).
     *
     * @param key sa clé
     * @return un futur qui s'achève à la fin du tick
     * @throws NullPointerException  si la clé est absente
     * @throws IllegalStateException hors du fil du serveur
     */
    CompletableFuture<Boolean> unload(ResourceKey<Level> key);

    /**
     * Retire un monde créé : dit {@link fr.eriniumgroup.space.api.event.DimensionRemoveEvent}, écrit sur le disque que le
     * monde se retire, le décharge, <b>met son dossier de côté</b> sous {@code <monde>/eriniumspace/removed/} (jamais
     * effacé : un opérateur peut le reprendre), et écrit le monde retiré. La clé peut resservir.
     *
     * <p>Le futur rend {@code true} si le monde est retiré, {@code false} si la clé est inconnue, déjà retirée ou celle
     * d'un monde de data pack, et échoue avec {@code IN_USE} tant qu'une région, un véhicule, un joueur, un engin
     * d'AxionEngine (ou AxionEngine qui ne sait pas dire s'il y en a), un passage en cours, une parcelle en train d'être
     * vidée, une zone créée en jeu ou un volume pressurisé y est (rien n'est alors changé ; les zones des data packs ne
     * comptent pas), ou avec {@code CANCELLED} si un écouteur annule. Un retrait repris après un
     * échec (sauvegarde, déplacement du dossier) refait ces vérifications : le monde est resté ouvert entre-temps. Une
     * entité que Minecraft ne sait pas écrire ({@link #unload}) n'empêche rien : elle manque au dossier, et le journal le dit.
     * Sauf si un mod en fait revenir une chaque fois qu'on en sort une, dix fois de suite : le futur échoue alors avec une
     * {@link IllegalStateException}, le monde reste ouvert, et le retrait continue de là à la prochaine demande ou au démarrage.
     * Si un écouteur de {@code LevelEvent.Unload} lève, le monde est retiré quand même, et le futur échoue avec son erreur.
     *
     * @param key sa clé
     * @return un futur qui s'achève à la fin du tick
     * @throws NullPointerException  si la clé est absente
     * @throws IllegalStateException hors du fil du serveur
     */
    CompletableFuture<Boolean> remove(ResourceKey<Level> key);
}
