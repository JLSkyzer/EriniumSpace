package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.sectors.SectorFiller;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.sectors.SectorReclaimEvent;
import fr.eriniumgroup.space.api.sectors.SectorView;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.sectors.SectorRecord;
import fr.eriniumgroup.space.core.sectors.WorkBudget.Step;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraftforge.common.MinecraftForge;

/**
 * Reprend ce que les mods ont mis dans les secteurs où personne n'est revenu, si le réglage le demande
 * ({@code sectors.reclaimUntouchedHours}). Un secteur n'est repris que tout entier, et seulement si rien n'a été touché,
 * si rien ne tient à ce qu'il contient, et si les mods sont d'accord : un seul « non », et rien n'est retiré.
 *
 * <p>Ce à quoi les choses tiennent est relevé une fois par vague ({@link SectorSurvey}) pour écarter vite ce qui reste,
 * puis de nouveau, pour un seul secteur, juste avant de le retirer : entre les deux, le code d'un mod a pu tout changer.
 */
final class SectorReclaim {
    private final SpaceServer space;
    private final SectorServiceImpl sectors;
    private final Registrations types = EriniumSpace.registrations();
    /** Les choses regardées en un tick, même sans limite de temps. */
    private final int perTick;
    private int last;
    /** Vrai tant qu'une vague n'est pas finie : la suivante l'attend. */
    private boolean running;
    private int lookedNow;
    private long looked;

    SectorReclaim(SpaceServer space, SectorServiceImpl sectors, int perTick) {
        this.space = space;
        this.sectors = sectors;
        this.perTick = perTick;
    }

    void tick(int ticks) {
        lookedNow = 0;
        if (ticks - last >= 20L * SpaceConfig.SECTOR_RECLAIM_CHECK_SECONDS.get()) {
            start(ticks);
        }
    }

    /** Cherche les secteurs à reprendre ; ils sont examinés un par un, quand il n'y a rien de plus pressé. */
    void start(int ticks) {
        last = ticks;
        sectors.keep(limit());
        if (running) {
            return;
        }
        Iterator<SectorKey> left = sectors.untouchedSince(limit()).iterator();
        if (left.hasNext() && allReadable()) {
            running = true;
            space.work().submitSteps(SectorPriority.BACKGROUND, new Wave(left)::step);
        }
    }

    /** Combien de choses ont été regardées depuis le démarrage. */
    long looked() {
        return looked;
    }

    /** L'heure avant laquelle il faut l'avoir quitté ; aucune ne convient si le réglage vient d'être coupé. */
    private double limit() {
        double hours = SpaceConfig.SECTOR_RECLAIM_HOURS.get();
        return hours > 0 ? space.simulation().clock().time() - hours * 3600 : Double.NEGATIVE_INFINITY;
    }

    // Ce qui ne se lit pas

    /**
     * Combien d'enregistrements ne se lisent pas, par table : l'un d'eux tient peut-être à un objet, est peut-être l'objet
     * lui-même, et on ne le saura qu'une fois qu'il se lira.
     */
    Map<String, Integer> unreadable() {
        Map<String, Integer> found = new LinkedHashMap<>();
        BiConsumer<String, Integer> told = (table, records) -> {
            if (records > 0) {
                found.put(table, records);
            }
        };
        told.accept("fleet", space.vessels().unreadable());
        told.accept("regions", space.regions().unreadable());
        told.accept("zones", space.zones().unreadable());
        space.events().unreadable(told);
        told.accept("objects", space.objects().unreadable());
        told.accept("sectors", sectors.unreadable());
        told.accept("damaged files", space.simulation().damagedFiles());
        return found;
    }

    /** {@return ces comptes, en clair : « zones 1, objects 3 »} */
    static String said(Map<String, Integer> unreadable) {
        return String.join(", ", unreadable.entrySet().stream().map(table -> table.getKey() + " " + table.getValue())
                .toList());
    }

