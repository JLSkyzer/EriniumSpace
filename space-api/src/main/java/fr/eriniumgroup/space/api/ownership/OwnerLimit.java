package fr.eriniumgroup.space.api.ownership;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import java.util.OptionalInt;
import net.minecraft.server.MinecraftServer;

/**
 * Combien de choses un propriétaire peut avoir, décidé par un mod : par équipe, par propriétaire, par grade d'un autre
 * mod, par ce qu'on veut. Se déclare avec {@code RegisterSpaceEvent.ownerLimit}.
 *
 * <p>Le premier de ceux qui répondent l'emporte, dans l'ordre des identifiants. Ensuite viennent, pour un joueur : le
 * grade d'Erinium Rank Renewed (véhicules et régions), puis la permission de Forge
 * {@code eriniumspace.limit.<sorte>} (un nœud entier qu'un gestionnaire de permissions peut fixer), et enfin le réglage
 * du serveur. Appelé sur le fil du serveur, à chaque création : sans calcul lourd.
 */
@FunctionalInterface
public interface OwnerLimit {
    /** Les véhicules. */
    Id VESSELS = new Id("eriniumspace", "vessels");
    /** Les régions. */
    Id REGIONS = new Id("eriniumspace", "regions");
    /** Les zones. */
    Id ZONES = new Id("eriniumspace", "zones");
    /**
     * Les chunks tenus chargés ({@code ChunkHoldService}). Le propriétaire est alors l'UUID donné à la prise, présenté
     * comme un joueur ({@link Owner#player}).
     */
    Id CHUNKS = new Id("eriniumspace", "chunks");
    /** Les poses et déplacements de constructions en cours en même temps, pour le joueur qui les demande. */
    Id STRUCTURE_JOBS = new Id("eriniumspace", "structure_jobs");

    /**
     * {@return le plafond de ce propriétaire} Vide : pas d'avis, le suivant décide. Négatif : aucune limite. Zéro : rien
     * de cette sorte.
     *
     * @param server le serveur
     * @param kind   la sorte de chose comptée, une des constantes de cette interface
     * @param owner  le propriétaire
     */
    OptionalInt limit(MinecraftServer server, Id kind, Owner owner);
}
