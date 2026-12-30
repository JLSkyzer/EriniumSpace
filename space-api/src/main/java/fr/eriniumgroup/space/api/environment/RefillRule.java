package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.api.zones.Zone;
import net.minecraft.server.level.ServerLevel;

/**
 * Comment un volume étanche rebouché retrouve sa pression : débit, coût, refus. Déclarée par
 * {@code RegisterSpaceEvent.refillRule} et choisie par {@code environment.laws.refill}. Sans elle
 * ({@code eriniumspace:instant}), la pression revient aussitôt, sans rien coûter.
 *
 * <p>Appelée une fois par seconde de jeu pour chaque volume qui se remplit, tant que ses chunks sont là, sur le fil du
 * serveur. Elle peut avoir des effets : prendre l'air d'une réserve, faire payer son propriétaire. Une règle qui lève ou
 * rend {@code NaN} ne remplit rien cette fois.
 */
public interface RefillRule {

    /**
     * Un pas de remplissage.
     *
     * @param level   le monde du volume
     * @param volume  la zone du volume, dont les données disent l'air voulu
     * @param current la pression à présent, en kPa
     * @param target  la pression du volume plein, en kPa ; d'ordinaire au-dessus de {@code current}, au-dessous si le lieu
     *                a plus d'air que le volume (il faut alors en évacuer)
     * @param seconds les secondes de jeu de ce pas
     */
    record Refill(ServerLevel level, Zone volume, double current, double target, double seconds) {
    }

    /**
     * {@return la pression après ce pas, en kPa} Rendre {@code current} : rien cette fois. Rendre {@code target}, ou au-delà :
     * le volume est plein.
     *
     * @param refill le pas
     */
    double refill(Refill refill);
}
