package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModFileInfo;

/**
 * Les changements de blocs faits directement par un mod ({@code setBlock} sans événement de Forge), jugés par la région
 * dont le type le demande ({@code RegionType.guardsModChanges}) et refusés dans une zone qu'un travail de construction
 * verrouille. Un mixin sur les sections de chunk les voit tous ; la
 * pile d'appels dit s'ils viennent d'un mod (Minecraft seul n'est pas jugé : ses mécanismes ont leurs propres
 * protections) ; et ce qui était en train de tourner (une entité, un bloc, le geste d'un joueur) dit qui ou d'où.
 *
 * <p>Sans type qui le demande ni travail en cours, le coût se limite à quelques lectures de champs par changement de
 * bloc.
 */
public final class BlockGuard {
    /** Le mod de ce moteur : ses propres changements sont déjà jugés par ses services. */
    private static final String ENGINE = EriniumSpace.ID;
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    /** Vrai quand un serveur tourne et qu'un type de région déclaré surveille. */
    private static volatile boolean armed;
    /** Ce qui tourne sur le fil du serveur, le plus récent d'abord. */
    private static final Deque<Running> RUNNING = new ArrayDeque<>();
    private static int trusted;
    private static boolean judging;
    private static Map<String, String> modules;

    /**
     * Ce qui est en train d'agir : une entité (joueur compris), ou un bloc.
     *
     * @param entity l'entité, {@code null} pour un bloc
     * @param level  le monde du bloc
     * @param pos    le bloc
     */
    record Running(@Nullable Entity entity, @Nullable Level level, @Nullable BlockPos pos) {
    }

    private BlockGuard() {
    }

    static void arm(boolean value) {
        armed = value;
        RUNNING.clear();
    }

    /** Au début d'un tick : un mod qui a attrapé une erreur au milieu d'un tick ne laisse pas un faux auteur. */
    static void reset() {
        RUNNING.clear();
    }

    private static boolean onServer(@Nullable Level level) {
        return armed && level instanceof ServerLevel world && world.getServer().isSameThread();
    }

    /** Une entité agit : à refermer par {@link #leave} du même monde. Appelé par les mixins. */
    public static void enter(Level level, Entity entity) {
        if (onServer(level)) {
            RUNNING.push(new Running(entity, null, null));
        }
    }

    /** Un bloc agit (bloc-entité, tick de bloc ou de fluide) : à refermer par {@link #leave}. Appelé par les mixins. */
    public static void enter(Level level, BlockPos pos) {
        if (onServer(level)) {
            RUNNING.push(new Running(null, level, pos.immutable()));
        }
    }

    /** Ferme ce que le dernier {@code enter} a ouvert. Appelé par les mixins. */
    public static void leave(Level level) {
        if (onServer(level)) {
            RUNNING.poll();
        }
    }

    /**
     * Une écriture du moteur (pose, effacement, cratère, remise en état) : rien de ce qu'elle déclenche n'est jugé, pas
     * même le code d'un mod qu'un bloc posé lance ({@code onPlace}). Réservé au moteur.
     */
    public static void trusted(Runnable work) {
        trusted++;
        try {
            work.run();
        } finally {
            trusted--;
        }
    }

    /** Agit au nom de ce joueur le temps de {@code work} : les changements de blocs sont jugés comme les siens. */
    static void actingAs(Entity actor, Runnable work) {
        RUNNING.push(new Running(actor, null, null));
        try {
            work.run();
        } finally {
            RUNNING.poll();
        }
    }

