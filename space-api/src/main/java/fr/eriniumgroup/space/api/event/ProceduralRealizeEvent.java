package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une cellule de la galaxie va être engendrée par {@code ProceduralService.realize} (ou par le moteur autour des joueurs,
 * {@code procedural.autoRadius}). Publié sur le fil du serveur, avant que le générateur ne soit appelé : l'annuler saute
 * la cellule, qui n'est pas retenue et ne sera redemandée qu'après un redémarrage. Un écouteur qui lève saute aussi la
 * cellule. Il est publié une fois par cellule, par générateur et par démarrage : annuler ne saute que ce générateur-là.
 */
@Cancelable
public class ProceduralRealizeEvent extends Event {

    private final GalaxyCell cell;
    private final Id generator;

    /**
     * Construit par le moteur.
     *
     * @param cell      la cellule
     * @param generator le générateur qui l'engendrerait
     */
    public ProceduralRealizeEvent(GalaxyCell cell, Id generator) {
        this.cell = Objects.requireNonNull(cell, "cell");
        this.generator = Objects.requireNonNull(generator, "generator");
    }

    /** {@return la cellule} */
    public GalaxyCell cell() {
        return cell;
    }

    /** {@return le générateur qui l'engendrerait} */
    public Id generator() {
        return generator;
    }
}
