/**
 * Points, hits, repairs, destruction and debris, for anything of space: a vessel, an object, a region, a zone, a body.
 *
 * <p>Nothing has points until a mod gives it an {@link fr.eriniumgroup.space.api.damage.IntegrityLayout}, in the
 * {@code PhysicalProfile} of its type or by a {@code PhysicalProfileRule}. The engine never hurts anything by itself: a mod
 * asks for it with {@link fr.eriniumgroup.space.api.damage.IntegrityService#damage}, or in the answer of a
 * {@code CollisionRule}.
 *
 * <p>Every step can be changed: {@link fr.eriniumgroup.space.api.damage.DamageRule} changes a hit,
 * {@link fr.eriniumgroup.space.api.damage.SpaceDamageEvent} cancels it,
 * {@link fr.eriniumgroup.space.api.damage.DestructionRule} says what becomes of the thing and what it leaves, and
 * {@link fr.eriniumgroup.space.api.damage.SpaceDestructionEvent} cancels that.
 */
package fr.eriniumgroup.space.api.damage;
