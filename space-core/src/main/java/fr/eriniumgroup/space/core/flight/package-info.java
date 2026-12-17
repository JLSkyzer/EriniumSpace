/**
 * Le repère de vol : la zone d'un système, ses cases, et les calculs qui tiennent la place d'un véhicule en mètres
 * pendant que son corps vole en blocs. Interne au moteur, sans Minecraft ni Forge.
 *
 * <p>Une zone n'a qu'une dimension et qu'une échelle, et chaque engin y est ramené de son côté : des engins éloignés
 * occupent des cases distinctes, deux engins proches passent dans la même, à leur écart réel. Les distances de
 * rapprochement et les rayons sont des paramètres, jamais des constantes d'ici.
 */
package fr.eriniumgroup.space.core.flight;
