package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.coordinates.Pose;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Les conditions en un point, obtenues par couches appliquées l'une après l'autre, la dernière ayant le dernier mot :
 *
 * <ol>
 * <li>{@code eriniumspace:body}, priorité -1000 : ce que dit l'astre. Sur sa surface, sa gravité, et, s'il déclare un
 * {@link BodyEnvironment}, son air, sa température et son rayonnement. Dans l'espace (engin en vol, région ancrée,
 * {@link #at(Pose)}), la gravité de l'astre qui domine, son air s'il en déclare un, et le vide sinon ;</li>
 * <li>{@code eriniumspace:region}, priorité -500 : ce que disent les types des régions qui couvrent le bloc
 * ({@code RegionType.environment}), la plus intérieure en dernier ;</li>
 * <li>{@code eriniumspace:zone}, priorité -250 : ce que disent les zones {@link EnvironmentOverride} qui contiennent
 * le point, et celles des types de zone qui modifient les conditions ({@code ZoneType.environment}), de la plus faible à
 * la plus forte ({@code Zone.priority}, puis la plus petite) ; les volumes étanches de {@link VolumeService} en
 * sont ;</li>
 * <li>les {@link EnvironmentProvider} des mods, par priorité puis identifiant, priorité 0 par défaut.</li>
 * </ol>
 *
 * <p>Le réglage {@code environment.disabledProviders} coupe n'importe laquelle de ces couches, celles du moteur
 * comprises. Une grandeur dont personne n'a rien dit vaut zéro : {@link #explain} dit qui a dit quoi. Dans un monde qui
 * n'est ni la surface d'un astre ni un lieu de l'espace, le moteur ne dit rien.
 *
 * <p>Les réponses par bloc sont gardées {@code environment.sampleTicks} ticks. Pour le fil du serveur.
 */
public interface EnvironmentService {

    /**
     * {@return les conditions en ce bloc}
     *
     * @param level le monde
     * @param pos   le bloc
     */
    Environment at(ServerLevel level, BlockPos pos);

    /**
     * {@return les conditions en ce point de l'espace}
     *
     * @param pose le point
     */
    Environment at(Pose pose);

    /**
     * {@return qui a dit quoi en ce bloc, dans l'ordre des couches} Seules les couches qui ont changé quelque chose y
     * figurent ; la dernière contribution porte les conditions de {@link #at(ServerLevel, BlockPos)}.
     *
     * @param level le monde
     * @param pos   le bloc
     */
    List<Contribution> explain(ServerLevel level, BlockPos pos);

    /**
     * {@return qui a dit quoi en ce point de l'espace, dans l'ordre des couches}
     *
     * @param pose le point
     */
    List<Contribution> explain(Pose pose);

    /**
     * Oublie les réponses gardées. Un mod dont le fournisseur change de réponse (une base qu'on pressurise) l'appelle
     * pour que cela se voie tout de suite, au lieu d'au plus {@code environment.sampleTicks} ticks plus tard. Les
     * changements de régions, de zones, d'astres et de réglages l'oublient d'eux-mêmes.
     */
    void invalidate();

    /**
     * {@return la dose de rayonnement reçue, en sieverts} Zéro pour qui n'a rien reçu. Elle est comptée tant que le
     * réglage {@code environment.apply.radiation} agit, sauvegardée, et décroît de
     * {@code environment.radiation.decayPerHour} tant que le serveur tourne.
     *
     * @param subject l'UUID du joueur, ou l'identifiant du véhicule
     */
    double dose(UUID subject);

    /**
     * Remplace la dose d'un sujet : un soin, une décontamination, une exposition qu'un mod compte lui-même. Ramenée à
     * {@code environment.radiation.maxDose}.
     *
     * @param subject  l'UUID du joueur, ou l'identifiant du véhicule
     * @param sieverts la dose, positive ou nulle
     * @return faux si son enregistrement est illisible : rien n'est changé
     * @throws IllegalArgumentException si la valeur est négative ou n'est pas un nombre fini
     */
    boolean setDose(UUID subject, double sieverts);
}
