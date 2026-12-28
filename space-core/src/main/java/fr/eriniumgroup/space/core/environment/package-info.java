/**
 * The pure laws of the environment: gravity, atmosphere, temperature, radiation, the height to altitude law, how much of
 * the sky can be seen and the chain of layers that puts them together. No Minecraft type; the engine adapts them to
 * worlds.
 *
 * <p>Everything here takes an <em>altitude</em> in metres, as given by an {@link
 * fr.eriniumgroup.space.core.environment.AltitudeLaw}, never the Y of a world. The values are mechanisms only: what a
 * body is like is declared by mods and data packs.
 */
package fr.eriniumgroup.space.core.environment;
