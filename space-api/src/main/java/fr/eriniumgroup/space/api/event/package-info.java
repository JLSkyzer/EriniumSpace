/**
 * Les événements Forge de l'espace, publiés sur {@code MinecraftForge.EVENT_BUS} depuis le fil du serveur. Ceux marqués
 * {@code @Cancelable} sont publiés avant que rien ne change : les annuler suffit à refuser, et le service appelant
 * lève {@code SpaceRefusedException}. L'objet reçu peut alors décrire ce qui n'existe pas encore.
 */
package fr.eriniumgroup.space.api.event;
