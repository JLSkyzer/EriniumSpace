/**
 * Les météorites (lot 4, M19). Le moteur n'en fait tomber aucune de lui-même : un mod les demande
 * ({@link fr.eriniumgroup.space.api.meteors.MeteorService#spawn}), ou un opérateur ({@code /space meteor}).
 *
 * <p>Ce qu'un mod choisit : son apparence (bloc, particules, données pour son propre dessin), ce qu'elle laisse
 * (ressources), sa trajectoire ({@link fr.eriniumgroup.space.api.meteors.MeteorTrajectory}), son cratère
 * ({@link fr.eriniumgroup.space.api.meteors.MeteorCraterLaw}), et ce qui arrive autour (événements de Forge).
 */
package fr.eriniumgroup.space.api.meteors;
