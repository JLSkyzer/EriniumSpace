package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.api.damage.IntegrityLayout;
import fr.eriniumgroup.space.api.vessels.BodyPart;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.config.PartLink;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.integrity.IntegrityMath;
import fr.eriniumgroup.space.core.integrity.IntegrityRecord;
import fr.eriniumgroup.space.core.integrity.IntegrityRecord.Part;
import fr.eriniumgroup.space.core.integrity.PartWatch;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.CachedStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

/**
 * Les composants qui sont des pièces d'un corps ({@code IntegrityLayout.Builder.axionPart}). Tant qu'un véhicule a un corps
 * avec cette pièce, c'est la santé de la pièce qui compte : ce qu'elle perd est ôté au composant, et ce que le moteur ôte ou
 * rend au composant est posé sur elle. Un corps neuf reçoit ce qui est écrit. Fil du serveur seulement.
 *
 * <p>Ce qui est tenu ici n'est qu'une mémoire à côté de la table des points : un lot abandonné la ramène où elle était, et
 * rien n'est posé sur un corps avant que le lot ne soit acquis.
 */
final class PartHealth {
    /** Ce qu'un composant qui se recharge doit avoir repris pour que sa pièce le reçoive : chaque pose couvre un coup du même tick. */
    private static final double WORTH = 0.005;

    private final SpaceServer space;
    private final IntegrityServiceImpl points;
    private final CachedStore store;
    private final Map<UUID, Link> links = new HashMap<>();
    /** Ceux dont on lit les pièces : ce qu'un mod demande en répondant ne les relit pas. */
    private final Set<UUID> reading = new HashSet<>();

    /** Un corps et ce qu'on sait de ses pièces, par composant. */
    private static final class Link {
        private final PilotableBody body;
        private final Map<String, PartWatch> watches = new HashMap<>();
        /** Ceux dont la pièce doit recevoir ce qui est écrit, quoi qu'on y lise. */
        private final Set<String> owing = new HashSet<>();
        private int readAt = Integer.MIN_VALUE;
        private int struckAt = Integer.MIN_VALUE;
        /** Le dernier choc donné à ce corps : ce qu'il perd ensuite vient de lui. */
        @Nullable
        private DamageRequest blow;

        private Link(PilotableBody body) {
            this.body = body;
        }
    }

    PartHealth(SpaceServer space, IntegrityServiceImpl points, CachedStore store) {
        this.space = space;
        this.points = points;
        this.store = store;
    }

    private int ticks() {
        return space.server().getTickCount();
    }

    private static boolean off() {
        return SpaceConfig.DAMAGE_AXION_LINK.get() == PartLink.OFF;
    }

    @Nullable
    private static UUID vessel(Ref ref) {
        return ref.kind().equals(Ref.VESSEL) ? Places.uuid(ref).orElse(null) : null;
    }

    /** {@return la santé de chaque pièce de ce corps} Vide s'il n'en a pas, ou ne sait pas le dire. */
    private static Map<String, Double> health(PilotableBody body) {
        Map<String, Double> found = new HashMap<>();
        for (BodyPart part : ModCalls.askOften("the parts of a vessel body", List.<BodyPart>of(), body::parts)) {
            found.put(part.name(), part.health());
        }
        return found;
    }

    private static boolean names(@Nullable IntegrityLayout layout) {
        return layout != null && layout.components().stream().anyMatch(component -> component.axionPart().isPresent());
    }

    /** {@return les composants que la santé d'une pièce mène en ce moment} */
    Set<String> led(Ref ref) {
        Link link = links.get(vessel(ref));
        return link == null || off() ? Set.of() : Set.copyOf(link.watches.keySet());
    }

    /**
     * Vrai si ce composant, entier, doit quand même rester écrit : il est une pièce d'un corps qui n'est pas là, et qui
     * reviendrait avec ce qu'elle avait perdu.
     */
    boolean owed(Ref ref, IntegrityLayout layout, String component) {
        UUID id = vessel(ref);
        return id != null && !links.containsKey(id) && !off()
                && layout.component(component).flatMap(IntegrityLayout.Component::axionPart).isPresent();
    }

    // Lire

