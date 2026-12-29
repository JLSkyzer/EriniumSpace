package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.Modifier;
import dev.axion.api.assembly.Parameters;
import fr.eriniumgroup.space.EriniumSpace;
import java.util.HashSet;
import java.util.Set;

/**
 * La part d'un engin dans le frein de l'air qui l'entoure, posée sur ses paramètres de traînée : celle de sa coque et de
 * chaque surface portante. La fiche n'est pas touchée et les autres modificateurs restent.
 */
final class ParameterDrag {
    /** La cause sous laquelle le moteur pose ses modificateurs. */
    private static final String CAUSE = EriniumSpace.ID + ":atmosphere";
    /** La borne du schéma d'AxionEngine pour le facteur de traînée d'une surface portante. */
    private static final double MAX_SURFACE = 4;
    /** Les engins dont le refus a été dit. */
    private static final Set<java.util.UUID> REFUSED = new HashSet<>();

    private ParameterDrag() {
    }

    /**
     * Met la traînée de cet engin à {@code ratio} fois celle que lui donnent sa fiche et les autres causes ; à 1, la lui
     * rend. Un écart de moins d'un centième avec ce qui est posé ne le repose pas : chaque pose part aux joueurs.
     */
    static void scale(Assembly assembly, double ratio) {
        Parameters parameters = assembly.parameters();
        for (String name : parameters.names()) {
            boolean surface = name.startsWith("surface.") && name.endsWith(".drag");
            if (!surface && !name.equals(Parameters.AERO_DRAG)) {
                continue;
            }
            Parameters.Applied ours = parameters.modifiers(name).stream()
                    .filter(applied -> applied.modifier().cause().equals(CAUSE)).findFirst().orElse(null);
            double wanted = surface ? Math.min(MAX_SURFACE, ratio) : ratio;
            if (wanted == 1) {
                if (ours != null) {
                    parameters.remove(CAUSE, name);
                }
            } else if (ours == null || Math.abs(ours.modifier().amount() - (wanted - 1)) > 0.01 * wanted) {
                try {
                    parameters.modify(new Modifier(CAUSE, name, Modifier.Operation.MULTIPLY_TOTAL, wanted - 1));
                } catch (IllegalArgumentException refused) {
                    // La plage de réglage que sa fiche se donne : il garde alors la traînée de sa fiche.
                    parameters.remove(CAUSE, name);
                    if (REFUSED.add(assembly.id())) {
                        EriniumSpace.LOGGER.warn("AxionEngine refuses a drag of {} times on {}: {}; said once", wanted,
                                assembly.id(), refused.getMessage());
                    }
                }
            }
        }
    }
}
