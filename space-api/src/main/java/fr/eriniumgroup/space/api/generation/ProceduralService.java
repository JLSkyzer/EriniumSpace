package fr.eriniumgroup.space.api.generation;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * L'univers procédural d'un serveur. Fil du serveur.
 *
 * <p>La galaxie est une grille de cellules de {@code procedural.cellLightYears} années-lumière. Une cellule
 * <b>réalisée</b> a été engendrée par un ou plusieurs générateurs : leurs systèmes et leurs astres sont dans l'univers,
 * sous la couche la plus basse (ce que le code, un data pack ou le jeu déclare avec le même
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
     * {@code procedural.maxCells}. Servent ici les générateurs de {@link #generators()} ; sans aucun, rien ne se passe et le
     * futur vaut zéro. Une cellule faite par un générateur qui ne sert plus n'est pas refaite.
     *
     * @param around      le centre
     * @param radiusCells le rayon en cellules, de 0 (la cellule du centre) à 50
     * @return le nombre de cellules réalisées par cette demande (zéro si tout l'était déjà) ; ne se {@code join()} jamais
     *         sur le fil du serveur
     * @throws IllegalArgumentException si le rayon n'est pas dans l'intervalle, ou la position est hors de la grille
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException par le futur, si aucun des générateurs demandés n'est déclaré
     *         ({@code UNREACHABLE}) : le mod est absent
     */
    CompletableFuture<Integer> realize(GalacticPos around, int radiusCells);

    /** {@return les cellules réalisées, par indices croissants ; une copie} */
    Set<GalaxyCell> realized();

    /**
     * Réalise les cellules autour d'une position avec ce générateur-là, qu'un réglage le nomme ou non, et même là où
     * d'autres ont déjà engendré quelque chose. Une cellule qu'il a déjà faite n'est pas refaite. Ce qui est fait ainsi
     * n'empêche pas les générateurs de {@link #generators()} de remplir la cellule. Pour le reste, comme
     * {@link #realize(GalacticPos, int)}.
     *
     * @param generator   le générateur
     * @param around      le centre
     * @param radiusCells le rayon en cellules, de 0 à 50
     * @return le nombre de cellules que ce générateur a réalisées par cette demande
     * @throws IllegalArgumentException si le rayon n'est pas dans l'intervalle, ou la position est hors de la grille
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException par le futur, si personne ne déclare ce générateur
     *         ({@code UNREACHABLE})
     */
    CompletableFuture<Integer> realize(Id generator, GalacticPos around, int radiusCells);

    /**
     * {@return les cellules que ce générateur a réalisées, par indices croissants ; une copie}
     *
     * @param generator le générateur
     */
    Set<GalaxyCell> realized(Id generator);

    /**
     * {@return les générateurs déclarés qui servent aux nouvelles cellules : ceux que {@code procedural.generator} nomme,
     * dans son ordre, puis les {@link SystemGenerator#automatic()}, moins ceux de {@code procedural.excludedGenerators}}
     */
    List<Id> generators();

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
