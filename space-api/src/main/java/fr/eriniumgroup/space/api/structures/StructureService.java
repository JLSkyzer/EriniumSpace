package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Les constructions (lot 3, L20) : des plans que l'on capture dans le monde, que l'on importe de structures de Minecraft
 * et que l'on exporte pour les outils. Fil du serveur.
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
 * verrou, {@code RegionService.mayChange} compris). Ce que Minecraft change sans événement ni mixin du moteur (un
 * {@code setBlock} direct d'un autre mod, un tuyau) n'est pas arrêté : la capture lit alors un état qui bouge.</li>
 * <li><b>Tout est vérifié avant d'agir</b> ({@link CaptureRequest#submit}), et un échec en route ne laisse ni verrou, ni
 * fichier à moitié écrit, ni prise de chunks.</li>
 * <li><b>Rien de ce que le moteur ne sait pas copier n'est copié à moitié</b> : un engin d'AxionEngine dans la zone fait
 * refuser la capture ({@code IN_USE}, jusqu'à ce qu'AxionEngine sache les copier) ; les joueurs ne sont jamais pris ; les
 * entités qui ne se sauvegardent pas sont laissées de côté et dites dans {@link StructureJob#notes()}.</li>
 * <li><b>Un fichier hostile ne fait rien de pire qu'être refusé</b> : taille annoncée bornée avant toute allocation,
 * corps décompressé borné, somme de contrôle, version plus récente refusée.</li>
 * </ul>
 */
public interface StructureService {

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
