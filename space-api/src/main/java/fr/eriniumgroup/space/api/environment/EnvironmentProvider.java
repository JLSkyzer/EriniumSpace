package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Modifie les conditions : base pressurisée, champ de gravité, nuage radioactif. Les fournisseurs s'appliquent l'un
 * après l'autre, par priorité croissante, le dernier ayant le dernier mot, après les couches du moteur (voir
 * {@link EnvironmentService}). Déclaré par {@code RegisterSpaceEvent.environmentProvider}.
 *
 * <p>Seul ce qu'il change compte comme dit : rendre {@code current}, ou {@code current.toBuilder()} avec quelques
 * valeurs changées, ne dit rien des autres. Une valeur impossible (pas un nombre, pression négative) est ignorée, et un
 * fournisseur qui lève est ignoré pour ce point et noté une fois dans le journal. Il peut demander les conditions
 * d'un autre bloc ; des demandes emboîtées les unes dans les autres sont refusées au-delà de la huitième.
 *
 * <p>Avec AxionEngine, un monde entier est aussi demandé, tous les {@code environment.sampleTicks}, et c'est
 * {@link #applyToWorld} qui y répond : ce qu'il dit d'un bloc n'est jamais donné au monde entier. La pesanteur radiale
 * d'un monde de vol demande {@link #apply(Pose, Environment)} en la place de chaque engin en vol.
 */
public interface EnvironmentProvider {

    /** {@return son identifiant} */
    Id id();

    /** {@return sa priorité, lue une fois} */
    default int priority() {
        return 0;
    }

    /**
     * {@return les conditions en ce bloc ; {@code current} s'il n'a rien à y changer}
     *
     * @param level   le monde
     * @param pos     le bloc
     * @param current ce que disent les précédents
     */
    Environment apply(ServerLevel level, BlockPos pos, Environment current);

    /**
     * {@return les conditions de ce monde tout entier} ce qu'un mod déclare valoir partout : AxionEngine n'en a qu'une
     * pesanteur et qu'un air par monde. Par défaut {@code current} : rien de local n'est pris pour le monde. {@code pos}
     * est le point où le moteur lit le monde (le milieu d'un monde de vol, l'arrivée d'une surface à plusieurs hauteurs
     * pour son air, sinon {@code (0, niveau de la mer, 0)}) ; il peut être dans un chunk qui n'est pas chargé, et la
     * réponse ne doit pas en charger un.
     *
     * @param level   le monde
     * @param pos     le point lu
     * @param current ce que disent les précédents pour ce monde
     */
    default Environment applyToWorld(ServerLevel level, BlockPos pos, Environment current) {
        return current;
    }

    /**
     * {@return les conditions en ce point de l'espace}
     *
     * @param pose    le point
     * @param current ce que disent les précédents
     */
    default Environment apply(Pose pose, Environment current) {
        return current;
    }
}
