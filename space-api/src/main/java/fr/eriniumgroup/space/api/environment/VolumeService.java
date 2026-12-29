package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.core.Owner;
import java.util.Collection;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Les volumes étanches : des pièces dont les blocs retiennent l'air (voir {@link AirtightRule}), à qui l'on donne leurs
 * propres conditions. Un volume pressurisé est une zone de type {@link EnvironmentOverride#TYPE} et de forme
 * {@code eriniumspace:cells}, sauvegardée avec les autres. Elle suit ses blocs : {@code ZoneService.move} et
 * {@code setShape} la refusent ({@code NOT_ALLOWED}), {@code setData} change ses conditions et la laisse volume.
 *
 * <p>Il est recontrôlé toutes les {@code environment.volume.recheckSeconds} secondes, et peu après qu'un bloc est cassé
 * ou posé dans sa boîte (pas plus souvent que {@code environment.volume.minRecheckTicks}). Un piston, une explosion, un
 * fluide ou une porte ne sont vus qu'au recontrôle suivant, ou dès qu'un mod le demande ({@link #recheck}). Un tick ne recontrôle pas plus de
 * {@code environment.volume.blocksPerTick} blocs, plus le volume commencé : les autres attendent. Un volume dont les
 * chunks ne sont pas chargés garde son état ; rien n'est jamais chargé pour lui.
 *
 * <p>Percé, ou devenu trop grand, il garde ses blocs et sa gravité, mais sa pression va vers celle du dehors à
 * {@code environment.volume.leakPerSecond} kPa par seconde ; sa composition et sa température tiennent tant qu'il reste
 * un écart, puis celles du dehors reviennent. Réparé, il retrouve ses conditions aussitôt : un mod qui veut faire payer
 * l'air libère le volume à {@code LEAKING} et le pressurise de nouveau. Un volume agrandi ou réduit, toujours étanche,
 * change de forme en même temps.
 *
 * <p>Pour le fil du serveur.
 */
public interface VolumeService {

    /**
     * {@return l'air autour de ce bloc} Rien n'est créé ni chargé.
     *
     * @param level  le monde
     * @param inside un bloc de la pièce, pas un bloc plein
     * @throws IllegalArgumentException si ce bloc retient l'air par toutes ses faces
     */
    Volume detect(ServerLevel level, BlockPos inside);

    /**
     * Donne à la pièce ses propres conditions, gravité comprise. Seul ce que {@code environment} dit est imposé (voir
     * {@link Environment#says}) : partir de {@code environment().at(level, inside).toBuilder()} reprend les grandeurs
     * dites à cet endroit et laisse les autres au lieu.
     *
     * @param level       le monde
     * @param inside      un bloc de la pièce
     * @param environment les conditions dedans
     * @return la zone du volume
     * @throws IllegalArgumentException si le bloc est plein
     * @throws IllegalStateException    si la pièce n'est pas étanche
     * @throws RuntimeException         refus du moteur si le nombre de zones est atteint
     */
    Zone pressurize(ServerLevel level, BlockPos inside, Environment environment);

    /**
     * La même, pour un propriétaire : elle compte dans ses {@code environment.zones.maxPerOwner}.
     *
     * @param owner       le propriétaire
     * @param level       le monde
     * @param inside      un bloc de la pièce
     * @param environment les conditions dedans
     * @return la zone du volume
     */
    Zone pressurize(Owner owner, ServerLevel level, BlockPos inside, Environment environment);

    /**
     * Change les conditions d'un volume, sans toucher à son état.
     *
     * @param volume      la zone du volume
     * @param environment les conditions dedans
     * @return la zone changée
     * @throws IllegalArgumentException si la zone n'est pas un volume
     */
    Zone setEnvironment(Zone volume, Environment environment);

    /**
     * Retire un volume.
     *
     * @param volume la zone du volume
     * @throws IllegalArgumentException si la zone n'est pas un volume
     */
    void release(Zone volume);

    /**
     * Recontrôle ce volume tout de suite, hors du budget du tick, et applique ce qu'il trouve : {@code leaking}, la forme
     * et les {@link VolumeEvent} sont à jour au retour.
     *
     * @param volume la zone du volume
     * @return ce qui a été trouvé ; vide si les chunks du volume ne sont pas chargés : il garde son état
     * @throws IllegalArgumentException si la zone n'est pas un volume
     */
    Optional<Volume> recheck(Zone volume);

    /**
     * Marque à revoir les volumes dont la boîte contient ce bloc ou le touche, comme un bloc cassé : pour un changement
     * que le moteur ne voit pas (la porte d'un mod, un piston). Le contrôle suit, pas avant
     * {@code environment.volume.minRecheckTicks} depuis le précédent.
     *
     * @param level le monde
     * @param pos   le bloc changé
     * @return le nombre de volumes à revoir
     */
    int recheck(ServerLevel level, BlockPos pos);

    /** {@return les volumes pressurisés} */
    Collection<Zone> volumes();

    /**
     * {@return {@code true} si le dernier contrôle l'a trouvé percé}
     *
     * @param volume la zone du volume
     * @throws IllegalArgumentException si la zone n'est pas un volume
     */
    boolean leaking(Zone volume);
}
