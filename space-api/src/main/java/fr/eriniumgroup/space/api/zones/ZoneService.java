package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * Les zones du serveur. Les méthodes qui changent une zone lèvent {@link IllegalArgumentException} si elle n'existe pas,
 * et {@link fr.eriniumgroup.space.api.SpaceRefusedException} ({@code NOT_ALLOWED}) pour une zone de data pack.
 * Les listes vont de la plus petite zone à la plus grande, puis par identifiant.
 */
public interface ZoneService {

    /**
     * {@return la zone créée}
     *
     * @param type  son type
     * @param at    sa place
     * @param shape sa forme
     * @param data  ses données, copiées
     * @throws IllegalArgumentException si le type ou la sorte de forme n'est pas déclaré, ou la forme illisible
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code LIMIT_REACHED} au-delà de
     *         {@code environment.zones.maxTotal}
     */
    Zone create(Id type, Anchor at, ZoneShape shape, CompoundTag data);

    /**
     * {@return la zone créée pour ce propriétaire} Comme {@link #create(Id, Anchor, ZoneShape, CompoundTag)}, avec en
     * plus la limite {@code environment.zones.maxPerOwner}.
     *
     * @param owner à qui elle est
     * @param type  son type
     * @param at    sa place
     * @param shape sa forme
     * @param data  ses données, copiées
     */
    Zone create(Owner owner, Id type, Anchor at, ZoneShape shape, CompoundTag data);

    /**
     * {@return la zone de cet identifiant}
     *
     * @param id l'identifiant
     */
    Optional<Zone> get(UUID id);

    /** {@return toutes les zones} */
    Collection<Zone> all();

    /**
     * {@return les zones qui contiennent ce point de l'espace} Les zones fixées à un monde n'en font pas partie.
     *
     * @param position le point
     */
    Collection<Zone> at(SpacePos position);

    /**
     * {@return les zones qui contiennent le centre de ce bloc} : celles fixées à ce monde, et celles de l'espace qui
     * contiennent sa place dans l'univers quand il en a une (le centre de l'astre pour une surface).
     *
     * @param level le monde
     * @param pos   le bloc
     */
    List<Zone> at(ServerLevel level, BlockPos pos);

    /**
     * {@return les joueurs et les véhicules qui étaient dedans au dernier relevé} Voir {@link ZoneType}.
     *
     * @param zone la zone
     */
    Set<UUID> occupants(Zone zone);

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
     * {@return la zone avec ces données} Un volume pressurisé garde son propre état, sous la clé {@code volume},
     * quelles que soient les données.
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
