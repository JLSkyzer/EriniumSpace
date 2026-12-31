package fr.eriniumgroup.space.api.sectors;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;

/** What a {@link SectorFiller} fills a sector with. It only serves during the call it is given to. */
public interface SectorContext {

    /** {@return the sector to fill} */
    SectorKey sector();

    /** {@return the edge of the cube, in metres: {@code sector().centre(size())} is its middle, in its frame} */
    int size();

    /** {@return the server} */
    MinecraftServer server();

    /**
     * {@return a seed made of the seed of the universe, of this sector and of this filler, always the same} Drawing
     * everything from it gives the same content again to a sector that was taken back.
     */
    long seed();

    /**
     * Makes a free object that belongs to this sector: it goes away with it if the sector is taken back.
     *
     * @param type its type
     * @param at   its place, usually around {@code sector().frame()}
     * @param data its data
     * @return the object
     * @throws IllegalArgumentException if the type or the law of motion is unknown
     * @throws IllegalStateException    once the filler has returned
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException if a mod cancels it; left uncaught, the whole sector is
     *                                                         left unfilled
     */
    default SpaceObject spawn(Id type, Anchor at, CompoundTag data) {
        return spawn(type, at, data, Double.POSITIVE_INFINITY);
    }

    /**
     * The same, for an object that disappears after a while.
     *
     * @param type     its type
     * @param at       its place, usually around {@code sector().frame()}
     * @param data     its data
     * @param lifetime how long it lasts, in seconds of the universe
     * @return the object
     * @throws IllegalArgumentException if the type or the law of motion is unknown, or if the lifetime is not positive
     * @throws IllegalStateException    once the filler has returned
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException if a mod cancels it
     */
    SpaceObject spawn(Id type, Anchor at, CompoundTag data, double lifetime);
}
