package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.RegionProtectionEvent;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.entity.EntityMobGriefingEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingDestroyBlockEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * La protection des régions, dans toutes les dimensions. La plus intérieure décide ; un opérateur passe toujours. Hors
 * de toute région, la dimension d'un espace à parcelles fermé n'est ouverte qu'aux opérateurs (réglage
 * {@code protection.enabled}) et les autres mondes sont ce que Minecraft en fait. Un refus ne dit rien au joueur : un
 * mod qui veut le lui dire écoute l'événement de Forge annulé.
 *
 * <p>La propagation du feu, l'écoulement des liquides, les distributeurs et les blocs tombants n'ont pas d'événement chez
 * Forge : des mixins ciblés ({@code fr.eriniumgroup.space.mixin}) les interrogent ici.
 */
public final class RegionProtection {

    /** Côté serveur seulement : en solo ces événements passent aussi sur le fil du client. */
    private static Optional<ServerLevel> server(LevelAccessor level) {
        return level instanceof ServerLevel world ? Optional.of(world) : Optional.empty();
    }

    private record Attempt(Id action, ServerLevel level, BlockPos pos, @Nullable BlockPos from,
            @Nullable BlockState block, @Nullable Entity entity, @Nullable Entity cause) implements Access {
        @Override
        public Optional<BlockPos> origin() {
            return Optional.ofNullable(from);
        }

        @Override
        public Optional<BlockState> state() {
            return Optional.ofNullable(block);
        }

        @Override
        public Optional<Entity> target() {
            return Optional.ofNullable(entity);
        }

        @Override
        public Optional<Entity> actor() {
            return Optional.ofNullable(cause);
        }
    }

    /** Vrai si cette dimension est celle d'un espace à parcelles fermé hors de ses régions. */
    static boolean closed(Id dimension) {
        return Definitions.spaces().values().stream()
                .anyMatch(cells -> cells.closed() && cells.dimension().equals(dimension));
    }

    /** La réponse pour ce bloc ou cette entité. */
    private static boolean decide(Attempt attempt) {
        SpaceServer space = SpaceServer.get();
        Id dimension = Convert.dimension(attempt.level());
        if (space == null) {
            // Espace coupé ou illisible : ce qui est fermé le reste.
            return !closed(dimension);
        }
        Player player = attempt.cause() instanceof Player known ? known : null;
        boolean operator = player instanceof ServerPlayer real && space.isOperator(real);
        List<RegionImpl> here = space.regions().recordsAt(dimension, attempt.pos());
        if (here.isEmpty()) {
            return operator || !SpaceConfig.PROTECTION.get() || !closed(dimension);
        }
        if (operator) {
            return true;
        }
        Region region = RegionServiceImpl.view(here.get(0));
        RegionType type = EriniumSpace.registrations().regionTypes.get(region.type()).orElse(null);
        boolean allowed = type != null && ModCalls.allows("protection rule of " + region.type(), () -> {
            if (player instanceof ServerPlayer real) {
                return attempt.action().equals(Actions.BUILD) ? type.mayModify(real, region, attempt)
                        : type.mayInteract(real, region, attempt);
            }
            return player == null && type.mayAffect(region, attempt);
        });
        RegionProtectionEvent event = new RegionProtectionEvent(region, attempt, allowed);
        try {
            MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of RegionProtectionEvent failed", e);
            return false;
        }
        return event.allowed();
    }

    private static boolean player(Player player, LevelAccessor level, Id action, BlockPos pos,
            @Nullable BlockState state, @Nullable Entity target) {
        return server(level).map(world -> decide(new Attempt(action, world, pos.immutable(), null, state, target,
                player))).orElse(true);
    }

    /** Vrai si le joueur peut poser ou casser ici. */
    public static boolean mayModify(Player player, LevelAccessor level, BlockPos pos) {
        return player(player, level, Actions.BUILD, pos, level.getBlockState(pos), null);
    }

    private static boolean mayUse(Player player, LevelAccessor level, BlockPos pos) {
        return player(player, level, Actions.INTERACT, pos, level.getBlockState(pos), null);
    }

    /** Ce qu'aucun joueur ne fait lui-même : mécanisme ou créature. */
    private static boolean affects(ServerLevel level, Id cause, BlockPos pos, @Nullable BlockPos origin,
            @Nullable Entity actor, @Nullable Entity target) {
        return decide(new Attempt(cause, level, pos.immutable(), origin, level.getBlockState(pos), target, actor));
    }

