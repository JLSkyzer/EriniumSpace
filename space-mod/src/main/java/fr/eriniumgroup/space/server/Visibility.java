package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.api.VisibilityFilter;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.view.ViewCodec;
import fr.eriniumgroup.space.core.view.ViewData;
import fr.eriniumgroup.space.core.view.ViewSync;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Ce que chaque joueur a le droit de connaître, d'après les filtres et les types des mods, et l'envoi de ses
 * différences. Une règle qui lève cache ; une chose dont le mod est absent n'est pas envoyée.
 */
final class Visibility {
    /** Bien sous la limite d'un paquet de Minecraft (1 Mio). */
    static final int PACKET = 256 * 1024;

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Map<UUID, ViewSync> sent = new HashMap<>();
    /** La forme écrite des astres et systèmes, tant que l'univers ne change pas. */
    private final Map<ViewSync.Entry, byte[]> written = new HashMap<>();
    private Universe writtenFor;

    Visibility(SpaceServer space) {
        this.space = space;
    }

    /** Ce qu'un joueur voit maintenant : chaque question n'est posée qu'une fois aux mods. */
    final class Sight {
        private final ServerPlayer player;
        private final Universe universe = space.universe().universe();
        private final Map<Ref, Boolean> known = new HashMap<>();

        private Sight(ServerPlayer player) {
            this.player = player;
        }

        ServerPlayer player() {
            return player;
        }

        private boolean everyFilter(Function<VisibilityFilter, Boolean> question) {
            for (VisibilityFilter filter : types.visibilityFilters.all()) {
                if (!ModCalls.allows("visibility filter " + filter.id(), () -> question.apply(filter))) {
                    return false;
                }
            }
            return true;
        }

        /** Vrai si le joueur connaît cette chose. Une chaîne de repères qui revient sur elle-même ne se voit pas. */
        boolean sees(Ref ref) {
            Boolean answer = known.get(ref);
            if (answer == null) {
                known.put(ref, false);
                answer = ask(ref);
                known.put(ref, answer);
            }
            return answer;
        }

        private boolean ask(Ref ref) {
            if (ref.kind().equals(Ref.SYSTEM)) {
                return system(ref.key());
            }
            if (ref.kind().equals(Ref.BODY)) {
                return body(ref.key());
            }
            // Un monde de Minecraft n'a rien à cacher : la zone qui s'y trouve décide seule.
            if (ref.kind().equals(Ref.LEVEL)) {
                return true;
            }
            UUID id;
            try {
                id = UUID.fromString(ref.key());
            } catch (IllegalArgumentException e) {
                return false;
            }
            if (ref.kind().equals(Ref.VESSEL)) {
                return space.vessels().get(id).map(this::vessel).orElse(false);
            }
            if (ref.kind().equals(Ref.OBJECT)) {
                return space.objects().get(id).map(this::object).orElse(false);
            }
            if (ref.kind().equals(Ref.ZONE)) {
                return space.zones().get(id).map(this::zone).orElse(false);
            }
            return ref.kind().equals(Ref.REGION) && space.regions().get(id).map(this::region).orElse(false);
        }

        private boolean system(String key) {
            StarSystem system = parse(key).flatMap(universe::system).orElse(null);
            return system != null && everyFilter(filter -> filter.system(player, system));
        }

        /** Un astre caché cache ce qui tourne autour. */
        private boolean body(String key) {
            Body body = parse(key).flatMap(universe::body).orElse(null);
            return body != null && sees(Ref.system(body.system()))
                    && body.parent().map(parent -> sees(Ref.body(parent))).orElse(true)
                    && everyFilter(filter -> filter.body(player, body));
        }

        /** L'accord des filtres, en plus de celui du type de cette chose. */
        private boolean thing(Ref ref) {
            return everyFilter(filter -> filter.thing(player, ref));
        }

        boolean vessel(Vessel vessel) {
            VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
            return type != null && ModCalls.allows("visibility of " + vessel.type(),
                    () -> type.visibleTo(player, vessel)) && thing(Ref.vessel(vessel.id()));
        }

        boolean field(Vessel vessel, Id field) {
            return everyFilter(filter -> filter.vesselField(player, vessel, field));
        }

        /** Vrai si le joueur peut connaître les points de cette chose, qu'il voit. */
        boolean integrity(Ref ref) {
            return everyFilter(filter -> filter.thingField(player, ref, VisibilityFilter.INTEGRITY));
        }

        boolean object(SpaceObject object) {
            SpaceObjectType type = types.objectTypes.get(object.type()).orElse(null);
            return type != null && ModCalls.allows("visibility of " + object.type(),
                    () -> type.visibleTo(player, object)) && thing(Ref.object(object.id())) && anchor(object.anchor());
        }

