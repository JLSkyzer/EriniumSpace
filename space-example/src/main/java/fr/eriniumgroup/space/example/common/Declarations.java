package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.server.Areas;
import fr.eriniumgroup.space.example.server.Events;
import fr.eriniumgroup.space.example.server.Places;
import fr.eriniumgroup.space.example.server.Shuttles;
import fr.eriniumgroup.space.example.skiff.Skiffs;
import java.util.List;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;

/** Tout ce que l'exemple déclare au moteur, des deux côtés. */
public final class Declarations {
    private Declarations() {
    }

    public static void register(RegisterSpaceEvent event) {
        event.component(Looks.COLORS);
        event.component(Looks.ATMOSPHERE);
        event.component(Looks.RADIATION);
        event.component(AsteroidField.KEY);
        event.vesselType(Shuttles.type());
        event.vesselType(Skiffs.type());
        event.destinationType(place());
        event.destinationType(chart());
        Areas.types().forEach(event::regionType);
        Events.types().forEach(event::eventType);
        event.objectType(() -> Ids.PROBE);
        event.systemGenerator(new Stars());
        event.breathableGas(Air.OXYGEN);
        event.zoneShape(ShellShape.factory());
        event.environmentProvider(Hazards.storm());
        event.environmentRule(Hazards.warnings());
        event.environmentProtection(Hazards.helmet());
        event.solarLaw(Hazards.flaresId(), Hazards.flares());
    }

    /** Un astéroïde ou une épave : sa clé dit où il est. */
    private static DestinationType place() {
        return new DestinationType() {
            @Override
            public Id id() {
                return Ids.PLACE;
            }

            @Override
            public Optional<Anchor> anchor(String key, MotionContext context) {
                return SiteKey.read(key).map(SiteKey::anchor);
            }

            @Override
            public Label name(String key) {
                return SiteKey.read(key).map(Places::name)
                        .orElseGet(() -> Label.translatable("destination." + EriniumSpaceExample.ID + ".lost"));
            }

            /** La clé vient du client : seul un lieu qui existe, à sa vraie orbite, s'atteint. */
            @Override
            public boolean allowed(ServerPlayer player, Vessel vessel, String key) {
                return Places.genuine(player.server, key);
            }
        };
    }

    /** Les destinations que la carte d'une navette propose : les astres, les stations, les lieux. */
    private static DestinationType chart() {
        return new DestinationType() {
            @Override
            public Id id() {
                return Ids.CHART;
            }

            @Override
            public Optional<Anchor> anchor(String key, MotionContext context) {
                return Optional.empty();
            }

            @Override
            public Label name(String key) {
                return Label.literal(key);
            }

            @Override
            public List<Destination> list(Vessel vessel) {
                return Places.chart(vessel);
            }
        };
    }
}