    private boolean allReadable() {
        Map<String, Integer> unreadable = unreadable();
        if (!unreadable.isEmpty()) {
            warn("no sector is taken back while records of these tables cannot be read: " + said(unreadable));
        }
        return unreadable.isEmpty();
    }

    /** Dit une fois par minute au plus : la recherche recommence sans cesse. */
    private static void warn(String what) {
        if (EriniumSpace.registrations().failures.toSay("sectors taken back")) {
            EriniumSpace.LOGGER.warn("Space: {} (said once a minute)", what);
        }
    }

    // Une vague

    private final class Wave {
        final Iterator<SectorKey> left;
        @Nullable
        SectorSurvey survey;

        Wave(Iterator<SectorKey> left) {
            this.left = left;
        }

        Step step() {
            if (sectors.stopped()) {
                return end();
            }
            if (lookedNow >= perTick) {
                return Step.NEXT;
            }
            if (survey == null) {
                survey = survey();
                if (survey != null && survey.anywhere() != null) {
                    warn("no sector is taken back while nobody knows the place of " + survey.anywhere());
                    survey = null;
                }
                return survey == null ? end() : Step.MORE;
            }
            SectorKey sector = left.next();
            SpaceServer.guard("taking back " + sector, () -> consider(sector, survey));
            return left.hasNext() ? Step.MORE : end();
        }

        private Step end() {
            running = false;
            return Step.DONE;
        }
    }

    /** {@return le relevé pour tous les secteurs, {@code null} s'il a échoué} */
    @Nullable
    private SectorSurvey survey() {
        SectorSurvey survey = ModCalls.askOften("what hangs on the sectors", null,
                () -> new SectorSurvey(space, sectors, sectors::framesIn));
        count(survey == null ? 0 : survey.looked());
        return survey;
    }

    private void count(int more) {
        looked += more;
        lookedNow += more;
    }

    private boolean held(SectorSurvey survey, SectorKey sector, List<FreeObject> made) {
        int before = survey.looked();
        boolean held = survey.holds(sector, made);
        count(survey.looked() - before);
        return held;
    }

    private void consider(SectorKey sector, SectorSurvey survey) {
        if (!sectors.quietSince(sector, limit())) {
            return;
        }
        sectors.removable(sector);
        List<FreeObject> made = space.objects().madeIn(sector);
        // Ce qu'on voit soi-même d'abord : les mods ne sont interrogés que s'il ne reste que leur avis.
        if (held(survey, sector, made) || !agreed(sector, made)) {
            return;
        }
        SectorSurvey now = new SectorSurvey(space, sectors, system -> List.of(sector.frame()));
        count(now.looked());
        if (!held(now, sector, made) && unchanged(sector, made)) {
            sectors.take(sector, made);
        }
    }

    /** Vrai si rien n'y a bougé pendant que des mods répondaient. */
    private boolean unchanged(SectorKey sector, List<FreeObject> made) {
        return sectors.quietSince(sector, limit()) && space.objects().madeIn(sector).equals(made);
    }

    /** Ceux qui l'ont rempli, puis une seule question à tous les mods, pour tout le secteur. */
    private boolean agreed(SectorKey sector, List<FreeObject> made) {
        SectorView view = sectors.view(sector);
        for (Id id : sectors.record(sector).map(SectorRecord::filledBy).orElse(Set.of())) {
            SectorFiller filler = types.sectorFillers.get(id).orElse(null);
            // Son mod est absent : personne ne peut dire oui à sa place, ni remplir de nouveau.
            if (filler == null
                    || !ModCalls.askOften("mayReclaim of sector filler " + id, false, () -> filler.mayReclaim(view))) {
                return false;
            }
        }
        if (!unchanged(sector, made)) {
            return false;
        }
        List<SpaceObject> leaving = made.stream().<SpaceObject>map(ObjectView::new).toList();
        return ModCalls.askOften("a listener of SectorReclaimEvent", false,
                () -> !MinecraftForge.EVENT_BUS.post(new SectorReclaimEvent(sectors.view(sector), leaving)));
    }
}
