package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Un travail que l'arrêt du serveur a interrompu : son journal n'a pas la marque « fini ». Il est défait avant tout autre usage
 * de sa zone (elle est verrouillée dès le démarrage), puis le journal est supprimé. Un déplacement défait sa source <b>et</b>
 * sa cible : jamais « ni l'une ni l'autre », jamais « les deux ».
 *
 * <p>Les mondes créés en cours de partie reprennent après le service : le travail attend que le sien soit là, tient ses
 * chunks, attend qu'ils soient chargés, puis défait. Il ne renonce pas : une zone qu'on n'a pas pu remettre reste verrouillée.
 */
final class RecoveryJob implements StructureJob<StructureResult>, Work {
    /** Tous les combien de ticks un travail qui attend le dit dans le journal du serveur. */
    private static final int REPORT_TICKS = 1200;
    /** Tous les combien de ticks on retente de tenir les chunks, quand la demande a été refusée. */
    private static final int RETRY_TICKS = 100;

    private final StructureServiceImpl service;
    private final Path file;
    private final UUID id;
    private final List<Id> dimensions = new ArrayList<>();
    private final List<Box> boxes = new ArrayList<>();
    private final List<UndoJournal.Batch> batches;
    private final List<UUID> holds = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private final CompletableFuture<StructureResult> result = new CompletableFuture<>();
    private final boolean damaged;
    private State state = State.ROLLING_BACK;
    private boolean ended;
    private boolean held;
    private int waited;
    private int retryIn;
    private int refusals;
    private Undo undo;
    private String failure;

    RecoveryJob(StructureServiceImpl service, Path file, UndoJournal.Contents contents) {
        this.service = service;
        this.file = file;
        this.id = contents.header().job();
        for (UndoJournal.Zone zone : contents.header().zones()) {
            dimensions.add(Id.parse(zone.dimension()));
            boxes.add(zone.box());
        }
        this.batches = contents.undoOrder();
        this.damaged = contents.damaged();
        if (contents.damaged()) {
            notes.add("the journal is damaged in the middle: what could be read is undone");
        }
        failure = "interrupted by a stop of the server: " + contents.header().kind() + " undone at the start";
    }

    /** Les zones et leurs mondes, pour que le service les verrouille avant tout. */
    List<Id> dimensions() {
        return dimensions;
    }

    List<Box> boxes() {
        return boxes;
    }

    @Override
    public UUID id() {
        return id;
    }

    @Override
    public State state() {
        return state;
    }

    @Override
    public double progress() {
        return ended ? 1 : undo == null ? 0 : undo.progress();
    }

    @Override
    public Optional<String> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public List<String> notes() {
        return List.copyOf(notes);
    }

    @Override
    public CompletableFuture<StructureResult> result() {
        return result;
    }

    /** Un retour arrière de démarrage ne s'annule pas : il rend le monde comme il était. */
    @Override
    public void cancel() {
    }

    @Override
    public boolean ended() {
        return ended;
    }

    @Override
    public StructureJob<?> job() {
        return this;
    }

    @Override
    public void step() {
        if (ended) {
            return;
        }
        try {
            if (!held && !hold()) {
                return;
            }
            if (undo == null) {
                undo = new Undo(service, dimensions, boxes, batches);
            }
            if (undo.step(System.nanoTime() + service.share())) {
                finish();
            } else if (undo.blockedTicks() > 0 && undo.blockedTicks() % REPORT_TICKS == 0) {
                EriniumSpace.LOGGER.warn("Space plans: the undo of the job {} still waits for its chunks", id);
            }
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space plans: the undo of the job {} failed, it is retried at the next start", id, e);
            failure = "the undo failed: " + e;
            state = State.FAILED;
            end();
            result.completeExceptionally(new IllegalStateException(failure, e));
        }
    }

    /** Tient les chunks de chaque zone, quand son monde est là. */
    private boolean hold() {
        for (Id dimension : dimensions) {
            if (service.level(dimension) == null) {
                if (++waited % REPORT_TICKS == 1) {
                    EriniumSpace.LOGGER.info("Space plans: the undo of the job {} waits for the world {}", id, dimension);
                }
                return false;
            }
        }
        if (retryIn > 0) {
            retryIn--;
            return false;
        }
        for (int i = 0; i < dimensions.size(); i++) {
            try {
                ChunkHold hold = service.holdFor(id, dimensions.get(i), boxes.get(i), "recovery");
                holds.add(hold.id());
            } catch (SpaceRefusedException e) {
                // Le moteur de chunks n'en veut pas maintenant : ce qui est tenu est rendu, on retente plus tard.
                holds.forEach(service::release);
                holds.clear();
                retryIn = RETRY_TICKS;
                if (refusals++ % (REPORT_TICKS / RETRY_TICKS) == 0) {
                    EriniumSpace.LOGGER.warn("Space plans: the undo of the job {} cannot hold its chunks: {}", id,
                            e.getMessage());
                }
                return false;
            }
        }
        held = true;
        return true;
    }

    private void finish() {
        List<String> problems = undo.problems();
        notes.addAll(problems);
        try {
            if (problems.isEmpty() && !damaged) {
                Files.deleteIfExists(file);
            } else {
                Files.move(file, file.resolveSibling(file.getFileName() + ".incomplete"), StandardCopyOption.REPLACE_EXISTING);
                EriniumSpace.LOGGER.error("Space plans: the job {} is undone, with problems ({}): the journal is kept as {}",
                        id, problems.isEmpty() ? "damaged journal" : problems, file.getFileName() + ".incomplete");
            }
        } catch (IOException e) {
            EriniumSpace.LOGGER.warn("Space plans: cannot delete the journal {}: {}", file, e.toString());
        }
        EriniumSpace.LOGGER.info("Space plans: the job {} that a stop had interrupted is undone", id);
        state = State.FAILED;
        end();
        result.completeExceptionally(new IllegalStateException(failure));
    }

    private void end() {
        ended = true;
        service.ended(id, holds);
    }

    @Override
    public String toString() {
        return "recovery " + id + " (" + state + ")";
    }
}
