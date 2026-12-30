package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.regions.Cells;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Les régions du serveur. Les méthodes qui changent une région lèvent {@link IllegalArgumentException} si elle n'existe
 * pas.
 *
 * <p>Une région ancrée sur un véhicule ({@code Ref.vessel}) est <strong>le</strong> lien officiel entre un véhicule et
 * une région : son intérieur, sa soute. On les retrouve en filtrant {@link #all} sur {@code anchor().around()}.
 */
public interface RegionService {

    /** Le droit qu'un propriétaire donne pour faire garder les chunks de sa région chargés ({@link #keepLoaded}). */
    Id KEEP_LOADED = new Id("eriniumspace", "keep_loaded");

    /**
     * {@return une demande de région, à compléter}
     *
     * @param type le type
     */
    RegionRequest request(Id type);

    /**
     * {@return la région de cet identifiant}
     *
     * @param id l'identifiant
     */
    Optional<Region> get(UUID id);

    /**
     * {@return la région la plus intérieure qui couvre ce bloc}
     *
     * @param level le monde
     * @param pos   le bloc
     */
    default Optional<Region> at(ServerLevel level, BlockPos pos) {
        return allAt(level, pos).stream().findFirst();
    }

    /**
     * {@return les régions qui couvrent ce bloc, la plus intérieure d'abord} La plus intérieure est celle dont les boîtes
     * ont le plus petit volume total ; à volume égal, l'ordre des identifiants. Les régions ne se chevauchent que si
     * leurs types l'acceptent ({@link RegionType#mayOverlap}).
     *
     * @param level le monde
     * @param pos   le bloc
     */
    List<Region> allAt(ServerLevel level, BlockPos pos);

    /** {@return toutes les régions} */
    Collection<Region> all();

    /**
     * {@return la région redessinée}
     *
     * @param id    la région
     * @param boxes ses nouvelles boîtes, dans la même dimension
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si elles en chevauchent une qui ne l'accepte pas
     */
    Region setBoxes(UUID id, List<Box> boxes);

    /**
     * {@return la région renommée}
     *
     * @param id   la région
     * @param name son nom
     */
    Region rename(UUID id, Label name);

    /**
     * {@return la région passée à un propriétaire}
     *
     * @param id    la région
     * @param owner le propriétaire, {@code null} pour aucun
     */
    Region transfer(UUID id, @Nullable Owner owner);

    /**
     * {@return la région avec ces données, à la version actuelle de son type}
     *
     * @param id   la région
     * @param data les données, copiées
     */
    Region setData(UUID id, CompoundTag data);

    /**
     * {@return la région avec cette place dans l'espace}
     *
     * @param id     la région
     * @param anchor la place, {@code null} pour aucune
     */
    Region setAnchor(UUID id, @Nullable Anchor anchor);

    /**
     * {@return la région avec une nouvelle durée de vie, comptée de maintenant}
     *
     * @param id      la région
     * @param seconds en secondes d'univers, {@link Double#POSITIVE_INFINITY} pour toujours
     */
    Region setLifetime(UUID id, double seconds);

    /**
     * Retire une région ; les blocs restent. Sans effet si elle n'existe pas.
     *
     * @param id la région
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si un mod annule
     */
    void remove(UUID id);

    /**
     * Repose les blocs manquants d'une région dont le type est {@code mirrored}, d'après la copie que le moteur en tient.
     * Un autre bloc posé à la place est laissé, rien n'est retiré, et des données des blocs ne revient que ce que
     * {@link RegionType#restoredBlockData} permet. La copie suit les sauvegardes du jeu : elle peut avoir du retard.
     *
     * @param id     la région
     * @param backup le nom d'une sauvegarde de {@link #backups}, {@code null} pour la copie courante
     * @return le compte de ce qui a été fait
     * @throws IllegalArgumentException si la région ou la sauvegarde n'existe pas, ou si sa dimension est absente
     */
    RestoreReport restore(UUID id, @Nullable String backup);

    /** {@return les sauvegardes d'où une région peut être remise en état, la plus récente d'abord} */
    List<String> backups();

    /**
     * La région qui retient ce joueur ({@link RegionType#confines}) le laisse partir : à appeler juste avant de le
     * déplacer soi-même, sinon elle le ramène. La région où il arrive le retient à son tour. Sans effet si aucune ne le
     * retient.
     *
     * @param player le joueur
     */
    void release(ServerPlayer player);

    /**
     * La voie coopérative des machines : « puis-je poser ou casser ici ? », à demander avant d'agir. Les règles sont celles
     * de la protection, jusqu'à l'événement {@code RegionProtectionEvent} que les autres mods peuvent renverser : la
     * réponse est celle qu'aurait eue un événement de Forge pour le même geste. Le moteur n'arrête un {@code setBlock}
     * direct que dans les régions dont le type le demande ({@link RegionType#guardsModChanges}), et ne voit pas les
     * tuyaux et convoyeurs d'un autre mod : le mod qui les fait appelle cette méthode d'abord, et renonce si elle répond
     * non.
     *
     * <p>Selon {@code actor} : un joueur ordinaire est jugé par ses droits ({@link RegionType#mayModify} pour
     * {@code Actions.BUILD}, {@link RegionType#mayInteract} pour le reste) ; un faux joueur de Forge est une machine
     * ({@link RegionType#MACHINE}, {@link RegionType#mayAffect}, et son propriétaire s'il est connu de
     * {@link MachineOwners}) ; sans acteur ou avec une autre entité, {@code cause} dit ce qui agit et c'est
     * {@code mayAffect} qui décide. Un opérateur (joueur ordinaire) passe comme ailleurs
     * ({@link RegionType#operatorsBypass}). Hors de toute région, la réponse est celle de la protection : oui, sauf dans un
     * espace à parcelles fermé.
     *
     * @param level  le monde
     * @param pos    le bloc que l'on veut changer
     * @param cause  ce qui agit : {@code Actions.BUILD} ou {@code Actions.INTERACT} pour un joueur ou une machine, sinon
     *               une des causes de {@link RegionType} ({@link RegionType#MACHINE}, {@link RegionType#ITEMS}…) ou celle
     *               d'un mod
     * @param actor  qui agit, {@code null} si ce n'est pas une entité
     * @param origin le bloc d'où part l'effet d'un mécanisme, la machine elle-même ; {@code null} si l'on n'en a pas.
     *               Sans origine, la règle par défaut d'un type ({@link RegionType#mayAffect}) refuse
     * @return vrai si le geste est permis
     */
    boolean mayChange(ServerLevel level, BlockPos pos, Id cause, @Nullable Entity actor, @Nullable BlockPos origin);

    /**
     * {@return comme {@link #mayChange(ServerLevel, BlockPos, Id, Entity, BlockPos)}, sans lieu d'origine}
     *
     * @param level le monde
     * @param pos   le bloc que l'on veut changer
     * @param cause ce qui agit
     * @param actor qui agit, {@code null} si ce n'est pas une entité
     */
    default boolean mayChange(ServerLevel level, BlockPos pos, Id cause, @Nullable Entity actor) {
        return mayChange(level, pos, cause, actor, null);
    }

    /**
     * Fait des changements de blocs au nom de cette entité : dans une région qui surveille les changements directs
     * ({@link RegionType#guardsModChanges}), ils sont jugés comme les siens. Pour un mod qui agit hors des ticks et des
     * gestes que le moteur reconnaît (paquet réseau mis en file, tâche programmée, machine qui agit comme un faux joueur).
     * Fil du serveur.
     *
     * @param actor   qui agit : un joueur, ou le faux joueur d'une machine
     * @param changes les changements à faire
     */
    void actingAs(Entity actor, Runnable changes);

    /** {@return les parcelles gardées des régions disparues} ({@link CellRelease#RESERVE}), par identifiant de région. */
    Map<UUID, Cells> reservedCells();

    /**
     * Libère les parcelles gardées d'une région disparue.
     *
     * @param formerRegion la région disparue
     * @param erase        les vider avant de les redonner, ou les rendre telles quelles
     * @return {@code false} si rien n'était gardé pour elle
     */
    boolean freeReserved(UUID formerRegion, boolean erase);

    /**
     * Tient chargés les chunks de cette région sans qu'aucun joueur ne soit près : une prise
     * ({@link fr.eriniumgroup.space.api.chunks.ChunkHoldService}) dont le propriétaire est <b>l'identifiant de la
     * région</b> et qui couvre le plus petit rectangle de chunks qui contient toutes ses boîtes. Elle est relâchée avec
     * la région (retrait ou échéance) ; elle ne suit pas une région redessinée ({@link #setBoxes}) : la refaire. Un mod
     * décide de lui-même, sans droit à vérifier ; pour la demande d'un joueur, la forme qui prend le joueur.
     *
     * @param region  la région
     * @param ticking vrai pour leurs ticks complets sans joueur près, faux pour les tenir chargés seulement
     * @return la prise
     * @throws IllegalArgumentException                        si la région n'existe pas
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code LIMIT_REACHED}, {@code NOT_ALLOWED} (la prise doit
     *                                                         tourner et {@code chunks.allowTicking} est faux) ou
     *                                                         {@code UNREACHABLE} (le monde de la région n'est pas chargé)
     */
    ChunkHold keepLoaded(UUID region, boolean ticking);

    /**
     * {@return vrai si ce joueur peut faire tenir les chunks de cette région : un opérateur toujours, sinon celui à qui le
     * propriétaire de la région donne le droit {@link #KEEP_LOADED} ; personne d'autre pour une région sans propriétaire}
     *
     * @param player le joueur
     * @param region la région
     * @throws IllegalArgumentException si la région n'existe pas
     */
    boolean mayKeepLoaded(ServerPlayer player, UUID region);

    /**
     * {@return la prise, après vérification du droit du joueur} La forme à employer pour toute demande venue d'un joueur.
     *
     * @param player  le joueur qui demande
     * @param region  la région
     * @param ticking vrai pour leurs ticks complets sans joueur près
     * @throws SpaceRefusedException {@code NOT_ALLOWED} si le joueur n'a pas le droit, et les refus de
     *                               {@link #keepLoaded(UUID, boolean)}
     */
    default ChunkHold keepLoaded(ServerPlayer player, UUID region, boolean ticking) {
        if (!mayKeepLoaded(player, region)) {
            throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED,
                    player.getGameProfile().getName() + " may not keep the chunks of region " + region + " loaded");
        }
        return keepLoaded(region, ticking);
    }
}
