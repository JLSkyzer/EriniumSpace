package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/**
 * Une météorite en vol vue par un client, pour dessiner sa traînée de loin : le serveur la redit toutes les
 * {@code meteors.announceTicks} ticks, entre deux elle se prolonge tout droit.
 *
 * @param id        son identifiant
 * @param kind      sa sorte, telle que le mod l'a lancée
 * @param dimension son monde : ne dessiner que celles du monde du joueur
 * @param position  sa place au tick {@code tick}, en blocs
 * @param velocity  sa vitesse, en m/s
 * @param tick      le temps de jeu de son monde ({@code Level.getGameTime}) où place et vitesse valaient
 * @param radius    son rayon, en mètres
 * @param data      les données du mod
 */
public record MeteorView(UUID id, Id kind, Id dimension, Vec3d position, Vec3d velocity, long tick, double radius,
        CompoundTag data) {

    /**
     * {@return sa place à ce temps de jeu, prolongée tout droit}
     *
     * @param gameTime le temps de jeu, avec la part du tick en cours
     */
    public Vec3d positionAt(double gameTime) {
        return position.plus(velocity.scale((gameTime - tick) / 20.0));
    }
}
