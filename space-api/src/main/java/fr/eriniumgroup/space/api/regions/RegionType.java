package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.core.Id;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Les règles d'une sorte de région. Appelé depuis le fil du serveur. Une méthode de droit qui lève vaut un refus.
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
    /** Cause de {@link #mayAffect} : machine ou faux joueur d'un mod. */
    Id MACHINE = new Id("eriniumspace", "machine");

    /**
     * {@return {@code true} si ce joueur peut y poser ou casser ce bloc} Par défaut : le droit {@link Actions#BUILD}
     * auprès du propriétaire ; sans propriétaire, les opérateurs.
     *
     * @param player le joueur
     * @param region la région
     * @param at     le bloc
     */
    default boolean mayModify(Player player, Region region, BlockPos at) {
        return allows(player, region, Actions.BUILD);
    }

    /**
     * {@return {@code true} si ce joueur peut y utiliser ce bloc ou cette entité} Par défaut : le droit
     * {@link Actions#INTERACT} ; sans propriétaire, les opérateurs.
     *
     * @param player le joueur
     * @param region la région
     * @param at     le bloc
     */
    default boolean mayInteract(Player player, Region region, BlockPos at) {
        return allows(player, region, Actions.INTERACT);
    }

    /**
     * {@return {@code true} si un bloc de la région peut être changé quand aucun joueur n'agit directement} Non par
     * défaut.
     *
     * @param region la région
     * @param at     le bloc
     * @param cause  ce qui agit : une des constantes de cette interface, ou celle d'un mod
     * @param source l'entité à l'origine, {@code null} s'il n'y en a pas
     */
    default boolean mayAffect(Region region, BlockPos at, Id cause, @Nullable Entity source) {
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
     * Appelé quand un bloc d'une région de ce type change.
     *
     * @param region la région
     * @param at     le bloc
     */
    default void touched(Region region, BlockPos at) {
    }

    private static boolean allows(Player player, Region region, Id action) {
        return region.owner()
                .map(owner -> SpaceApi.require(player.getServer()).ownership().may(owner, player.getUUID(), action))
                .orElseGet(() -> player.hasPermissions(2));
    }
}
