package fr.eriniumgroup.space.core.stations;

import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import java.util.Set;
import java.util.UUID;

/**
 * Une station : son nom, à qui elle est, qui peut y entrer, où sont ses blocs ({@code parcel}) et où elle orbite
 * ({@code anchor}). {@code open} : visible et visitable par tous.
 */
public record Station(UUID id, String name, UUID owner, Set<UUID> members, boolean open, int parcel, Anchor anchor) {

    /** Longueur d'un nom au plus. */
    public static final int MAX_NAME = 32;

    /**
     * Le nom sans ses blancs de bord.
     *
     * @throws IllegalArgumentException s'il est vide, trop long ou porte un caractère invisible ou de mise en forme
     */
    public static String cleanName(String name) {
        String clean = name.strip();
        if (clean.isEmpty() || clean.length() > MAX_NAME
                || clean.chars().anyMatch(c -> c < 32 || c == 127 || c == '§')) {
            throw new IllegalArgumentException("a station name has 1 to " + MAX_NAME + " visible characters");
        }
        return clean;
    }

    public enum Role {
        OWNER, MEMBER, VISITOR, STRANGER
    }

    public Station {
        members = Set.copyOf(members);
    }

    public Role roleOf(UUID player) {
        if (owner.equals(player)) {
            return Role.OWNER;
        }
        if (members.contains(player)) {
            return Role.MEMBER;
        }
        return open ? Role.VISITOR : Role.STRANGER;
    }

    public boolean mayBuild(UUID player) {
        Role role = roleOf(player);
        return role == Role.OWNER || role == Role.MEMBER;
    }

    public boolean mayVisit(UUID player) {
        return roleOf(player) != Role.STRANGER;
    }
}
