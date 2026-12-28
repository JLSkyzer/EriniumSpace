package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.AltitudeLaw;
import java.util.Objects;

/**
 * Comment la hauteur du monde du joueur devient une altitude, sur l'astre dont il est à la surface : ce qu'un mod lit
 * pour un ciel qui s'assombrit ou un horizon qui se courbe. La loi est celle de l'astre ({@code eriniumspace:environment}),
 * et vaut l'identité quand il n'en nomme aucune ; {@code zeroY} est le niveau de la mer de ce monde quand il n'en
 * déclare pas. Immuable.
 *
 * @param body  l'astre
 * @param zeroY le Y de ce monde à l'altitude zéro
 * @param law   la loi de la hauteur en blocs au-dessus de {@code zeroY} à l'altitude en mètres
 */
public record LocalAltitude(Id body, double zeroY, AltitudeLaw law) {

    /**
     * Vérifie les valeurs.
     *
     * @param body  l'astre
     * @param zeroY le Y à l'altitude zéro
     * @param law   la loi
     */
    public LocalAltitude {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(law, "law");
    }

    /**
     * {@return l'altitude en mètres de ce Y ; la hauteur au-dessus de {@code zeroY} si la loi se trompe (elle lève, ou
     * rend une valeur qui n'est pas finie)}
     *
     * @param y un Y de ce monde
     */
    public double metres(double y) {
        double height = y - zeroY;
        try {
            double altitude = law.altitude(height);
            return Double.isFinite(altitude) ? altitude : height;
        } catch (RuntimeException | LinkageError error) {
            return height;
        }
    }
}
