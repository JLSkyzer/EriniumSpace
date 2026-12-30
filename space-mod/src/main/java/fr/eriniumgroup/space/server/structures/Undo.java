package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Le retour arrière d'un travail : remet, tranche par tranche, du journal le plus récent au plus ancien, ce que le travail a
 * écrasé. Il sert à un travail qui échoue ou qu'on annule, et au démarrage qui retrouve un journal sans marque « fini ».
 *
 * <p><b>Idempotent</b> : il remet des états d'origine, qu'ils aient été modifiés ou non ; il ne recrée une entité retirée
 * que si elle manque, et ne retire une entité créée que si elle est là. Un arrêt pendant le retour arrière se rattrape en le
 * refaisant en entier.
 *
 * <p>Une tranche dont le monde n'est pas là (un mod retiré, un monde pas encore recréé) est mise de côté : le reste se défait
 * sans l'attendre, et la tranche est reprise quand son monde revient ({@link #missingDimensions}).
 */
final class Undo {
    private final StructureServiceImpl service;
    private final List<Id> dimensions;
    private final List<Box> boxes;
    private final List<UndoJournal.Batch> queue;
    private final List<UndoJournal.Batch> deferred = new ArrayList<>();
    private final int total;
    private final Map<Id, Cells.Parser> parsers = new HashMap<>();
    private final List<Notice> problems = new ArrayList<>();
    private int completed;
    private int batch;
    private int stage;
    private int cursor;
    private int blocked;

    /**
     * @param service    le service
     * @param dimensions le monde de chaque zone de l'en-tête
     * @param boxes      la boîte de chaque zone
     * @param batches    les tranches à défaire, la plus récente d'abord
     */
    Undo(StructureServiceImpl service, List<Id> dimensions, List<Box> boxes, List<UndoJournal.Batch> batches) {
        this.service = service;
        this.dimensions = dimensions;
        this.boxes = boxes;
        this.queue = new ArrayList<>(batches);
        this.total = batches.size();
    }

    /** {@return ce qui n'a pas pu être remis, en clair} */
    List<Notice> problems() {
        return problems;
    }

    /** {@return le nombre de ticks consécutifs où le retour arrière a attendu un monde ou des chunks} */
    int blockedTicks() {
        return blocked;
    }

    /** {@return la part faite, de 0 à 1} */
    double progress() {
        return total == 0 ? 1 : (double) completed / total;
    }

    /** {@return les mondes dont il reste des tranches à défaire (ceux qu'il faut garder verrouillés)} */
    Set<Id> pendingDimensions() {
        Set<Id> pending = new LinkedHashSet<>();
        for (int i = batch; i < queue.size(); i++) {
            pending.add(dimensionOf(queue.get(i)));
        }
        deferred.forEach(each -> pending.add(dimensionOf(each)));
        return pending;
    }

    /** {@return les mondes absents dont des tranches attendent le retour} */
    Set<Id> missingDimensions() {
        Set<Id> missing = new LinkedHashSet<>();
        for (UndoJournal.Batch each : deferred) {
            if (levelOf(each) == null) {
                missing.add(dimensionOf(each));
            }
        }
        return missing;
    }

    private Id dimensionOf(UndoJournal.Batch each) {
        return dimensions.get(Math.min(each.zone(), dimensions.size() - 1));
    }

    private ServerLevel levelOf(UndoJournal.Batch each) {
        return each.zone() < dimensions.size() ? service.level(dimensions.get(each.zone())) : null;
    }

    /**
     * Défait pendant le temps donné.
     *
     * @param deadline l'heure ({@link System#nanoTime}) où s'arrêter
     * @return vrai quand tout est défait
     */
    boolean step(long deadline) {
        while (true) {
            if (batch >= queue.size()) {
                if (deferred.isEmpty()) {
                    return true;
                }
                if (deferred.stream().noneMatch(each -> levelOf(each) != null)) {
                    blocked++;
                    return false;
                }
                queue.addAll(deferred);
                deferred.clear();
                continue;
            }
            UndoJournal.Batch current = queue.get(batch);
            ServerLevel level = levelOf(current);
            if (level == null) {
                // Ce monde n'est pas là : le reste se défait sans lui, cette tranche attend son retour.
                deferred.add(queue.remove(batch));
                continue;
            }
            if (!ready(level, boxes.get(current.zone()), true)) {
                blocked++;
                return false;
            }
            blocked = 0;
            if (!apply(level, dimensions.get(current.zone()), current, deadline)) {
                return false;
            }
            batch++;
            completed++;
            stage = 0;
            cursor = 0;
            if (System.nanoTime() >= deadline && (batch < queue.size() || !deferred.isEmpty())) {
                return false;
            }
        }
    }

    /** Vrai si les chunks de cette zone sont chargés, et leurs entités si on le demande. */
    static boolean ready(ServerLevel level, Box box, boolean withEntities) {
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz) || withEntities && !level.areEntitiesLoaded(ChunkPos.asLong(cx, cz))) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean apply(ServerLevel level, Id dimension, UndoJournal.Batch current, long deadline) {
        if (stage == 0) {
            // Ce que la tranche avait créé s'en va d'abord, du dernier au premier.
            for (int i = current.created().size() - 1; i >= 0; i--) {
                Entity entity = level.getEntity(current.created().get(i));
                if (entity != null) {
                    entity.discard();
                }
            }
            stage = 1;
        }
        if (stage == 1) {
            Cells.Parser parser = parsers.computeIfAbsent(dimension, id -> new Cells.Parser(level));
            List<UndoJournal.Cell> cells = current.cells();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            while (cursor < cells.size()) {
                UndoJournal.Cell cell = cells.get(cursor++);
                BlockState state = parser.parse(cell.state());
                if (state == null) {
                    problems.add(Notice.of("job.undo_unknown_block",
                            "the block %1$s at %2$s %3$s %4$s is unknown to this server: not put back", cell.state(),
                            cell.x(), cell.y(), cell.z()));
                } else {
                    try {
                        pos.set(cell.x(), cell.y(), cell.z());
                        Cells.put(level, pos, state, cell.data());
                    } catch (RuntimeException e) {
                        problems.add(Notice.of("job.undo_block_failed", "the block at %1$s %2$s %3$s could not be put back: %4$s",
                                cell.x(), cell.y(), cell.z(), e));
                    }
                }
                if ((cursor & 63) == 0 && System.nanoTime() >= deadline) {
                    return false;
                }
            }
            stage = 2;
        }
        // Ce que la tranche avait retiré revient, s'il manque.
        for (byte[] bytes : current.removed()) {
            try {
                CompoundTag tag = Nbts.tag(bytes);
                Entity entity = EntityType.loadEntityRecursive(tag, level, e -> e);
                if (entity == null) {
                    problems.add(Notice.of("job.undo_unknown_entity",
                            "an entity of type %1$s is unknown to this server: not put back", tag.getString("id")));
                } else {
                    // Refusé si l'une de ses identités est déjà dans le monde : elle est là, rien à remettre.
                    level.tryAddFreshEntityWithPassengers(entity);
                }
            } catch (RuntimeException e) {
                problems.add(Notice.of("job.undo_entity_failed", "an entity could not be put back: %1$s", e));
            }
        }
        return true;
    }
}
