package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;

/**
 * Un véhicule à créer. Donner sa place ({@link #at}, {@link #free} ou {@link #landed}, la dernière dite l'emporte), puis
 * {@link #create}. Ne sert qu'une fois.
 */
public interface VesselRequest {

    /**
     * {@return cette demande}
     *
     * @param owner le propriétaire, {@code null} pour aucun, le défaut
     */
    VesselRequest owner(@Nullable Owner owner);

    /**
     * {@return cette demande}
     *
     * @param name le nom ; par défaut la clé {@code vessel.<namespace>.<chemin>} du type
     */
    VesselRequest name(Label name);

    /**
     * {@return cette demande} Le véhicule apparaît à l'arrêt en ce lieu.
     *
     * @param destination le lieu
     */
    VesselRequest at(Destination destination);

    /**
     * {@return cette demande} Le véhicule apparaît abandonné à ce mouvement.
     *
     * @param anchor la place qu'il suit
     */
    VesselRequest free(Anchor anchor);

    /**
     * {@return cette demande} Le véhicule apparaît dans un état du mod.
     *
     * @param state son état
     */
    VesselRequest state(VesselState.Custom state);

    /**
     * {@return cette demande} Le véhicule apparaît dans le monde d'une surface.
     *
     * @param body    l'astre
     * @param surface la surface
     * @param at      la place dans le monde
     */
    VesselRequest landed(Id body, Id surface, WorldPos at);

    /**
     * {@return cette demande}
     *
     * @param data les données du mod, copiées ; {@code VesselCreateEvent} les voit
     */
    VesselRequest data(CompoundTag data);

    /**
     * {@return le véhicule créé ; en cas de refus rien n'est créé}
     *
     * @throws IllegalStateException                           si la place n'a pas été donnée
     * @throws IllegalArgumentException                        si le type, le lieu, l'astre ou la surface est inconnu,
     *                                                         ou la place hors de la surface
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si la limite par propriétaire est atteinte ou si un mod
     *                                                         annule
     */
    Vessel create();
}
