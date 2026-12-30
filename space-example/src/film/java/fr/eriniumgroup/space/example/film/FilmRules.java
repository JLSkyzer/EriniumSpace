package fr.eriniumgroup.space.example.film;

import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.vessels.AtmosphereDragRule;
import fr.eriniumgroup.space.api.vessels.RadialGravityRule;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import java.util.Optional;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Ce que le film déclare en plus, comme le ferait un autre mod : une luge à réaction d'AxionEngine (elle a une traînée,
 * le skiff de l'exemple n'en a pas) et deux règles par engin, lues dans ses données. Seulement pendant un film.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class FilmRules {
    static final Id SLED = new Id(EriniumSpaceExample.ID, "film_sled");
    /** Les deux facteurs d'un engin, dans ses données ; absents, ils valent 1. */
    static final String RADIAL = "FilmRadial";
    static final String DRAG = "FilmDrag";

    private FilmRules() {
    }

    @SubscribeEvent
    public static void register(RegisterSpaceEvent event) {
        String film = System.getProperty("eriniumspace.film");
        if (film == null) {
            return;
        }
        if (film.startsWith("limites")) {
            LimitesRules.register(event);
        }
        event.vesselType(sled());
        event.radialGravityRule(new RadialGravityRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpaceExample.ID, "film_radial");
            }

            @Override
            public double factor(Vessel vessel, Body around) {
                return read(vessel, RADIAL);
            }
        });
        event.atmosphereDragRule(new AtmosphereDragRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpaceExample.ID, "film_drag");
            }

            @Override
            public double factor(Vessel vessel, Body around) {
                return read(vessel, DRAG);
            }
        });
    }

    private static double read(Vessel vessel, String key) {
        return vessel.data().contains(key) ? vessel.data().getDouble(key) : 1;
    }

    private static VesselType sled() {
        return new VesselType() {
            @Override
            public Id id() {
                return SLED;
            }

            @Override
            public Optional<Id> definition(Vessel vessel) {
                return Optional.of(new Id("axion", "example/jet_sled"));
            }

            /** Les luges du convoi sans pilote volent aussi : le film les compare. */
            @Override
            public boolean holdWhenUnattended(Vessel vessel) {
                return false;
            }
        };
    }
}
