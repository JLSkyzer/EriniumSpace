package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.core.Id;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

/**
 * Les règles d'une sorte de région. Appelé depuis le fil du serveur. Une méthode de droit qui lève vaut un refus.
 *
 * <p>Quand plusieurs régions couvrent un bloc, la protection interroge la plus intérieure seule. Un opérateur
 * ({@code OwnershipService.isOperator}) passe sans que le moteur interroge les règles de droit, tant que le réglage
 * {@code permissions.operator_bypass} est vrai et que le type l'accepte ({@link #operatorsBypass}). Les règles par défaut
 * ne regardent donc que les droits du propriétaire ({@code OwnershipService.may}).
 */
public interface RegionType extends DataType {
    /** Cause de {@link #mayAffect} : explosion. */
    Id EXPLOSION = new Id("eriniumspace", "explosion");
    /** Cause de {@link #mayAffect} : piston. */
    Id PISTON = new Id("eriniumspace", "piston");
    /** Cause de {@link #mayAffect} : liquide qui s'écoule. */
    Id FLUID = new Id("eriniumspace", "fluid");
    /** Cause de {@link #mayAffect} : feu qui se propage. */
    Id FIRE = new Id("eriniumspace", "fire");
    /** Cause de {@link #mayAffect} : créature. */
    Id MOB = new Id("eriniumspace", "mob");
    /** Cause de {@link #mayAffect} : projectile. */
    Id PROJECTILE = new Id("eriniumspace", "projectile");
    /**
     * Cause de {@link #mayAffect} : distributeur, dropper, ou machine d'un mod, c'est-à-dire un faux joueur de Forge
     * ({@link Access#fakePlayer()}). Un faux joueur n'a pas les droits d'un joueur : ni {@link #mayModify} ni
     * {@link #mayInteract} ne sont demandés pour lui.
     */
    Id MACHINE = new Id("eriniumspace", "machine");
    /** Cause de {@link #mayAffect} : bloc tombant qui se pose. L'origine est là d'où il est parti. */
    Id FALL = new Id("eriniumspace", "fall");
    /**
     * Cause de {@link #mayAffect} : une trémie (bloc ou wagonnet) qui prend des objets dans un conteneur ou une entité
     * d'objet, ou en verse dans un conteneur. Le bloc touché est celui qui contient les objets ou qui les reçoit ;
     * l'origine est la trémie.
     */
    Id ITEMS = new Id("eriniumspace", "item_transfer");
    /**
     * Action de {@link #mayHarm} : une entité d'une région va être blessée. {@link Access#damage()} dit par quoi.
     */
    Id HARM = new Id("eriniumspace", "harm");
    /**
     * Action d'un changement de bloc fait directement par un mod, quand le type le surveille
     * ({@link #guardsModChanges}). {@link Access#previous()} et {@link Access#state()} disent quoi,
     * {@link Access#mod()} qui.
     */
    Id MOD_CHANGE = new Id("eriniumspace", "block_change");

    /**
     * {@return {@code true} si ce joueur peut y poser ou casser ce bloc} Par défaut : le droit {@link Actions#BUILD}
     * auprès du propriétaire ; sans propriétaire, les opérateurs seuls.
     *
     * @param player le joueur
     * @param region la région
     * @param access ce qui est tenté
     */
    default boolean mayModify(ServerPlayer player, Region region, Access access) {
        return region.owner().map(owner -> SpaceApi.require(player.server).ownership()
                .may(owner, player.getUUID(), Actions.BUILD)).orElse(false);
    }

    /**
     * {@return {@code true} si ce joueur peut y utiliser ce bloc ou cette entité} Par défaut : le droit
     * {@link Actions#INTERACT} ; sans propriétaire, les opérateurs seuls.
     *
     * @param player le joueur
     * @param region la région
     * @param access ce qui est tenté
     */
    default boolean mayInteract(ServerPlayer player, Region region, Access access) {
        return region.owner().map(owner -> SpaceApi.require(player.server).ownership()
                .may(owner, player.getUUID(), Actions.INTERACT)).orElse(false);
    }

