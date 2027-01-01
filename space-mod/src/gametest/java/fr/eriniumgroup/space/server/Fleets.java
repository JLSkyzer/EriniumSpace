package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.minecraft.world.level.storage.LevelResource;

/**
 * La flotte telle qu'elle est gardée, pour ce qu'aucune demande de mod ne donne : mille épaves d'un coup, l'engin d'un monde
 * ou d'un mod qui n'est plus.
 */
public final class Fleets {
    private Fleets() {
    }

    /** {@return ce qui est gardé à cet instant} Ce qu'on y change, le serveur ne le sait qu'une fois la flotte relue. */
    public static Fleet kept() {
        return new Fleet(SpaceServer.get().simulation().store(), new Fleet.SaveRules() {
            @Override
            public int keyVersion(Id destinationType) {
                return -1;
            }

            @Override
            public String upgradeKey(Id destinationType, String key, int fromVersion) {
                return key;
            }

            @Override
            public int motionVersion(Id law) {
                return EriniumSpace.registrations().motions().type(law).map(MotionType::version).orElse(-1);
            }
        });
    }

    /**
     * Plus aucun engin laissé n'a de case dans la zone de vol des essais : un essai qui retire ses épaves ne fait pas arriver
     * ailleurs les véhicules des suivants.
     */
    public static void zoneEmptied() {
        SpaceServer.get().vessels().worldRemoved(new Id(EriniumSpace.ID, "test_zone"));
    }

    /**
     * Une fiche de la sauvegarde devient celle d'un moteur plus récent, et la flotte est relue comme après un redémarrage.
     *
     * @return ce qui l'ôte et relit la flotte
     */
    public static Runnable unreadable() {
        Key record = new Key("fleet", "0", new UUID(0, 99).toString());
        SpaceServer.get().simulation().store().commit(new Transaction().put(record, new byte[] {0, 0, 0, 99}));
        SpaceServer.get().restartVessels();
        return () -> {
            SpaceServer.get().simulation().store().commit(new Transaction().remove(record));
            SpaceServer.get().restartVessels();
        };
    }

    /**
     * Un fichier de la sauvegarde s'abîme et est mis de côté : des fiches y étaient peut-être.
     *
     * @return ce qui le retire
     */
    public static Runnable damagedFile() {
        CachedStore store = SpaceServer.get().simulation().store();
        Path data = SpaceServer.get().server().getWorldPath(LevelResource.ROOT).resolve(EriniumSpace.ID).resolve("data")
                .resolve("t_damaged_fleet");
        Key first = new Key("damaged_fleet", "a", "first");
        Key second = new Key("damaged_fleet", "a", "second");
        store.commit(new Transaction().put(first, new byte[] {1}));
        store.flush();
        try {
            for (Path file : files(data)) {
                Files.writeString(file, "not a file of records");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        store.commit(new Transaction().put(second, new byte[] {2}));
        store.flush();
        return () -> {
            store.commit(new Transaction().remove(first).remove(second));
            store.flush();
            try {
                for (Path file : files(data)) {
                    Files.delete(file);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static List<Path> files(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.toList();
        }
    }

    /** Change la fiche de ce véhicule, puis relit la flotte comme un redémarrage. */
    public static void rewrite(UUID id, UnaryOperator<FleetVessel> change) {
        Fleet fleet = kept();
        fleet.update(change.apply(fleet.get(id).orElseThrow()));
        SpaceServer.get().restartVessels();
    }
}
