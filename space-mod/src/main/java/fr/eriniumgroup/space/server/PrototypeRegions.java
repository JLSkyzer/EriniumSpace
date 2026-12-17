package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.content.AirlockBlock;
import fr.eriniumgroup.space.content.LaunchPadBlock;
import fr.eriniumgroup.space.content.NavConsoleBlock;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import fr.eriniumgroup.space.core.stations.Parcels;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;

/**
 * Les stations et les lieux du prototype, exprimés en types de région. Ils partiront avec le contenu dans le mod
 * d'exemple.
 */
final class PrototypeRegions {
    static final Id STATION = new Id(EriniumSpace.ID, "station");
    static final Id SITE = new Id(EriniumSpace.ID, "site");
    private static final String MEMBERS = "Members";

    private PrototypeRegions() {
    }

    static boolean prototype(RegionImpl region) {
        return region.type().equals(STATION) || region.type().equals(SITE);
    }

    static List<RegionType> types() {
        return List.of(station(), site());
    }

    /** La parcelle entière, telle que le prototype la limite. */
    static Box box(int parcel) {
        int minX = Parcels.centerX(parcel) - Parcels.SIZE / 2;
        int minZ = Parcels.centerZ(parcel) - Parcels.SIZE / 2;
        return new Box(minX, Parcels.MIN_Y, minZ, minX + Parcels.SIZE - 1, Parcels.MIN_Y + Parcels.HEIGHT - 1,
                minZ + Parcels.SIZE - 1);
    }

    static int parcel(Box box) {
        return Parcels.indexAt(box.minX() + Parcels.SIZE / 2, box.minZ() + Parcels.SIZE / 2);
    }

    /** La même orbite, telle que les régions la disent. */
    static fr.eriniumgroup.space.core.motion.Anchor spaceAnchor(Anchor anchor) {
        return new fr.eriniumgroup.space.core.motion.Anchor(Ref.body(anchor.body()), Motion.kepler(anchor.orbit()));
    }

    static void writeAnchor(CompoundTag data, Anchor anchor) {
        OrbitElements o = anchor.orbit();
        CompoundTag orbit = new CompoundTag();
        orbit.putString("Body", anchor.body().toString());
        orbit.putDouble("A", o.semiMajorAxis());
        orbit.putDouble("E", o.eccentricity());
        orbit.putDouble("I", o.inclination());
        orbit.putDouble("N", o.ascendingNode());
        orbit.putDouble("P", o.argumentOfPeriapsis());
        orbit.putDouble("M", o.meanAnomalyAtEpoch());
        orbit.putDouble("T", o.period());
        data.put("Orbit", orbit);
    }

    static Anchor readAnchor(CompoundTag data) {
        CompoundTag orbit = data.getCompound("Orbit");
        return new Anchor(Id.parse(orbit.getString("Body")), new OrbitElements(orbit.getDouble("A"),
                orbit.getDouble("E"), orbit.getDouble("I"), orbit.getDouble("N"), orbit.getDouble("P"),
                orbit.getDouble("M"), orbit.getDouble("T")));
    }

    static ListTag members(Iterable<UUID> members) {
        ListTag list = new ListTag();
        members.forEach(member -> list.add(NbtUtils.createUUID(member)));
        return list;
    }

    static ListTag members(CompoundTag data) {
        return data.getList(MEMBERS, Tag.TAG_INT_ARRAY);
    }

    /** Le propriétaire et les membres. */
    private static boolean member(ServerPlayer player, Region region) {
        return region.owner().map(owner -> owner.key().equals(player.getUUID().toString())).orElse(false)
                || members(region.data()).stream().anyMatch(tag -> NbtUtils.loadUUID(tag).equals(player.getUUID()));
    }

    private static boolean dock(BlockPos pos) {
        return Parcels.isDock(Parcels.indexAt(pos.getX(), pos.getZ()), pos.getX(), pos.getY(), pos.getZ());
    }

    /** Ce qu'un visiteur actionne : de quoi entrer, sortir et repartir. */
    static boolean passage(Block block) {
        return block instanceof LaunchPadBlock || block instanceof NavConsoleBlock || block instanceof AirlockBlock
                || block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock;
    }

    /** On n'y construit que si l'on en est membre, jamais sur le quai. */
    private static RegionType station() {
        return new RegionType() {
            @Override
            public Id id() {
                return STATION;
            }

            @Override
            public boolean mayModify(ServerPlayer player, Region region, Access access) {
                return !dock(access.pos()) && member(player, region);
            }

            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return member(player, region)
                        || access.state().map(state -> passage(state.getBlock())).orElse(false);
            }

            @Override
            public boolean mayAffect(Region region, Access access) {
                return !dock(access.pos()) && (access.action().equals(EXPLOSION)
                        || access.origin().filter(region::contains).isPresent());
            }
        };
    }

    private static boolean holdsPad(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(SpaceContent.LAUNCH_PAD.get())
                || level.getBlockState(pos.above()).is(SpaceContent.LAUNCH_PAD.get());
    }

    /** Ouvert à tous ; seuls le pas de tir et son socle sont intouchables. */
    private static RegionType site() {
        return new RegionType() {
            @Override
            public Id id() {
                return SITE;
            }

            @Override
            public boolean mayModify(ServerPlayer player, Region region, Access access) {
                return !holdsPad(access.level(), access.pos());
            }

            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return true;
            }

            @Override
            public boolean mayAffect(Region region, Access access) {
                return !holdsPad(access.level(), access.pos()) && (access.action().equals(EXPLOSION)
                        || access.origin().filter(region::contains).isPresent());
            }

            /** Miner ou bâtir sur un astéroïde ou une épave le rend permanent. */
            @Override
            public void touched(ServerLevel level, Region region, BlockPos at) {
                if (!level.getBlockState(at).is(SpaceContent.LAUNCH_PAD.get())) {
                    SpaceServer.get().sites().keep(region.id());
                }
            }
        };
    }
}
