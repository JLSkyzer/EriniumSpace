package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import fr.eriniumgroup.space.core.internal.Refused;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/** Les passages entre les types du cœur et ceux du jeu. */
final class Convert {
    private Convert() {
    }

    static Id id(ResourceLocation location) {
        return new Id(location.getNamespace(), location.getPath());
    }

    static Id dimension(Level level) {
        return id(level.dimension().location());
    }

    static ResourceKey<Level> levelKey(Id dimension) {
        return ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path()));
    }

    /** {@code null} si ce monde n'existe pas sur ce serveur. */
    @Nullable
    static ServerLevel level(MinecraftServer server, Id dimension) {
        return server.getLevel(levelKey(dimension));
    }

    /** L'entité de cet UUID, quel que soit son monde ; {@code null} si elle n'est pas chargée. */
    @Nullable
    static Entity entity(MinecraftServer server, UUID id) {
        Entity player = server.getPlayerList().getPlayer(id);
        if (player != null) {
            return player;
        }
        for (ServerLevel level : server.getAllLevels()) {
            Entity found = level.getEntity(id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    static byte[] bytes(CompoundTag tag) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            NbtIo.write(tag, new DataOutputStream(out));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static final Set<String> UNWRITABLE = ConcurrentHashMap.newKeySet();

    /**
     * Ce qu'un mod montre à un client, écrit. Ce qui ne s'écrit pas (une clé NBT de plus de 65 535 octets) est laissé
     * de côté et dit une fois : sans cela l'envoi entier du joueur échouerait, à chaque fois.
     */
    static byte[] shown(String what, CompoundTag tag) {
        try {
            return bytes(tag);
        } catch (RuntimeException e) {
            if (UNWRITABLE.add(what)) {
                EriniumSpace.LOGGER.error("The client data of {} cannot be written and is left out", what, e);
            }
            return bytes(new CompoundTag());
        }
    }

    /** Des données absentes se lisent comme vides. */
    static CompoundTag tag(byte[] bytes) {
        if (bytes.length == 0) {
            return new CompoundTag();
        }
        try {
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Vec3 position(Vec3d at) {
        return new Vec3(at.x(), at.y(), at.z());
    }

    static BlockPos block(Vec3d at) {
        return BlockPos.containing(at.x(), at.y(), at.z());
    }

    static SpaceRefusedException refused(Refused.Reason reason, String message) {
        Id id = switch (reason) {
            case CANCELLED -> SpaceRefusedException.CANCELLED;
            case NOT_ALLOWED -> SpaceRefusedException.NOT_ALLOWED;
            case LIMIT_REACHED -> SpaceRefusedException.LIMIT_REACHED;
            case OVERLAP -> SpaceRefusedException.OVERLAP;
            case UNREACHABLE -> SpaceRefusedException.UNREACHABLE;
            case BUSY -> SpaceRefusedException.BUSY;
            case IN_USE -> SpaceRefusedException.IN_USE;
            case NEWER_DATA -> SpaceRefusedException.NEWER_DATA;
            case WRECKED -> SpaceRefusedException.WRECKED;
            case CONDITION -> SpaceRefusedException.CONDITION;
        };
        return new SpaceRefusedException(id, message);
    }

    /** Traduit un refus des règles du cœur en celui que les mods connaissent. */
    static <T> T refusing(Supplier<T> action) {
        try {
            return action.get();
        } catch (Refused e) {
            throw refused(e.reason(), e.getMessage());
        }
    }
}
