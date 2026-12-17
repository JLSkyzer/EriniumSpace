package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.sites.Site;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.stations.Station;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Qui peut toucher à quoi dans la dimension spatiale : on ne construit que dans la parcelle d'une station dont on
 * est membre, jamais sur son quai. Un opérateur en créatif passe outre.
 */
public final class StationProtection {

    private static boolean inSpace(LevelAccessor level) {
        // Côté serveur seulement : en solo ces événements passent aussi sur le fil du client.
        return level instanceof ServerLevel world && world.dimension() == SpaceDimension.KEY
                && SpaceServer.get() != null;
    }

    private static boolean bypasses(Player player) {
        return player.isCreative() && player.hasPermissions(2);
    }

    /** Vrai si le joueur peut poser ou casser ici. Toujours vrai hors de l'espace. */
    public static boolean mayModify(Player player, LevelAccessor level, BlockPos pos) {
        if (!inSpace(level) || bypasses(player)) {
            return true;
        }
        int parcel = Parcels.indexAt(pos.getX(), pos.getZ());
        if (site(parcel) != null) {
            // Ouvert à tous ; seul le pas de tir et son socle sont intouchables.
            return Parcels.contains(parcel, pos.getX(), pos.getY(), pos.getZ()) && !holdsPad(level, pos);
        }
        Station station = SpaceServer.get().simulation().stations().atParcel(parcel).orElse(null);
        return station != null && station.mayBuild(player.getUUID())
                && Parcels.contains(parcel, pos.getX(), pos.getY(), pos.getZ())
                && !Parcels.isDock(parcel, pos.getX(), pos.getY(), pos.getZ());
    }

    private static boolean member(Player player, LevelAccessor level, BlockPos pos) {
        if (!inSpace(level) || bypasses(player)) {
            return true;
        }
        int parcel = Parcels.indexAt(pos.getX(), pos.getZ());
        return site(parcel) != null || SpaceServer.get().simulation().stations().atParcel(parcel)
                .map(station -> station.mayBuild(player.getUUID())).orElse(false);
    }

    private static Site site(int parcel) {
        return SpaceServer.get().simulation().sites().atParcel(parcel).orElse(null);
    }

    private static boolean holdsPad(LevelAccessor level, BlockPos pos) {
        return level.getBlockState(pos).is(SpaceContent.LAUNCH_PAD.get())
                || level.getBlockState(pos.above()).is(SpaceContent.LAUNCH_PAD.get());
    }

    /** Miner ou bâtir sur un astéroïde ou une épave le rend permanent. */
    private static void touched(LevelAccessor level, BlockPos pos) {
        if (inSpace(level)) {
            Site site = site(Parcels.indexAt(pos.getX(), pos.getZ()));
            if (site != null) {
                SpaceServer.get().simulation().sites().keep(site.key());
            }
        }
    }

    private static void refuse(Player player) {
        player.displayClientMessage(Component.translatable("message.eriniumspace.protected"), true);
    }

    /** Le pas de tir d'un point d'atterrissage et son socle : personne ne doit rester coincé sur un astre. */
    private static boolean landingSite(Player player, LevelAccessor level, BlockPos pos) {
        if (!(level instanceof ServerLevel world) || bypasses(player)) {
            return false;
        }
        ResourceLocation dimension = world.dimension().location();
        Body body = Definitions.universe()
                .bodyByDimension(new Id(dimension.getNamespace(), dimension.getPath())).orElse(null);
        if (body == null || world.dimension() == Level.OVERWORLD) {
            return false;
        }
        int x = body.surface().landingX();
        int z = body.surface().landingZ();
        return Math.abs(pos.getX() - x) <= 2 && Math.abs(pos.getZ() - z) <= 2
                && (world.getBlockState(new BlockPos(x, pos.getY(), z)).is(SpaceContent.LAUNCH_PAD.get())
                        || world.getBlockState(new BlockPos(x, pos.getY() + 1, z)).is(SpaceContent.LAUNCH_PAD.get()));
    }

    @SubscribeEvent
    public void broke(BlockEvent.BreakEvent event) {
        if (landingSite(event.getPlayer(), event.getLevel(), event.getPos())) {
            refuse(event.getPlayer());
            event.setCanceled(true);
            return;
        }
        if (!mayModify(event.getPlayer(), event.getLevel(), event.getPos())) {
            refuse(event.getPlayer());
            event.setCanceled(true);
        } else {
            touched(event.getLevel(), event.getPos());
        }
    }

