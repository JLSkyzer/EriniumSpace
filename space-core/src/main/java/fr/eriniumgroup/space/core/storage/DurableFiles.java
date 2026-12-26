package fr.eriniumgroup.space.core.storage;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.TRUNCATE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Écritures qui survivent à une coupure. Sous Windows un antivirus peut tenir un fichier un instant : les
 * opérations sont réessayées.
 */
public final class DurableFiles {
    private static final int ATTEMPTS = 20;

    private interface Operation {
        void run() throws IOException;
    }

    private DurableFiles() {
    }

    /**
     * Écrit un fichier entier, créant ses dossiers : écrit à côté sous le nom {@code <fichier>.tmp}, forcé jusqu'au
     * disque, puis renommé d'un coup. Après une coupure on a l'ancien ou le nouveau, jamais un fichier à moitié écrit
     * (un {@code .tmp} peut rester : il est sans valeur).
     *
     * @param file    le fichier
     * @param content tout son contenu
     * @throws IOException si l'écriture échoue
     */
    public static void write(Path file, byte[] content) throws IOException {
        replace(file, content);
    }

    /** Remplace un fichier entier : après une coupure il est soit l'ancien, soit le nouveau. */
    static void replace(Path file, byte[] content) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        retrying(() -> {
            try (FileChannel channel = FileChannel.open(temporary, CREATE, WRITE, TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(content);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
        });
        retrying(() -> Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING));
    }

    /** Force le contenu d'un fichier déjà écrit jusqu'au disque. */
    public static void force(Path file) throws IOException {
        retrying(() -> {
            try (FileChannel channel = FileChannel.open(file, WRITE)) {
                channel.force(true);
            }
        });
    }

    public static void rename(Path from, Path to) throws IOException {
        retrying(() -> Files.move(from, to, ATOMIC_MOVE));
    }

    /** Supprime un fichier ; {@link NoSuchFileException} s'il n'existe pas. */
    public static void delete(Path file) throws IOException {
        retrying(() -> Files.delete(file));
    }

    private static void retrying(Operation operation) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                operation.run();
                return;
            } catch (NoSuchFileException e) {
                throw e;
            } catch (FileSystemException e) {
                if (attempt >= ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(25);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
