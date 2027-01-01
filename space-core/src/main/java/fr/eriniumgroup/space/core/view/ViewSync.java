package fr.eriniumgroup.space.core.view;

import fr.eriniumgroup.space.core.motion.Ref;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ce qu'un joueur a déjà reçu : on ne lui envoie que les différences, en paquets bornés. Une chose qui n'est plus
 * visible est retirée. Rien n'est laissé de côté pour sa taille : ce qui dépasse un paquet en occupe un à lui seul, que
 * le réseau coupe en morceaux ({@link Fragments}).
 */
public final class ViewSync {
    /** Ce dont on parle. L'ordre est écrit dans les paquets. */
    public enum Kind {
        SYSTEM, BODY, VESSEL, OBJECT, REGION, EVENT, VIEWPOINT, ZONE, GROUND, INTEGRITY
    }

    public record Entry(Kind kind, String id) {

        /** {@return ce que le joueur sait des points de cette chose} Des choses de tout genre en ont. */
        public static Entry integrity(Ref thing) {
            return new Entry(Kind.INTEGRITY, thing.kind() + " " + thing.key());
        }
    }

    /** {@code value} nul : la chose est retirée. */
    public record Change(Entry entry, byte[] value) {
    }

    /** @param packets les changements, répartis ; vide s'il n'y a rien à dire */
    public record Update(List<List<Change>> packets) {
    }

    private final Map<Entry, byte[]> sent = new HashMap<>();

    /** La place d'un changement dans un paquet, sa valeur comprise. */
    static int size(Change change) {
        int name = change.entry().id().getBytes(StandardCharsets.UTF_8).length;
        return 1 + 4 + name + 1 + (change.value() == null ? 0 : 4 + change.value().length);
    }

    /**
     * @param visible  tout ce que le joueur doit connaître maintenant
     * @param maxBytes la taille visée d'un paquet, en-tête compris
     */
    public Update update(Map<Entry, byte[]> visible, int maxBytes) {
        int room = maxBytes - ViewCodec.PACKET_HEADER;
        List<Change> changes = new ArrayList<>();
        visible.forEach((entry, value) -> {
            if (!Arrays.equals(value, sent.get(entry))) {
                changes.add(new Change(entry, value));
                sent.put(entry, value);
            }
        });
        sent.keySet().removeIf(entry -> {
            boolean gone = !visible.containsKey(entry);
            if (gone) {
                changes.add(new Change(entry, null));
            }
            return gone;
        });
        List<List<Change>> packets = new ArrayList<>();
        List<Change> packet = new ArrayList<>();
        int used = 0;
        for (Change change : changes) {
            int size = size(change);
            if (used + size > room && !packet.isEmpty()) {
                packets.add(packet);
                packet = new ArrayList<>();
                used = 0;
            }
            packet.add(change);
            used += size;
        }
        if (!packet.isEmpty()) {
            packets.add(packet);
        }
        return new Update(packets);
    }

    /** {@return ce qu'il faut envoyer d'une seule chose, vide si le joueur la connaît déjà telle qu'elle est} */
    public Optional<Change> update(Entry entry, byte[] value) {
        if (Arrays.equals(value, sent.get(entry))) {
            return Optional.empty();
        }
        sent.put(entry, value);
        return Optional.of(new Change(entry, value));
    }

    /** Oublie ce qui a été envoyé : tout le sera de nouveau. */
    public void reset() {
        sent.clear();
    }
}