        boolean region(Region region) {
            RegionType type = types.regionTypes.get(region.type()).orElse(null);
            return type != null && ModCalls.allows("visibility of " + region.type(),
                    () -> type.visibleTo(player, region)) && thing(Ref.region(region.id()));
        }

        boolean zone(Zone zone) {
            ZoneType type = types.zoneTypes.get(zone.type()).orElse(null);
            return type != null && ModCalls.allows("visibility of " + zone.type(),
                    () -> type.visibleTo(player, zone)) && thing(Ref.zone(zone.id())) && anchor(zone.anchor());
        }

        boolean event(SpaceEvent event) {
            SpaceEventType type = types.eventTypes.get(event.type()).orElse(null);
            return type != null && ModCalls.allows("visibility of " + event.type(),
                    () -> type.visibleTo(player, event));
        }

        boolean anchor(Anchor anchor) {
            return sees(anchor.around());
        }

        /** Un lieu disparu ou d'un mod absent ne dit rien de caché : le client n'en tirera aucune pose. */
        boolean destination(Destination destination) {
            DestinationType type = types.destinationTypes.get(destination.type()).orElse(null);
            if (type == null) {
                return true;
            }
            try {
                return type.anchor(destination.key(), space.places().context(space.simulation().clock().time()))
                        .map(this::anchor).orElse(true);
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Destination {} failed, hidden", destination.type(), e);
                return false;
            }
        }

        private boolean state(VesselState state) {
            if (state instanceof VesselState.Parked parked) {
                return destination(parked.at());
            }
            if (state instanceof VesselState.Travelling leg) {
                return destination(leg.to()) && leg.from().map(this::destination).orElse(true)
                        && sees(Ref.system(leg.start().position().system()));
            }
            if (state instanceof VesselState.Landed landed) {
                return sees(Ref.body(landed.body()));
            }
            if (state instanceof VesselState.Free free) {
                return anchor(free.anchor());
            }
            if (state instanceof VesselState.Custom custom) {
                return anchor(custom.anchor());
            }
            if (state instanceof VesselState.Flying flying) {
                return sees(flying.around());
            }
            return sees(Ref.system(((VesselState.Driven) state).pose().position().system()));
        }
    }