    @SubscribeEvent
    public void placed(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        List<BlockPos> positions = new ArrayList<>();
        if (event instanceof BlockEvent.EntityMultiPlaceEvent many) {
            for (BlockSnapshot snapshot : many.getReplacedBlockSnapshots()) {
                positions.add(snapshot.getPos());
            }
        } else {
            positions.add(event.getPos());
        }
        if (!positions.stream().allMatch(pos -> mayModify(player, event.getLevel(), pos))) {
            refuse(player);
            event.setCanceled(true);
        } else {
            touched(event.getLevel(), event.getPos());
        }
    }

    /** Un visiteur ne se sert d'aucun objet sur un bloc et n'ouvre rien qui ait un contenu. */
    @SubscribeEvent
    public void rightClicked(PlayerInteractEvent.RightClickBlock event) {
        if (member(event.getEntity(), event.getLevel(), event.getPos())) {
            return;
        }
        event.setUseItem(Event.Result.DENY);
        BlockState state = event.getLevel().getBlockState(event.getPos());
        if (state.hasBlockEntity() || state.getMenuProvider(event.getLevel(), event.getPos()) != null) {
            event.setUseBlock(Event.Result.DENY);
            refuse(event.getEntity());
        }
    }

    @SubscribeEvent
    public void rightClickedAir(PlayerInteractEvent.RightClickItem event) {
        if (event.getItemStack().getItem() instanceof BucketItem
                && !member(event.getEntity(), event.getLevel(), event.getEntity().blockPosition())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void bucket(FillBucketEvent event) {
        if (event.getTarget() instanceof BlockHitResult hit && hit.getType() == BlockHitResult.Type.BLOCK) {
            BlockPos beside = hit.getBlockPos().relative(hit.getDirection());
            if (!mayModify(event.getEntity(), event.getLevel(), hit.getBlockPos())
                    || !mayModify(event.getEntity(), event.getLevel(), beside)) {
                refuse(event.getEntity());
                event.setCanceled(true);
            }
        }
    }

    private static boolean spares(Player player, Entity target) {
        return !(target instanceof Player) && !(target instanceof Enemy)
                && !member(player, target.level(), target.blockPosition());
    }

    @SubscribeEvent
    public void attacked(AttackEntityEvent event) {
        if (spares(event.getEntity(), event.getTarget())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void interacted(PlayerInteractEvent.EntityInteract event) {
        if (spares(event.getEntity(), event.getTarget())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void interactedAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (spares(event.getEntity(), event.getTarget())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void exploded(ExplosionEvent.Detonate event) {
        if (!inSpace(event.getLevel())) {
            return;
        }
        event.getAffectedBlocks().removeIf(pos -> {
            int parcel = Parcels.indexAt(pos.getX(), pos.getZ());
            if (site(parcel) != null) {
                return holdsPad(event.getLevel(), pos);
            }
            return Parcels.isDock(parcel, pos.getX(), pos.getY(), pos.getZ())
                    || SpaceServer.get().simulation().stations().atParcel(parcel).isEmpty();
        });
    }

    /** Un piston ne sort rien de sa parcelle et ne pousse rien sur le quai. */
    @SubscribeEvent
    public void piston(PistonEvent.Pre event) {
        if (!inSpace(event.getLevel())) {
            return;
        }
        BlockPos base = event.getPos();
        int parcel = Parcels.indexAt(base.getX(), base.getZ());
        List<BlockPos> touched = new ArrayList<>();
        touched.add(base.relative(event.getDirection()));
        PistonStructureResolver resolver = event.getStructureHelper();
        if (resolver != null && resolver.resolve()) {
            Direction push = resolver.getPushDirection();
            for (BlockPos pos : resolver.getToPush()) {
                touched.add(pos);
                touched.add(pos.relative(push));
            }
            touched.addAll(resolver.getToDestroy());
        }
        if (!touched.stream().allMatch(pos -> Parcels.contains(parcel, pos.getX(), pos.getY(), pos.getZ())
                && !Parcels.isDock(parcel, pos.getX(), pos.getY(), pos.getZ()))) {
            event.setCanceled(true);
        }
    }
}
