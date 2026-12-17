package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.sites.Site;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/**
 * Les lieux visités (astéroïdes, épaves) : des régions du type du prototype. Leur fin est décidée par
 * {@link Exploration}, qui attend que personne n'y soit : la région, elle, n'a pas de durée.
 */
public final class Sites {
    private final SpaceServer space;

    Sites(SpaceServer space) {
        this.space = space;
    }

    private Optional<Site> read(fr.eriniumgroup.space.core.regions.RegionImpl region) {
        if (!region.type().equals(PrototypeRegions.SITE)) {
            return Optional.empty();
        }
        CompoundTag data = Convert.tag(region.data().bytes());
        Box box = region.boxes().get(0);
        int[] pad = data.getIntArray("Pad");
        return Optional.of(new Site(data.getString("Key"), data.getString("Name"), PrototypeRegions.readAnchor(data),
                PrototypeRegions.parcel(box), data.getDouble("Created"), data.getDouble("Expires"),
                pad.length == 3 ? new Site.Spot(pad[0], pad[1], pad[2]) : null));
    }

    List<Site> all() {
        List<Site> sites = new ArrayList<>();
        space.regions().records().forEach(region -> read(region).ifPresent(sites::add));
        return sites;
    }

    private Optional<UUID> idOf(String key) {
        return space.regions().records().stream()
                .filter(region -> read(region).map(site -> site.key().equals(key)).orElse(false))
                .map(region -> region.id()).findFirst();
    }

    public Optional<Site> get(String key) {
        return all().stream().filter(site -> site.key().equals(key)).findFirst();
    }

    Optional<Site> atParcel(int parcel) {
        return space.regions().recordsAt(Convert.id(SpaceDimension.KEY.location()), Stations.dock(parcel)).stream()
                .flatMap(region -> read(region).stream()).findFirst();
    }

    /** Le lieu de cette clé, créé avec une parcelle s'il n'existe pas encore. */
    Site materialise(String key, String name, Anchor anchor, double now, double lifetime) {
        Optional<Site> known = get(key);
        if (known.isPresent()) {
            return known.get();
        }
        int parcel = space.takeParcel();
        CompoundTag data = new CompoundTag();
        data.putString("Key", key);
        data.putString("Name", name);
        data.putDouble("Created", now);
        data.putDouble("Expires", now + lifetime);
        PrototypeRegions.writeAnchor(data, anchor);
        space.regions().request(PrototypeRegions.SITE)
                .at(Convert.id(SpaceDimension.KEY.location()), List.of(PrototypeRegions.box(parcel)))
                .name(Label.literal(name)).anchor(PrototypeRegions.spaceAnchor(anchor)).data(data).create();
        return get(key).orElseThrow();
    }

    private void change(String key, java.util.function.Consumer<CompoundTag> edit) {
        idOf(key).ifPresent(id -> {
            CompoundTag data = space.regions().get(id).orElseThrow().data();
            edit.accept(data);
            space.regions().setData(id, data);
        });
    }

    /** Le lieu a désormais ses blocs et son pas de tir. */
    void built(String key, Site.Spot pad) {
        change(key, data -> data.putIntArray("Pad", new int[] {pad.x(), pad.y(), pad.z()}));
    }

    /** Un joueur y a changé quelque chose : ce lieu n'expire plus jamais. */
    void keep(UUID region) {
        space.regions().record(region).flatMap(this::read).filter(site -> !site.permanent()).ifPresent(site -> {
            CompoundTag data = space.regions().get(region).orElseThrow().data();
            data.putDouble("Expires", Double.POSITIVE_INFINITY);
            space.regions().setData(region, data);
        });
    }

    List<Site> expired(double now) {
        return all().stream().filter(site -> site.expiresAt() <= now).toList();
    }

    void forget(String key) {
        idOf(key).ifPresent(space.regions()::remove);
    }
}