    /**
     * {@return {@code true} si ce joueur peut capturer en plan ce que contient la région} Par défaut : comme
     * {@link #mayInteract} (voir le contenu, c'est pouvoir l'utiliser). Un opérateur passe comme ailleurs
     * ({@link #operatorsBypass}). Une capture sans joueur (code d'un mod, serveur) n'est pas jugée.
     *
     * @param player le joueur
     * @param region la région
     * @param access ce qui est tenté : l'action est {@code eriniumspace:capture}
     */
    default boolean mayCapture(ServerPlayer player, Region region, Access access) {
        return mayInteract(player, region, access);
    }

    /**
     * {@return {@code true} si la région peut être changée quand aucun joueur n'agit directement} Par défaut : seulement
     * par un mécanisme parti de l'intérieur ({@link Access#origin()}), pour que les pistons, l'eau ou les distributeurs
     * d'une base y marchent. Ce qui vient de dehors, et ce qu'une entité fait ou porte (créature, projectile,
     * explosif amorcé), est refusé.
     *
     * <p>C'est aussi la seule règle demandée pour une machine, un faux joueur de Forge ({@link Access#fakePlayer()},
     * cause {@link #MACHINE}) : de lui-même il n'a aucun propriétaire. Le moteur laisse en plus passer la machine dont
     * le propriétaire a le droit de bâtir ici, quand un résolveur ({@link MachineOwners}) le désigne ; un type qui veut
     * d'autres machines répond oui ici.
     *
     * @param region la région
     * @param access ce qui est tenté
     */
    default boolean mayAffect(Region region, Access access) {
        return access.origin().filter(region::contains).isPresent();
    }

    /**
     * {@return {@code true} si cette entité de la région est protégée} Une entité protégée n'est frappée ou utilisée
     * ({@code action} {@link Actions#INTERACT}, {@link Access#target()}) que par qui le type laisse faire, et une
     * explosion ne l'atteint que si {@link #mayAffect} (cause {@link #EXPLOSION}) l'accepte. Par défaut tout sauf les
     * joueurs et les monstres ({@code Enemy}) : répondre vrai pour eux les protège aussi.
     *
     * <p>Demandé pour les gestes d'un joueur, ses projectiles et les explosions, pas pour les dégâts venus d'ailleurs :
     * voir {@link #mayHarm}.
     *
     * @param region la région
     * @param entity l'entité visée
     */
    default boolean protects(Region region, Entity entity) {
        return !(entity instanceof Player) && !(entity instanceof Enemy);
    }

    /**
     * {@return {@code true} si cette entité d'une région de ce type peut être blessée} Oui par défaut. Demandé
     * pour tout dégât que Forge annonce ({@code LivingAttackEvent}) : coups, projectiles, explosions, chutes, feu,
     * monstres. {@link Access#target()} est l'entité, {@link Access#actor()} l'auteur s'il y en a un et
     * {@link Access#damage()} la source. Refuser rend le dégât nul : c'est ainsi qu'une région interdit le combat entre
     * joueurs ou fait une zone sûre.
     *
     * <p>{@code /kill} et le vide passent aussi par là : les laisser passer si
     * {@code access.damage().get().is(DamageTypeTags.BYPASSES_INVULNERABILITY)}.
     *
     * <p>Demandé aussi pour les entités non vivantes (cadres, tableaux, bateaux, wagonnets, cristaux, objets à terre)
     * et les porte-armures, là où Minecraft leur demande s'ils sont insensibles : tout dégât du jeu, et celui d'un mod qui
     * suit cet usage.
     *
     * @param region la région
     * @param access ce qui est tenté, action {@link #HARM}
     */
    default boolean mayHarm(Region region, Access access) {
        return true;
    }