    /** Un liquide veut passer de {@code from} à {@code to}. Appelé par le mixin. */
    public static boolean mayFlow(ServerLevel level, BlockPos from, BlockPos to) {
        return spreads(level, RegionType.FLUID, from, to);
    }

    /** Le feu de {@code from} veut brûler {@code to} ou s'y allumer. Appelé par le mixin. */
    public static boolean mayBurn(ServerLevel level, BlockPos from, BlockPos to) {
        return spreads(level, RegionType.FIRE, from, to);
    }

    /** Le distributeur ou le dropper de {@code from} veut agir sur {@code to}. Appelé par le mixin. */
    public static boolean mayDispense(ServerLevel level, BlockPos from, BlockPos to) {
        return spreads(level, RegionType.MACHINE, from, to);
    }

    /** Un bloc parti de {@code from} veut se poser en {@code to}. Appelé par le mixin. */
    public static boolean mayFall(ServerLevel level, BlockPos from, BlockPos to) {
        return spreads(level, RegionType.FALL, from, to);
    }

    private static boolean spreads(ServerLevel level, Id cause, BlockPos from, BlockPos to) {
        // Les régions ne se lisent que du fil du serveur.
        return !level.getServer().isSameThread() || affects(level, cause, to, from.immutable(), null, null);
    }

    private static void touched(LevelAccessor level, BlockPos pos) {
        server(level).ifPresent(world -> {
            if (SpaceServer.get() != null) {
                SpaceServer.get().regions().touched(world, pos);
            }
        });
    }

    @SubscribeEvent
    public void broke(BlockEvent.BreakEvent event) {
        if (!mayModify(event.getPlayer(), event.getLevel(), event.getPos())) {
            event.setCanceled(true);
        } else {
            touched(event.getLevel(), event.getPos());
        }
    }

