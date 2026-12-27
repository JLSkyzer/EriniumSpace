package fr.eriniumgroup.space.api.generation;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.core.generation.GenerationContext;
import java.util.List;

/**
 * Ce qui engendre les systèmes d'une cellule de la galaxie. Un mod en déclare par {@code RegisterSpaceEvent}, et le
 * réglage {@code procedural.generator} choisit celui qui sert aux nouvelles cellules.
 *
 * <p><b>Un générateur est une fonction pure</b> : les mêmes arguments donnent les mêmes systèmes, sur toute machine et
 * dans tout ordre. C'est ce qui permet de ne pas sauvegarder ses astres (la graine les refait au redémarrage). Il ne lit ni
 * l'heure, ni le monde, ni un hasard autre que {@link GenerationContext#random()}, et il ne garde rien d'un appel à
 * l'autre.
 *
 * <p>{@link #id()} est le nom que le réglage et la sauvegarde donnent au générateur ; {@link #dataVersion()}, la
 * version de sa façon d'engendrer : quand elle change, les astres que personne n'a utilisés changent avec elle, ceux
 * qu'un joueur a utilisés (véhicule arrivé, surface créée, région posée) sont <b>matérialisés</b> et ne changent plus.
 * Un générateur qui lève est sauté pour cette cellule seulement : l'exception est journalisée, la partie continue.
 */
public interface SystemGenerator extends DataType {

    /**
     * {@return les systèmes de cette cellule et leurs astres, vide pour une cellule sans étoile}
     *
     * @param context la cellule, sa graine, son hasard et le moyen de nommer ce qu'on engendre
     */
    List<Generated> generate(GenerationContext context);
}
