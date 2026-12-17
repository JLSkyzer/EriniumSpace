package fr.eriniumgroup.space.core.stations;

import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import java.util.Set;
import java.util.UUID;

/**
 * Une station : son nom, à qui elle est, qui peut y entrer, où sont ses blocs ({@code parcel}) et où elle orbite
 * ({@code anchor}). {@code open} : visible et visitable par tous.
 */
public record Station(UUID id, String name, UUID owner, Set<UUID> members, boolean open, int parcel, Anchor anchor) {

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
