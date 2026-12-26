package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Ce que capture et déplacement ont en commun : lire une zone du monde, un peu à chaque tick, dans un {@link Blueprint}.
 * Les blocs d'abord (ordre du plan : x, puis z, puis y), puis les entités d'un coup. Ne touche à rien dans le monde.
 */
final class ZoneReader {
    private final Box zone;
    @Nullable
    private final List<Box> mask;
    private final boolean withEntities;
    private final boolean strict;
    private final Blueprint.Builder builder;
    private final Consumer<String> notes;
    private final Map<BlockState, String> names = new IdentityHashMap<>();
    private final List<UUID> taken = new ArrayList<>();
    private final long volume;
    private final int sizeX;
    private final int sizeZ;
    private long cursor;
    private int players;

    /**
     * @param strict vrai pour un déplacement, qui efface ce qu'il lit : des données de bloc qu'on ne sait pas porter (trop
     *               grosses pour un plan, ou qui ne se sauvent pas) font échouer la lecture au lieu d'être laissées de côté
     */
    ZoneReader(Box zone, @Nullable List<Box> mask, boolean withEntities, boolean strict, Blueprint.Builder builder,
            Consumer<String> notes) {
        this.zone = zone;
        this.mask = mask;
        this.withEntities = withEntities;
        this.strict = strict;
        this.builder = builder;
        this.notes = notes;
        this.sizeX = zone.maxX() - zone.minX() + 1;
        this.sizeZ = zone.maxZ() - zone.minZ() + 1;
        this.volume = (long) sizeX * sizeZ * (zone.maxY() - zone.minY() + 1);
    }

    /** {@return la part des blocs lue, de 0 à 1} */
    double progress() {
        return (double) cursor / volume;
    }

    /** {@return les entités prises, une fois {@link #takeEntities} passé : ce qu'un déplacement efface ensuite} */
    List<UUID> taken() {
        return taken;
    }

    /**
     * Lit des blocs jusqu'à l'heure dite.
     *
     * @return vrai quand tous les blocs sont lus
     */
    boolean readBlocks(ServerLevel level, long deadline) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int sizeXZ = sizeX * sizeZ;
        int counter = 0;
        while (cursor < volume) {
            long index = cursor;
            int x = (int) (index % sizeX);
            int z = (int) (index / sizeX % sizeZ);
            int y = (int) (index / sizeXZ);
            cursor++;
            int worldX = zone.minX() + x;
            int worldY = zone.minY() + y;
            int worldZ = zone.minZ() + z;
            if (inMask(worldX, worldY, worldZ)) {
                pos.set(worldX, worldY, worldZ);
                BlockState block = level.getBlockState(pos);
                builder.block(x, y, z, name(block));
                if (block.hasBlockEntity()) {
                    data(level, pos, block, x, y, z);
                }
            }
            if (++counter % 64 == 0 && System.nanoTime() >= deadline) {
                return false;
            }
        }
        return true;
    }

    private boolean inMask(int x, int y, int z) {
        if (mask == null) {
            return true;
        }
        for (Box box : mask) {
            if (box.contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    private String name(BlockState block) {
        return names.computeIfAbsent(block, BlockStateParser::serialize);
    }

    private void data(ServerLevel level, BlockPos pos, BlockState block, int x, int y, int z) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return;
        }
        try {
            CompoundTag tag = entity.saveWithId();
            tag.remove("x");
            tag.remove("y");
            tag.remove("z");
            byte[] bytes = Nbts.bytes(tag);
            if (bytes.length > Blueprint.MAX_NBT) {
                if (strict) {
                    throw new IllegalStateException("the data of " + name(block) + " at " + pos.toShortString() + " is "
                            + bytes.length + " bytes, over the " + Blueprint.MAX_NBT + " of a plan: the move cannot carry "
                            + "it, so nothing is moved");
                }
                notes.accept("the data of " + name(block) + " at " + pos.toShortString() + " is " + bytes.length
                        + " bytes, over the " + Blueprint.MAX_NBT + " of a plan: the block is kept, not its data");
                return;
            }
            builder.data(x, y, z, bytes);
        } catch (IllegalStateException e) {
            if (strict) {
                throw e;
            }
            notes.accept("the data of " + name(block) + " at " + pos.toShortString() + " could not be saved (" + e
                    + "): the block is kept, not its data");
        } catch (RuntimeException e) {
            if (strict) {
                throw new IllegalStateException("the data of " + name(block) + " at " + pos.toShortString()
                        + " could not be saved (" + e + "): the move cannot carry it, so nothing is moved", e);
            }
            notes.accept("the data of " + name(block) + " at " + pos.toShortString() + " could not be saved (" + e
                    + "): the block is kept, not its data");
        }
    }

    /**
     * Prend les entités de la zone, d'un coup.
     *
     * @throws IllegalStateException si un engin d'AxionEngine est dans la zone, ou s'il y a trop d'entités
     */
    void takeEntities(ServerLevel level) {
        AABB area = StructureServiceImpl.aabb(zone);
        // Un engin entré dans la zone depuis la demande : le travail a été promis sans lui, il échoue plutôt que d'en laisser
        // une moitié.
        if (AxionBridge.assembliesIn(level, area) != 0) {
            throw new IllegalStateException("an AxionEngine craft is in the zone now: it cannot be copied, so the job "
                    + "stops");
        }
        if (!withEntities) {
            return;
        }
        int max = SpaceConfig.STRUCTURES_MAX_ENTITIES.get();
        int count = 0;
        for (Entity entity : level.getEntities((Entity) null, area, candidate -> true)) {
            if (entity instanceof Player) {
                players++;
                continue;
            }
            if (entity.isRemoved() || entity.isPassenger() || !StructureServiceImpl.inside(zone, mask, entity)) {
                continue;
            }
            if (++count > max) {
                throw new IllegalStateException("more than " + max + " entities in the zone (structures.maxEntities)");
            }
            take(entity);
        }
        if (players > 0) {
            notes.accept(players + " player(s) in the zone are never captured");
        }
    }

    private void take(Entity entity) {
        try {
            CompoundTag tag = new CompoundTag();
            if (!entity.save(tag)) {
                notes.accept("the entity " + entity.getType().builtInRegistryHolder().key().location()
                        + " does not save: left out");
                return;
            }
            Nbts.forgetIdentity(tag);
            byte[] bytes = Nbts.bytes(tag);
            if (bytes.length > Blueprint.MAX_NBT) {
                notes.accept("the entity " + entity.getType().builtInRegistryHolder().key().location() + " is "
                        + bytes.length + " bytes, over the " + Blueprint.MAX_NBT + " of a plan: left out");
                return;
            }
            double x = clamp(entity.getX() - zone.minX(), sizeX);
            double y = clamp(entity.getY() - zone.minY(), zone.maxY() - zone.minY() + 1);
            double z = clamp(entity.getZ() - zone.minZ(), sizeZ);
            builder.entity(x, y, z, bytes);
            taken.add(entity.getUUID());
        } catch (RuntimeException e) {
            notes.accept("an entity could not be saved (" + e + "): left out");
        }
    }

    private static double clamp(double value, int size) {
        return Math.max(0, Math.min(size, value));
    }
}
