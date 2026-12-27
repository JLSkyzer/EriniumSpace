/**
 * L'univers procédural : la galaxie est découpée en cellules d'une même taille ({@link
 * fr.eriniumgroup.space.core.generation.GalaxyGrid}), chacune a une graine tirée de celle de l'univers et de ses
 * coordonnées ({@link fr.eriniumgroup.space.core.generation.CellSeed}), et un générateur y engendre les systèmes et les
 * astres que ces seuls éléments déterminent ({@link fr.eriniumgroup.space.core.generation.GenerationContext}).
 *
 * <p>Java pur : ni Minecraft ni Forge. Les astres engendrés ne se sauvegardent pas : la graine les refait à
 * l'identique ; seules les cellules déjà engendrées se retiennent (le moteur s'en charge).
 */
package fr.eriniumgroup.space.core.generation;
