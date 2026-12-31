/**
 * Searching space: what is near, what a line meets, what hides what, and the body of each thing as the mods describe it
 * ({@link fr.eriniumgroup.space.api.spatial.PhysicalProfile}). The entry point is
 * {@link fr.eriniumgroup.space.api.spatial.SpatialService}.
 *
 * <p>And meetings, without any world loaded: a thing whose profile says what it {@code hits} sends a
 * {@code CollisionEvent} when it meets it, a {@link fr.eriniumgroup.space.api.spatial.CollisionRule} says what follows,
 * and a profile or a {@link fr.eriniumgroup.space.api.spatial.ProximityWatch} tells what comes near.
 */
package fr.eriniumgroup.space.api.spatial;
