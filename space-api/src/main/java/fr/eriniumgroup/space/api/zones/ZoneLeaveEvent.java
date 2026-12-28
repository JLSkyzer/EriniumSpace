package fr.eriniumgroup.space.api.zones;

import java.util.Objects;
import java.util.UUID;
import net.minecraftforge.eventbus.api.Event;

/**
 * Un joueur ou un véhicule vient de quitter une zone, ou la zone vient d'être retirée. Publié sur le bus de Forge, sur le serveur, une fois par franchissement : une zone qui bouge sans lâcher ce
 * qu'elle contient n'en redonne pas. Rien n'est sauvegardé : après un redémarrage, qui est dedans entre à nouveau.
 */
public class ZoneLeaveEvent extends Event {
    private final Zone zone;
    private final UUID subject;
    private final SubjectKind kind;

    /**
     * Réservé au moteur.
     *
     * @param zone    la zone
     * @param subject le joueur ou le véhicule
     * @param kind    lequel des deux
     */
    public ZoneLeaveEvent(Zone zone, UUID subject, SubjectKind kind) {
        this.zone = Objects.requireNonNull(zone, "zone");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    /** {@return la zone} */
    public Zone zone() {
        return zone;
    }

    /** {@return l'UUID du joueur ou du véhicule} */
    public UUID subject() {
        return subject;
    }

    /** {@return si c'est un joueur ou un véhicule} */
    public SubjectKind kind() {
        return kind;
    }
}
