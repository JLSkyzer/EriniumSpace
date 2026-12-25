package fr.eriniumgroup.space.api.chunks;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Des chunks tenus chargés sans joueur : une usine, une station, une base qui doit tourner quand personne n'est là
 * (L21). Fil du serveur.
 *
 * <p>Une prise est un rectangle de chunks d'un monde. Le moteur la garde dans un registre écrit sur le disque, et pose
 * pour chaque chunk un billet de {@code ForgeChunkManager} (mod {@code eriniumspace}, propriétaire = l'identifiant de la
 * prise), ce que Forge sait faire durer. Il ne touche jamais à {@code /forceload}, que les opérateurs gardent.
 *
 * <h2>Ce que le moteur garantit</h2>
 * <ul>
 * <li><b>Une prise survit au redémarrage</b> : les billets sont relus avec le monde, et ceux que le registre ne connaît
 * pas (un arrêt brutal entre le billet et le registre) sont retirés avant d'être rendus à Minecraft. Une prise dont le
 * billet manque est reposée.</li>
 * <li><b>Un monde déchargé garde ses prises</b>, suspendues : elles sont reposées quand il revient. Un monde qui a des
 * prises ne se décharge pas ({@code DimensionService.unload} rend {@code false}) ; le retirer les relâche.</li>
 * <li><b>Les plafonds</b> {@code chunks.maxPerOwner} et {@code chunks.maxTotal} comptent des chunks, pas des prises.</li>
 * <li><b>Un mod qui disparaît laisse ses prises</b> jusqu'à leur échéance ; les opérateurs les voient par
 * {@code /space holds} et les relâchent.</li>
 * </ul>
 *
 * <p>Un chunk tenu garde aussi chargés les chunks qui l'entourent (à deux chunks, niveau d'un chunk forcé de Forge : observé,
 * un chunk voisin ne se décharge pas) : les plafonds comptent les chunks demandés, pas ceux qui sont en mémoire.
 * Un chunk tenu coûte de la mémoire, et ses ticks s'il les reçoit : les plafonds sont des réglages, pas des promesses.
 */
public interface ChunkHoldService {

    /**
     * {@return une demande de prise dans ce monde, à compléter}
     *
     * @param dimension le monde, qui doit être chargé au moment de {@link ChunkHoldRequest#hold}
     */
    ChunkHoldRequest request(Id dimension);

    /**
     * {@return la prise de cet identifiant}
     *
     * @param id l'identifiant
     */
    Optional<ChunkHold> get(UUID id);

    /** {@return toutes les prises, tous mondes confondus} */
    List<ChunkHold> all();

    /**
     * {@return les prises de ce propriétaire}
     *
     * @param owner le propriétaire
     */
    List<ChunkHold> heldBy(UUID owner);

    /**
     * Relâche une prise : le registre l'oublie, puis ses billets sont retirés (ceux d'un monde absent le seront quand il
     * sera rouvert). Sans effet si elle n'existe pas.
     *
     * @param id la prise
     */
    void release(UUID id);

    /**
     * Relâche toutes les prises d'un propriétaire. Sans effet s'il n'en a pas.
     *
     * @param owner le propriétaire
     */
    void releaseAll(UUID owner);
}