    /**
     * {@return {@code true} si cet opérateur passe outre les règles de la région} Oui par défaut. Sans effet quand le
     * réglage {@code permissions.operator_bypass} est faux : personne ne passe alors sans les droits.
     *
     * @param player un opérateur ({@code OwnershipService.isOperator})
     * @param region la région
     */
    default boolean operatorsBypass(ServerPlayer player, Region region) {
        return true;
    }

    /**
     * {@return {@code true} si le moteur doit aussi juger les blocs qu'un mod change directement ({@code setBlock}, sans
     * événement de Forge) dans les régions de ce type} Non par défaut : sans type qui le demande, rien n'est observé.
     * Lu au démarrage du serveur pour savoir s'il faut observer, puis à chaque changement dans ces régions.
     *
     * <p>Le changement est jugé avec {@link #MOD_CHANGE} selon ce qui était en train d'agir : le geste d'un joueur passe
     * par {@link #mayModify} (ou {@link #mayInteract} quand le bloc reste le même), une machine et le reste par
     * {@link #mayAffect}, avec l'entité en {@link Access#actor()} ou le bloc en {@link Access#origin()} ; sans rien de
     * tel (paquet réseau mis en file, tâche programmée), sans l'un ni l'autre. Un mod dont le joueur agit hors de ces
     * chemins le dit avec {@code RegionService.actingAs}. Les changements de Minecraft seul (croissance, eau, redstone) ne
     * sont pas jugés ici. Une écriture directe dans la palette d'une section est jugée de la même façon.
     */
    default boolean guardsModChanges() {
        return false;
    }

    /**
     * {@return {@code true} pour juger aussi ce que Minecraft change de lui-même dans ces régions} Non par défaut. Arbre
     * qui pousse depuis un pousse plantée dehors, colonne de bulles, herbe qui s'étend, redstone : quand un bloc, un
     * fluide, une entité ou un joueur est en train d'agir, le changement est jugé comme ceux des mods
     * ({@link #MOD_CHANGE}, {@link Access#mod()} vaut {@code minecraft}). Par défaut {@link #mayAffect} ne laisse entrer
     * que ce qui part de la région : ses propres cultures poussent, celles du voisin ne débordent pas. La neige et la
     * glace de la météo sont jugées aussi, avec la place prise pour origine : par défaut elles passent, un type les
     * refuse en regardant {@link Access#state()}.
     */
    default boolean guardsNaturalChanges() {
        return false;
    }

    /**
     * {@return {@code true} si ces deux régions peuvent se chevaucher} Non par défaut. Il faut que le type de chacune
     * réponde oui : personne ne s'étend sur une région dont le type ne l'accepte pas. Un {@link OverlapRule} d'un mod
     * tranche avant les types.
     *
     * @param region la région de ce type, existante ou demandée
     * @param other  l'autre, existante ou demandée
     */
    default boolean mayOverlap(Region region, Region other) {
        return false;
    }

    /**
     * {@return {@code true} si un joueur qui en sort doit y être ramené}
     *
     * @param player le joueur
     * @param region la région
     */
    default boolean confines(ServerPlayer player, Region region) {
        return false;
    }

    /**
     * {@return {@code true} si ce joueur doit connaître cette région}
     *
     * @param player le joueur
     * @param region la région
     */
    default boolean visibleTo(ServerPlayer player, Region region) {
        return true;
    }

    /**
     * {@return ce que le client de ce joueur reçoit avec la région}
     *
     * @param player le joueur
     * @param region la région
     */
    default CompoundTag clientData(ServerPlayer player, Region region) {
        return new CompoundTag();
    }

    /**
     * {@return ce que deviennent les parcelles de cette région quand elle disparaît} Par défaut elles sont vidées. Un
     * écouteur de {@code RegionRemoveEvent} peut en décider autrement, région par région, et ceux de
     * {@code CellEraseEvent} garder un bloc ou une entité d'un effacement. Sans objet pour une région posée en boîtes.
     *
     * @param region la région qui disparaît
     */
    default CellRelease releaseCells(Region region) {
        return CellRelease.ERASE;
    }

