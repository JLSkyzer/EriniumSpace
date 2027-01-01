package fr.eriniumgroup.space.bridge.axion;

import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.world.entity.Entity;

/** Ce qu'il est arrivé aux engins depuis la dernière fois, dit au moteur hors des écouteurs d'AxionEngine. */
public interface BodyChanges {

    /**
     * Un engin est apparu ou vient d'être relu.
     *
     * @param vessel le véhicule dont il porte la marque, vide s'il n'est pas des nôtres
     * @param loaded vrai s'il est relu du disque, faux s'il vient d'être fait ou arrive d'un autre monde
     */
    void appeared(PilotableBody body, Optional<UUID> vessel, boolean loaded);

    /**
     * Un engin est apparu à cette place, qu'il soit encore chargé ou non : un engin parti loin ou dans un autre monde
     * n'est parfois plus lisible quand on l'apprend.
     *
     * @param loaded comme pour {@link #appeared}
     */
    void moved(UUID key, WorldPos at, boolean loaded);

    /**
     * Un engin a quitté un monde. Déchargé, parti dans un autre monde ou monde fermé, il n'est pas détruit : son lien et
     * l'état du véhicule restent, seul ce corps-là est lâché.
     *
     * @param leaving   l'entité qui quitte le monde : un autre objet du même engin peut déjà l'y remplacer
     * @param last      sa dernière place, ou celle où il est arrivé s'il a changé de monde
     * @param destroyed faux s'il n'est que déchargé ou parti dans un autre monde
     */
    void gone(UUID key, Entity leaving, WorldPos last, boolean destroyed);

    /**
     * Un bout d'amarrage : l'engin, son véhicule, et sa prise.
     *
     * @param key    l'identifiant de l'engin
     * @param vessel le véhicule dont il porte la marque, vide si l'engin n'est pas des nôtres ou n'a plus de marque
     * @param socket la prise
     */
    record End(UUID key, Optional<UUID> vessel, String socket) {
    }

    /**
     * AxionEngine a défait un amarrage que le moteur n'a pas défait lui-même : un geste, une traction trop forte, un
     * engin retiré.
     *
     * @param from  le bout d'où il partait
     * @param to    l'autre bout, {@code null} pour un ancrage ou si l'autre engin a disparu
     * @param cause {@code detached}, {@code broken}, {@code misaligned}, {@code magnet_off} ou {@code removed}
     */
    void linkEnded(End from, @Nullable End to, String cause);

    /** AxionEngine a posé un amarrage que le moteur n'a pas posé lui-même : un geste, un autre mod. */
    void linkMade(End from, @Nullable End to);
}
