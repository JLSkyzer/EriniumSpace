package fr.eriniumgroup.space.server;

import net.minecraft.world.entity.Entity;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.zones.SubjectKind;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneEnterEvent;
import fr.eriniumgroup.space.api.zones.ZoneLeaveEvent;
import fr.eriniumgroup.space.api.zones.ZoneType;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;

/**
 * Qui est dans quelle zone, et ce que les types et les mods en apprennent : une entrée et une sortie par
 * franchissement. Rien n'est sauvegardé.
 */
final class ZoneTracker {
    record Subject(UUID id, SubjectKind kind) {
    }

    /** Un joueur, un véhicule ou une entité suivie à ce relevé, et les zones qui le contiennent. */
    record Present(Object who, List<ZoneSnapshot> zones) {
    }

    private static final class Member {
        /** Le dernier joueur, véhicule ({@link Vessel}) ou entité vu : pour annoncer son départ. */
        private Object who;
        /** Les zones où il est, chacune telle qu'il l'a vue la dernière fois. */
        private final Map<UUID, Zone> zones = new LinkedHashMap<>();
    }

    private final Map<Subject, Member> inside = new LinkedHashMap<>();
    /** Les annonces en attente : ce qu'un mod retire pendant une annonce s'annonce après elle. */
    private final ArrayDeque<Runnable> notices = new ArrayDeque<>();
    private boolean notifying;

    boolean isEmpty() {
        return inside.isEmpty();
    }

    Set<UUID> occupants(UUID zone) {
        Set<UUID> found = new HashSet<>();
        inside.forEach((subject, member) -> {
            if (member.zones.containsKey(zone)) {
                found.add(subject.id());
            }
        });
        return Set.copyOf(found);
    }

    /**
     * Compare ce relevé au précédent et annonce ce qui a changé, puis les passages du temps.
     *
     * @param exists si la zone est toujours là : un mod peut en retirer une pendant le relevé
     */
    void apply(Map<Subject, Present> now, Predicate<UUID> exists) {
        for (Subject subject : List.copyOf(inside.keySet())) {
            if (!now.containsKey(subject)) {
                leaveAll(subject);
            }
        }
        now.forEach((subject, present) -> {
            Member member = inside.get(subject);
            if (member == null) {
                if (present.zones().isEmpty()) {
                    return;
                }
                member = new Member();
                inside.put(subject, member);
            }
            member.who = present.who();
            Set<UUID> wanted = new HashSet<>();
            present.zones().forEach(zone -> wanted.add(zone.id()));
            for (UUID zone : List.copyOf(member.zones.keySet())) {
                if (!wanted.contains(zone)) {
                    leave(subject, member, zone);
                }
            }
            for (ZoneSnapshot zone : present.zones()) {
                if (member.zones.containsKey(zone.id())) {
                    member.zones.put(zone.id(), zone);
                } else if (inside.get(subject) == member && exists.test(zone.id())) {
                    enter(subject, member, zone);
                }
            }
        });
        for (Map.Entry<Subject, Member> entry : List.copyOf(inside.entrySet())) {
            Member member = entry.getValue();
            for (UUID id : List.copyOf(member.zones.keySet())) {
                Zone zone = member.zones.get(id);
                if (zone != null) {
                    hook(zone, member.who, (type, player) -> type.onTick(zone, player),
                            (type, vessel) -> type.onTick(zone, vessel), (type, entity) -> type.onEntityTick(zone, entity));
                }
            }
        }
        inside.values().removeIf(member -> member.zones.isEmpty());
    }

    /** Une zone retirée : ceux qui étaient dedans en sortent. */
    void removed(UUID zone) {
        for (Map.Entry<Subject, Member> entry : List.copyOf(inside.entrySet())) {
            leave(entry.getKey(), entry.getValue(), zone);
        }
    }

    /** Un joueur parti ou revenu de la mort : il sort de tout. */
    void leaveAll(Subject subject) {
        Member member = inside.get(subject);
        if (member == null) {
            return;
        }
        for (UUID zone : List.copyOf(member.zones.keySet())) {
            leave(subject, member, zone);
        }
        inside.remove(subject, member);
    }

    private void enter(Subject subject, Member member, Zone zone) {
        member.zones.put(zone.id(), zone);
        Object who = member.who;
        announce(() -> {
            hook(zone, who, (type, player) -> type.onEnter(zone, player), (type, vessel) -> type.onEnter(zone, vessel),
                    (type, entity) -> type.onEntityEnter(zone, entity));
            SpaceServer.guard("zone enter listeners", () -> MinecraftForge.EVENT_BUS
                    .post(new ZoneEnterEvent(zone, subject.id(), subject.kind())));
        });
    }

    private void leave(Subject subject, Member member, UUID id) {
        Zone zone = member.zones.remove(id);
        if (zone == null) {
            return;
        }
        Object who = member.who;
        announce(() -> {
            hook(zone, who, (type, player) -> type.onLeave(zone, player), (type, vessel) -> type.onLeave(zone, vessel),
                    (type, entity) -> type.onEntityLeave(zone, entity));
            SpaceServer.guard("zone leave listeners", () -> MinecraftForge.EVENT_BUS
                    .post(new ZoneLeaveEvent(zone, subject.id(), subject.kind())));
        });
    }

    private void announce(Runnable notice) {
        notices.add(notice);
        if (notifying) {
            return;
        }
        notifying = true;
        try {
            Runnable next;
            while ((next = notices.poll()) != null) {
                next.run();
            }
        } finally {
            notifying = false;
        }
    }

    private static void hook(Zone zone, Object who, BiConsumer<ZoneType, ServerPlayer> player,
            BiConsumer<ZoneType, Vessel> vessel, BiConsumer<ZoneType, Entity> entity) {
        EriniumSpace.registrations().zoneTypes.get(zone.type()).ifPresent(type -> ModCalls.tell(
                "zone type " + zone.type(), () -> {
                    if (who instanceof ServerPlayer found) {
                        player.accept(type, found);
                    } else if (who instanceof Entity other) {
                        entity.accept(type, other);
                    } else {
                        vessel.accept(type, (Vessel) who);
                    }
                }));
    }
}
