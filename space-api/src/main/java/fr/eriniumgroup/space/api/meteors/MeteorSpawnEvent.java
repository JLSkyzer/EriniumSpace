package fr.eriniumgroup.space.api.meteors;

import java.util.Objects;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une météorite va être lancée, les limites jugées. L'annuler fait refuser la demande ({@code CANCELLED}) ; un écouteur
 * qui lève aussi. Posté sur le bus de Forge, sur le fil du serveur.
 */
@Cancelable
public class MeteorSpawnEvent extends Event {
    private final ServerLevel level;
    private final MeteorSpec spec;

    /**
     * Construit par le moteur.
     *
     * @param level le monde
     * @param spec  la description
     */
    public MeteorSpawnEvent(ServerLevel level, MeteorSpec spec) {
        this.level = Objects.requireNonNull(level, "level");
        this.spec = Objects.requireNonNull(spec, "spec");
    }

    /** {@return le monde} */
    public ServerLevel level() {
        return level;
    }

    /** {@return la description} */
    public MeteorSpec spec() {
        return spec;
    }
}
