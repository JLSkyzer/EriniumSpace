package fr.eriniumgroup.space.api;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.motion.Ref;
import net.minecraft.server.level.ServerPlayer;

/**
 * Cache à des joueurs une partie de ce qui serait envoyé à leur client : brouillard de découverte, secret militaire.
 * S'enregistre par {@code RegisterSpaceEvent.visibilityFilter}. Les véhicules, objets, régions, événements et zones ont leur
 * propre {@code visibleTo} sur leur type ; ce filtre s'y ajoute ({@link #thing}), et cache en plus des champs.
 *
 * <p>Tous les filtres doivent dire oui ; un filtre qui lève dit non. Appelé depuis le fil du serveur, et redemandé
 * régulièrement : la réponse peut changer. Ce qui est caché à un joueur ne lui est pas non plus proposé, et les
 * demandes de son client qui le visent sont refusées. Les services du serveur, eux, voient tout.
 */
public interface VisibilityFilter {
    /** Champ d'un véhicule : son propriétaire. */
    Id OWNER = new Id("eriniumspace", "owner");
    /** Champ d'un véhicule : son nom. */
    Id NAME = new Id("eriniumspace", "name");
    /** Champ d'un véhicule : son état. Caché, le client ne peut pas le situer. */
    Id STATE = new Id("eriniumspace", "state");
    /** Champ d'un véhicule : son équipage. */
    Id CREW = new Id("eriniumspace", "crew");
    /** Champ de toute chose qui a des points : ses composants et ce qu'il leur reste. */
    Id INTEGRITY = new Id("eriniumspace", "integrity");

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return {@code true} si ce joueur peut connaître ce système} Un système caché cache ses astres.
     *
     * @param player le joueur
     * @param system le système
     */
    default boolean system(ServerPlayer player, StarSystem system) {
        return true;
    }

    /**
     * {@return {@code true} si ce joueur peut connaître cet astre} Un astre caché cache ceux qui se meuvent autour de
     * lui : sans lui, leur place ne se calcule pas.
     *
     * @param player le joueur
     * @param body   l'astre
     */
    default boolean body(ServerPlayer player, Body body) {
        return true;
    }

    /**
     * {@return {@code true} si ce joueur peut recevoir ce composant}
     *
     * @param player le joueur
     * @param holder l'astre ou le système qui le porte ({@code Ref.body} ou {@code Ref.system})
     * @param key    l'identifiant du composant
     */
    default boolean component(ServerPlayer player, Ref holder, Id key) {
        return true;
    }

    /**
     * {@return {@code true} si ce joueur peut recevoir ce champ d'un véhicule qu'il voit}
     *
     * @param player le joueur
     * @param vessel le véhicule
     * @param field  {@link #OWNER}, {@link #NAME}, {@link #STATE}, {@link #CREW}, {@link #INTEGRITY}, ou un champ ajouté
     *               depuis
     */
    default boolean vesselField(ServerPlayer player, Vessel vessel, Id field) {
        return true;
    }

    /**
     * {@return {@code true} si ce joueur peut connaître cette chose} Demandé pour un véhicule, un objet, une région ou une
     * zone que son type montre déjà ({@code visibleTo}) : il faut les deux accords. Une chose cachée l'est entièrement, et un
     * objet ou une zone qui se tient à elle l'est aussi. Un véhicule ou une région qui s'y tient reste envoyé, sans sa place :
     * le cacher lui aussi se répond ici. Si une chose devient cachée, le client l'oublie à la mise à jour suivante.
     *
     * @param player le joueur
     * @param thing  la chose
     */
    default boolean thing(ServerPlayer player, Ref thing) {
        return true;
    }

    /**
     * {@return {@code true} si ce joueur peut recevoir ce champ d'une chose qu'il voit, de tout genre} Pour un véhicule,
     * {@link #vesselField} est demandé aussi.
     *
     * @param player le joueur
     * @param thing  la chose
     * @param field  {@link #INTEGRITY}, ou un champ ajouté depuis
     */
    default boolean thingField(ServerPlayer player, Ref thing, Id field) {
        return true;
    }
}
