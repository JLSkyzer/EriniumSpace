package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.vessels.Vessel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Une sorte de zone. Appelé depuis le fil du serveur ; une méthode qui lève est journalisée et ne fait pas tomber le
 * serveur.
 *
 * <p>Les occupants sont relevés toutes les {@code environment.sampleTicks} : entrées et sorties sont vues à ce rythme,
 * et {@code onTick} est appelé à chaque relevé pour chaque occupant.
 */
public interface ZoneType extends DataType {

    /**
     * {@return {@code true} si ce joueur doit connaître cette zone}
     *
     * @param player le joueur
     * @param zone   la zone
     */
    default boolean visibleTo(ServerPlayer player, Zone zone) {
        return true;
    }

    /**
     * {@return ce que le client de ce joueur reçoit avec la zone}
     *
     * @param player le joueur
     * @param zone   la zone
     */
    default CompoundTag clientData(ServerPlayer player, Zone zone) {
        return new CompoundTag();
    }

    /**
     * Un joueur vient d'entrer.
     *
     * @param zone   la zone
     * @param player le joueur
     */
    default void onEnter(Zone zone, ServerPlayer player) {
    }

    /**
     * Un véhicule vient d'entrer.
     *
     * @param zone   la zone
     * @param vessel le véhicule
     */
    default void onEnter(Zone zone, Vessel vessel) {
    }

    /**
     * Un joueur vient de sortir : il a bougé, il est mort, il s'est déconnecté, ou la zone a bougé ou disparu.
     *
     * @param zone   la zone, telle qu'il l'a connue
     * @param player le joueur
     */
    default void onLeave(Zone zone, ServerPlayer player) {
    }

    /**
     * Un véhicule vient de sortir : il a bougé ou été retiré, ou la zone a bougé ou disparu.
     *
     * @param zone   la zone, telle qu'il l'a connue
     * @param vessel le véhicule
     */
    default void onLeave(Zone zone, Vessel vessel) {
    }

    /**
     * Un joueur est dedans, à ce relevé.
     *
     * @param zone   la zone
     * @param player le joueur
     */
    default void onTick(Zone zone, ServerPlayer player) {
    }

    /**
     * Un véhicule est dedans, à ce relevé.
     *
     * @param zone   la zone
     * @param vessel le véhicule
     */
    default void onTick(Zone zone, Vessel vessel) {
    }

    /**
     * {@return vrai pour que les zones de ce type suivent aussi les entités autres que les joueurs et les véhicules} Elles
     * sont alors regardées à chaque relevé, dans tous les mondes : à ne demander que s'il le faut.
     */
    default boolean tracksEntities() {
        return false;
    }

    /**
     * {@return vrai si cette entité peut être dans cette zone} Demandé seulement quand {@link #tracksEntities} est vrai,
     * pour les entités qui sont dans sa forme.
     *
     * @param zone   la zone
     * @param entity l'entité, jamais un joueur
     */
    default boolean tracks(Zone zone, Entity entity) {
        return true;
    }

    /**
     * Une entité suivie entre dans la zone.
     *
     * @param zone   la zone
     * @param entity l'entité
     */
    default void onEntityEnter(Zone zone, Entity entity) {
    }

    /**
     * Une entité suivie en sort, ou n'est plus là.
     *
     * @param zone   la zone
     * @param entity l'entité
     */
    default void onEntityLeave(Zone zone, Entity entity) {
    }

    /**
     * Appelé à chaque relevé pour une entité suivie qui est dans la zone.
     *
     * @param zone   la zone
     * @param entity l'entité
     */
    default void onEntityTick(Zone zone, Entity entity) {
    }
}
