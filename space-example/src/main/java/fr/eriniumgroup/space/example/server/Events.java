package fr.eriniumgroup.space.example.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.AtmosphereExitEvent;
import fr.eriniumgroup.space.api.spaceevents.EndReason;
import fr.eriniumgroup.space.api.spaceevents.EventChain;
import fr.eriniumgroup.space.api.spaceevents.EventCondition;
import fr.eriniumgroup.space.api.spaceevents.EventConditions;
import fr.eriniumgroup.space.api.event.SpaceEventStartEvent;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.Looks;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * La comète, la tempête solaire et l'épave, leurs annonces, l'avertissement des ceintures de radiations et la place où
 * le skiff sort d'une atmosphère.
 */
public final class Events {
    /**
     * La distance au centre de l'astre, en rayons, où le skiff arrive dans l'espace : juste au-delà du seuil d'entrée par
     * défaut (1,2 rayon, que le moteur repousse de toute façon s'il est plus haut). La planète occupe alors environ cent
     * degrés sous lui.
     */
    private static final double EXIT_RADII = 1.3;

    /** Les astres dont chaque joueur est dans la ceinture, au dernier relevé. */
    private static final Map<UUID, Set<Id>> INSIDE = new HashMap<>();

    public static List<SpaceEventType> types() {
        return List.of(type(Ids.COMET, 3600, 1800, Events::cometOrbit), storm(),
                type(Ids.WRECK, 7200, 3600, Events::wreckOrbit), alert(), Showers.type());
    }

    /**
     * L'orage solaire : il n'éclate que s'il y a quelqu'un pour le subir, et jamais pendant une pluie de météorites, un
     * danger à la fois. Ce qu'il fait tient dans {@link #started} : l'étoile s'agite, et l'exemple en tire son
     * rayonnement.
     */
    private static SpaceEventType storm() {
        SpaceEventType plain = type(Ids.SOLAR_STORM, 5400, 300, context -> Optional.empty());
        return new SpaceEventType() {
            @Override
            public Id id() {
                return plain.id();
            }

            @Override
            public double interval() {
                return plain.interval();
            }

            @Override
            public double duration() {
                return plain.duration();
            }

            @Override
            public List<EventCondition> conditions() {
                return List.of(EventConditions.playersOnline(1), EventConditions.notWhileActive(Ids.METEOR_SHOWER));
            }
        };
    }

    /**
     * L'alerte : quelqu'un est au sol de Luna ou de Cinder. Une minute plus tard, la pluie de météorites s'enchaîne. Une
     * alerte arrêtée avant son terme n'est suivie de rien.
     */
    private static SpaceEventType alert() {
        return new SpaceEventType() {
            @Override
            public Id id() {
                return Ids.METEOR_ALERT;
            }

            @Override
            public double interval() {
                return 9000;
            }

            @Override
            public double duration() {
                return 60;
            }

            @Override
            public List<EventCondition> conditions() {
                return List.of(EventConditions.playersOnline(1), Showers.SOMEONE_EXPOSED);
            }

            @Override
            public List<EventChain> onEnd(EventContext context, SpaceEvent event, EndReason reason) {
                return reason == EndReason.EXPIRED ? List.of(new EventChain(Ids.METEOR_SHOWER, 0)) : List.of();
            }
        };
    }