    /** Les sections de ce chunk rendent compte de leurs changements. */
    static void follow(ServerLevel level, LevelChunk chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            ((GuardedSection) sections[i]).eriniumspace$follow(level, chunk.getPos().getMinBlockX(),
                    level.getSectionYFromSectionIndex(i) << 4, chunk.getPos().getMinBlockZ());
        }
    }

    /** Faux pour refuser ce changement. Appelé par le mixin des sections. */
    public static boolean allows(ServerLevel level, int x, int y, int z, BlockState before, BlockState after) {
        SpaceServer space = SpaceServer.get();
        // Ce qui se pose dans une parcelle qu'on vide est à retirer aussi, même si rien ne surveille les changements.
        if (space != null && before.isAir() && level.getServer().isSameThread()) {
            space.regions().placed(level, x, y, z, after);
        }
        if (space == null || !armed && space.structureLocks().isEmpty() || judging || trusted > 0 || before == after
                || !level.getServer().isSameThread() || !SpaceConfig.GUARD_DIRECT_CHANGES.get()) {
            return true;
        }
        judging = true;
        try {
            // Une zone qu'un travail lit ou écrit ne change pas, même par un mod.
            if (space.structureLocks().locked(Convert.dimension(level), x, y, z)) {
                return caller().isEmpty();
            }
            return !armed || RegionProtection.directChange(space, level, new BlockPos(x, y, z), before, after,
                    RUNNING.peek());
        } finally {
            judging = false;
        }
    }

    /** Faux pour refuser ce qu'une section remplacée change en ce bloc ({@link SectionWatch}). */
    static boolean allowsReplaced(SpaceServer space, ServerLevel level, BlockPos pos, BlockState before, BlockState after) {
        if (!SpaceConfig.GUARD_DIRECT_CHANGES.get()) {
            return true;
        }
        return !space.structureLocks().locked(Convert.dimension(level), pos.getX(), pos.getY(), pos.getZ())
                && RegionProtection.replacedSection(space, level, pos, before, after);
    }

    /**
     * {@return le mod dont vient le changement en cours, vide quand seul Minecraft, Forge ou ce moteur est en cause} Le
     * premier appelant qui n'est ni Minecraft ni Forge ni une bibliothèque, au-delà de la section de chunk ou de sa
     * palette.
     */
    static Optional<String> caller() {
        return WALKER.walk(frames -> frames
                        .dropWhile(frame -> frame.getDeclaringClass() != LevelChunkSection.class
                                && frame.getDeclaringClass() != PalettedContainer.class)
                        .map(BlockGuard::origin).filter(Objects::nonNull).findFirst())
                .filter(mod -> !mod.equals(ENGINE));
    }

    /** Le mod d'une ligne de la pile, {@code null} pour ce qui ne dit rien. */
    @Nullable
    private static String origin(StackWalker.StackFrame frame) {
        Class<?> type = frame.getDeclaringClass();
        String name = type.getName();
        if (name.startsWith("net.minecraft.") || name.startsWith("net.minecraftforge.")) {
            return merged(frame.getMethodName()) ? "mixin" : null;
        }
        if (name.startsWith("fr.eriniumgroup.space.mixin.")) {
            return null;
        }
        // Les essais jouent le rôle d'un mod.
        if (name.startsWith("fr.eriniumgroup.space.gametest.")) {
            return "gametest";
        }
        if (type.getModule() == BlockGuard.class.getModule() && name.startsWith("fr.eriniumgroup.space.")
                || name.startsWith("fr.eriniumgroup.space.core.") || name.startsWith("fr.eriniumgroup.space.api.")) {
            return ENGINE;
        }
        return modules().get(type.getModule().getName());
    }

    /** Un gestionnaire qu'un mixin d'un autre mod a ajouté à une classe du jeu. */
    private static boolean merged(String method) {
        return !method.contains("eriniumspace") && (method.startsWith("handler$") || method.startsWith("redirect$")
                || method.startsWith("modify") && method.indexOf('$') > 0 || method.startsWith("wrapOperation$")
                || method.startsWith("localvar$") || method.startsWith("constant$"));
    }

    private static Map<String, String> modules() {
        if (modules == null) {
            Map<String, String> found = new HashMap<>();
            for (IModFileInfo file : ModList.get().getModFiles()) {
                String mod = file.getMods().isEmpty() ? file.moduleName() : file.getMods().get(0).getModId();
                if (!mod.equals("minecraft") && !mod.equals("forge")) {
                    found.put(file.moduleName(), mod);
                }
            }
            modules = found;
        }
        return modules;
    }
}