    /** Un tick est passé : les corps qui arrivent reçoivent ce qui est écrit, les autres sont relus quand vient leur tour. */
    void tick() {
        if (off()) {
            links.clear();
            return;
        }
        int now = ticks();
        int every = SpaceConfig.DAMAGE_AXION_SAMPLE_TICKS.get();
        for (UUID id : space.vessels().bodied()) {
            Link link = links.get(id);
            boolean due = link == null || every > 0 && Math.floorMod(now + id.hashCode(), every) == 0
                    || !link.owing.isEmpty() || link.watches.values().stream().anyMatch(watch -> watch.listening(now));
            if (due) {
                Ref ref = Ref.vessel(id);
                read(ref);
                Link known = links.get(id);
                // Posée au tick d'un choc, elle le couvrirait.
                if (known != null && known.struckAt != now) {
                    store.afterCommit(() -> push(id, WORTH));
                }
            }
        }
    }

    /** Relit tous les corps présents : tout va être écrit. */
    void readAll() {
        if (!off()) {
            space.vessels().bodied().forEach(id -> read(Ref.vessel(id)));
        }
    }

    /** Relit les pièces du corps de cette chose, une fois par tick au plus. Sans effet si elle n'en a pas. */
    void read(Ref ref) {
        UUID id = vessel(ref);
        PilotableBody body = id == null || off() ? null : space.vessels().pilotable(id).orElse(null);
        if (body == null || reading.contains(id)) {
            return;
        }
        Link before = links.get(id);
        if (before != null && before.body != body) {
            lost(id, before.body);
        }
        reading.add(id);
        try {
            Link link = links.get(id);
            if (link == null) {
                if (!ModCalls.allows("vessel body", body::ready)) {
                    return;
                }
                link = new Link(body);
                links.put(id, link);
            }
            int now = ticks();
            if (link.readAt != now) {
                link.readAt = now;
                follow(id, link, false);
            }
        } finally {
            reading.remove(id);
        }
    }

    /**
     * Ce véhicule n'a plus ce corps : ce qu'il savait de ses pièces est lu une dernière fois, et ce qu'on y avait posé sans
     * qu'il ait eu le temps de le prendre reste écrit, pour le prochain.
     */
    void lost(UUID id, VesselBody body) {
        Link link = links.get(id);
        if (link == null || link.body != body) {
            return;
        }
        if (reading.add(id)) {
            try {
                follow(id, link, true);
            } finally {
                reading.remove(id);
            }
        }
        links.remove(id, link);
    }

    /** @param last vrai si ce corps s'en va */
    private void follow(UUID id, Link link, boolean last) {
        Ref ref = Ref.vessel(id);
        IntegrityLayout layout = points.layout(ref);
        if (!names(layout) || points.unreadable(ref)) {
            link.watches.clear();
            link.owing.clear();
            return;
        }
        Map<String, Double> health = health(link.body);
        int now = ticks();
        double time = points.now();
        IntegrityRecord record = points.written(ref, layout);
        IntegrityRecord before = record;
        double lost = 0;
        List<String> hurt = new ArrayList<>();
        List<String> broken = new ArrayList<>();
        for (IntegrityLayout.Component component : layout.components()) {
            String name = component.name();
            Double read = component.axionPart().map(health::get).orElse(null);
            if (read == null) {
                link.watches.remove(name);
                link.owing.remove(name);
                continue;
            }
            Part part = record.parts().get(name);
            double had = part == null ? component.max() : IntegrityMath.points(part, time);
            PartWatch watch = link.watches.get(name);
            if (watch == null) {
                // Un corps qu'on n'avait pas : ce qui est écrit vaut ; rien d'écrit, c'est lui qui le dit (une épave née ainsi).
                watch = PartWatch.of(part == null ? 1 : read);
                keep(link, name, watch);
                if (part != null) {
                    link.owing.add(name);
                }
            }
            if (!link.owing.contains(name)) {
                PartWatch.Reading news = watch.read(read, now);
                if (news.after() != watch) {
                    keep(link, name, news.after());
                }
                double has = read <= PartWatch.SAME && !news.after().waiting() ? 0
                        : Math.max(0, Math.min(component.max(), had + news.change() * component.max()));
                if (news.change() != 0 && has != had) {
                    if (has < had) {
                        lost += had - has;
                        hurt.add(name);
                        if (has <= 0) {
                            broken.add(name);
                        }
                    }
                    record = record.with(name, new Part(has, component.max(), component.perSecond(), component.delaySeconds(),
                            time, has < had ? time : part == null ? Double.NEGATIVE_INFINITY : part.hitAt()));
                    had = has;
                }
            }
            boolean unheard = link.owing.contains(name) || link.watches.get(name).waiting();
            if (last && unheard) {
                if (!record.parts().containsKey(name)) {
                    record = record.with(name, whole(component, time));
                }
            } else if (!unheard && had >= component.max() && record.parts().containsKey(name)) {
                record = record.without((written, same) -> written.equals(name));
            }
        }
        if (record != before) {
            points.follow(ref, record);
        }
        if (!link.owing.isEmpty() && !last) {
            store.afterCommit(() -> push(id, PartWatch.SAME));
        }
        if (lost > 0) {
            DamageRequest.Builder cause = DamageRequest.builder(ref, DamageRequest.PARTS).points(lost);
            if (hurt.size() == 1) {
                cause.component(hurt.get(0));
            }
            DamageRequest request = link.blow == null ? cause.build() : link.blow;
            store.afterCommit(() -> points.hurt(request, broken, time));
        }
        if (link.blow != null && now - link.struckAt >= PartWatch.LANDING) {
            DamageRequest told = link.blow;
            link.blow = null;
            store.onRollback(() -> link.blow = told);
        }
    }

