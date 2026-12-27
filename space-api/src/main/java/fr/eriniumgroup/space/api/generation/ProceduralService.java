package fr.eriniumgroup.space.api.generation;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * L'univers procédural d'un serveur. Fil du serveur.
 *
 * <p>La galaxie est une grille de cellules de {@code procedural.cellLightYears} années-lumière. Une cellule
 * <b>réalisée</b> a été engendrée par le générateur que {@code procedural.generator} nomme : ses systèmes et ses astres
 * sont dans l'univers, sous la couche la plus basse (ce que le code, un data pack ou le jeu déclare avec le même
 * identifiant les masque). Les astres ne sont <b>pas sauvegardés</b>, seulement la liste des cellules réalisées :
 * au redémarrage la graine les refait à l'identique.
 *
 * <p>Un astre engendré est <b>matérialisé</b> à sa première utilisation (un véhicule s'y rend, une région s'y ancre, une
 * surface y est créée) : il est alors sauvegardé tel qu'il est, avec son système et ses parents engendrés, et ne change
 * plus quand le générateur change de version. Le moteur le fait de lui-même au plus une seconde après l'usage ;
 * {@link #materialize} le fait tout de suite.
 */
public interface ProceduralService {

    /** {@return la graine de l'univers, celle d'où viennent les graines des cellules} */
    long seed();

    /** {@return le côté d'une cellule en années-lumière ({@code procedural.cellLightYears})} */
    double cellLightYears();

    /**
     * Réalise les cellules autour d'une position (la sienne comprise) qui ne le sont pas encore. Les cellules se font
     * dans l'ordre, la plus proche d'abord, {@code procedural.cellsPerTick} par tick ; tout ce qui est fait dans un tick
     * ne reconstruit l'univers qu'une fois. Le futur s'achève à la fin du tick qui fait la dernière cellule.
     *
     * <p>Sont sautées, sans erreur : une cellule dont un écouteur annule {@code ProceduralRealizeEvent} ; une cellule dont le
     * générateur a levé (réessayée au prochain démarrage seulement) ; toute cellule au-delà de
     * {@code procedural.maxCells}. Sans générateur nommé par {@code procedural.generator}, rien ne se passe et le futur vaut
     * zéro.
     *
     * @param around      le centre
     * @param radiusCells le rayon en cellules, de 0 (la cellule du centre) à 50
     * @return le nombre de cellules réalisées par cette demande (zéro si tout l'était déjà) ; ne se {@code join()} jamais
     *         sur le fil du serveur
     * @throws IllegalArgumentException si le rayon n'est pas dans l'intervalle, ou la position est hors de la grille
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException par le futur, si le réglage nomme un générateur que
     *         personne ne déclare ({@code UNREACHABLE}) : le mod est absent
     */
    CompletableFuture<Integer> realize(GalacticPos around, int radiusCells);

    /** {@return les cellules réalisées, par indices croissants ; une copie} */
    Set<GalaxyCell> realized();

    /**
     * {@return vrai si cet astre n'existe que parce qu'un générateur l'engendre : aucun data pack, mod, ni changement en jeu
     * ne l'a déclaré, posé ou retiré}
     *
     * @param body l'astre
     */
    boolean generated(Id body);

    /**
     * Copie un astre engendré, son système et ses parents engendrés dans la couche « jeu » : ils sont sauvegardés et ne
     * changent plus avec le générateur. L'univers montre exactement la même chose avant et après.
     *
     * @param body l'astre
     * @return faux si l'astre n'est pas engendré (inconnu, déclaré, déjà matérialisé ou retiré)
     */
    boolean materialize(Id body);
}
