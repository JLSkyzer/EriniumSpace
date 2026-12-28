package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.server.environment.Altitudes;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/**
 * L'échelle verticale des engins : sur la surface d'un astre qui déclare une loi d'altitude, un engin parcourt par bloc
 * les mètres de sa hauteur ({@link PilotableBody#stretch}). Revu à chaque tick, après les vols et les passages ; quand
 * l'effet cesse (hors de la surface, loi retirée, réglage éteint, engin parti), l'échelle est retirée. Fil du serveur.
 */
final class Stretches {
    static final Id CAUSE = new Id(EriniumSpace.ID, "altitude");
    /** L'échelle est redite de temps en temps : ce qu'un engin s'est mis à traîner la reçoit, ce qu'il lâche la perd. */
    private static final int REFRESH_TICKS = 20;
    /** La plus grande échelle qu'AxionEngine accepte. */
    private static final double MOST = 10_000;

    /** Ce qu'un engin a su, et quand. */
    private record Told(PilotableBody body, Id dimension, double metres, double near, double far, int at) {
    }

    private final SpaceServer space;
    private final Map<UUID, Told> told = new HashMap<>();

    Stretches(SpaceServer space) {
        this.space = space;
    }

    void tick() {
        List<UUID> bodied = space.vessels().bodied();
        for (UUID id : bodied) {
            SpaceServer.guard("altitude stretch of vessel " + id, () -> follow(id));
        }
        told.keySet().stream().filter(id -> space.vessels().pilotable(id).isEmpty()).toList()
                .forEach(id -> forget(told.remove(id)));
    }

    /** Le serveur s'arrête : aucun engin ne garde l'échelle du moteur dans la sauvegarde. */
    void clear() {
        told.values().forEach(Stretches::forget);
        told.clear();
    }

    private static void forget(Told old) {
        if (old != null && old.metres() > 1) {
            SpaceServer.guard("altitude stretch", () -> old.body().unstretch(CAUSE));
        }
    }

    private void follow(UUID id) {
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        if (body == null) {
            return;
        }
        WorldPos at = body.location();
        double metres = wanted(at);
        double near = SpaceConfig.ALTITUDE_CLEARANCE_NEAR.get();
        double far = Math.max(SpaceConfig.ALTITUDE_CLEARANCE_FAR.get(), near + 1);
        int now = space.server().getTickCount();
        Told old = told.get(id);
        if (old != null && old.body() != body) {
            // Un autre corps a pris sa place (passage, rechargement) : l'ancien lâche ce qu'il avait mis à l'échelle.
            forget(old);
            old = null;
        }
        if (old != null && old.dimension().equals(at.dimension()) && (metres > 1) == (old.metres() > 1)
                && Math.abs(metres - old.metres()) <= old.metres() * SpaceConfig.ALTITUDE_TOLERANCE.get()
                && near == old.near() && far == old.far() && (metres <= 1 || now - old.at() < REFRESH_TICKS)) {
            return;
        }
        // Noté avant de le dire : un corps de mod qui lève n'est pas rappelé à chaque tick.
        told.put(id, new Told(body, at.dimension(), metres, near, far, now));
        if (metres > 1) {
            body.stretch(CAUSE, metres, near, far);
        } else {
            body.unstretch(CAUSE);
        }
    }

    /** Les mètres d'un bloc là où il est ; 1 hors de la surface d'un astre à loi d'altitude. */
    private double wanted(WorldPos at) {
        if (!SpaceConfig.ALTITUDE_STRETCH.get()) {
            return 1;
        }
        Vec3d position = at.position();
        Body body = space.universe().universe().bodyAt(at.dimension(), Mth.floor(position.x()),
                Mth.floor(position.y()), Mth.floor(position.z())).orElse(null);
        if (body == null) {
            return 1;
        }
        Altitudes altitudes = space.environment().altitudes();
        BodyEnvironment environment = altitudes.read(body).orElse(null);
        ServerLevel level = environment == null || environment.altitude().isEmpty()
                ? null : Convert.level(space.server(), at.dimension());
        if (level == null) {
            return 1;
        }
        double height = position.y() - environment.zeroY().orElse(level.getSeaLevel());
        return Math.min(MOST, altitudes.metresPerBlock(environment.altitude(), height));
    }
}
