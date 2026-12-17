package fr.eriniumgroup.space.api.storage;

import fr.eriniumgroup.space.core.Id;
import java.util.function.Consumer;

/** Le stockage offert aux mods. */
public interface SpaceStorage {

    /**
     * {@return une table ; elle existe dès qu'on y écrit}
     *
     * @param id son identifiant, dans l'espace de noms du mod
     */
    SpaceTable table(Id id);

    /**
     * Exécute des écritures qui forment un tout. Si {@code work} lève, aucune écriture faite par le lot n'est
     * conservée et l'exception remonte.
     *
     * @param durability quand le lot doit être sur disque
     * @param work       les écritures
     */
    void batch(Durability durability, Consumer<StorageBatch> work);

    /** Écrit maintenant tout ce qui attend. */
    void flush();
}
