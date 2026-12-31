package fr.eriniumgroup.space.api.objects;

import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;

/**
 * Les objets libres du serveur. Les méthodes qui changent un objet lèvent {@link IllegalArgumentException} s'il
 * n'existe pas.
 */
public interface ObjectService {

    /**
     * {@return l'objet créé}
     *
     * @param type     son type
     * @param at       sa place
     * @param data     les données du mod, copiées
     * @param lifetime sa durée de vie en secondes d'univers, {@link Double#POSITIVE_INFINITY} pour toujours
     * @throws IllegalArgumentException                        si le type est inconnu ou la durée n'est pas positive
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si un mod annule
     */
    SpaceObject spawn(Id type, Anchor at, CompoundTag data, double lifetime);

    /**
     * {@return l'objet de cet identifiant}
     *
     * @param id l'identifiant
     */
    Optional<SpaceObject> get(UUID id);

    /** {@return tous les objets} */
    Collection<SpaceObject> all();

    /**
     * {@return les objets à cette distance d'un point, maintenant}
     *
     * @param centre le point
     * @param radius la distance en mètres
     * @param types  les types voulus
     */
    Collection<SpaceObject> within(SpacePos centre, double radius, Predicate<Id> types);

    /**
     * {@return l'objet déplacé} Il a sauté là : il n'a rien heurté en chemin.
     *
     * @param id l'objet
     * @param at sa nouvelle place
     */
    SpaceObject move(UUID id, Anchor at);

    /**
     * {@return l'objet déplacé} Un mod qui l'anime lui-même, place après place, dit ici que ce sont des trajets : il heurte
     * alors ce qui se trouve sur sa route.
     *
     * @param id  l'objet
     * @param at  sa nouvelle place
     * @param how un trajet ou un saut
     */
    default SpaceObject move(UUID id, Anchor at, Displacement how) {
        return move(id, at);
    }

    /**
     * {@return l'objet avec ces données, à la version actuelle de son type}
     *
     * @param id   l'objet
     * @param data les données, copiées
     */
    SpaceObject setData(UUID id, CompoundTag data);

    /**
     * {@return l'objet passé à un propriétaire}
     *
     * @param id    l'objet
     * @param owner le propriétaire, {@code null} pour aucun
     */
    SpaceObject transfer(UUID id, @Nullable Owner owner);

    /**
     * {@return l'objet avec une nouvelle durée de vie, comptée de maintenant}
     *
     * @param id       l'objet
     * @param lifetime en secondes d'univers, {@link Double#POSITIVE_INFINITY} pour toujours
     */
    SpaceObject setLifetime(UUID id, double lifetime);

    /**
     * Retire un objet. Sans effet s'il n'existe pas. {@link fr.eriniumgroup.space.api.event.ObjectRemoveEvent} demande avant,
     * {@link fr.eriniumgroup.space.api.event.ObjectRemovedEvent} dit après, une fois le lot en cours acquis.
     *
     * @param id l'objet
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si un mod annule
     */
    void remove(UUID id);
}
