package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.RegionProtectionEvent;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.MachineOwners;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.EntityMobGriefingEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDestroyBlockEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * La protection des régions, dans toutes les dimensions. La plus intérieure décide ; un opérateur passe outre, sauf
 * réglage ({@code permissions.operator_bypass}) ou type contraire. Hors de toute région, la dimension d'un espace à parcelles fermé n'est ouverte qu'aux opérateurs (réglage
 * {@code protection.enabled}) et les autres mondes sont ce que Minecraft en fait. Un refus ne dit rien au joueur : un
 * mod qui veut le lui dire écoute l'événement de Forge annulé.
 *
 * <p>La propagation du feu, l'écoulement des liquides, les distributeurs, les trémies et les blocs tombants n'ont pas
 * d'événement chez Forge : des mixins ciblés ({@code fr.eriniumgroup.space.mixin}) les interrogent ici.
 *
 * <p><b>Machines.</b> Un faux joueur de Forge ({@link FakePlayer}) est la machine d'un autre mod : il n'est jamais jugé
 * comme un joueur (ni droits de bâtir, ni opérateur) mais par la règle des mécanismes du type de la région
 * ({@code mayAffect}, cause {@link RegionType#MACHINE}), plus les droits de son propriétaire quand un
 * {@link MachineOwners} le désigne.
 *
 * <p><b>Ordre avec les autres mods.</b> Les écouteurs sont abonnés au démarrage du serveur, au rang du réglage
 * {@code protection.priority}, et jamais pour un événement qu'un autre mod a déjà annulé : son refus ou sa revendication
 * l'emporte, rien ici ne le défait. Un mod qui autorise de force ({@code Event.Result.ALLOW}) avant nous ne lève pas un
 * refus de région : on pose le refus après lui. Un mod qui passe après nous et autorise le fait ; seul le rang
 * {@code LOWEST} (réglage) donne le dernier mot sur ces résultats.
 */
public final class RegionProtection {

    /** Les écouteurs abonnés, pour les retirer. */
    private static final List<Consumer<?>> LISTENERS = new ArrayList<>();
    private static EventPriority priority = EventPriority.NORMAL;

    /**
     * Abonne la protection aux événements de Forge, au rang du réglage {@code protection.priority} lu maintenant ; ce qui
     * était abonné est d'abord retiré. À appeler quand le serveur démarre (les réglages sont lus alors) ; un essai qui
     * change le réglage la rappelle. Les écouteurs ne reçoivent jamais un événement qu'un autre mod a annulé.
     */
    public static synchronized void subscribe() {
        unsubscribe();
        priority = SpaceConfig.PROTECTION_PRIORITY.get();
        RegionProtection protection = new RegionProtection();
        listen(BlockEvent.BreakEvent.class, protection::broke);
        listen(BlockEvent.EntityPlaceEvent.class, protection::placed);
        listen(PlayerInteractEvent.RightClickBlock.class, protection::rightClicked);
        listen(BlockEvent.FarmlandTrampleEvent.class, protection::trampled);
        listen(ProjectileImpactEvent.class, protection::shot);
        listen(PlayerInteractEvent.RightClickItem.class, protection::rightClickedAir);
        listen(FillBucketEvent.class, protection::bucket);
        listen(AttackEntityEvent.class, protection::attacked);
        listen(PlayerInteractEvent.EntityInteract.class, protection::interacted);
        listen(PlayerInteractEvent.EntityInteractSpecific.class, protection::interactedAt);
        listen(ExplosionEvent.Detonate.class, protection::exploded);
        listen(PistonEvent.Pre.class, protection::piston);
        listen(BlockEvent.FluidPlaceBlockEvent.class, protection::flowed);
        listen(LivingDestroyBlockEvent.class, protection::destroyed);
        listen(EntityMobGriefingEvent.class, protection::griefing);
        listen(LivingAttackEvent.class, protection::harmed);
    }

    /** Retire les écouteurs : à l'arrêt du serveur, le suivant les reprend avec son réglage. */
    public static synchronized void unsubscribe() {
        LISTENERS.forEach(MinecraftForge.EVENT_BUS::unregister);
        LISTENERS.clear();
    }

    /** {@return le rang auquel les écouteurs sont abonnés} */
    public static synchronized EventPriority priority() {
        return priority;
    }

    private static <T extends Event> void listen(Class<T> type, Consumer<T> listener) {
        MinecraftForge.EVENT_BUS.addListener(priority, false, type, listener);
        LISTENERS.add(listener);
    }

    /** Côté serveur seulement : en solo ces événements passent aussi sur le fil du client. */
    private static Optional<ServerLevel> server(LevelAccessor level) {
        return level instanceof ServerLevel world ? Optional.of(world) : Optional.empty();
    }

    /**
     * Un geste tenté. {@code right} n'est dit que pour un faux joueur, jugé comme machine ({@code action} vaut alors
     * {@link RegionType#MACHINE}) : c'est le droit que son propriétaire doit avoir, bâtir ou utiliser.
     */
    private record Attempt(Id action, @Nullable Id right, ServerLevel level, BlockPos pos, @Nullable BlockPos from,
            @Nullable BlockState block, @Nullable Entity entity, @Nullable Entity cause,
            @Nullable DamageSource hurt, @Nullable BlockState before, @Nullable String by) implements Access {
        private Attempt(Id action, @Nullable Id right, ServerLevel level, BlockPos pos, @Nullable BlockPos from,
                @Nullable BlockState block, @Nullable Entity entity, @Nullable Entity cause) {
            this(action, right, level, pos, from, block, entity, cause, null, null, null);
        }

        @Override
        public Optional<BlockState> previous() {
            return Optional.ofNullable(before);
        }

        @Override
        public Optional<String> mod() {
            return Optional.ofNullable(by);
        }

        @Override
        public Optional<DamageSource> damage() {
            return Optional.ofNullable(hurt);
        }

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
    public static boolean closed(Id dimension) {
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
        // Une zone qu'un travail de construction lit ou écrit ne change pas, pour personne : pas même un opérateur.
        BlockPos at = attempt.pos();
        if (space.structureLocks().locked(dimension, at.getX(), at.getY(), at.getZ())) {
            return false;
        }
        Player player = attempt.cause() instanceof Player known ? known : null;
        // Un faux joueur est une machine : ni opérateur, ni joueur, quels que soient son profil et son nom.
        FakePlayer machine = player instanceof FakePlayer fake ? fake : null;
        boolean operator = machine == null && player instanceof ServerPlayer real && space.operatorBypass(real);
        List<RegionImpl> here = space.regions().recordsAt(dimension, attempt.pos());
        if (here.isEmpty()) {
            return operator || !SpaceConfig.PROTECTION.get() || !closed(dimension);
        }
        Region region = RegionServiceImpl.view(here.get(0));
        if (operator && space.operatorBypass((ServerPlayer) player, region)) {
            return true;
        }
        RegionType type = EriniumSpace.registrations().regionTypes.get(region.type()).orElse(null);
        boolean allowed = type != null && ModCalls.allows("protection rule of " + region.type(), () -> {
            if (machine != null) {
                return type.mayAffect(region, attempt) || ownerMayAct(space, attempt, region, machine);
            }
            if (player instanceof ServerPlayer real) {
                return builds(attempt) ? type.mayModify(real, region, attempt)
                        : type.mayInteract(real, region, attempt);
            }
            return player == null && type.mayAffect(region, attempt);
        });
        return judged(region, attempt, allowed);
    }

    /** Un geste de joueur qui bâtit : poser, casser, ou un changement direct qui met un autre bloc. */
    private static boolean builds(Attempt attempt) {
        if (attempt.action().equals(Actions.BUILD)) {
            return true;
        }
        // Le même bloc dans un autre état (porte, levier d'un mod) n'est qu'un usage.
        return attempt.action().equals(RegionType.MOD_CHANGE) && attempt.before() != null && attempt.block() != null
                && attempt.before().getBlock() != attempt.block().getBlock();
    }

    /**
     * Un mod change un bloc sans événement de Forge : la région, si son type le demande, juge ce changement avec ce qui
     * était en train d'agir. Appelé par {@link BlockGuard}.
     */
    static boolean directChange(SpaceServer space, ServerLevel level, BlockPos pos, BlockState before,
            BlockState after, @Nullable BlockGuard.Running running) {
        List<RegionImpl> here = space.regions().recordsAt(Convert.dimension(level), pos);
        if (here.isEmpty()) {
            return true;
        }
        RegionType type = EriniumSpace.registrations().regionTypes.get(here.get(0).type()).orElse(null);
        // Sans message composé : ce chemin passe à chaque bloc changé dans une région.
        if (type == null) {
            return true;
        }
        boolean mods = ModCalls.ask("guard of a region type", false, type::guardsModChanges);
        // Minecraft seul n'est jugé que si le type le demande, et quand quelque chose est en train d'agir ; la neige et
        // la glace de la météo, qui n'ont pas d'auteur, partent de la place qu'elles prennent.
        boolean weather = running == null && (after.is(Blocks.SNOW) || after.is(Blocks.ICE)
                || after.is(Blocks.POWDER_SNOW));
        boolean natural = (running != null || weather)
                && ModCalls.ask("guard of a region type", false, type::guardsNaturalChanges);
        if (!mods && !natural) {
            return true;
        }
        String mod = BlockGuard.caller().orElse(null);
        if (mod == null ? !natural : !mods) {
            return true;
        }
        if (mod == null) {
            mod = "minecraft";
        }
        Entity actor = running == null ? null : running.entity();
        BlockPos from = weather ? pos
                : running == null || running.pos() == null || running.level() != level ? null : running.pos();
        return decide(new Attempt(RegionType.MOD_CHANGE, Actions.BUILD, level, pos, from, after, null, actor, null,
                before, mod));
    }

    /**
     * Un changement qu'apporte une section de chunk remplacée par un mod, vu après coup : sans acteur ni mod connus, jugé
     * si le type surveille les changements des mods.
     */
    static boolean replacedSection(SpaceServer space, ServerLevel level, BlockPos pos, BlockState before,
            BlockState after) {
        List<RegionImpl> here = space.regions().recordsAt(Convert.dimension(level), pos);
        if (here.isEmpty()) {
            return true;
        }
        RegionType type = EriniumSpace.registrations().regionTypes.get(here.get(0).type()).orElse(null);
        if (type == null || !ModCalls.ask("guard of a region type", false, type::guardsModChanges)) {
            return true;
        }
        return decide(new Attempt(RegionType.MOD_CHANGE, Actions.BUILD, level, pos, null, after, null, null, null, before,
                SectionWatch.AUTHOR));
    }

    /** La décision passe par les mods qui écoutent ; un écouteur qui lève vaut un refus. */
    private static boolean judged(Region region, Attempt attempt, boolean allowed) {
        RegionProtectionEvent event = new RegionProtectionEvent(region, attempt, allowed);
        try {
            MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of RegionProtectionEvent failed", e);
            return false;
        }
        return event.allowed();
    }

    /**
     * La machine a les droits de son propriétaire, quand un résolveur le connaît : celui de la région, ou un joueur à qui
     * le propriétaire de la région donne le droit demandé (bâtir, ou utiliser). Une région sans propriétaire n'est qu'aux
     * opérateurs.
     */
    private static boolean ownerMayAct(SpaceServer space, Attempt attempt, Region region, ServerPlayer machine) {
        Optional<Owner> land = region.owner();
        Optional<Owner> owner = machineOwner(machine);
        if (land.isEmpty() || owner.isEmpty()) {
            return false;
        }
        if (owner.get().equals(land.get())) {
            return true;
        }
        if (!owner.get().provider().equals(Owner.PLAYER)) {
            return false;
        }
        try {
            Id right = attempt.right() == null ? Actions.BUILD : attempt.right();
            return space.ownership().may(land.get(), UUID.fromString(owner.get().key()), right);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** À qui est cette machine : le premier résolveur qui la connaît ; un résolveur qui lève ne la connaît pas. */
    private static Optional<Owner> machineOwner(ServerPlayer machine) {
        for (MachineOwners resolver : EriniumSpace.registrations().machineOwners.all()) {
            Optional<Owner> answer = ModCalls.ask("machine owner of " + resolver.id(), Optional.<Owner>empty(),
                    () -> resolver.ownerOf(machine));
            if (answer.isPresent()) {
                return answer;
            }
        }
        return Optional.empty();
    }

    private static boolean player(Player player, LevelAccessor level, Id action, BlockPos pos,
            @Nullable BlockState state, @Nullable Entity target) {
        // Un faux joueur est une machine : le geste est le sien, jugé par la règle des mécanismes ; le droit qu'il
        // faudrait à son propriétaire est celui du geste.
        boolean machine = player instanceof FakePlayer;
        return server(level).map(world -> decide(new Attempt(machine ? RegionType.MACHINE : action,
                machine ? action : null, world, pos.immutable(), null, state, target, player))).orElse(true);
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
        return decide(new Attempt(cause, null, level, pos.immutable(), origin, level.getBlockState(pos), target, actor));
    }

    /**
     * La voie coopérative ({@code RegionService.mayChange}) : le même jugement qu'un événement de Forge pour ce geste, avec
     * le même {@code RegionProtectionEvent}.
     */
    public static boolean mayChange(ServerLevel level, BlockPos pos, Id cause, @Nullable Entity actor,
            @Nullable BlockPos origin) {
        BlockPos at = pos.immutable();
        BlockState state = level.getBlockState(at);
        if (actor instanceof FakePlayer) {
            Id right = Actions.INTERACT.equals(cause) ? Actions.INTERACT : Actions.BUILD;
            return decide(new Attempt(RegionType.MACHINE, right, level, at, origin, state, null, actor));
        }
        return decide(new Attempt(cause, null, level, at, origin, state, null, actor));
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

    /**
     * La trémie en {@code from} (bloc ou wagonnet) veut prendre des objets en {@code to} ou en verser dedans. Appelé par le
     * mixin : la cible décide, l'origine est la trémie.
     */
    public static boolean mayMoveItems(ServerLevel level, BlockPos from, BlockPos to) {
        return spreads(level, RegionType.ITEMS, from, to);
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

    public void broke(BlockEvent.BreakEvent event) {
        if (!mayModify(event.getPlayer(), event.getLevel(), event.getPos())) {
            event.setCanceled(true);
        } else {
            touched(event.getLevel(), event.getPos());
        }
    }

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

    /**
     * Les flèches d'un intrus n'allument rien et épargnent ce qu'il n'a pas le droit de frapper ; celles de personne ou
     * d'une créature épargnent les entités non vivantes protégées que le mécanisme n'atteint pas (les vivantes passent
     * par {@link #harmed}).
     */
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
        } else if (event.getRayTraceResult() instanceof EntityHitResult hit) {
            Entity target = hit.getEntity();
            boolean spared = shooter instanceof Player player ? spares(player, target)
                    : !(target instanceof LivingEntity) && covered(world, target.blockPosition())
                            && protectedEntity(world, target)
                            && !affects(world, RegionType.PROJECTILE, target.blockPosition(), null, projectile, target);
            if (spared) {
                event.setCanceled(true);
            }
        }
    }

    public void rightClickedAir(PlayerInteractEvent.RightClickItem event) {
        if (event.getItemStack().getItem() instanceof BucketItem
                && !mayModify(event.getEntity(), event.getLevel(), event.getEntity().blockPosition())) {
            event.setCanceled(true);
        }
    }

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
        return server(target.level()).map(world -> protectedEntity(world, target)
                && !player(player, world, Actions.INTERACT, target.blockPosition(), null, target)).orElse(false);
    }

    /**
     * Vrai si cette entité est protégée là où elle est : ce que dit le type de sa région, et hors région ou sans type
     * tout sauf joueurs et monstres. Une règle qui lève protège.
     */
    private static boolean protectedEntity(ServerLevel world, Entity entity) {
        boolean usual = !(entity instanceof Player) && !(entity instanceof Enemy);
        Region region = regionAt(world, entity.blockPosition()).orElse(null);
        if (region == null) {
            return usual;
        }
        RegionType type = EriniumSpace.registrations().regionTypes.get(region.type()).orElse(null);
        return type == null ? usual : ModCalls.ask("protection rule of " + region.type(), true,
                () -> type.protects(region, entity));
    }

    private static Optional<Region> regionAt(ServerLevel world, BlockPos pos) {
        SpaceServer space = SpaceServer.get();
        if (space == null) {
            return Optional.empty();
        }
        List<RegionImpl> here = space.regions().recordsAt(Convert.dimension(world), pos);
        return here.isEmpty() ? Optional.empty() : Optional.of(RegionServiceImpl.view(here.get(0)));
    }

    /** Une entité vivante d'une région va être blessée : son type peut l'empêcher. */
    public void harmed(LivingAttackEvent event) {
        if (!mayBeHarmed(event.getEntity(), event.getSource())) {
            event.setCanceled(true);
        }
    }

    /**
     * Faux si la région où est cette entité refuse ce dégât. Demandé pour les vivantes par Forge, pour les autres et les
     * porte-armures par {@code EntityHarmMixin}.
     */
    public static boolean mayBeHarmed(Entity target, DamageSource source) {
        ServerLevel world = server(target.level()).orElse(null);
        // Les régions ne se lisent que du fil du serveur.
        if (world == null || !world.getServer().isSameThread()) {
            return true;
        }
        Region region = regionAt(world, target.blockPosition()).orElse(null);
        if (region == null) {
            return true;
        }
        RegionType type = EriniumSpace.registrations().regionTypes.get(region.type()).orElse(null);
        if (type == null) {
            return true;
        }
        Entity actor = source.getEntity();
        if (actor instanceof ServerPlayer real && !(real instanceof FakePlayer)
                && SpaceServer.get().operatorBypass(real, region)) {
            return true;
        }
        Attempt attempt = new Attempt(RegionType.HARM, null, world, target.blockPosition(), null, null, target, actor,
                source, null, null);
        boolean allowed = ModCalls.allows("harm rule of " + region.type(), () -> type.mayHarm(region, attempt));
        return judged(region, attempt, allowed);
    }

    public void attacked(AttackEntityEvent event) {
        if (spares(event.getEntity(), event.getTarget())) {
            event.setCanceled(true);
        }
    }

    public void interacted(PlayerInteractEvent.EntityInteract event) {
        if (spares(event.getEntity(), event.getTarget())) {
            event.setCanceled(true);
        }
    }

    public void interactedAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (spares(event.getEntity(), event.getTarget())) {
            event.setCanceled(true);
        }
    }

    public void exploded(ExplosionEvent.Detonate event) {
        ServerLevel world = server(event.getLevel()).orElse(null);
        if (world == null) {
            return;
        }
        // L'explosif amorcé ou la créature ; un joueur à l'origine n'en fait pas son propre geste.
        Entity source = event.getExplosion().getDirectSourceEntity();
        Entity actor = source instanceof Player ? null : source;
        event.getAffectedBlocks().removeIf(pos -> !affects(world, RegionType.EXPLOSION, pos, null, actor, null));
        // Les entités d'une région avec ses blocs : montures, présentoirs, objets à terre ; joueurs et monstres si son
        // type les protège.
        event.getAffectedEntities().removeIf(entity -> covered(world, entity.blockPosition())
                && protectedEntity(world, entity)
                && !affects(world, RegionType.EXPLOSION, entity.blockPosition(), null, actor, entity));
    }

    private static boolean covered(ServerLevel world, BlockPos pos) {
        return SpaceServer.get() != null
                && !SpaceServer.get().regions().recordsAt(Convert.dimension(world), pos).isEmpty();
    }

    /** Un piston ne pousse rien là où la région ne le laisse pas. */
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
    public void flowed(BlockEvent.FluidPlaceBlockEvent event) {
        ServerLevel world = server(event.getLevel()).orElse(null);
        if (world != null && !affects(world, RegionType.FLUID, event.getPos(), event.getLiquidPos(), null, null)) {
            event.setNewState(event.getOriginalState());
        }
    }

    public void destroyed(LivingDestroyBlockEvent event) {
        ServerLevel world = server(event.getEntity().level()).orElse(null);
        if (world != null && !(event.getEntity() instanceof Player)
                && !affects(world, RegionType.MOB, event.getPos(), null, event.getEntity(), null)) {
            event.setCanceled(true);
        }
    }

    /** Endermen, creepers et autres : refusé d'après le bloc où ils sont. */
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
