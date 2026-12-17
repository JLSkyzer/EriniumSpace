package fr.eriniumgroup.space.core.persistence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Copies datées du dossier de données. À appeler depuis le fil qui écrit, pour copier un état entier. */
public final class Backups {
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);
    private static final Pattern NAME = Pattern.compile("snapshot-\\d{8}-\\d{6}-\\d{3}(-\\d+)?");

    private Backups() {
    }

    /** Crée la copie, puis supprime les plus anciennes au-delà de {@code keep}. Ne touche à rien d'autre. */
    public static Path snapshot(Path source, Path backupDir, int keep, long epochMillis) throws IOException {
        if (keep < 1) {
            throw new IllegalArgumentException("keep at least one snapshot");
        }
        if (backupDir.toAbsolutePath().normalize().startsWith(source.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("the backup folder cannot be inside the data folder");
        }
        Files.createDirectories(backupDir);
        String base = "snapshot-" + DATE.format(Instant.ofEpochMilli(epochMillis));
        Path target = backupDir.resolve(base);
        for (int n = 1; Files.exists(target); n++) {
            target = backupDir.resolve(base + "-" + n);
        }
        // Copiée à côté puis renommée : une copie interrompue n'est pas prise pour une sauvegarde.
        Path partial = backupDir.resolve("partial-" + target.getFileName());
        delete(partial);
        copy(source, partial);
        Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
        prune(backupDir, keep);
        return target;
    }

    private static void copy(Path source, Path target) throws IOException {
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

    private static void prune(Path backupDir, int keep) throws IOException {
        List<Path> snapshots = new ArrayList<>();
        try (var entries = Files.list(backupDir)) {
            entries.filter(p -> NAME.matcher(p.getFileName().toString()).matches()).forEach(snapshots::add);
        }
        snapshots.sort(Comparator.comparing(p -> p.getFileName().toString()));
        for (int i = 0; i < snapshots.size() - keep; i++) {
            delete(snapshots.get(i));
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
