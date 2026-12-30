package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

/**
 * Les laisses d'un plan ou d'un déplacement. Minecraft note dans les données d'une créature soit l'identité de son porteur,
 * soit la place absolue d'un nœud de clôture : ni l'une ni l'autre ne survit à une copie. Ici le porteur pris avec elle est
 * désigné par un numéro, et le nœud par sa place dans la zone ; à la pose, les deux sont refaits.
 */
final class Leashes {
    private static final String LEASH = "Leash";
    /** Sur une entité qui tient une autre : son numéro. */
    private static final String HOLDER_ID = "SpaceLeashId";
    /** Dans la laisse : le numéro du porteur, la place du nœud dans la zone, ou « laisser telle quelle ». */
    private static final String HOLDER = "SpaceHolder";
    private static final String KNOT = "SpaceKnot";
    private static final String KEEP = "SpaceKeep";

    private Leashes() {
    }

    /** {@return un numéro pour chaque entité de la liste qui en tient une autre de la liste} */
    static Map<UUID, Integer> holders(List<? extends Entity> taken) {
        Map<UUID, Entity> all = new HashMap<>();
        taken.forEach(entity -> entity.getSelfAndPassengers().forEach(each -> all.put(each.getUUID(), each)));
        Map<UUID, Integer> numbers = new HashMap<>();
        for (Entity each : all.values()) {
            if (each instanceof Mob mob && mob.getLeashHolder() != null
                    && all.containsKey(mob.getLeashHolder().getUUID())) {
                numbers.putIfAbsent(mob.getLeashHolder().getUUID(), numbers.size());
            }
        }
        return numbers;
    }

    /** {@return combien de porteurs, l'un tenant l'autre, il y a au-dessus de cette entité parmi celles-ci} */
    static int depth(Entity entity, Map<UUID, Entity> taken) {
        int depth = 0;
        Entity at = entity;
        while (depth < taken.size() && at instanceof Mob mob && mob.getLeashHolder() != null
                && taken.containsKey(mob.getLeashHolder().getUUID())) {
            at = mob.getLeashHolder();
            depth++;
        }
        return depth;
    }

    /**
     * Réécrit les laisses de cette entité, et de ses passagers, relativement à la zone. À faire tant que les données ont
     * encore leur identité.
     *
     * @param move     un déplacement : ce qui reste dehors est laissé à Minecraft ; sinon une copie, qui ne le porte pas
     * @param sameWorld un déplacement qui reste dans son monde : un nœud laissé dehors y est encore
     */
    static void encode(CompoundTag entity, Box zone, Map<UUID, Integer> holders, boolean move, boolean sameWorld,
            Consumer<Notice> notes) {
        if (entity.hasUUID("UUID")) {
            Integer number = holders.get(entity.getUUID("UUID"));
            if (number != null) {
                entity.putInt(HOLDER_ID, number);
            }
        }
        if (entity.contains(LEASH, Tag.TAG_COMPOUND)) {
            CompoundTag leash = entity.getCompound(LEASH);
            CompoundTag written = null;
            Integer number = leash.hasUUID("UUID") ? holders.get(leash.getUUID("UUID")) : null;
            if (number != null) {
                written = new CompoundTag();
                written.putInt(HOLDER, number);
            } else if (leash.contains("X") && zone.contains(leash.getInt("X"), leash.getInt("Y"), leash.getInt("Z"))) {
                written = new CompoundTag();
                written.putIntArray(KNOT, new int[] {leash.getInt("X") - zone.minX(), leash.getInt("Y") - zone.minY(),
                        leash.getInt("Z") - zone.minZ()});
            } else if (move) {
                written = leash.copy();
                if (leash.contains("X") && !sameWorld) {
                    // Un porteur que personne n'est : Minecraft rend la laisse au bout de quelques secondes.
                    written = new CompoundTag();
                    written.putUUID("UUID", UUID.randomUUID());
                }
                written.putBoolean(KEEP, true);
            } else {
                notes.accept(Notice.of("job.leash_outside",
                        "the leash of a %1$s is held outside the zone: it is not carried", entity.getString("id")));
            }
            if (written == null) {
                entity.remove(LEASH);
            } else {
                entity.put(LEASH, written);
            }
        }
        forPassengers(entity, each -> encode(each, zone, holders, move, sameWorld, notes));
    }

    /**
     * Refait les laisses écrites par {@link #encode}, avant de créer l'entité.
     *
     * @param knot    la place du monde d'un nœud donné par sa place dans le plan
     * @param numbers l'identité de l'entité de ce numéro, la même à chaque appel d'un travail
     */
    static void decode(CompoundTag entity, java.util.function.Function<int[], BlockPos> knot, IntFunction<UUID> numbers,
            Consumer<Notice> notes) {
        if (entity.contains(HOLDER_ID, Tag.TAG_INT)) {
            entity.putUUID("UUID", numbers.apply(entity.getInt(HOLDER_ID)));
            entity.remove(HOLDER_ID);
        }
        if (entity.contains(LEASH, Tag.TAG_COMPOUND)) {
            CompoundTag leash = entity.getCompound(LEASH);
            if (leash.contains(KEEP)) {
                leash.remove(KEEP);
            } else if (leash.contains(HOLDER, Tag.TAG_INT)) {
                CompoundTag written = new CompoundTag();
                written.putUUID("UUID", numbers.apply(leash.getInt(HOLDER)));
                entity.put(LEASH, written);
            } else if (leash.getIntArray(KNOT).length == 3) {
                BlockPos at = knot.apply(leash.getIntArray(KNOT));
                CompoundTag written = new CompoundTag();
                written.putInt("X", at.getX());
                written.putInt("Y", at.getY());
                written.putInt("Z", at.getZ());
                entity.put(LEASH, written);
            } else {
                // Une place absolue d'un autre monde (une structure importée) : rien ne la porte.
                entity.remove(LEASH);
                notes.accept(Notice.of("job.leash_lost",
                        "the leash of a %1$s is not carried: the creature is placed free", entity.getString("id")));
            }
        }
        forPassengers(entity, each -> decode(each, knot, numbers, notes));
    }

    /** Retire ce que seul ce moteur comprend, pour un fichier de structure de Minecraft. */
    static void strip(CompoundTag entity) {
        entity.remove(HOLDER_ID);
        CompoundTag leash = entity.getCompound(LEASH);
        if (leash.contains(HOLDER) || leash.contains(KNOT)) {
            entity.remove(LEASH);
        }
        forPassengers(entity, Leashes::strip);
    }

    private static void forPassengers(CompoundTag entity, Consumer<CompoundTag> action) {
        if (entity.contains("Passengers", Tag.TAG_LIST)) {
            ListTag passengers = entity.getList("Passengers", Tag.TAG_COMPOUND);
            for (int i = 0; i < passengers.size(); i++) {
                action.accept(passengers.getCompound(i));
            }
        }
    }
}
