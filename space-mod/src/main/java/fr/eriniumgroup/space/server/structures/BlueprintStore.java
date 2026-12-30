package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.BlueprintCodec;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.DurableFiles;
import fr.eriniumgroup.space.core.structures.BlueprintEntry;
import fr.eriniumgroup.space.core.structures.BlueprintIndex;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Les fichiers {@code .bp} sous {@code <monde>/eriniumspace/blueprints/<espace>/<chemin>.bp}, et leur accord avec le
 * registre. Le fichier est écrit en premier, d'un seul coup, puis le registre : une coupure entre les deux laisse un
 * fichier que le démarrage suivant note ({@link #reconcile}).
 */
final class BlueprintStore {
    static final String EXTENSION = ".bp";
    private static final int MAX_NAMESPACE = 32;
    private static final int MAX_PATH = 192;
    private static final Set<String> RESERVED = Set.of("con", "prn", "aux", "nul", "com1", "com2", "com3", "com4", "com5",
            "com6", "com7", "com8", "com9", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private final Path root;
    private final BlueprintIndex index;
    private final CachedStore store;

    BlueprintStore(Path root, BlueprintIndex index, CachedStore store) {
        this.root = root.toAbsolutePath().normalize();
        this.index = index;
        this.store = store;
    }

    /**
     * Vérifie qu'un identifiant peut être un nom de fichier sur tous les systèmes : segments non vides, ni {@code .} ni
     * {@code ..}, rien qui finisse par un point, aucun nom réservé de Windows, des longueurs bornées.
     *
     * @throws IllegalArgumentException sinon
     */
    static void checkId(Id id) {
        if (id.namespace().length() > MAX_NAMESPACE) {
            throw new IllegalArgumentException("the namespace of a plan is " + MAX_NAMESPACE + " characters at most");
        }
        if (id.path().length() > MAX_PATH) {
            throw new IllegalArgumentException("the path of a plan is " + MAX_PATH + " characters at most");
        }
        checkSegment(id.namespace(), id);
        for (String segment : id.path().split("/", -1)) {
            checkSegment(segment, id);
        }
    }

    private static void checkSegment(String segment, Id id) {
        String base = segment.contains(".") ? segment.substring(0, segment.indexOf('.')) : segment;
        if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.endsWith(".")
                || RESERVED.contains(base.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("'" + id + "' cannot be the name of a file: the part '" + segment
                    + "' is empty, a dot, ends with a dot or is a name Windows reserves");
        }
    }

    /** Le fichier d'un plan, sous la racine quoi qu'on lui donne. */
    Path file(Id id) {
        checkId(id);
        Path file = root.resolve(id.namespace()).resolve(id.path() + EXTENSION).normalize();
        if (!file.startsWith(root)) {
            throw new IllegalArgumentException("'" + id + "' leaves the plan folder");
        }
        return file;
    }

    boolean exists(Id id) {
        return index.get(id).isPresent() || Files.exists(file(id));
    }

    byte[] read(Id id) throws IOException {
        return Files.readAllBytes(file(id));
    }

    void write(Id id, byte[] content) throws IOException {
        DurableFiles.write(file(id), content);
    }

    /** @return vrai si le fichier existait */
    boolean delete(Id id) throws IOException {
        try {
            DurableFiles.delete(file(id));
            return true;
        } catch (NoSuchFileException e) {
            return false;
        }
    }

    /**
     * Met d'accord les fichiers et le registre, au démarrage : les restes d'écriture ({@code .bp.tmp}) sont effacés ; un
     * fichier que le registre ne connaît pas (coupure entre le fichier et le registre) est relu et noté ; un fichier dont
     * le poids n'est pas celui du registre est relu ; une notice sans fichier est retirée. Un fichier illisible n'est ni
     * effacé ni noté : il reste là et est signalé.
     *
     * @return ce qui n'a pas pu être mis d'accord, pour le journal
     */
    List<Notice> reconcile() {
        List<Notice> problems = new ArrayList<>();
        Set<Id> seen = new HashSet<>();
        List<BlueprintEntry> found = new ArrayList<>();
        if (Files.isDirectory(root)) {
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path path : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                    String name = path.getFileName().toString();
                    if (name.endsWith(EXTENSION + ".tmp")) {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException e) {
                            problems.add(Notice.of("data.leftover", "cannot remove the leftover %1$s: %2$s", path, e.getMessage()));
                        }
                    } else if (name.endsWith(EXTENSION)) {
                        examine(path, seen, found, problems);
                    }
                }
            } catch (IOException | RuntimeException e) {
                problems.add(Notice.of("data.plan_list", "cannot list the plans in %1$s: %2$s", root, e));
            }
        }
        List<Id> orphans = index.all().stream().map(BlueprintEntry::id).filter(id -> !seen.contains(id)).toList();
        if (!found.isEmpty() || !orphans.isEmpty()) {
            store.batch(false, () -> {
                found.forEach(index::put);
                orphans.forEach(index::remove);
            });
        }
        orphans.forEach(id -> problems.add(Notice.of("data.plan_orphan",
                "the plan %1$s had no file: it is dropped from the list", id)));
        return problems;
    }

    private void examine(Path path, Set<Id> seen, List<BlueprintEntry> found, List<Notice> problems) {
        Id id;
        try {
            Path relative = root.relativize(path.toAbsolutePath().normalize());
            if (relative.getNameCount() < 2) {
                problems.add(Notice.of("data.plan_folder", "the file %1$s is not under a namespace folder: left alone",
                    path));
                return;
            }
            StringBuilder text = new StringBuilder();
            for (int i = 1; i < relative.getNameCount(); i++) {
                text.append(i > 1 ? "/" : "").append(relative.getName(i));
            }
            String joined = text.substring(0, text.length() - EXTENSION.length());
            id = new Id(relative.getName(0).toString(), joined);
            checkId(id);
        } catch (IllegalArgumentException e) {
            problems.add(Notice.of("data.plan_name", "the file %1$s does not have the name of a plan: left alone (%2$s)",
                    path, e.getMessage()));
            return;
        }
        seen.add(id);
        try {
            long size = Files.size(path);
            BlueprintEntry known = index.get(id).orElse(null);
            if (known != null && known.bytes() == size) {
                return;
            }
            Blueprint plan = BlueprintCodec.read(Files.readAllBytes(path), Blueprint.MAX_VOLUME, Long.MAX_VALUE / 2);
            found.add(BlueprintEntry.of(id, plan, size, Files.getLastModifiedTime(path).toMillis() / 1000.0));
        } catch (IOException | RuntimeException e) {
            // Un fichier abîmé ou d'un format plus récent reste en place, et sa notice aussi : rien n'est effacé.
            problems.add(Notice.of("data.plan", "the plan %1$s cannot be read: %2$s", id, e.getMessage()));
        }
    }
}
