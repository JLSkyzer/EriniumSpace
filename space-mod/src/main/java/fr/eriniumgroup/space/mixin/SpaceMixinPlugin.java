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
    private static final String BLAMELESS = "a block a mod changes there is judged without knowing who acted";
    /** Par mixin, les injections facultatives. */
    private static final Map<String, List<String>> OPTIONAL = Map.ofEntries(
            Map.entry("FireBlockMixin", List.of("eriniumspace$burn", "eriniumspace$from", "eriniumspace$spread")),
            Map.entry("FallingBlockMixin", List.of("eriniumspace$land")),
            Map.entry("EntityHarmMixin", List.of("eriniumspace$spare")),
            Map.entry("BoatFallMixin", List.of("eriniumspace$keepWhole")),
            Map.entry("PalettedContainerMixin", List.of("eriniumspace$set", "eriniumspace$swap",
                    "eriniumspace$swapUnchecked")),
            Map.entry("HopperBlockEntityMixin", List.of("eriniumspace$eject", "eriniumspace$suck")),
            Map.entry("ServerLevelMixin", List.of("eriniumspace$seed")),
            Map.entry("ServerWeatherMixin", List.of("eriniumspace$thunderCap", "eriniumspace$rainCap",
                    "eriniumspace$skylessCycle")),
            Map.entry("LevelThunderMixin", List.of("eriniumspace$thundering", "eriniumspace$rainingAt")),
            Map.entry("LevelChunkSectionMixin", List.of("eriniumspace$guard")),
            Map.entry("GuardLevelMixin", List.of("eriniumspace$enterEntity", "eriniumspace$leaveEntity",
                    "eriniumspace$enterRider", "eriniumspace$leaveRider")),
            Map.entry("GuardBlockEntityMixin", List.of("eriniumspace$enterMachine", "eriniumspace$leaveMachine")),
            Map.entry("GuardBlockStateMixin", List.of("eriniumspace$enterScheduled", "eriniumspace$leaveScheduled",
                    "eriniumspace$enterRandom", "eriniumspace$leaveRandom")),
            Map.entry("GuardFluidMixin", List.of("eriniumspace$enterFluid", "eriniumspace$leaveFluid")),
            Map.entry("GuardGestureMixin", List.of("eriniumspace$enterUse", "eriniumspace$leaveUse",
                    "eriniumspace$enterItem", "eriniumspace$leaveItem", "eriniumspace$enterBreak",
                    "eriniumspace$leaveBreak")),
            Map.entry("GuardPacketMixin", List.of("eriniumspace$enterPacket", "eriniumspace$leavePacket")),
            Map.entry("GuardPlayerMixin", List.of("eriniumspace$enterPlayer", "eriniumspace$leavePlayer")));
    /** Ce qui se perd sans elles, quand ce n'est pas une protection. */
    private static final Map<String, String> CONSEQUENCE = Map.ofEntries(
            Map.entry("ServerLevelMixin", "worlds keep the seed of the Minecraft world instead of their own"),
            Map.entry("ServerWeatherMixin", "the rain and thunder of a weather law are all or nothing, and none without sky"),
            Map.entry("LevelThunderMixin", "a world without sky or under a roof has no lightning or wetting rain"),
            Map.entry("LevelChunkSectionMixin", "blocks a mod changes directly are no longer judged"),
            Map.entry("PalettedContainerMixin", "blocks a mod writes into a section's palette are no longer judged"),
            Map.entry("EntityHarmMixin", "regions no longer keep frames, boats, minecarts and dropped items from damage"),
            Map.entry("BoatFallMixin", "a boat that falls in a region breaks"),
            Map.entry("GuardLevelMixin", BLAMELESS), Map.entry("GuardBlockEntityMixin", BLAMELESS),
            Map.entry("GuardBlockStateMixin", BLAMELESS), Map.entry("GuardFluidMixin", BLAMELESS),
            Map.entry("GuardGestureMixin", BLAMELESS), Map.entry("GuardPacketMixin", BLAMELESS),
            Map.entry("GuardPlayerMixin", BLAMELESS));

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
