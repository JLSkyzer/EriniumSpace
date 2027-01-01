package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;

/**
 * An object left by a destroyed thing. It is a free object like any other: its type is one a mod declares, it follows its
 * orbit, and it lasts without any chunk loaded.
 *
 * <p>The place and the velocity are those of the thing when it is destroyed, plus what is said here in its own axes. How fast
 * the thing was turning adds nothing: add it to the velocity if it should count.
 *
 * <p>A mod may refuse one ({@code ObjectSpawnEvent}): the others are made.
 *
 * @param objectType the type of the object; one nobody declares is logged and left out, and the others are made
 * @param offset     where, from the thing and in its axes, in metres
 * @param velocity   how fast it goes away from the thing, in its axes, in metres per second of universe time
 * @param data       the data of the object, which its type reads
 * @param lifetime   how long it lasts, in seconds of universe time; zero or infinity: for ever
 */
public record Debris(Id objectType, Vec3d offset, Vec3d velocity, CompoundTag data, double lifetime) {

    /**
     * Checks the values and copies the data.
     *
     * @param objectType the type of the object
     * @param offset     where, from the thing
     * @param velocity   how fast it goes away
     * @param data       the data of the object
     * @param lifetime   how long it lasts, zero or infinity for ever
     * @throws IllegalArgumentException if the place or the velocity is not finite, or the lifetime negative or not a number
     */
    public Debris {
        Objects.requireNonNull(objectType, "objectType");
        if (!offset.isFinite() || !velocity.isFinite()) {
            throw new IllegalArgumentException("a debris needs a finite place and velocity: " + offset + ", " + velocity);
        }
        if (!(lifetime >= 0)) {
            throw new IllegalArgumentException("a lifetime must be zero or more: " + lifetime);
        }
        data = data.copy();
    }

    /**
     * A debris without data, that lasts for ever.
     *
     * @param objectType the type of the object
     * @param offset     where, from the thing and in its axes, in metres
     * @param velocity   how fast it goes away from it, in its axes, in metres per second
     */
    public Debris(Id objectType, Vec3d offset, Vec3d velocity) {
        this(objectType, offset, velocity, new CompoundTag(), 0);
    }

    /** {@return the data of the object; a copy} */
    @Override
    public CompoundTag data() {
        return data.copy();
    }
}
