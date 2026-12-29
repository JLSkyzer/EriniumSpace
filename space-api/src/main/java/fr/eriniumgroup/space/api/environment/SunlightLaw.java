package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import net.minecraft.server.level.ServerLevel;

/**
 * Le soleil que reçoit un point de la surface d'un astre : l'heure, la latitude, une ombre. Déclarée par
 * {@code RegisterSpaceEvent.sunlightLaw} et choisie par {@code environment.laws.sunlight}. Celle du moteur,
 * {@code eriniumspace:day}, ne suit que l'heure du monde : lever à 0, zénith à 6000, nuit après 12000.
 *
 * <p>Appelée souvent, sur le fil du serveur : rapide, sans effet de bord.
 */
public interface SunlightLaw {

    /**
     * {@return le soleil reçu, de 0 à 1} Ce qui sort de là y est ramené par la loi de température du moteur ; une loi qui
     * lève ou rend {@code NaN} est remplacée par celle du moteur.
     *
     * @param level le monde de la surface
     * @param query le point : sa latitude est ce que le mod décide à partir de {@code x} et {@code z}
     * @param body  l'astre
     */
    double sunlight(ServerLevel level, EnvironmentQuery query, Body body);
}
