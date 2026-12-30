package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Un travail que l'arrêt du serveur a interrompu, ou dont le retour arrière n'a pas pu aboutir : son journal n'a pas la marque
 * « fini ». Il est défait avant tout autre usage de sa zone (elle est verrouillée dès le démarrage), puis le journal est clos
 * une fois les mondes sauvegardés. Un déplacement défait sa source <b>et</b> sa cible : jamais « ni l'une ni l'autre », jamais
 * « les deux ».
 *
 * <p>Les mondes créés en cours de partie reprennent après le service : le travail attend que le sien soit là, tient ses
 * chunks, attend qu'ils soient chargés, puis défait. <b>Il ne renonce pas, et ne rend jamais une zone qu'il n'a pas remise
 * comme elle était</b> : ce qui est défait (les mondes présents) est rendu au fur et à mesure, ce qui ne l'est pas (un monde
 * absent, une erreur) reste verrouillé, le journal est gardé, et le travail le dit ({@link #failure()}, journal du serveur,
 * {@code /space structure jobs}) puis retente.
 */
final class RecoveryJob implements StructureJob<StructureResult>, Work {
    /** Tous les combien de ticks un travail qui attend le dit dans le journal. */
    private static final int REPORT_TICKS = 1200;
    /** Tous les combien de ticks on retente de tenir les chunks, ou un retour arrière qui a échoué. */
    private static final int RETRY_TICKS = 100;

    private final StructureServiceImpl service;
    private final Path file;
    private final UUID id;
    private final List<Id> dimensions = new ArrayList<>();
    private final List<Box> boxes = new ArrayList<>();
    private final List<UndoJournal.Batch> batches;
    /** La prise de chaque zone, ou {@code null} tant qu'elle n'est pas tenue (ou une fois rendue). */
    private final List<UUID> zoneHolds = new ArrayList<>();
    private final List<RecoveryJob> earlier = new ArrayList<>();
    private final List<Notice> notes = new ArrayList<>();
    private final CompletableFuture<StructureResult> result = new CompletableFuture<>();
    private final boolean damaged;
    private final Notice base;
    private final Set<Id> handedBack = new LinkedHashSet<>();
    private State state = State.ROLLING_BACK;
    private boolean ended;
    private int waited;
    private int retryIn;
    private int refusals;
    private int failures;
    private Undo undo;
    private Notice failure;

    RecoveryJob(StructureServiceImpl service, Path file, UndoJournal.Contents contents) {
        this.service = service;
        this.file = file;
        this.id = contents.header().job();
        for (UndoJournal.Zone zone : contents.header().zones()) {
            dimensions.add(Id.parse(zone.dimension()));
            boxes.add(zone.box());
            zoneHolds.add(null);
        }
        this.batches = contents.undoOrder();
        this.damaged = contents.damaged();
        if (contents.damaged()) {
            notes.add(Notice.of("job.journal_damaged", "the journal is damaged in the middle: what could be read is undone"));
        }
        this.base = Notice.of("job.interrupted", "interrupted by a stop of the server: %1$s undone from its journal",
                contents.header().kind());
        this.failure = base;
    }

    /** Les zones et leurs mondes, pour que le service les verrouille avant tout. */
    List<Id> dimensions() {
        return dimensions;
    }

    List<Box> boxes() {
        return boxes;
    }

    /** Vrai si l'une des zones de cette reprise recouvre l'une des miennes, dans le même monde. */
    boolean overlaps(RecoveryJob other) {
        for (int i = 0; i < dimensions.size(); i++) {
            for (int j = 0; j < other.dimensions.size(); j++) {
                if (dimensions.get(i).equals(other.dimensions.get(j)) && boxes.get(i).intersects(other.boxes.get(j))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Cette reprise attend que celle-ci, d'un travail plus récent sur les mêmes zones, soit finie : on défait le plus récent d'abord. */
    void after(RecoveryJob newer) {
        earlier.add(newer);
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
    public Optional<Notice> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public List<Notice> notes() {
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
        if (earlier.stream().anyMatch(job -> !job.ended)) {
            failure = Notice.all(List.of(base, Notice.of("job.waits_job",
                    "waiting for a more recent job on the same zone to be undone first")));
            return;
        }
        try {
            if (retryIn > 0) {
                retryIn--;
                return;
            }
            if (!hold()) {
                return;
            }
            if (undo == null) {
                undo = new Undo(service, dimensions, boxes, batches);
            }
            boolean all = undo.step(System.nanoTime() + service.share());
            handBack();
            if (all) {
                finish();
                return;
            }
            Set<Id> missing = undo.missingDimensions();
            if (!missing.isEmpty()) {
                failure = Notice.all(List.of(base, Notice.of("job.waits_world",
                        "waiting for the world %1$s: the rest is undone, its zone stays locked and the journal is kept",
                        String.join(", ", missing.stream().map(Id::toString).toList()))));
                if (++waited % REPORT_TICKS == 1) {
                    EriniumSpace.LOGGER.warn("Space plans: the undo of the job {} waits for the world {}", id, missing);
                }
            } else {
                failure = base;
                if (undo.blockedTicks() > 0 && undo.blockedTicks() % REPORT_TICKS == 0) {
                    EriniumSpace.LOGGER.warn("Space plans: the undo of the job {} still waits for its chunks", id);
                }
            }
        } catch (RuntimeException e) {
            // Une erreur n'est pas une raison de rendre la zone : le journal est gardé, les verrous aussi, le retour arrière
            // est refait en entier (il est sans effet sur ce qui est déjà remis) un peu plus tard.
            if (failures++ % (REPORT_TICKS / RETRY_TICKS) == 0) {
                EriniumSpace.LOGGER.error("Space plans: the undo of the job {} failed, it is retried: the zone stays locked and "
                        + "the journal is kept", id, e);
            }
            failure = Notice.all(List.of(base, Notice.of("job.undo_retried",
                    "the undo failed (%1$s): retried, the zone stays locked and the journal is kept", e)));
            undo = null;
            retryIn = RETRY_TICKS;
        }
    }

    /** Tient les chunks de chaque zone dont le monde est là et n'est pas encore rendu ; faux si le moteur de chunks refuse. */
    private boolean hold() {
        for (int i = 0; i < dimensions.size(); i++) {
            if (zoneHolds.get(i) != null || handedBack.contains(dimensions.get(i)) || service.level(dimensions.get(i)) == null) {
                continue;
            }
            try {
                ChunkHold hold = service.holdFor(id, dimensions.get(i), boxes.get(i), "recovery");
                zoneHolds.set(i, hold.id());
            } catch (SpaceRefusedException e) {
                // Le moteur de chunks n'en veut pas maintenant : on retente plus tard.
                retryIn = RETRY_TICKS;
                if (refusals++ % (REPORT_TICKS / RETRY_TICKS) == 0) {
                    EriniumSpace.LOGGER.warn("Space plans: the undo of the job {} cannot hold its chunks: {}", id,
                            e.getMessage());
                }
                return false;
            }
        }
        return true;
    }

    /** Rend la zone de chaque monde dont tout est défait : seul ce qui reste à défaire reste verrouillé et tenu. */
    private void handBack() {
        Set<Id> pending = undo.pendingDimensions();
        for (int i = 0; i < dimensions.size(); i++) {
            Id dimension = dimensions.get(i);
            if (pending.contains(dimension) || handedBack.contains(dimension)) {
                continue;
            }
            handedBack.add(dimension);
            service.locks().unlock(id, dimension);
            if (zoneHolds.get(i) != null) {
                service.release(zoneHolds.get(i));
                zoneHolds.set(i, null);
            }
        }
    }

    private void finish() {
        List<Notice> problems = undo.problems();
        notes.addAll(problems);
        boolean clean = problems.isEmpty() && !damaged;
        if (!clean) {
            EriniumSpace.LOGGER.error("Space plans: the job {} is undone, with problems ({}): the journal is kept as {}", id,
                    problems.isEmpty() ? "damaged journal" : problems, file.getFileName() + ".incomplete");
        }
        EriniumSpace.LOGGER.info("Space plans: the job {} that a stop had interrupted is undone", id);
        // Défait en mémoire ; le journal n'est clos qu'une fois les mondes sauvegardés : un nouvel arrêt rejoue le retour
        // arrière, qui ne change rien à ce qui est déjà remis.
        service.awaitSave(id, file, dimensions, clean ? StructureServiceImpl.Settle.DELETE
                : StructureServiceImpl.Settle.KEEP_INCOMPLETE);
        failure = base;
        state = State.FAILED;
        end();
        result.completeExceptionally(new IllegalStateException(failure.text()));
    }

    private void end() {
        ended = true;
        service.ended(id, zoneHolds.stream().filter(java.util.Objects::nonNull).toList());
    }

    @Override
    public String toString() {
        return "recovery " + id + " (" + state + ")";
    }
}