    /** {@return ce qu'il faut écrire d'une chose entière pour que ses pièces le redeviennent, quoi qu'elles disent} */
    IntegrityRecord intact(Ref ref, IntegrityLayout layout) {
        IntegrityRecord record = IntegrityRecord.INTACT;
        for (IntegrityLayout.Component component : layout.components()) {
            if (vessel(ref) != null && !off() && component.axionPart().isPresent()) {
                record = record.with(component.name(), whole(component, points.now()));
            }
        }
        return record;
    }

    /** {@return ce qui est écrit d'un composant entier qu'il faudra poser sur un corps à son retour} */
    static Part whole(IntegrityLayout.Component component, double time) {
        return new Part(component.max(), component.max(), component.perSecond(), component.delaySeconds(), time,
                Double.NEGATIVE_INFINITY);
    }

    private void keep(Link link, String name, PartWatch next) {
        PartWatch before = link.watches.put(name, next);
        store.onRollback(() -> {
            if (before == null) {
                link.watches.remove(name);
            } else {
                link.watches.put(name, before);
            }
        });
    }

    // Poser

    /** Ce qui est écrit de cette chose a changé autrement que par ses pièces : elles le recevront. */
    void changed(Ref ref) {
        UUID id = vessel(ref);
        if (id != null && links.containsKey(id)) {
            store.afterCommit(() -> push(id, PartWatch.SAME));
        }
    }

    /**
     * Pose sur chaque pièce ce que son composant a de plus ou de moins qu'elle.
     *
     * @param least l'écart au-dessous duquel rien n'est posé
     */
    private void push(UUID id, double least) {
        Link link = links.get(id);
        Ref ref = Ref.vessel(id);
        IntegrityLayout layout = link == null ? null : points.layout(ref);
        if (!names(layout) || space.vessels().pilotable(id).orElse(null) != link.body || points.unreadable(ref)) {
            return;
        }
        int now = ticks();
        double time = points.now();
        IntegrityRecord record = points.written(ref, layout);
        Map<String, Double> health = null;
        for (IntegrityLayout.Component component : layout.components()) {
            String name = component.name();
            PartWatch watch = link.watches.get(name);
            String piece = component.axionPart().orElse(null);
            if (watch == null || piece == null) {
                continue;
            }
            Part part = record.parts().get(name);
            double wanted = part == null ? 1 : IntegrityMath.points(part, time) / component.max();
            double apart = Math.abs(wanted - watch.expected());
            boolean full = wanted >= 1 && apart > PartWatch.SAME;
            if (!link.owing.contains(name) && !full && apart <= least && !watch.overdue(now)) {
                continue;
            }
            health = health == null ? health(link.body) : health;
            Double read = health.get(piece);
            if (read != null && ModCalls.ask("the health of a part of vessel " + id, false,
                    () -> link.body.setPart(piece, wanted))) {
                link.owing.remove(name);
                link.watches.put(name, watch.ask(wanted, read, now));
            }
        }
    }

    // Frapper

    /**
     * Donne ce choc au corps de cette chose.
     *
     * @param cause ce qu'on en dira quand ses pièces auront perdu
     * @return faux s'il ne le prend pas
     */
    boolean strike(Ref ref, IntegrityServiceImpl.Blow blow, double joules, DamageRequest cause) {
        if (!ModCalls.ask("an impact on " + ref, false, () -> blow.body().impact(blow.at(joules)))) {
            return false;
        }
        Link link = links.get(Objects.requireNonNull(vessel(ref)));
        if (link != null) {
            link.struckAt = ticks();
            link.blow = cause;
        }
        return true;
    }
}
