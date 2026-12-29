package fr.eriniumgroup.space.mixin;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Dit au journal qu'une injection facultative n'a pas pris : sans cela une protection ou une graine manquerait en silence. */
public final class SpaceMixinPlugin implements IMixinConfigPlugin {
    /** Par mixin, les injections facultatives. */
    private static final Map<String, List<String>> OPTIONAL = Map.of(
            "FireBlockMixin", List.of("eriniumspace$burn", "eriniumspace$from", "eriniumspace$spread"),
            "FallingBlockMixin", List.of("eriniumspace$land"),
            "HopperBlockEntityMixin", List.of("eriniumspace$eject", "eriniumspace$suck"),
            "ServerLevelMixin", List.of("eriniumspace$seed"),
            "ServerWeatherMixin", List.of("eriniumspace$thunderCap", "eriniumspace$rainCap"));
    /** Ce qui se perd sans elles, quand ce n'est pas une protection. */
    private static final Map<String, String> CONSEQUENCE = Map.of(
            "ServerLevelMixin", "worlds keep the seed of the Minecraft world instead of their own",
            "ServerWeatherMixin", "the rain and thunder of a weather law are all or nothing");

    @Override
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        String name = mixin.substring(mixin.lastIndexOf('.') + 1);
        for (String handler : missing(name, node)) {
            LogManager.getLogger("eriniumspace").error("Another mod replaced code of {} ({} did not apply): {}", target,
                    handler, CONSEQUENCE.getOrDefault(name, "space regions no longer hold it back"));
        }
    }

    /**
     * {@return les injections facultatives de ce mixin dont la classe transformée n'appelle pas le gestionnaire} Elles
     * n'ont pas pris : un autre mod a remplacé le code visé.
     *
     * @param mixin le nom simple du mixin
     * @param node  la classe visée, après le mixin
     */
    public static List<String> missing(String mixin, ClassNode node) {
        return OPTIONAL.getOrDefault(mixin, List.of()).stream().filter(handler -> !called(node, handler)).toList();
    }

    private static boolean called(ClassNode node, String handler) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.name.endsWith(handler)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> mine, Set<String> others) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
    }
}
