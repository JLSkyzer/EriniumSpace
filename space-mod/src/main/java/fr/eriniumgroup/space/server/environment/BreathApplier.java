package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.EnvironmentTags;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;

/**
 * Le souffle : quand l'air du lieu ne se respire pas, Forge est prévenu et Minecraft fait le reste (réserve d'air, puis
 * noyade). Le moteur ne fait jamais respirer ce qui ne respirait pas, l'eau reste à l'eau.
 */
public final class BreathApplier {

    private record Verdict(long at, boolean refused) {
    }

    private final Map<LivingEntity, Verdict> verdicts = new WeakHashMap<>();
    private long budgetTick = -1;
    private int judged;

    /**
     * @param now        le tick du serveur
     * @param interval   les ticks pendant lesquels un jugement vaut
     * @param budget     les créatures hors joueurs jugées au plus par tick
     * @param suffocates si l'air du lieu de cette créature ne se respire pas
     */
    public void apply(LivingBreatheEvent event, long now, int interval, int budget,
            Predicate<LivingEntity> suffocates) {
        LivingEntity entity = event.getEntity();
        if (!needsAir(entity)) {
            return;
        }
        Verdict verdict = verdicts.get(entity);
        if (verdict == null || now - verdict.at() >= interval) {
            boolean mayJudge = entity instanceof Player;
            if (!mayJudge) {
                if (budgetTick != now) {
                    budgetTick = now;
                    judged = 0;
                }
                mayJudge = judged++ < budget;
            }
            if (mayJudge) {
                verdict = new Verdict(now, suffocates.test(entity));
                verdicts.put(entity, verdict);
            }
        }
        if (verdict != null && verdict.refused()) {
            event.setCanBreathe(false);
            event.setCanRefillAir(false);
        }
    }

    public void forget(LivingEntity entity) {
        verdicts.remove(entity);
    }

    private static boolean needsAir(LivingEntity entity) {
        return !(entity instanceof FakePlayer)
                && !(entity instanceof Player player && player.getAbilities().invulnerable)
                && entity.getMobType() != MobType.UNDEAD
                && !entity.getType().is(EnvironmentTags.DOES_NOT_BREATHE)
                && entity.getEyeInFluidType().isAir();
    }
}
