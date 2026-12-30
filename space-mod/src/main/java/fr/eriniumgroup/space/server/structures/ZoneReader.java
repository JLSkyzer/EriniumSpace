package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.api.structures.StructureBlock;
import fr.eriniumgroup.space.api.structures.StructureProcessor;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.server.Failures;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private final Consumer<Notice> notes;
    private final Map<BlockState, String> names = new IdentityHashMap<>();
    private final List<UUID> taken = new ArrayList<>();
    private final long volume;
    private final int sizeX;
    private final int sizeZ;
    private long cursor;
    private int players;
    @Nullable
    private StructureProcessor processor;

    /**
     * @param strict vrai pour un déplacement, qui efface ce qu'il lit : des données de bloc qu'on ne sait pas porter (trop
     *               grosses pour un plan, ou qui ne se sauvent pas) font échouer la lecture au lieu d'être laissées de côté
     */
    ZoneReader(Box zone, @Nullable List<Box> mask, boolean withEntities, boolean strict, Blueprint.Builder builder,
            Consumer<Notice> notes) {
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

    /** Le traitement d'un mod, pour une capture ; un déplacement le passe à l'écriture. */
    void processor(@Nullable StructureProcessor processor) {
        this.processor = processor;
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
                read(level, pos, x, y, z);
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

    private void read(ServerLevel level, BlockPos pos, int x, int y, int z) {
        BlockState block = level.getBlockState(pos);
        CompoundTag data = block.hasBlockEntity() ? data(level, pos, block) : null;
        if (processor != null) {
            Optional<StructureBlock> kept = ProcessorFailure.guard(processor, pos.immutable(),
                    new StructureBlock(block, data));
            if (kept.isEmpty()) {
                return;
            }
            block = kept.get().state();
            data = block.hasBlockEntity() ? kept.get().data() : null;
        }
        builder.block(x, y, z, name(block));
        if (data == null) {
            return;
        }
        byte[] bytes = Nbts.bytes(data);
        if (bytes.length <= SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()) {
            builder.data(x, y, z, bytes);
        } else if (strict) {
            throw new Failures.Known(Notice.of("job.data_too_big_move",
                    "the data of %1$s at %2$s is %3$s bytes, over the %4$s of structures.maxDataBytes: the move cannot "
                            + "carry it, so nothing is moved", name(block), pos.toShortString(), bytes.length,
                    SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()));
        } else {
            notes.accept(Notice.of("job.data_too_big",
                    "the data of %1$s at %2$s is %3$s bytes, over the %4$s of structures.maxDataBytes: the block is kept, "
                            + "not its data", name(block), pos.toShortString(), bytes.length,
                    SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()));
        }
    }

    /** {@return les données du bloc-entité, sans sa place, ou {@code null}} */
    @Nullable
    private CompoundTag data(ServerLevel level, BlockPos pos, BlockState block) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return null;
        }
        try {
            CompoundTag tag = entity.saveWithId();
            tag.remove("x");
            tag.remove("y");
            tag.remove("z");
            return tag;
        } catch (RuntimeException e) {
            if (strict) {
                throw new Failures.Known(Notice.of("job.data_unsaved_move",
                        "the data of %1$s at %2$s could not be saved (%3$s): the move cannot carry it, so nothing is moved",
                        name(block), pos.toShortString(), e), e);
            }
            notes.accept(Notice.of("job.data_unsaved",
                    "the data of %1$s at %2$s could not be saved (%3$s): the block is kept, not its data", name(block),
                    pos.toShortString(), e));
            return null;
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
            throw new Failures.Known(Notice.of("job.craft_in_zone",
                    "an AxionEngine craft is in the zone now: it cannot be copied, so the job stops"));
        }
        if (!withEntities) {
            return;
        }
        int max = SpaceConfig.STRUCTURES_MAX_ENTITIES.get();
        List<Entity> found = new ArrayList<>();
        for (Entity entity : level.getEntities((Entity) null, area, candidate -> true)) {
            if (entity instanceof Player) {
                players++;
                continue;
            }
            if (entity.isRemoved() || entity.isPassenger() || !StructureServiceImpl.inside(zone, mask, entity)) {
                continue;
            }
            if (found.size() >= max) {
                throw new Failures.Known(Notice.of("job.too_many_entities",
                        "more than %1$s entities in the zone (structures.maxEntities)", max));
            }
            found.add(entity);
        }
        Map<UUID, Integer> holders = Leashes.holders(found);
        found.forEach(entity -> take(entity, holders));
        if (players > 0) {
            notes.accept(Notice.of("job.players_not_captured", "%1$s player(s) in the zone are never captured", players));
        }
    }

    private void take(Entity entity, Map<UUID, Integer> holders) {
        try {
            CompoundTag tag = new CompoundTag();
            if (!entity.save(tag)) {
                notes.accept(Notice.of("job.entity_unsaved_out", "the entity %1$s does not save: left out",
                        entity.getType().builtInRegistryHolder().key().location()));
                return;
            }
            Leashes.encode(tag, zone, holders, false, false, notes);
            Nbts.forgetIdentity(tag);
            if (processor != null) {
                Optional<CompoundTag> kept = ProcessorFailure.guard(processor, tag);
                if (kept.isEmpty()) {
                    return;
                }
                tag = kept.get();
            }
            byte[] bytes = Nbts.bytes(tag);
            if (bytes.length > SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()) {
                notes.accept(Notice.of("job.entity_too_big_out",
                        "the entity %1$s is %2$s bytes, over the %3$s of structures.maxDataBytes: left out",
                        entity.getType().builtInRegistryHolder().key().location(), bytes.length,
                        SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()));
                return;
            }
            double x = clamp(entity.getX() - zone.minX(), sizeX);
            double y = clamp(entity.getY() - zone.minY(), zone.maxY() - zone.minY() + 1);
            double z = clamp(entity.getZ() - zone.minZ(), sizeZ);
            builder.entity(x, y, z, bytes);
            taken.add(entity.getUUID());
        } catch (ProcessorFailure e) {
            throw e;
        } catch (RuntimeException e) {
            notes.accept(Notice.of("job.entity_failed_out", "an entity could not be saved (%1$s): left out", e));
        }
    }

    private static double clamp(double value, int size) {
        return Math.max(0, Math.min(size, value));
    }
}
