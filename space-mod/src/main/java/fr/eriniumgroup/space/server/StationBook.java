package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import fr.eriniumgroup.space.core.stations.Station;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

/**
 * Les stations du prototype : des régions de son type, qui appartiennent à un joueur. Les refus sont des
 * {@link IllegalArgumentException} dont le message peut être montré au joueur.
 */
public final class StationBook {
    /** Un propriétaire qui n'est pas un joueur (une région transférée par un mod) : personne ne l'est. */
    private static final UUID NOBODY = new UUID(0, 0);

    private final SpaceServer space;

    StationBook(SpaceServer space) {
        this.space = space;
    }

    /** Augmente à chaque changement : qui l'affiche sait quand se rafraîchir. */
    public long revision() {
        return space.regions().revision();
    }

    private static Optional<Station> read(RegionImpl region) {
        if (!region.type().equals(PrototypeRegions.STATION)) {
            return Optional.empty();
        }
        CompoundTag data = Convert.tag(region.data().bytes());
        Set<UUID> members = new HashSet<>();
        for (Tag member : PrototypeRegions.members(data)) {
            members.add(NbtUtils.loadUUID(member));
        }
        UUID owner = region.ownerIfAny().flatMap(Permissions::playerOf).orElse(NOBODY);
        return Optional.of(new Station(region.id(), region.name().fallback(), owner, members,
                data.getBoolean("Open"), PrototypeRegions.parcel(region.boxes().get(0)),
                PrototypeRegions.readAnchor(data)));
    }

    public Optional<Station> get(UUID id) {
        return space.regions().record(id).flatMap(StationBook::read);
    }

    public List<Station> all() {
        List<Station> stations = new ArrayList<>();
        space.regions().records().forEach(region -> read(region).ifPresent(stations::add));
        return stations;
    }

    public Optional<Station> atParcel(int parcel) {
        return space.regions().recordsAt(Convert.id(SpaceDimension.KEY.location()), Stations.dock(parcel)).stream()
                .flatMap(region -> read(region).stream()).findFirst();
    }

    public List<Station> visibleTo(UUID player) {
        return all().stream().filter(station -> station.mayVisit(player))
                .sorted(Comparator.comparing(Station::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    Station create(UUID owner, String name, Anchor anchor, int maxPerPlayer) {
        if (all().stream().filter(s -> s.owner().equals(owner)).count() >= maxPerPlayer) {
            throw new IllegalArgumentException("you already own " + maxPerPlayer + " stations");
        }
        String clean = checkName(owner, name, null);
        int parcel = space.takeParcel();
        CompoundTag data = new CompoundTag();
        data.put("Members", PrototypeRegions.members(List.of()));
        PrototypeRegions.writeAnchor(data, anchor);
        UUID id = space.regions().request(PrototypeRegions.STATION)
                .at(Convert.id(SpaceDimension.KEY.location()), List.of(PrototypeRegions.box(parcel)))
                .owner(Owner.player(owner)).name(Label.literal(clean))
                .anchor(PrototypeRegions.spaceAnchor(anchor)).data(data).create().id();
        return get(id).orElseThrow();
    }

    public Station rename(UUID id, String name) {
        Station station = require(id);
        space.regions().rename(id, Label.literal(checkName(station.owner(), name, id)));
        return require(id);
    }

    public Station invite(UUID id, UUID player) {
        Station station = require(id);
        Set<UUID> members = new HashSet<>(station.members());
        if (!station.owner().equals(player)) {
            members.add(player);
        }
        return change(id, data -> data.put("Members", PrototypeRegions.members(members)));
    }

    public Station dismiss(UUID id, UUID player) {
        Set<UUID> members = new HashSet<>(require(id).members());
        members.remove(player);
        return change(id, data -> data.put("Members", PrototypeRegions.members(members)));
    }

    public Station setOpen(UUID id, boolean open) {
        require(id);
        return change(id, data -> data.putBoolean("Open", open));
    }

    void delete(UUID id) {
        require(id);
        space.regions().remove(id);
    }

    private Station require(UUID id) {
        return get(id).orElseThrow(() -> new IllegalArgumentException("no such station"));
    }

    private Station change(UUID id, Consumer<CompoundTag> edit) {
        CompoundTag data = space.regions().get(id).orElseThrow().data();
        edit.accept(data);
        space.regions().setData(id, data);
        return require(id);
    }

    private String checkName(UUID owner, String name, UUID self) {
        String clean = Station.cleanName(name);
        if (all().stream().anyMatch(s -> s.owner().equals(owner) && !s.id().equals(self)
                && s.name().equalsIgnoreCase(clean))) {
            throw new IllegalArgumentException("you already have a station named " + clean);
        }
        return clean;
    }
}
