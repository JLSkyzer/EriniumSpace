package fr.eriniumgroup.space.core.persistence;

import fr.eriniumgroup.space.core.storage.DurableFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Copies datées du dossier de données, en deux temps : {@link #copy} depuis le fil qui écrit, pour saisir un état
 * entier, puis {@link #publish}, qui force la copie sur disque et élague, sans bloquer les écritures.
 */
public final class Backups {
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);
    private static final Pattern NAME = Pattern.compile("snapshot-\\d{8}-\\d{6}-\\d{3}(-\\d+)?");
    private static final String PARTIAL = "partial-";

    private Backups() {
    }

    public static Path snapshot(Path source, Path backupDir, int keep, long epochMillis) throws IOException {
        return publish(copy(source, backupDir, epochMillis), keep);
    }

    /** Copie les données dans un dossier encore « partiel ». Les restes d'essais ratés sont d'abord effacés. */
    public static Path copy(Path source, Path backupDir, long epochMillis) throws IOException {
        if (backupDir.toAbsolutePath().normalize().startsWith(source.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("the backup folder cannot be inside the data folder");
        }
        Files.createDirectories(backupDir);
        for (Path leftover : matching(backupDir, Pattern.compile(PARTIAL + NAME.pattern()))) {
            delete(leftover);
        }
        String base = "snapshot-" + DATE.format(Instant.ofEpochMilli(epochMillis));
        String name = base;
        for (int n = 1; Files.exists(backupDir.resolve(name)); n++) {
            name = base + "-" + n;
        }
        Path partial = backupDir.resolve(PARTIAL + name);
        try {
            copyTree(source, partial);
        } catch (IOException e) {
            discard(partial, e);
            throw e;
        }
        return partial;
    }

    /**
     * Fait d'une copie une sauvegarde, puis supprime les plus anciennes au-delà de {@code keep}. Celle qu'on vient
     * de faire reste toujours, même si l'horloge du PC a reculé. Rien d'autre n'est touché.
     */
    public static Path publish(Path partial, int keep) throws IOException {
        if (keep < 1) {
            throw new IllegalArgumentException("keep at least one snapshot");
        }
        Path backupDir = partial.getParent();
        Path target = backupDir.resolve(partial.getFileName().toString().substring(PARTIAL.length()));
        try {
            for (Path file : files(partial)) {
                DurableFiles.force(file);
            }
            DurableFiles.rename(partial, target);
        } catch (IOException e) {
            discard(partial, e);
            throw e;
        }
        List<Path> older = matching(backupDir, NAME);
        older.remove(target);
        older.sort(Comparator.comparing(path -> path.getFileName().toString()));
        for (int i = 0; i < older.size() - (keep - 1); i++) {
            // Renommée d'abord : une suppression interrompue ne laisse pas une sauvegarde à moitié vide.
            Path doomed = backupDir.resolve(PARTIAL + older.get(i).getFileName());
            DurableFiles.rename(older.get(i), doomed);
            delete(doomed);
        }
        return target;
    }

    private static List<Path> matching(Path directory, Pattern name) throws IOException {
        List<Path> found = new ArrayList<>();
        try (var entries = Files.list(directory)) {
            entries.filter(path -> name.matcher(path.getFileName().toString()).matches()).forEach(found::add);
        }
        return found;
    }

    private static List<Path> files(Path directory) throws IOException {
        try (var walk = Files.walk(directory)) {
            return walk.filter(Files::isRegularFile).toList();
        }
    }

    private static void copyTree(Path source, Path target) throws IOException {
        Files.createDirectories(target);
        if (!Files.isDirectory(source)) {
            return;
        }
        try (var walk = Files.walk(source)) {
            for (Path path : walk.toList()) {
                Path copy = target.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(copy);
                } else {
                    Files.copy(path, copy);
                }
            }
        }
    }

    private static void discard(Path partial, IOException cause) {
        try {
            delete(partial);
        } catch (IOException e) {
            cause.addSuppressed(e);
        }
    }

    private static void delete(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (var walk = Files.walk(directory)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }
}
