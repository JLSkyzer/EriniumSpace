package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Les zones du serveur. */
public interface ZoneService {

    /**
     * {@return la zone créée}
     *
     * @param type  son type
     * @param at    sa place
     * @param shape sa forme
     * @param data  ses données, copiées
     */
    Zone create(Id type, Anchor at, ZoneShape shape, CompoundTag data);

    /**
     * {@return la zone de cet identifiant}
     *
     * @param id l'identifiant
     */
    Optional<Zone> get(UUID id);

    /** {@return toutes les zones} */
    Collection<Zone> all();

    /**
     * {@return les zones qui contiennent ce point}
     *
     * @param position le point
     */
    Collection<Zone> at(SpacePos position);

    /**
     * {@return la zone déplacée}
     *
     * @param id la zone
     * @param at sa nouvelle place
     */
    Zone move(UUID id, Anchor at);

    /**
     * {@return la zone redessinée}
     *
     * @param id    la zone
     * @param shape sa nouvelle forme
     */
    Zone setShape(UUID id, ZoneShape shape);

    /**
     * {@return la zone avec ces données}
     *
     * @param id   la zone
     * @param data les données, copiées
     */
    Zone setData(UUID id, CompoundTag data);

    /**
     * Retire une zone.
     *
     * @param id la zone
     */
    void remove(UUID id);
}