    /**
     * {@return {@code true} si une région en parcelles peut être redessinée hors des siennes} Par défaut non. Hors des
     * siennes, ses parcelles restent à elle, et seules elles sont vidées à sa disparition : ce qu'elle a fait ailleurs
     * reste.
     *
     * @param region la région
     */
    default boolean mayLeaveCells(Region region) {
        return false;
    }

    /**
     * {@return le plus de cubes de sa miniature} (voir {@link #mirrored}) : plus il y en a, plus la forme est fine et
     * lourde à envoyer (6 octets par cube). Sans borne : une miniature de toute taille arrive aux clients, coupée en
     * autant de paquets qu'il en faut. La maille grandit tant que la forme ne tient pas dans ce nombre.
     *
     * @param region la région
     */
    default int miniatureCubes(Region region) {
        return 2000;
    }

    /**
     * {@return le côté, en blocs, des cubes les plus fins de sa miniature} : 1 la fait bloc par bloc, si
     * {@link #miniatureCubes} le permet. Une valeur qui n'est pas une puissance de deux prend celle du dessous.
     *
     * @param region la région
     */
    default int miniatureCubeSize(Region region) {
        return 4;
    }

    /** {@return {@code true} si les blocs de ces régions sont reproduits en miniature pour qui les voit de l'espace} */
    default boolean mirrored() {
        return false;
    }

    /**
     * {@return ce qu'une remise en état rend des données d'un bloc reposé} Par défaut les panneaux, bannières et têtes
     * reviennent entiers, les autres blocs ne retrouvent que leur nom : rendre un contenu le dupliquerait.
     *
     * @param region la région
     * @param entity le bloc qui vient d'être reposé, encore vide
     * @param saved  les données qu'il avait dans la copie
     */
    default CompoundTag restoredBlockData(Region region, BlockEntity entity, CompoundTag saved) {
        if (entity instanceof SignBlockEntity || entity instanceof BannerBlockEntity
                || entity instanceof SkullBlockEntity) {
            return saved;
        }
        CompoundTag tag = new CompoundTag();
        if (saved.contains("CustomName", Tag.TAG_STRING)) {
            tag.putString("CustomName", saved.getString("CustomName"));
        }
        return tag;
    }

    /**
     * Appelé quand un joueur change un bloc d'une région de ce type : casse, pose, seau, usage d'un bloc. Les
     * explosions, pistons et liquides ne l'appellent pas.
     *
     * @param level  le monde
     * @param region la région
     * @param at     le bloc
     */
    default void touched(ServerLevel level, Region region, BlockPos at) {
    }

    /**
     * Appelé quand une région arrive au bout de sa durée de vie, avant son retrait.
     *
     * @param server le serveur
     * @param region la région
     */
    default void expired(MinecraftServer server, Region region) {
    }

    /**
     * {@return les conditions en ce bloc d'une région de ce type ; {@code current} si elle n'a rien à y changer} Une base
     * pressurisée les rend avec sa pression et ses gaz, lus dans {@code region.data()}. Seul ce qui change compte comme
     * dit, comme pour un {@code EnvironmentProvider}. Les régions les plus intérieures passent en dernier.
     *
     * @param region  la région
     * @param level   le monde
     * @param pos     le bloc
     * @param current ce que disent les couches précédentes
     */
    default Environment environment(Region region, ServerLevel level, BlockPos pos, Environment current) {
        return current;
    }

    /**
     * {@return what a region is made of: its shape, its mass, what it meets} By default nothing, and searches then see
     * a point.
     *
     * <p>Kept until the region is written, or {@code SpatialService.refresh} is called. When this throws, the last answer is
     * kept, and it is asked again about a minute later. It must not search space.
     *
     * @param region the region
     */
    default PhysicalProfile physics(Region region) {
        return PhysicalProfile.NONE;
    }
}
