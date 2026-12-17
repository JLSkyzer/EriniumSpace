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

/** Dit au journal qu'une injection facultative n'a pas pris : sans cela une protection manquerait en silence. */
public final class SpaceMixinPlugin implements IMixinConfigPlugin {
    /** Par mixin, les injections facultatives et ce qui n'est plus protégé sans elles. */
    private static final Map<String, List<String>> OPTIONAL = Map.of(
            "FireBlockMixin", List.of("eriniumspace$burn", "eriniumspace$from", "eriniumspace$spread"),
            "FallingBlockMixin", List.of("eriniumspace$land"));

    @Override
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        for (String handler : OPTIONAL.getOrDefault(mixin.substring(mixin.lastIndexOf('.') + 1), List.of())) {
            if (!called(node, handler)) {
                LogManager.getLogger("eriniumspace").error("Another mod replaced code of {} ({} did not apply): "
                        + "space regions no longer hold it back", target, handler);
            }
        }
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
