package fr.eriniumgroup.space.core.structures;

import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.Transform;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.Objects;

/**
 * Où tombe un plan que l'on pose : le coin minimal de sa boîte une fois transformée (retournée, tournée), et cette boîte.
 * Java pur.
 */
public final class Placement {
    private Placement() {
    }

    /**
     * {@return le coin minimal de la boîte transformée du plan, tel que l'ancre donnée (ou, sans ancre, ce coin lui-même)
     * tombe sur la place voulue}
     *
     * @param plan      le plan
     * @param transform la transformation, qui n'est pas vérifiée contre le plan
     * @param anchor    le nom d'une ancre du plan, ou {@code null} pour poser le coin minimal à la place voulue
     * @param atX       x de la place voulue
     * @param atY       y de la place voulue
     * @param atZ       z de la place voulue
     * @throws IllegalArgumentException si le plan n'a pas d'ancre de ce nom
     */
    public static int[] origin(Blueprint plan, Transform transform, String anchor, int atX, int atY, int atZ) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(transform, "transform");
        if (anchor == null) {
            return new int[] {atX, atY, atZ};
        }
        int[] at = plan.anchor(anchor);
        if (at == null) {
            throw new IllegalArgumentException("the plan has no anchor named " + anchor);
        }
        int[] moved = transform.apply(plan, at[0], at[1], at[2]);
        return new int[] {atX - moved[0], atY - moved[1], atZ - moved[2]};
    }

    /**
     * {@return la boîte que le plan occupe une fois posé}
     *
     * @param plan      le plan
     * @param transform la transformation
     * @param origin    le coin minimal, comme {@link #origin} le donne
     */
    public static Box box(Blueprint plan, Transform transform, int[] origin) {
        int[] size = transform.size(plan);
        return new Box(origin[0], origin[1], origin[2], origin[0] + size[0] - 1, origin[1] + size[1] - 1,
                origin[2] + size[2] - 1);
    }
}
