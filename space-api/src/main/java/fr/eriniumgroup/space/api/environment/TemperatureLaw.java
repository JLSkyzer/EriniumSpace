package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import java.util.Optional;

/**
 * La température d'un point à partir de la moyenne de son astre : la loi du jour et de la nuit. Déclarée par
 * {@code RegisterSpaceEvent.temperatureLaw} et choisie par le réglage {@code environment.laws.temperature}, pour le
 * serveur, un monde ou un astre. Celle du moteur, {@code eriniumspace:diurnal}, écarte le jour et la nuit de la moyenne,
 * d'autant moins que l'air est épais.
 *
 * <p>Comme les couches, elle est appelée souvent, sur le fil du serveur : rapide, sans effet de bord.
 */
public interface TemperatureLaw {

    /**
     * Ce que le moteur sait du point.
     *
     * @param query       la question
     * @param body        l'astre dont c'est la surface ou l'espace proche
     * @param mean        la température moyenne, en kelvins : celle que l'astre déclare, sinon celle de sa lumière ;
     *                    {@code NaN} quand on ne sait pas
     * @param sunlight    le soleil reçu, de 0 (nuit) à 1 (au zénith), selon la loi du soleil ; {@code NaN} dans l'espace
     * @param pressureKpa la pression au point, en kPa
     */
    record Point(EnvironmentQuery query, Optional<Body> body, double mean, double sunlight, double pressureKpa) {
    }

    /**
     * {@return la température en kelvins} {@code NaN} : le moteur n'en dit pas. Une loi qui lève est remplacée par celle
     * du moteur, et le journal le dit une fois.
     *
     * @param point le point
     */
    double temperature(Point point);
}
