/**
 * L'API d'Erinium Space. Un mod déclare son contenu avec {@link fr.eriniumgroup.space.api.RegisterSpaceEvent}, puis
 * agit sur le serveur par {@link fr.eriniumgroup.space.api.SpaceApi}. Le client a son propre paquet,
 * {@code api.client}.
 *
 * <h2>Fils</h2>
 * Les services s'emploient depuis le fil du serveur ; ailleurs ils lèvent {@link IllegalStateException}. Seul
 * l'instantané rendu par {@code SpaceService.universe()} se lit depuis n'importe quel fil. Les événements Forge de
 * {@code api.event} sont publiés sur le bus {@code MinecraftForge.EVENT_BUS}, depuis le fil du serveur sauf mention.
 *
 * <h2>Des deux côtés</h2>
 * Ce que le client calcule lui-même doit rendre la même réponse qu'au serveur : {@code MotionType},
 * {@code TrajectoryPlanner.position} et {@code DestinationType.anchor}. Ce code ne dépend que de ses paramètres et du
 * contexte, ne garde pas d'état modifiable partagé et peut être appelé de plusieurs fils à la fois.
 *
 * <h2>Ce que les clients reçoivent</h2>
 * Les règles de visibilité et les méthodes {@code clientData} ne font que répondre : sans effet de bord. Le moteur les
 * appelle quand il veut et autant qu'il veut, sans promettre ni ordre, ni nombre, ni le tick ; les joueurs ne sont pas
 * tous servis au même.
 *
 * <h2>Erreurs</h2>
 * <ul>
 * <li>{@link IllegalStateException} : mauvais fil, moteur endormi, identifiant enregistré deux fois ;</li>
 * <li>{@link IllegalArgumentException} : identifiant inconnu ou argument invalide ;</li>
 * <li>{@link fr.eriniumgroup.space.api.SpaceRefusedException} : une règle ou un mod refuse.</li>
 * </ul>
 * Quand le code d'un mod lève une exception, elle est journalisée avec l'identifiant en cause et le serveur continue ;
 * s'il s'agissait d'une protection, d'une visibilité ou d'une autorisation, la réponse est non.
 *
 * <h2>Ce qui est conservé</h2>
 * Les véhicules, objets, régions, zones et événements d'un type inconnu (mod retiré) restent sauvegardés tels quels et
 * reviennent avec le mod.
 */
package fr.eriniumgroup.space.api;
