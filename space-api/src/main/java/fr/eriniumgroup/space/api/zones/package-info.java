/**
 * Des volumes avec un effet : ceinture de radiations, nuage, champ de débris. Une zone est une forme
 * ({@link fr.eriniumgroup.space.api.zones.ZoneShape}) autour d'une place : dans l'espace (autour d'un astre, d'un
 * véhicule…) ou dans un monde de Minecraft ({@code Ref.level}, les décalages sont alors des blocs). Le type de la zone
 * ({@link fr.eriniumgroup.space.api.zones.ZoneType}) dit ce qu'elle fait ; le moteur dit qui est dedans.
 *
 * <p>Les zones des data packs ({@code data/<pack>/eriniumspace/zones/*.json}) se changent comme les autres : la version changée
 * est sauvegardée et vaut à la place du fichier ({@link ZoneService#restore}). Celles créées en
 * jeu sont sauvegardées ; celle dont le type vient d'un mod absent est gardée et ne fait plus rien.
 */
package fr.eriniumgroup.space.api.zones;
