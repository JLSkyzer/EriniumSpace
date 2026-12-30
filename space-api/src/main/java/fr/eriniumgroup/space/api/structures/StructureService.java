package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Les constructions (lot 3, L20, L29) : des plans que l'on capture dans le monde, que l'on importe de structures de
 * Minecraft et que l'on exporte pour les outils, que l'on <b>pose</b> et que l'on <b>déplace</b>. Fil du serveur.
 *
 * <p>Un plan est un fichier {@code .bp} dans {@code <monde>/eriniumspace/blueprints/<espace>/<chemin>.bp}, écrit d'un seul
 * coup (jamais à moitié : après une coupure on a l'ancien ou le nouveau), et noté dans un registre. Le format, versionné,
 * est celui de {@code fr.eriniumgroup.space.core.blueprint.BlueprintCodec}.
 *
 * <h2>Ce que le moteur garantit</h2>
 * <ul>
 * <li><b>Capturer ne change rien au monde.</b> La capture est un travail étalé sur plusieurs ticks
 * ({@code structures.nanosPerTick} par tick) ; pendant ce temps <b>la zone est verrouillée</b> : aucun changement n'y est
 * permis, d'aucun joueur ni d'aucune machine, ni d'un opérateur (la protection des régions est consultée avec le même
 * verrou, {@code RegionService.mayChange} compris), {@code setBlock} direct d'un mod compris (réglage
 * {@code protection.guardDirectChanges}). Ce que Minecraft change seul sans événement ni mixin du moteur, et ce qu'un
 * tuyau déplace dans un conteneur, n'est pas arrêté : la capture lit alors un état qui bouge.</li>
 * <li><b>Tout est vérifié avant d'agir</b> ({@link CaptureRequest#submit}), et un échec en route ne laisse ni verrou, ni
 * fichier à moitié écrit, ni prise de chunks.</li>
 * <li><b>Rien de ce que le moteur ne sait pas copier n'est copié à moitié</b> : un engin d'AxionEngine dans la zone fait
 * refuser la capture ({@code IN_USE}, jusqu'à ce qu'AxionEngine sache les copier) ; les joueurs ne sont jamais pris ; les
 * entités qui ne se sauvegardent pas sont laissées de côté et dites dans {@link StructureJob#notes()}.</li>
 * <li><b>Un fichier hostile ne fait rien de pire qu'être refusé</b> : taille annoncée bornée avant toute allocation,
 * corps décompressé borné, somme de contrôle, version plus récente refusée.</li>
 * </ul>
 *
 * <h2>Poser et déplacer : tout ou rien à l'arrivée</h2>
 * <p>{@link #place} et {@link #move} sont des travaux étalés sur plusieurs ticks ({@code structures.nanosPerTick},
 * {@code structures.blocksPerTick}, ou le {@code pace} demandé). Il n'y a <b>pas d'isolation pendant le travail</b> (un joueur
 * peut voir la pose avancer), mais un <b>tout ou rien à la fin</b> :
 * <ul>
 * <li><b>Le journal d'abord.</b> Avant chaque tranche de blocs, ce qu'elle va écraser (états, données de blocs, entités
 * retirées, identifiants des entités qui vont naître) est écrit dans {@code <monde>/eriniumspace/jobs/<id>.undo} et
 * <b>forcé jusqu'au disque</b>, puis la tranche est écrite. Les blocs à données sont vidés sans rien lâcher au sol : leur
 * contenu vit dans le journal.</li>
 * <li><b>Fin</b> : la marque « fini » est forcée, puis le journal est supprimé. <b>Échec, annulation ({@link StructureJob#cancel}),
 * refus d'un écouteur de {@link StructureProgressEvent}</b> : le travail est défait, tranche par tranche, à partir du journal
 * (état {@code ROLLING_BACK}, puis {@code FAILED} ou {@code CANCELLED}).</li>
 * <li><b>Arrêt brutal</b> : au démarrage suivant, un journal sans la marque « fini » est défait avant tout autre usage de la
 * zone (elle est verrouillée) ; un déplacement défait sa source <b>et</b> sa cible. Après le retour arrière le monde est
 * comme avant le travail, jamais « ni la source ni la cible », jamais « les deux ». Défaire est idempotent : un second
 * arrêt pendant le retour arrière se rattrape de la même façon.</li>
 * <li><b>Zone verrouillée</b> pendant tout le travail, comme pour une capture, et chunks tenus ({@code ChunkHoldService}).</li>
 * <li><b>Entités recréées avec un nouvel identifiant</b> (jamais celui du plan ni de la source) ; un contenu de coffre
 * est copié par une pose (un plan est une copie), déplacé par un déplacement.</li>
 * </ul>
 *
 * <h2>Ce que le moteur ne fait pas</h2>
 * <ul>
 * <li><b>Les engins d'AxionEngine</b> : une zone qui en contient un est refusée ({@code IN_USE}) jusqu'à ce qu'AxionEngine sache
 * les copier et les déplacer (son M10) ; ils ne sont jamais copiés à moitié.</li>
 * <li><b>Les blocs et entités d'un type que le serveur ne connaît pas</b> (un mod absent) ne sont <em>pas</em> posés ; le
 * résultat les nomme ({@link StructureResult#skipped()}).</li>
 * <li><b>Les positions absolues</b> écrites dans les données d'un bloc ou d'une entité (bloc de commande, bloc de structure,
 * ruche, mémoire des villageois, destination d'un portail) <b>ne sont pas réécrites</b> : elles gardent le monde et les
 * coordonnées d'origine.</li>
 * <li><b>Les laisses</b> sont portées quand ce qui tient la créature (un nœud de clôture, une autre entité) est dans la
 * zone. Sinon : un déplacement laisse Minecraft décider (la laisse tient si le porteur est assez près, elle tombe au sol
 * sinon), une capture ou une pose posent la créature libre, et le résultat le dit.</li>
 * <li>Un bloc que le moteur ne peut pas poser sans le <i>vide</i> du plan ({@code eriniumspace:void}) : le vide n'est pas de
 * l'air, la pose n'y touche pas.</li>
 * </ul>
 */
public interface StructureService {
    /**
     * La cause des écritures d'un travail de construction, telle que la voient les règles de région et leurs écouteurs
     * ({@code Access.action()} du contrôle des droits d'une pose ou d'un déplacement). Les écritures du travail lui-même ne
     * repassent pas par la protection : la zone qu'il écrit est verrouillée, et c'est son propre verrou.
     */
    Id JOB = new Id("eriniumspace", "structure_job");

    /**
     * {@return une demande de capture, à compléter}
     *
     * @param blueprint l'identifiant du plan à écrire ; son chemin ne contient ni segment vide, ni {@code .} ou {@code ..},
     *                  ni nom réservé de Windows, et l'ensemble ne dépasse pas 192 caractères
     * @param dimension le monde où se trouve la zone
     * @throws IllegalArgumentException si l'identifiant ne peut pas être un nom de fichier
     */
    CaptureRequest capture(Id blueprint, Id dimension);

    /**
     * {@return une demande de pose, à compléter} Voir la description de ce service pour ce que la pose garantit.
     *
     * @param blueprint le plan à poser, qui doit exister (sinon {@link PlacementRequest#submit} refuse)
     * @throws IllegalArgumentException si l'identifiant ne peut pas être un nom de fichier
     */
    PlacementRequest place(Id blueprint);

    /** {@return une demande de déplacement, à compléter} Voir {@link MoveRequest}. */
    MoveRequest move();

    /**
     * Importe une structure de Minecraft d'un data pack ({@code data/<espace>/structures/<chemin>.nbt}) en plan de même
     * identifiant. Blocs et données de blocs sont gardés ; une case que la structure n'écrit pas, ou un bloc de vide de
     * structure, devient une place vide du plan ; les entités sont gardées avec leurs données. L'import est immédiat (la
     * taille est bornée par {@code structures.maxVolume}).
     *
     * @param structure l'identifiant de la structure, aussi celui du plan
     * @return l'identifiant du plan
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code UNREACHABLE} si aucun pack n'a cette structure,
     *                                                         {@code UNREADABLE} si elle n'est pas lisible ou n'est pas
     *                                                         une structure, {@code TOO_LARGE} si elle dépasse les limites,
     *                                                         {@code IN_USE} si un plan porte déjà ce nom
     */
    Id importResource(Id structure);

    /**
     * Importe un fichier de structure de Minecraft ({@code .nbt}, par exemple celui qu'un bloc de structure a enregistré).
     * Mêmes règles que {@link #importResource}. Le chemin est celui que le code donne : le moteur n'en offre aucun aux
     * joueurs.
     *
     * @param file      le fichier
     * @param blueprint l'identifiant du plan à écrire
     * @return l'identifiant du plan
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException voir {@link #importResource}
     */
    Id importFile(Path file, Id blueprint);

    /**
     * Enregistre un plan <b>construit par le code</b> ({@link Blueprint#builder}), pour
     * le poser ensuite comme un plan capturé ou importé : un astéroïde, une épave ou une salle que le mod engendre au lieu
     * de la dessiner. Le plan est écrit d'un seul coup en fichier {@code .bp} et noté dans le registre, comme par une
     * capture ou un import ; il vit jusqu'à {@link #delete} (un plan que l'on n'a posé qu'une fois se supprime ensuite).
     * Les mêmes limites que l'import s'appliquent ({@code structures.maxVolume}, {@code structures.maxEntities},
     * {@code structures.maxFileBytes}). L'origine du plan ({@code meta "source"}) est notée {@code code} si le plan ne la
     * donne pas.
     *
     * <p><b>Le plan dure :</b> il est un fichier, noté au registre, qui <b>survit au redémarrage</b> jusqu'à
     * {@link #delete}. Un mod qui enregistre son plan au démarrage le retrouve donc au lancement suivant et le second
     * {@code register} est refusé ({@code IN_USE}) : il écrit {@code if (blueprint(id).isPresent()) delete(id); register(id,
     * plan);}, ou garde son plan et ne l'enregistre qu'une fois. Un plan que l'on n'a posé qu'une fois se supprime ensuite
     * (un arrêt brutal entre les deux le laisse : c'est à qui l'a enregistré de le retrouver et de l'effacer).
     *
     * <p>Le plan est encodé, compressé et écrit (avec {@code fsync}) <b>sur le fil du serveur</b>, d'un seul coup : pour un
     * grand plan, c'est le coût d'un tick.
     *
     * @param blueprint l'identifiant du plan à écrire
     * @param plan      le plan
     * @return l'identifiant du plan
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code IN_USE} si un plan porte déjà ce nom, {@code TOO_LARGE}
     *                                                         si le plan dépasse les limites, {@code LIMIT_REACHED} si le
     *                                                         fichier n'a pas pu être écrit (une {@code IOException} du
     *                                                         disque devient ce refus : rien n'est noté au registre)
     * @throws IllegalArgumentException                        si l'identifiant ne peut pas être un nom de fichier
     * @throws IllegalStateException                           si l'appel n'est pas fait sur le fil du serveur
     */
    Id register(Id blueprint, Blueprint plan);

    /**
     * Écrit un plan en structure de Minecraft ({@code .nbt}, compressé), pour les outils (un bloc de structure la charge).
     * Les places vides du plan sortent en vide de structure ; les ancres ne sortent pas (Minecraft ne les connaît pas).
     * Le fichier est écrit d'un seul coup.
     *
     * @param blueprint le plan
     * @param file      le fichier à écrire
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code UNREACHABLE} si le plan n'existe pas,
     *                                                         {@code UNREADABLE} si son fichier est abîmé
     */
    void exportVanilla(Id blueprint, Path file);

    /**
     * {@return le contenu de ce plan, ou rien s'il n'existe pas} Une copie lue du fichier : la changer ne change pas le
     * plan (voir {@link #register}).
     *
     * @param id l'identifiant
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code UNREADABLE} si son fichier est abîmé, {@code TOO_LARGE}
     *                                                         s'il dépasse {@code structures.maxVolume}
     */
    Optional<Blueprint> read(Id id);

    /**
     * {@return ce que l'on sait de ce plan}
     *
     * @param id l'identifiant
     */
    Optional<BlueprintInfo> blueprint(Id id);

    /** {@return tous les plans, par identifiant} */
    List<BlueprintInfo> blueprints();

    /**
     * Supprime un plan : son fichier, puis sa notice. Sans effet s'il n'existe pas.
     *
     * @param id l'identifiant
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code BUSY} si un travail est en train de l'écrire
     */
    void delete(Id id);

    /**
     * {@return ce travail, s'il est en cours ou fini depuis peu} Les 256 derniers travaux finis sont gardés.
     *
     * @param id l'identifiant du travail
     */
    Optional<StructureJob<?>> job(UUID id);

    /** {@return les travaux en cours, puis les derniers finis} */
    List<StructureJob<?>> jobs();
}
