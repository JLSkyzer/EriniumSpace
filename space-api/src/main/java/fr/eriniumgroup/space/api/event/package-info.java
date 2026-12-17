/**
 * Les événements Forge de l'espace, publiés sur {@code MinecraftForge.EVENT_BUS} depuis le fil du serveur.
 *
 * <p>Ceux marqués {@code @Cancelable} sont publiés avant que rien ne change : les annuler suffit à refuser, et l'objet
 * reçu peut alors décrire ce qui n'existe pas encore. Ce qui suit dépend de qui agissait :
 * <ul>
 * <li>un appel de service lève {@code SpaceRefusedException}, sauf {@code VesselService.board} qui rend
 * {@code false} ;</li>
 * <li>quand le moteur agit de lui-même (sortie et entrée d'atmosphère, passage de bord, événement spatial
 * spontané ou programmé), la chose n'a simplement pas lieu et rien n'est levé ;</li>
 * <li>ce qui aura lieu de toute façon ne s'annule pas : une descente forcée, le retrait d'un objet ou d'une région
 * arrivés au bout de leur durée.</li>
 * </ul>
 */
package fr.eriniumgroup.space.api.event;