    @SubscribeEvent
    public void placed(BlockEvent.EntityPlaceEvent event) {
        Entity placer = event.getEntity();
        ServerLevel world = server(event.getLevel()).orElse(null);
        if (world == null) {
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
        if (placer instanceof Player player) {
            // Le bloc qu'on pose, pas celui qu'il remplace.
            if (!positions.stream().allMatch(pos -> player(player, world, Actions.BUILD, pos, event.getPlacedBlock(),
                    null))) {
                event.setCanceled(true);
            } else {
                touched(world, event.getPos());
            }
        } else if (placer != null && !positions.stream()
                .allMatch(pos -> affects(world, RegionType.MOB, pos, null, placer, null))) {
            event.setCanceled(true);
        }
    }

    /**
     * Qui n'a pas le droit d'utiliser ne se sert ni du bloc ni de l'objet tenu : ni TNT, ni levier, ni coffre. Poser
     * reste jugé par {@link #placed}.
     */
    @SubscribeEvent
    public void rightClicked(PlayerInteractEvent.RightClickBlock event) {
        if (mayUse(event.getEntity(), event.getLevel(), event.getPos())) {
            // Utiliser le bloc n'autorise pas à s'y servir d'un objet ; poser un bloc est jugé à part.
            if (!(event.getItemStack().getItem() instanceof BlockItem)
                    && !mayModify(event.getEntity(), event.getLevel(), event.getPos())) {
                event.setUseItem(Event.Result.DENY);
            } else {
                touched(event.getLevel(), event.getPos());
            }
            return;
        }
        event.setUseItem(Event.Result.DENY);
        event.setUseBlock(Event.Result.DENY);
    }

    @SubscribeEvent
    public void trampled(BlockEvent.FarmlandTrampleEvent event) {
        ServerLevel world = server(event.getLevel()).orElse(null);
        if (world == null) {
            return;
        }
        boolean allowed = event.getEntity() instanceof Player player ? mayModify(player, world, event.getPos())
                : affects(world, RegionType.MOB, event.getPos(), null, event.getEntity(), null);
        if (!allowed) {
            event.setCanceled(true);
        }
    }

    /** Les flèches d'un intrus n'allument rien et épargnent ce qu'il n'a pas le droit de frapper. */
    @SubscribeEvent
    public void shot(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        ServerLevel world = server(projectile.level()).orElse(null);
        if (world == null) {
            return;
        }
        Entity shooter = projectile.getOwner();
        if (event.getRayTraceResult() instanceof BlockHitResult hit
                && hit.getType() == BlockHitResult.Type.BLOCK) {
            boolean allowed = shooter instanceof Player player ? mayUse(player, world, hit.getBlockPos())
                    : affects(world, RegionType.PROJECTILE, hit.getBlockPos(), null, projectile, null);
            if (!allowed) {
                projectile.clearFire();
            }
        } else if (event.getRayTraceResult() instanceof EntityHitResult hit && shooter instanceof Player player
                && spares(player, hit.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void rightClickedAir(PlayerInteractEvent.RightClickItem event) {
        if (event.getItemStack().getItem() instanceof BucketItem
                && !mayModify(event.getEntity(), event.getLevel(), event.getEntity().blockPosition())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void bucket(FillBucketEvent event) {
        if (event.getTarget() instanceof BlockHitResult hit && hit.getType() == BlockHitResult.Type.BLOCK) {
            BlockPos beside = hit.getBlockPos().relative(hit.getDirection());
            if (!mayModify(event.getEntity(), event.getLevel(), hit.getBlockPos())
                    || !mayModify(event.getEntity(), event.getLevel(), beside)) {
                event.setCanceled(true);
            } else {
                touched(event.getLevel(), beside);
            }
        }
    }

    private static boolean spares(Player player, Entity target) {
        return !(target instanceof Player) && !(target instanceof Enemy)
                && !player(player, target.level(), Actions.INTERACT, target.blockPosition(), null, target);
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
        ServerLevel world = server(event.getLevel()).orElse(null);
        if (world == null) {
            return;
        }
        // L'explosif amorcé ou la créature ; un joueur à l'origine n'en fait pas son propre geste.
        Entity source = event.getExplosion().getDirectSourceEntity();
        Entity actor = source instanceof Player ? null : source;
        event.getAffectedBlocks().removeIf(pos -> !affects(world, RegionType.EXPLOSION, pos, null, actor, null));
        // Les entités d'une région avec ses blocs : montures, présentoirs, objets à terre. Joueurs et monstres, jamais.
        event.getAffectedEntities().removeIf(entity -> !(entity instanceof Player) && !(entity instanceof Enemy)
                && covered(world, entity.blockPosition())
                && !affects(world, RegionType.EXPLOSION, entity.blockPosition(), null, actor, entity));
    }

    private static boolean covered(ServerLevel world, BlockPos pos) {
        return SpaceServer.get() != null
                && !SpaceServer.get().regions().recordsAt(Convert.dimension(world), pos).isEmpty();
    }

    /** Un piston ne pousse rien là où la région ne le laisse pas. */
    @SubscribeEvent
    public void piston(PistonEvent.Pre event) {
        ServerLevel world = server(event.getLevel()).orElse(null);
        if (world == null) {
            return;
        }
        BlockPos base = event.getPos();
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
        if (!touched.stream().allMatch(pos -> affects(world, RegionType.PISTON, pos, base, null, null))) {
            event.setCanceled(true);
        }
    }

    /** Ce qu'un liquide fait apparaître : pierre, obsidienne. */
    @SubscribeEvent
    public void flowed(BlockEvent.FluidPlaceBlockEvent event) {
        ServerLevel world = server(event.getLevel()).orElse(null);
        if (world != null && !affects(world, RegionType.FLUID, event.getPos(), event.getLiquidPos(), null, null)) {
            event.setNewState(event.getOriginalState());
        }
    }

    @SubscribeEvent
    public void destroyed(LivingDestroyBlockEvent event) {
        ServerLevel world = server(event.getEntity().level()).orElse(null);
        if (world != null && !(event.getEntity() instanceof Player)
                && !affects(world, RegionType.MOB, event.getPos(), null, event.getEntity(), null)) {
            event.setCanceled(true);
        }
    }

    /** Endermen, creepers et autres : refusé d'après le bloc où ils sont. */
    @SubscribeEvent
    public void griefing(EntityMobGriefingEvent event) {
        Entity entity = event.getEntity();
        if (entity == null || entity instanceof Player) {
            return;
        }
        ServerLevel world = server(entity.level()).orElse(null);
        if (world != null && covered(world, entity.blockPosition())
                && !affects(world, RegionType.MOB, entity.blockPosition(), null, entity, null)) {
            event.setResult(Event.Result.DENY);
        }
    }
}
