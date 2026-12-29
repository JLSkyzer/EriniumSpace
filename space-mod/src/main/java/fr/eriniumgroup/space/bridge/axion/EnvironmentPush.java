package fr.eriniumgroup.space.bridge.axion;

import java.util.UUID;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import javax.annotation.Nullable;

/**
 * Ce que le moteur veut qu'AxionEngine sache de l'environnement, sans aucun de ses types : le moteur le calcule même
 * quand il n'est pas là. Une grandeur {@code NaN} n'est pas dite.
 */
public final class EnvironmentPush {
    /** Le préfixe des zones du moteur : lui seul est retiré, les zones d'un autre ne sont jamais touchées. */
    public static final String ZONE_PREFIX = "eriniumspace:zone/";

    private EnvironmentPush() {
    }

    /**
     * L'air : {@code densité·exp(−(y − referenceY) / scaleHeight)}, en blocs, et sa température.
     *
     * @param density     en kg/m³ à {@code referenceY}
     * @param referenceY  le Y de cette densité
     * @param scaleHeight la hauteur en blocs sur laquelle elle est divisée par {@code e}
     * @param temperature en kelvins
     */
    public record Air(double density, double referenceY, double scaleHeight, double temperature) {
    }

    /**
     * Ce qu'un monde entier reçoit.
     *
     * @param gravity vers le bas, en m/s² ; {@code NaN} : rien n'est dit, AxionEngine garde la sienne
     * @param still   vrai : un vent nul est dit
     * @param air     son air, ou {@code null} : rien n'est dit
     * @param wind    son vent en m/s, ou {@code null} : rien n'est dit (hors celui de {@code still})
     */
    public record World(double gravity, boolean still, @Nullable Air air, @Nullable Vec3d wind) {
        /** Rien : le monde reprend ses réglages. */
        public static final World NOTHING = new World(Double.NaN, false, null, null);
        /** Un monde de vol dont personne ne dit rien : ni pesanteur, ni vent, ni air. */
        public static final World FLIGHT = new World(0, true, new Air(0, 63, 8500, 288.15), null);
    }

    /**
     * Une zone en blocs du monde : une sphère si {@code radius} est positif, une boîte droite s'il est nul, tout le
     * monde s'il est négatif.
     *
     * @param id          son identifiant, sous {@link #ZONE_PREFIX}
     * @param priority    la plus haute est appliquée en dernier
     * @param centre      son milieu
     * @param half        la moitié des côtés d'une boîte ; nul pour une sphère
     * @param radius      le rayon d'une sphère, 0 pour une boîte, -1 pour tout le monde
     * @param gravity     vers le bas, en m/s²
     * @param density     la densité de l'air, en kg/m³
     * @param temperature en kelvins
     * @param wind        en m/s, ou {@code null}
     * @param rain        la pluie, de 0 à 1
     * @param wet         le mouillé du sol, de 0 à 1
     */
    public record Zone(String id, int priority, Vec3d centre, Vec3d half, double radius, double gravity, double density,
            double temperature, @Nullable Vec3d wind, double rain, double wet) {
    }

    /**
     * Ce qu'une synchronisation des zones d'un monde a laissé.
     *
     * @param pushed  les zones du moteur qu'AxionEngine porte
     * @param refused celles qu'il a refusées (son plafond)
     * @param pending celles qui attendent la synchronisation suivante
     * @param changed les poses faites cette fois
     */
    public record Synced(int pushed, int refused, int pending, int changed) {
        public static final Synced NONE = new Synced(0, 0, 0, 0);
    }

    /**
     * Ce qu'un monde a des zones du moteur, pour le dire.
     *
     * @param pushed       portées par AxionEngine
     * @param overLimit    laissées de côté par {@code environment.axion.maxZones}
     * @param refused      refusées par AxionEngine
     * @param hidden       cachées aux joueurs, donc pas envoyées
     * @param approximated envoyées sous une forme plus large que la leur
     * @param waiting      celles qui attendent leur tour ({@code environment.axion.maxChangesPerRefresh})
     */
    public record Status(int pushed, int overLimit, int refused, int hidden, int approximated, int waiting) {
        public static final Status NONE = new Status(0, 0, 0, 0, 0, 0);
    }

    /**
     * La pesanteur d'un astre sur un engin en vol.
     *
     * @param body         l'astre visé
     * @param acceleration dans le repère du monde de vol, en m/s²
     */
    public record Radial(Id body, Vec3d acceleration) {
    }

    /** Un engin d'AxionEngine, avec le véhicule du moteur qu'il est, {@code null} s'il n'en est pas un. */
    public record Craft(UUID id, @Nullable UUID vessel, Vec3d at) {
    }
}
