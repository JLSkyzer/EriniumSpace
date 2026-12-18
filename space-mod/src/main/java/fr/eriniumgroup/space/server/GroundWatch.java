package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.event.LandingEvent;
import fr.eriniumgroup.space.api.event.TakeoffEvent;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

/**
 * Les décollages et atterrissages des engins pilotables posés, d'après leurs contacts avec le sol. Un décollage demande
 * un temps sans contact et quelques blocs gagnés ; un atterrissage, un temps de contact après un vol. Fil du serveur.
 */
final class GroundWatch {
    private static final class Seen {
        /** Sa dernière place au sol, inconnue tant qu'on ne l'y a pas vu. */
        @Nullable
        private WorldPos ground;
        private boolean airborne;
        private int touching;
        private int clear;
    }

    private final SpaceServer space;
    private final Map<UUID, Seen> seen = new HashMap<>();
    private long last = -1;

    GroundWatch(SpaceServer space) {
        this.space = space;
    }

    void tick() {
        // Appelé tous les quelques ticks : les temps de contact se comptent en ticks du jeu, pas en appels.
        long now = space.server().getTickCount();
        int elapsed = last < 0 ? 1 : (int) Math.max(1, Math.min(now - last, 100));
        last = now;
        Map<UUID, Seen> kept = new HashMap<>();
        for (FleetVessel vessel : space.vessels().records()) {
            UUID id = vessel.id();
            Seen known = seen.get(id);
            PilotableBody body = space.vessels().pilotable(id).orElse(null);
            if (body == null || space.passages().passing(id)) {
                // En passage ou sans engin un moment : ce qu'on savait reste.
                if (known != null) {
                    kept.put(id, known);
                }
                continue;
            }
            if (known == null) {
                known = new Seen();
            }
            kept.put(id, known);
            if (vessel.state() instanceof VesselState.Landed landed) {
                Seen watched = known;
                SpaceServer.guard("ground of vessel " + id, () -> watch(vessel, landed, body, watched, elapsed));
            } else {
                // Parti dans l'espace : il y aura un atterrissage au bout.
                known.airborne = true;
                known.ground = null;
                known.touching = 0;
                known.clear = 0;
            }
        }
        seen.clear();
        seen.putAll(kept);
    }

    private void watch(FleetVessel vessel, VesselState.Landed landed, PilotableBody body, Seen known, int elapsed) {
        Body astre = space.universe().universe().body(landed.body()).orElse(null);
        if (astre == null) {
            return;
        }
        WorldPos at = body.location();
        if (body.grounded()) {
            known.clear = 0;
            known.ground = at;
            known.touching += elapsed;
            if (known.touching >= SpaceConfig.LANDING_TICKS.get() && known.airborne) {
                known.airborne = false;
                ModCalls.accepted(new LandingEvent(space.vessels().view(vessel), astre));
            }
            return;
        }
        known.touching = 0;
        known.clear += elapsed;
        WorldPos ground = known.ground;
        if (known.airborne || ground == null || known.clear < SpaceConfig.TAKEOFF_TICKS.get()
                || !ground.dimension().equals(at.dimension())
                || at.position().y() - ground.position().y() < SpaceConfig.TAKEOFF_HEIGHT.get()) {
            return;
        }
        if (ModCalls.accepted(new TakeoffEvent(space.vessels().view(vessel), astre))) {
            known.airborne = true;
        } else {
            space.vessels().moveInZone(body, ground, false);
            body.setMotion(Vec3d.ZERO, Vec3d.ZERO);
            known.clear = 0;
        }
    }
}