    private static Optional<Id> parse(String key) {
        try {
            return Optional.of(Id.parse(key));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    Sight sight(ServerPlayer player) {
        return new Sight(player);
    }

    /** Appelé à chaque tick. Chacun a son tour sur l'intervalle réglé : tous au même tick ferait une pointe. */
    void tick(int tick) {
        int interval = SpaceConfig.SYNC_INTERVAL_TICKS.get();
        List<ServerPlayer> players = space.server().getPlayerList().getPlayers();
        for (int i = tick % interval; i < players.size(); i += interval) {
            ServerPlayer player = players.get(i);
            SpaceServer.guard("client view of " + player.getScoreboardName(), () -> sync(player));
        }
    }

    /** Envoie à ce joueur ce qui a changé pour lui depuis la dernière fois ; tout, la première. */
    void sync(ServerPlayer player) {
        // D'abord ce qu'il voit : si cela échoue, le premier envoi reste à faire.
        Map<ViewSync.Entry, byte[]> seen = visible(player);
        boolean first = !sent.containsKey(player.getUUID());
        ViewSync view = sent.computeIfAbsent(player.getUUID(), id -> new ViewSync());
        List<List<ViewSync.Change>> packets = view.update(seen, PACKET).packets();
        if (first && packets.isEmpty()) {
            packets = List.of(List.of());
        }
        for (int i = 0; i < packets.size(); i++) {
            fr.eriniumgroup.space.network.SpaceNetwork.sendView(player,
                    ViewCodec.packet(first && i == 0, i == packets.size() - 1, packets.get(i)));
        }
    }

    /**
     * Envoie un seul véhicule à un joueur qui a déjà sa vue, sans recalculer le reste : la pose d'un véhicule en vol,
     * pour son équipage.
     */
    void updateVessel(ServerPlayer player, UUID id) {
        ViewSync view = sent.get(player.getUUID());
        Vessel vessel = space.vessels().get(id).orElse(null);
        if (view == null || vessel == null) {
            return;
        }
        Sight sight = sight(player);
        if (!sight.sees(Ref.vessel(id))) {
            return;
        }
        ToIntFunction<Id> laws = law -> types.motions().type(law).map(MotionType::version).orElse(-1);
        view.update(entry(ViewSync.Kind.VESSEL, id), ViewCodec.encode(data(sight, vessel), laws))
                .ifPresent(change -> fr.eriniumgroup.space.network.SpaceNetwork.sendView(player,
                        ViewCodec.packet(false, true, List.of(change))));
    }

    /** Le prochain envoi repartira de zéro : nouvelle connexion, ou départ. */
    void forget(UUID player) {
        sent.remove(player);
    }

    private Map<ViewSync.Entry, byte[]> visible(ServerPlayer player) {
        Sight sight = sight(player);
        Map<ViewSync.Entry, byte[]> visible = new LinkedHashMap<>();
        universe(sight, visible);
        ToIntFunction<Id> laws = law -> types.motions().type(law).map(MotionType::version).orElse(-1);
        for (Vessel vessel : space.vessels().all()) {
            if (sight.sees(Ref.vessel(vessel.id()))) {
                visible.put(entry(ViewSync.Kind.VESSEL, vessel.id()), ViewCodec.encode(data(sight, vessel), laws));
                if (sight.field(vessel, VisibilityFilter.INTEGRITY)) {
                    integrity(sight, Ref.vessel(vessel.id()), visible);
                }
            }
        }
        for (SpaceObject object : space.objects().all()) {
            if (sight.sees(Ref.object(object.id()))) {
                visible.put(entry(ViewSync.Kind.OBJECT, object.id()), ViewCodec.encode(data(sight, object), laws));
                integrity(sight, Ref.object(object.id()), visible);
            }
        }
        for (Region region : space.regions().all()) {
            if (sight.sees(Ref.region(region.id()))) {
                visible.put(entry(ViewSync.Kind.REGION, region.id()), ViewCodec.encode(data(sight, region), laws));
                integrity(sight, Ref.region(region.id()), visible);
            }
        }
        for (Zone zone : space.zones().all()) {
            if (sight.zone(zone)) {
                visible.put(entry(ViewSync.Kind.ZONE, zone.id()), ViewCodec.encode(data(sight, zone), laws));
            }
        }
        for (SpaceEvent event : space.events().active()) {
            event(sight, event, visible, laws);
        }
        for (SpaceEvent event : space.events().scheduled()) {
            event(sight, event, visible, laws);
        }
        space.viewpoints().view(sight).ifPresent(viewpoint -> visible.put(
                new ViewSync.Entry(ViewSync.Kind.VIEWPOINT, ""), ViewCodec.encode(viewpoint, laws)));
        ground(sight).ifPresent(ground -> visible.put(
                new ViewSync.Entry(ViewSync.Kind.GROUND, ""), ViewCodec.encode(ground)));
        return visible;
    }

    /** Les points d'une chose que ce joueur voit, à part d'elle : un coup ne renvoie pas tout le reste. */
    private void integrity(Sight sight, Ref ref, Map<ViewSync.Entry, byte[]> visible) {
        space.integrity().shown(ref).filter(points -> sight.integrity(ref))
                .ifPresent(points -> visible.put(ViewSync.Entry.integrity(ref), ViewCodec.encode(points)));
    }

    /**
     * L'astre sur la surface duquel est le joueur, avec le Y de son altitude zéro, que le client ne peut pas connaître
     * (le niveau de la mer d'un monde). Seulement pour un astre qui porte {@code eriniumspace:environment}.
     */
    private Optional<ViewData.GroundData> ground(Sight sight) {
        ServerLevel level = sight.player.serverLevel();
        BlockPos at = sight.player.blockPosition();
        return space.universe().universe().bodyAt(Convert.dimension(level), at.getX(), at.getY(), at.getZ())
                .filter(body -> body.component(BodyEnvironment.KEY.id()).isPresent()
                        && sight.sees(Ref.body(body.id())))
                .flatMap(body -> space.environment().altitudes().read(body)
                        .map(environment -> new ViewData.GroundData(body.id(),
                                environment.zeroY().orElse(level.getSeaLevel()))));
    }

    private static ViewSync.Entry entry(ViewSync.Kind kind, UUID id) {
        return new ViewSync.Entry(kind, id.toString());
    }

    private void universe(Sight sight, Map<ViewSync.Entry, byte[]> visible) {
        Universe universe = sight.universe;
        if (universe != writtenFor) {
            written.clear();
            writtenFor = universe;
        }
        DefinitionLoader loader = types.loader();
        for (StarSystem system : universe.systems()) {
            Ref ref = Ref.system(system.id());
            if (!sight.sees(ref)) {
                continue;
            }
            ViewSync.Entry entry = new ViewSync.Entry(ViewSync.Kind.SYSTEM, system.id().toString());
            List<Id> hidden = hidden(sight, ref, system.componentKeys());
            if (hidden.isEmpty()) {
                visible.put(entry, written.computeIfAbsent(entry, key -> bytes(
                        loader.write(system, space.universe().keptVersions(system.id())))));
            } else {
                StarSystem.Builder shown = system.toBuilder();
                hidden.forEach(shown::withoutComponent);
                visible.put(entry, bytes(loader.write(shown.build(), space.universe().keptVersions(system.id()))));
            }
        }
        for (Body body : universe.bodies()) {
            Ref ref = Ref.body(body.id());
            if (!sight.sees(ref)) {
                continue;
            }
            ViewSync.Entry entry = new ViewSync.Entry(ViewSync.Kind.BODY, body.id().toString());
            List<Id> hidden = hidden(sight, ref, body.componentKeys());
            if (hidden.isEmpty()) {
                visible.put(entry, written.computeIfAbsent(entry, key -> bytes(
                        loader.write(body, space.universe().keptVersions(body.id())))));
            } else {
                Body.Builder shown = body.toBuilder();
                hidden.forEach(shown::withoutComponent);
                visible.put(entry, bytes(loader.write(shown.build(), space.universe().keptVersions(body.id()))));
            }
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static List<Id> hidden(Sight sight, Ref holder, Set<Id> components) {
        return components.stream()
                .filter(key -> !sight.everyFilter(filter -> filter.component(sight.player, holder, key)))
                .toList();
    }

    private static byte[] clientData(String what, java.util.function.Supplier<CompoundTag> question) {
        return Convert.shown(what, ModCalls.ask("client data of " + what, new CompoundTag(), question));
    }

    private ViewData.VesselData data(Sight sight, Vessel vessel) {
        VesselType type = types.vesselTypes.get(vessel.type()).orElseThrow();
        Map<Id, byte[]> attachments = new LinkedHashMap<>();
        for (Id key : vessel.attachmentKeys()) {
            types.attachments.get(key).ifPresent(attachment -> {
                CompoundTag data = vessel.attachment(key).orElseGet(CompoundTag::new);
                CompoundTag shown = ModCalls.ask("client data of " + key, new CompoundTag(),
                        () -> attachment.clientData(sight.player, vessel, data));
                if (!shown.isEmpty()) {
                    attachments.put(key, Convert.shown(key.toString(), shown));
                }
            });
        }
        return new ViewData.VesselData(vessel.id(), vessel.type(),
                vessel.owner().filter(owner -> sight.field(vessel, VisibilityFilter.OWNER)),
                Optional.of(vessel.name()).filter(name -> sight.field(vessel, VisibilityFilter.NAME)),
                Optional.of(vessel.state()).filter(state -> sight.field(vessel, VisibilityFilter.STATE)
                        && sight.state(state)),
                sight.field(vessel, VisibilityFilter.CREW) ? vessel.crew() : List.of(),
                clientData(vessel.type().toString(), () -> type.clientData(sight.player, vessel)), attachments);
    }

    private ViewData.ObjectData data(Sight sight, SpaceObject object) {
        SpaceObjectType type = types.objectTypes.get(object.type()).orElseThrow();
        return new ViewData.ObjectData(object.id(), object.type(), object.anchor(), object.owner(),
                ModCalls.ask("radius of " + object.type(), 0.0, () -> type.radius(object)), object.expiresAt(),
                clientData(object.type().toString(), () -> type.clientData(sight.player, object)));
    }

    private ViewData.RegionData data(Sight sight, Region region) {
        RegionType type = types.regionTypes.get(region.type()).orElseThrow();
        boolean mirrored = ModCalls.allows("mirroring of " + region.type(), type::mirrored);
        return new ViewData.RegionData(region.id(), region.type(), region.dimension(), region.boxes(),
                region.owner(), region.name(), region.anchor().filter(sight::anchor),
                clientData(region.type().toString(), () -> type.clientData(sight.player, region)),
                mirrored ? space.mirrors().miniature(region.id()) : Optional.empty());
    }

    private ViewData.ZoneData data(Sight sight, Zone zone) {
        ZoneType type = types.zoneTypes.get(zone.type()).orElseThrow();
        return new ViewData.ZoneData(zone.id(), zone.type(), zone.owner(), zone.anchor(), zone.shape().type(),
                zone.shape().params(), clientData(zone.type().toString(), () -> type.clientData(sight.player, zone)));
    }

    private void event(Sight sight, SpaceEvent event, Map<ViewSync.Entry, byte[]> visible, ToIntFunction<Id> laws) {
        if (!sight.event(event)) {
            return;
        }
        SpaceEventType type = types.eventTypes.get(event.type()).orElseThrow();
        visible.put(entry(ViewSync.Kind.EVENT, event.id()), ViewCodec.encode(new ViewData.EventData(event.id(),
                event.type(), event.start(), event.end(), event.anchor().filter(sight::anchor),
                clientData(event.type().toString(), () -> type.clientData(sight.player, event))), laws));
    }
}
