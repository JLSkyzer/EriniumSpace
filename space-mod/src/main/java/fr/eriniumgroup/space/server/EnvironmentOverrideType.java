package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.core.Id;
import net.minecraft.server.level.ServerPlayer;

/** La zone intégrée des conditions propres : ses effets sont la couche {@code eriniumspace:zone}. */
final class EnvironmentOverrideType implements ZoneType {
    @Override
    public Id id() {
        return EnvironmentOverride.TYPE;
    }

    /**
     * Au serveur, sauf à se dire visible : la forme d'une zone de conditions dit où est une base. Les volumes y restent
     * toujours, leurs blocs peuvent être nombreux et le client n'en fait rien.
     */
    @Override
    public boolean visibleTo(ServerPlayer player, Zone zone) {
        return !zone.shape().type().equals(ZoneShapes.CELLS) && zone.data().getBoolean("visible");
    }
}
