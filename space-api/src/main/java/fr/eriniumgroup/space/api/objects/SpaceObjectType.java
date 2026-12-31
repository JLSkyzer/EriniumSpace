package fr.eriniumgroup.space.api.objects;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Une sorte d'objet libre. Appelé depuis le fil du serveur. */
public interface SpaceObjectType extends DataType {

    /**
     * {@return {@code true} si ce joueur doit connaître cet objet}
     *
     * @param player le joueur
     * @param object l'objet
     */
    default boolean visibleTo(ServerPlayer player, SpaceObject object) {
        return true;
    }

    /**
     * {@return ce que le client de ce joueur reçoit avec l'objet}
     *
     * @param player le joueur
     * @param object l'objet
     */
    default CompoundTag clientData(ServerPlayer player, SpaceObject object) {
        return new CompoundTag();
    }

    /**
     * {@return le rayon en mètres, zéro pour un point} Sert aux recherches et à l'affichage. Les recherches le gardent
     * tant que l'objet ne change pas ; si la méthode lève, elles gardent le dernier rayon et le redemandent environ une minute
     * plus tard.
     *
     * @param object l'objet
     */
    default double radius(SpaceObject object) {
        return 0;
    }

    /**
     * Appelé quand un objet arrive au bout de sa durée de vie, avant son retrait.
     *
     * @param server le serveur
     * @param object l'objet
     */
    default void expired(MinecraftServer server, SpaceObject object) {
    }

    /**
     * {@return what an object is made of: its shape, its mass, what it meets} By default nothing, and searches then see
     * a ball of the radius given by {@link #radius}.
     *
     * <p>Kept until the object is written, or {@code SpatialService.refresh} is called. When this throws, the last answer is
     * kept, and it is asked again about a minute later. It must not search space.
     *
     * @param object the object
     */
    default PhysicalProfile physics(SpaceObject object) {
        return PhysicalProfile.NONE;
    }
}
