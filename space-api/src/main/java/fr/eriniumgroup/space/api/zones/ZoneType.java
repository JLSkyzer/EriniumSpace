package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.coordinates.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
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
     * {@return vrai pour que les zones de ce type modifient les conditions} Sans lui, les deux méthodes
     * {@code environment} ne sont jamais appelées. Lu à chaque changement d'une zone, pas à chaque demande.
     */
    default boolean changesEnvironment() {
        return false;
    }

    /**
     * {@return les conditions de ce bloc d'un monde, couvert par la zone} Appelé quand {@link #changesEnvironment} est
     * vrai. Seul ce qui diffère de {@code current} est dit : rendre {@code current} ne change rien. Les zones sont
     * appliquées de la plus faible à la plus forte (voir {@link Zone#priority}), après l'astre et les régions, avant les
     * fournisseurs des mods. La réponse est gardée {@code environment.sampleTicks} ticks.
     *
     * <p>Une zone fixée à un monde et dite visible ({@code "visible": true} dans ses données, ou
     * {@code environment.axion.hiddenZones}) est aussi donnée à AxionEngine, avec ce qu'elle change au centre.
     *
     * @param zone    la zone
     * @param level   le monde
     * @param pos     le bloc
     * @param current les conditions dites avant elle
     */
    default Environment environment(Zone zone, ServerLevel level, BlockPos pos, Environment current) {
        return current;
    }

    /**
     * {@return les conditions d'un point de l'espace couvert par la zone} La même règle que pour un bloc.
     *
     * @param zone    la zone
     * @param pose    le point
     * @param current les conditions dites avant elle
     */
    default Environment environment(Zone zone, Pose pose, Environment current) {
        return current;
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

    /**
     * {@return what a zone is made of: its shape, its mass, what it meets} By default nothing, and searches then see a
     * ball that holds the whole zone.
     *
     * <p>Kept until the zone is written, or {@code SpatialService.refresh} is called. When this throws, the last answer is
     * kept, and it is asked again about a minute later. It must not search space.
     *
     * @param zone the zone
     */
    default PhysicalProfile physics(Zone zone) {
        return PhysicalProfile.NONE;
    }
}
