package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.ownership.Actions;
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

/**
 * Les règles d'une sorte de région. Appelé depuis le fil du serveur. Une méthode de droit qui lève vaut un refus.
 *
 * <p>Quand plusieurs régions couvrent un bloc, la protection interroge la plus intérieure seule. Un opérateur
 * ({@code OwnershipService.isOperator}) passe toujours : le moteur ne demande rien au type pour lui.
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
     * {@return {@code true} si ce joueur peut y poser ou casser ce bloc} Par défaut : le droit {@link Actions#BUILD}
     * auprès du propriétaire ; sans propriétaire, les opérateurs seuls.
     *
     * @param player le joueur
     * @param region la région
     * @param access ce qui est tenté
     */
    default boolean mayModify(ServerPlayer player, Region region, Access access) {
        return SpaceApi.require(player.server).ownership().allows(player, region.owner(), Actions.BUILD);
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
        return SpaceApi.require(player.server).ownership().allows(player, region.owner(), Actions.INTERACT);
    }

    /**
     * {@return {@code true} si ce joueur peut capturer en plan ce que contient la région} Par défaut : comme
     * {@link #mayInteract} (voir le contenu, c'est pouvoir l'utiliser). Un opérateur passe toujours. Une capture sans
     * joueur (code d'un mod, serveur) n'est pas jugée.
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
     * {@return {@code true} si ces deux régions peuvent se chevaucher} Non par défaut. Il faut que le type de chacune
     * réponde oui : personne ne s'étend sur une région dont le type ne l'accepte pas.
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
}
