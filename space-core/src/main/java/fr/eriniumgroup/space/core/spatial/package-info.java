/**
 * Geometry of space, without any world loaded: the shapes of things, when two of them meet while both move, what hides
 * what, and the index that finds what is near. No Minecraft type; the engine feeds these with the things it knows.
 *
 * <p>Lengths are metres. Two positions are always compared by their difference, never by their coordinates, so an
 * answer is as fine four billion billion metres from the origin of a system as next to it. Two different systems never
 * touch and hide nothing from each other.
 *
 * <p>Everything here is plain Java that keeps no shared state: shapes, {@code Sweep} and {@code Occlusion} may be used
 * from any thread, a {@code SpatialIndex} from one at a time.
 */
package fr.eriniumgroup.space.core.spatial;
