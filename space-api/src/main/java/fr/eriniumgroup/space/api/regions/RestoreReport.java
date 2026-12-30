package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.core.Notice;
import java.util.List;

/**
 * Ce qu'une remise en état a fait.
 *
 * @param placed   les blocs reposés ou remis dans leur état
 * @param kept     les places où un autre bloc a été laissé
 * @param problems ce qui n'a pas pu être relu
 */
public record RestoreReport(int placed, int kept, List<Notice> problems) {

    /**
     * Copie la liste.
     *
     * @param placed   les blocs reposés ou remis dans leur état
     * @param kept     les places où un autre bloc a été laissé
     * @param problems ce qui n'a pas pu être relu
     */
    public RestoreReport {
        problems = List.copyOf(problems);
    }
}
