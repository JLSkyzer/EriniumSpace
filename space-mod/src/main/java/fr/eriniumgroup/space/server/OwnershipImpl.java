package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.ownership.OwnershipProvider;
import fr.eriniumgroup.space.api.ownership.OwnershipService;
import fr.eriniumgroup.space.bridge.rank.RankBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Qui possède quoi. Les fournisseurs du moteur sont le joueur et l'équipe de Minecraft ; ceux des mods s'ajoutent. Un
 * fournisseur absent ou qui lève refuse.
 */
final class OwnershipImpl implements OwnershipService {
    private final SpaceServer space;

    OwnershipImpl(SpaceServer space) {
        this.space = space;
    }

    /** Les fournisseurs du moteur, déclarés comme ceux des mods. */
    static List<OwnershipProvider> builtIn() {
        return List.of(players(), teams());
    }

    private static Optional<OwnershipProvider> provider(Id id) {
        return fr.eriniumgroup.space.EriniumSpace.registrations().ownershipProviders.get(id);
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    @Override
    public Owner of(ServerPlayer player) {
        onServerThread();
        String chosen = SpaceConfig.DEFAULT_OWNER.get();
        Owner itself = Owner.player(player.getUUID());
        Optional<OwnershipProvider> provider;
        try {
            provider = provider(Id.parse(chosen));
        } catch (IllegalArgumentException e) {
            return itself;
        }
        return provider.map(p -> ModCalls.ask("default owner of " + p.id(), itself,
                () -> p.defaultOwner(player).orElse(itself))).orElse(itself);
    }

    @Override
    public boolean may(Owner owner, UUID player, Id action) {
        onServerThread();
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(action, "action");
        return provider(owner.provider()).map(p -> ModCalls.allows("ownership rule of " + p.id(),
                () -> p.may(owner, player, action))).orElse(false);
    }

    @Override
    public boolean isOperator(ServerPlayer player) {
        onServerThread();
        return player.hasPermissions(SpaceConfig.OPERATOR_LEVEL.get()) || RankBridge.isAdmin(player)
                || ForgePermissions.admin(player);
    }

    /** Vrai si cet opérateur passe outre les droits : réglage {@code permissions.operator_bypass}. */
    boolean bypasses(ServerPlayer player) {
        return SpaceConfig.OPERATOR_BYPASS.get() && isOperator(player);
    }

    @Override
    public boolean allows(ServerPlayer player, Optional<Owner> owner, Id action) {
        return bypasses(player) || owner.map(o -> may(o, player.getUUID(), action)).orElse(false);
    }

    @Override
    public Collection<Owner> ownersOf(UUID player) {
        onServerThread();
        Set<Owner> owners = new LinkedHashSet<>();
        owners.add(Owner.player(player));
        for (OwnershipProvider provider : fr.eriniumgroup.space.EriniumSpace.registrations().ownershipProviders.all()) {
            owners.addAll(ModCalls.ask("owners from " + provider.id(), List.of(), () -> provider.ownersOf(player)));
        }
        return List.copyOf(owners);
    }

    @Override
    public Label name(Owner owner) {
        onServerThread();
        Label raw = Label.literal(owner.key());
        return provider(owner.provider()).map(p -> ModCalls.ask("name from " + p.id(), raw, () -> p.name(owner)))
                .orElse(raw);
    }

    @Nullable
    private static MinecraftServer server() {
        return ServerLifecycleHooks.getCurrentServer();
    }

    /** Le nom d'un joueur, présent ou passé ; {@code null} s'il est inconnu de ce serveur. */
    @Nullable
    private static String nameOf(UUID player) {
        MinecraftServer server = server();
        if (server == null) {
            return null;
        }
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) {
            return online.getScoreboardName();
        }
        return server.getProfileCache() == null ? null
                : server.getProfileCache().get(player).map(profile -> profile.getName()).orElse(null);
    }

    private static Optional<UUID> uuid(Owner owner) {
        try {
            return Optional.of(UUID.fromString(owner.key()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static OwnershipProvider players() {
        return new OwnershipProvider() {
            @Override
            public Id id() {
                return Owner.PLAYER;
            }

            @Override
            public boolean isMember(Owner owner, UUID player) {
                return owner.equals(Owner.player(player));
            }

            @Override
            public Label name(Owner owner) {
                String name = uuid(owner).map(OwnershipImpl::nameOf).orElse(null);
                return Label.literal(name != null ? name : owner.key());
            }

            @Override
            public Collection<Owner> ownersOf(UUID player) {
                return List.of(Owner.player(player));
            }
        };
    }

    private static OwnershipProvider teams() {
        return new OwnershipProvider() {
            @Override
            public Id id() {
                return Owner.TEAM;
            }

            @Override
            public boolean isMember(Owner owner, UUID player) {
                MinecraftServer server = server();
                String name = nameOf(player);
                if (server == null || name == null) {
                    return false;
                }
                PlayerTeam team = server.getScoreboard().getPlayersTeam(name);
                return team != null && team.getName().equals(owner.key());
            }

            @Override
            public Label name(Owner owner) {
                MinecraftServer server = server();
                PlayerTeam team = server == null ? null : server.getScoreboard().getPlayerTeam(owner.key());
                return Label.literal(team == null ? owner.key() : team.getDisplayName().getString());
            }

            @Override
            public Collection<Owner> ownersOf(UUID player) {
                MinecraftServer server = server();
                String name = nameOf(player);
                PlayerTeam team = server == null || name == null ? null : server.getScoreboard().getPlayersTeam(name);
                return team == null ? List.of() : List.of(Owner.team(team.getName()));
            }

            @Override
            public Optional<Owner> defaultOwner(ServerPlayer player) {
                Team team = player.getTeam();
                return team == null ? Optional.empty() : Optional.of(Owner.team(team.getName()));
            }
        };
    }
}
