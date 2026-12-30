package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.EntityData;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * Les structures de Minecraft ({@code .nbt}, celles d'un bloc de structure ou d'un data pack) et les plans, dans les deux
 * sens. Un état de bloc s'écrit comme dans le jeu : {@code minecraft:oak_door[facing=north,half=lower]}, propriétés dans
 * l'ordre alphabétique. Rien ne demande le registre des blocs : un bloc d'un mod absent passe quand même, c'est à la pose
 * de dire qu'elle ne le connaît pas.
 */
final class VanillaStructures {
    private static final String STRUCTURE_VOID = "minecraft:structure_void";

    /** Une structure plus grande que ce que les réglages permettent. */
    static final class TooLarge extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        TooLarge(String message) {
            super(message);
        }
    }

    private VanillaStructures() {
    }

    // De Minecraft vers un plan

    /**
     * @param tag         la structure
     * @param maxVolume   le plus de places permis
     * @param maxEntities le plus d'entités permis
     * @return le plan
     * @throws TooLarge                 si la structure dépasse une limite
     * @throws IllegalArgumentException si ce n'est pas une structure lisible
     */
    static Blueprint fromNbt(CompoundTag tag, long maxVolume, int maxEntities) {
        if (!tag.contains("size", Tag.TAG_LIST) || !tag.contains("blocks", Tag.TAG_LIST)) {
            throw new IllegalArgumentException("not a structure: it has no size or no blocks");
        }
        ListTag size = tag.getList("size", Tag.TAG_INT);
        if (size.size() != 3) {
            throw new IllegalArgumentException("not a structure: its size is not three numbers");
        }
        int sizeX = size.getInt(0);
        int sizeY = size.getInt(1);
        int sizeZ = size.getInt(2);
        if (sizeX < 1 || sizeY < 1 || sizeZ < 1) {
            throw new IllegalArgumentException("a structure of " + sizeX + " x " + sizeY + " x " + sizeZ + " is empty");
        }
        if ((double) sizeX * sizeY * sizeZ > Math.min(maxVolume, Blueprint.MAX_VOLUME)) {
            throw new TooLarge("a structure of " + sizeX + " x " + sizeY + " x " + sizeZ + " is over the limit of "
                    + Math.min(maxVolume, Blueprint.MAX_VOLUME) + " places (structures.maxVolume)");
        }
        ListTag palette = palette(tag);
        if (palette.size() > Blueprint.MAX_PALETTE) {
            throw new TooLarge("a palette of " + palette.size() + " states");
        }
        List<String> states = new ArrayList<>(palette.size());
        for (int i = 0; i < palette.size(); i++) {
            states.add(state(palette.getCompound(i)));
        }
        ListTag blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
        if (blocks.size() > (long) sizeX * sizeY * sizeZ) {
            throw new IllegalArgumentException("more blocks than places");
        }
        Blueprint.Builder builder = Blueprint.builder(sizeX, sizeY, sizeZ);
        if (tag.contains("DataVersion", Tag.TAG_ANY_NUMERIC)) {
            builder.dataVersion(Math.max(0, tag.getInt("DataVersion")));
        }
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag block = blocks.getCompound(i);
            ListTag pos = block.getList("pos", Tag.TAG_INT);
            if (pos.size() != 3 || !block.contains("state", Tag.TAG_ANY_NUMERIC)) {
                throw new IllegalArgumentException("block " + i + " has no place or no state");
            }
            int index = block.getInt("state");
            if (index < 0 || index >= states.size()) {
                throw new IllegalArgumentException("block " + i + " has the state " + index + ", the palette has "
                        + states.size());
            }
            int x = pos.getInt(0);
            int y = pos.getInt(1);
            int z = pos.getInt(2);
            if (x < 0 || x >= sizeX || y < 0 || y >= sizeY || z < 0 || z >= sizeZ) {
                throw new IllegalArgumentException("block " + i + " is outside the structure");
            }
            String state = states.get(index);
            builder.block(x, y, z, state);
            if (block.contains("nbt", Tag.TAG_COMPOUND) && !state.equals(Blueprint.VOID)) {
                CompoundTag data = block.getCompound("nbt").copy();
                data.remove("x");
                data.remove("y");
                data.remove("z");
                byte[] bytes = Nbts.bytes(data);
                if (bytes.length > SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()) {
                    throw new TooLarge("block " + i + " has " + bytes.length + " bytes of data");
                }
                builder.data(x, y, z, bytes);
            }
        }
        ListTag entities = tag.getList("entities", Tag.TAG_COMPOUND);
        if (entities.size() > Math.min(maxEntities, Blueprint.MAX_ENTITIES)) {
            throw new TooLarge(entities.size() + " entities, structures.maxEntities is " + maxEntities);
        }
        for (int i = 0; i < entities.size(); i++) {
            CompoundTag entity = entities.getCompound(i);
            ListTag pos = entity.getList("pos", Tag.TAG_DOUBLE);
            if (pos.size() != 3 || !entity.contains("nbt", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("entity " + i + " has no place or no data");
            }
            CompoundTag data = entity.getCompound("nbt").copy();
            Nbts.forgetIdentity(data);
            byte[] bytes = Nbts.bytes(data);
            if (bytes.length > SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()) {
                throw new TooLarge("entity " + i + " has " + bytes.length + " bytes of data");
            }
            builder.entity(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2), bytes);
        }
        return builder.build();
    }

    private static ListTag palette(CompoundTag tag) {
        if (tag.contains("palette", Tag.TAG_LIST)) {
            return tag.getList("palette", Tag.TAG_COMPOUND);
        }
        // Plusieurs palettes (variantes d'une même structure, les épaves) : la première.
        if (tag.contains("palettes", Tag.TAG_LIST)) {
            ListTag all = tag.getList("palettes", Tag.TAG_LIST);
            if (!all.isEmpty()) {
                ListTag first = all.getList(0);
                ListTag compounds = new ListTag();
                for (int i = 0; i < first.size(); i++) {
                    compounds.add(first.getCompound(i));
                }
                return compounds;
            }
        }
        throw new IllegalArgumentException("not a structure: it has no palette");
    }

    /** L'état d'une entrée de palette, dans l'écriture du jeu ; le vide de structure est une place laissée de côté. */
    static String state(CompoundTag entry) {
        String name = entry.getString("Name");
        if (ResourceLocation.tryParse(name) == null) {
            throw new IllegalArgumentException("'" + name + "' is not the name of a block");
        }
        if (name.equals(STRUCTURE_VOID)) {
            return Blueprint.VOID;
        }
        if (!entry.contains("Properties", Tag.TAG_COMPOUND)) {
            return name;
        }
        CompoundTag properties = entry.getCompound("Properties");
        List<String> keys = new ArrayList<>(properties.getAllKeys());
        Collections.sort(keys);
        StringBuilder text = new StringBuilder(name);
        char separator = '[';
        for (String key : keys) {
            if (!properties.contains(key, Tag.TAG_STRING)) {
                throw new IllegalArgumentException("the property " + key + " of " + name + " is not a text");
            }
            text.append(separator).append(key).append('=').append(properties.getString(key));
            separator = ',';
        }
        return text.append(']').toString();
    }

    // D'un plan vers Minecraft

    /** La structure de Minecraft de ce plan. Les places vides n'y sont pas écrites ; les ancres ne sortent pas. */
    static CompoundTag toNbt(Blueprint plan) {
        CompoundTag tag = new CompoundTag();
        ListTag size = new ListTag();
        size.add(IntTag.valueOf(plan.sizeX()));
        size.add(IntTag.valueOf(plan.sizeY()));
        size.add(IntTag.valueOf(plan.sizeZ()));
        tag.put("size", size);
        ListTag palette = new ListTag();
        for (int i = 1; i < plan.palette().size(); i++) {
            palette.add(entry(plan.palette().get(i)));
        }
        tag.put("palette", palette);
        ListTag blocks = new ListTag();
        short[] states = plan.blocks();
        for (int y = 0; y < plan.sizeY(); y++) {
            for (int z = 0; z < plan.sizeZ(); z++) {
                for (int x = 0; x < plan.sizeX(); x++) {
                    int index = plan.index(x, y, z);
                    int state = states[index] & 0xFFFF;
                    if (state == 0) {
                        continue;
                    }
                    CompoundTag block = new CompoundTag();
                    ListTag pos = new ListTag();
                    pos.add(IntTag.valueOf(x));
                    pos.add(IntTag.valueOf(y));
                    pos.add(IntTag.valueOf(z));
                    block.put("pos", pos);
                    block.putInt("state", state - 1);
                    byte[] data = plan.dataAt(x, y, z);
                    if (data != null) {
                        block.put("nbt", Nbts.tag(data));
                    }
                    blocks.add(block);
                }
            }
        }
        tag.put("blocks", blocks);
        ListTag entities = new ListTag();
        for (EntityData entity : plan.entities()) {
            CompoundTag out = new CompoundTag();
            ListTag pos = new ListTag();
            pos.add(DoubleTag.valueOf(entity.x()));
            pos.add(DoubleTag.valueOf(entity.y()));
            pos.add(DoubleTag.valueOf(entity.z()));
            out.put("pos", pos);
            ListTag blockPos = new ListTag();
            blockPos.add(IntTag.valueOf((int) Math.floor(entity.x())));
            blockPos.add(IntTag.valueOf((int) Math.floor(entity.y())));
            blockPos.add(IntTag.valueOf((int) Math.floor(entity.z())));
            out.put("blockPos", blockPos);
            CompoundTag data = Nbts.tag(entity.nbt());
            Leashes.strip(data);
            data.put("Pos", pos.copy());
            out.put("nbt", data);
            entities.add(out);
        }
        tag.put("entities", entities);
        tag.putInt("DataVersion", plan.dataVersion() > 0 ? plan.dataVersion()
                : SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        return tag;
    }

    /** L'entrée de palette d'un état écrit comme dans le jeu. */
    static CompoundTag entry(String state) {
        CompoundTag entry = new CompoundTag();
        int bracket = state.indexOf('[');
        if (bracket < 0) {
            entry.put("Name", StringTag.valueOf(state));
            return entry;
        }
        if (!state.endsWith("]") || bracket == 0) {
            throw new IllegalArgumentException("the state '" + state + "' is not written as name[property=value,...]");
        }
        entry.put("Name", StringTag.valueOf(state.substring(0, bracket)));
        CompoundTag properties = new CompoundTag();
        String body = state.substring(bracket + 1, state.length() - 1);
        if (!body.isEmpty()) {
            for (String pair : body.split(",", -1)) {
                int equals = pair.indexOf('=');
                if (equals <= 0 || equals == pair.length() - 1) {
                    throw new IllegalArgumentException("the state '" + state + "' has a malformed property '" + pair + "'");
                }
                properties.putString(pair.substring(0, equals), pair.substring(equals + 1));
            }
        }
        entry.put("Properties", properties);
        return entry;
    }

    /** Les octets d'un fichier de structure : NBT compressé. */
    static byte[] write(CompoundTag structure) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            NbtIo.writeCompressed(structure, out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }
}