    private static SpaceEventType type(Id id, double interval, double duration,
            Function<EventContext, Optional<Anchor>> placement) {
        return new SpaceEventType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public double interval() {
                return interval;
            }

            @Override
            public double duration() {
                return duration;
            }

            @Override
            public Optional<Anchor> place(EventContext context) {
                return placement.apply(context);
            }
        };
    }

    /** L'exemple ne place ses événements que dans le système par défaut. */
    private static List<Body> bodies(EventContext context, boolean stars) {
        return context.universe().bodies().stream()
                .filter(body -> body.system().equals(StarSystem.DEFAULT) && body.type().equals(Body.STAR) == stars)
                .toList();
    }

    /** Une ellipse allongée autour de l'étoile. */
    private static Optional<Anchor> cometOrbit(EventContext context) {
        Random random = context.random();
        return bodies(context, true).stream().findFirst().map(star -> around(star, new OrbitElements(
                star.radius() * (30 + 40 * random.nextDouble()), 0.5 + 0.2 * random.nextDouble(),
                (random.nextDouble() - 0.5) * 0.6, random.nextDouble() * 2 * Math.PI,
                random.nextDouble() * 2 * Math.PI, random.nextDouble() * 2 * Math.PI, 7200)));
    }

    /** Une orbite haute autour d'une planète ou d'une lune. */
    private static Optional<Anchor> wreckOrbit(EventContext context) {
        Random random = context.random();
        List<Body> bodies = bodies(context, false);
        if (bodies.isEmpty()) {
            return Optional.empty();
        }
        Body body = bodies.get(random.nextInt(bodies.size()));
        return Optional.of(around(body, new OrbitElements(body.radius() * (3.5 + random.nextDouble()), 0,
                (random.nextDouble() - 0.5) * 0.8, random.nextDouble() * 2 * Math.PI, 0,
                random.nextDouble() * 2 * Math.PI, 900)));
    }

    private static Anchor around(Body body, OrbitElements orbit) {
        return new Anchor(Ref.body(body.id()), Motion.kepler(orbit));
    }

    /** Les éléments d'un mouvement képlérien autour d'un astre, tels que {@link Motion#kepler} les écrit. */
    static Optional<OrbitElements> orbit(Anchor anchor) {
        if (!anchor.motion().type().equals(Motion.KEPLER) || !anchor.around().kind().equals(Ref.BODY)) {
            return Optional.empty();
        }
        JsonObject o = JsonParser.parseString(anchor.motion().params()).getAsJsonObject();
        return Optional.of(new OrbitElements(number(o, "semi_major_axis"), number(o, "eccentricity"),
                number(o, "inclination"), number(o, "ascending_node"), number(o, "argument_of_periapsis"),
                number(o, "mean_anomaly_at_epoch"), number(o, "period")));
    }

    private static double number(JsonObject object, String name) {
        return object.has(name) ? object.get(name).getAsDouble() : 0;
    }

    private static Component describe(SpaceService space, SpaceEvent event) {
        String body = event.anchor().filter(anchor -> anchor.around().kind().equals(Ref.BODY))
                .flatMap(anchor -> space.universe().body(Id.parse(anchor.around().key())))
                .map(found -> found.name().fallback()).orElse("");
        return Component.translatable("event." + event.type().namespace() + "." + event.type().path(), body);
    }

    /** Un orage commence : l'étoile reste agitée autant qu'il dure, et ce que cela fait est l'affaire du moteur et d'ici. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void stormBreaks(SpaceEventStartEvent event) {
        SpaceEvent started = event.spaceEvent();
        if (started.type().equals(Ids.SOLAR_STORM)) {
            Game.running().ifPresent(space -> {
                long seconds = Math.max(1, Math.round(started.end() - Math.max(started.start(), space.time())));
                for (Body star : space.universe().bodies()) {
                    if (star.type().equals(Body.STAR) && star.system().equals(StarSystem.DEFAULT)) {
                        space.weather().boost(star.id(), 1, seconds);
                    }
                }
            });
        }
    }

    /** Un événement de l'exemple commence : il l'annonce, sauf si un autre mod vient de l'annuler. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void started(SpaceEventStartEvent event) {
        SpaceEvent started = event.spaceEvent();
        if (started.type().namespace().equals(EriniumSpaceExample.ID)) {
            Game.running().ifPresent(space -> net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer()
                    .getPlayerList().broadcastSystemMessage(describe(space, started), false));
        }
    }

    /**
     * Le skiff qui sort d'une atmosphère arrive à l'aplomb de l'astre quitté, et non sur l'orbite basse du moteur : les
     * axes de l'espace sont ceux du vaisseau (+Y en haut) et il monte encore, la planète est donc sous lui et il s'en
     * éloigne. Priorité haute : un autre mod, à la priorité normale, garde le dernier mot.
     */
    @SubscribeEvent
    public void meteorEnded(fr.eriniumgroup.space.api.meteors.MeteorEndEvent event) {
        Showers.burnedOut(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void leftAtmosphere(AtmosphereExitEvent event) {
        if (event.vessel().map(vessel -> vessel.type().equals(Ids.SKIFF)).orElse(false)) {
            event.setAnchor(new Anchor(Ref.body(event.body().id()),
                    Motion.fixed(0, event.body().radius() * EXIT_RADII, 0)));
        }
    }

    static void warnRadiation(MinecraftServer server) {
        SpaceService space = Game.space(server);
        double time = space.time();
        List<Body> belts = space.universe().bodies().stream()
                .filter(body -> Looks.RADIATION.read(body).isPresent()).toList();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Pose at = Game.inSpace(player)
                    ? space.viewpoints().positionOf(player.serverLevel(), player.blockPosition()).orElse(null) : null;
            Set<Id> now = new HashSet<>();
            if (at != null) {
                for (Body body : belts) {
                    double radius = Looks.RADIATION.read(body).orElseThrow().radius();
                    boolean inside = space.universe().poseOf(Ref.body(body.id()), time)
                            .map(Pose::position)
                            .filter(centre -> centre.system().equals(at.position().system()))
                            .map(centre -> centre.distanceTo(at.position()) <= radius).orElse(false);
                    if (inside) {
                        now.add(body.id());
                    }
                }
            }
            Set<Id> before = INSIDE.put(player.getUUID(), now);
            belts.stream().filter(body -> now.contains(body.id()) && (before == null || !before.contains(body.id())))
                    .forEach(body -> Game.tell(player, "zone",
                            Component.translatable("zone." + EriniumSpaceExample.ID + ".radiation",
                                    Game.text(body.name())),
                            Component.translatable("zone." + EriniumSpaceExample.ID + ".radiation.warning")));
        }
    }

    static void forget(UUID player) {
        INSIDE.remove(player);
    }
}
