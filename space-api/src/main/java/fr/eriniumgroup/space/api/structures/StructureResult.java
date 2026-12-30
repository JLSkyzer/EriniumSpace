package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Notice;
import java.util.List;
import java.util.Objects;

/**
 * Ce qu'une pose ou un déplacement a fait.
 *
 * @param placed   le nombre de blocs posés, hors air : ce que {@link BlueprintInfo#blocks()} compte dans le plan, moins ce qui
 *                 n'a pas pu l'être (blocs inconnus)
 * @param replaced le nombre de places où un bloc qui n'était pas de l'air a été remplacé (par un bloc ou par de l'air)
 * @param entities le nombre d'entités créées, chacune avec un nouvel identifiant
 * @param skipped  ce que le travail n'a <b>pas</b> posé, traduisible : blocs ou entités d'un type que ce serveur ne connaît
 *                 pas (un mod absent), laisses qui ne se portent pas, entités qui n'ont pas pu être créées ; vide si rien n'a
 *                 été laissé de côté (copie non modifiable)
 */
public record StructureResult(int placed, int replaced, int entities, List<Notice> skipped) {
    /**
     * Copie {@code skipped}.
     *
     * @param placed   le nombre de blocs posés
     * @param replaced le nombre de blocs remplacés
     * @param entities le nombre d'entités créées
     * @param skipped  ce qui a été laissé de côté
     */
    public StructureResult {
        Objects.requireNonNull(skipped, "skipped");
        skipped = List.copyOf(skipped);
    }
}
