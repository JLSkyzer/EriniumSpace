package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.List;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une sorte de lieu où aller : point de Lagrange, porte de saut, champ d'astéroïdes. Le moteur fournit l'orbite, la
 * surface, le véhicule, l'objet et la région. S'enregistre sur le serveur et le client.
 *
 * <p>{@link #anchor} et {@link #name} sont <strong>appelées des deux côtés</strong>, depuis n'importe quel fil,
 * plusieurs à la fois : leur réponse ne dépend que de la clé et du contexte, sinon le client place le lieu ailleurs
 * que le serveur. Ce qui est propre à un monde va dans la clé, ou dans des composants d'astres, que le client reçoit.
 * Les autres méthodes sont appelées depuis le fil du serveur.
 */
public interface DestinationType {

    /** {@return l'identifiant du type, celui de {@link Destination#type()}} */
    Id id();

    /** {@return la version actuelle de la forme des clés ; à augmenter quand elle change} */
    default int keyVersion() {
        return 0;
    }

    /**
     * {@return la clé convertie à la version actuelle} Appliqué au chargement aux clés sauvegardées par le moteur. Si la
     * méthode lève, la clé est gardée telle quelle ; une clé d'une version plus récente que {@link #keyVersion()} n'est
     * ni convertie ni réécrite. Dans les deux cas le lieu est inatteignable.
     *
     * @param key         la clé lue
     * @param fromVersion la version sous laquelle elle a été écrite
     */
    default String upgradeKey(String key, int fromVersion) {
        return key;
    }

    /**
     * {@return la place du lieu, vide s'il n'existe plus} Un véhicule en route vers un lieu disparu reste libre là où il
     * est.
     *
     * @param key     la clé du lieu
     * @param context l'univers à l'instant demandé ; sur un client, seulement ce que le joueur en voit
     */
    Optional<Anchor> anchor(String key, MotionContext context);

    /**
     * {@return le nom du lieu}
     *
     * @param key la clé du lieu
     */
    Label name(String key);

    /**
     * {@return les lieux de ce type à proposer à ce véhicule, sur la carte par exemple} Aucun par défaut : un lieu peut
     * être atteignable sans être listé.
     *
     * @param vessel le véhicule
     */
    default List<Destination> list(Vessel vessel) {
        return List.of();
    }

    /**
     * {@return {@code true} si ce joueur peut envoyer ce véhicule en ce lieu}
     *
     * @param player le joueur
     * @param vessel le véhicule
     * @param key    la clé du lieu
     */
    default boolean allowed(ServerPlayer player, Vessel vessel, String key) {
        return true;
    }

    /**
     * {@return ce que la carte du client reçoit à propos de ce lieu}
     *
     * @param player le joueur
     * @param key    la clé du lieu
     */
    default CompoundTag clientData(ServerPlayer player, String key) {
        return new CompoundTag();
    }
}
