package fr.eriniumgroup.space.network;

import fr.eriniumgroup.space.EriniumSpace;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/** Les données des mods telles que le client les reçoit. */
public final class Nbt {
    private Nbt() {
    }

    /** Une copie neuve à chaque lecture ; vide si les octets sont vides ou abîmés. */
    public static CompoundTag read(byte[] bytes) {
        if (bytes.length == 0) {
            return new CompoundTag();
        }
        try {
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)));
        } catch (IOException | RuntimeException e) {
            EriniumSpace.LOGGER.error("Unreadable data from the server", e);
            return new CompoundTag();
        }
    }
}
