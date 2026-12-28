package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Seul, le moteur n'applique rien : ni pesanteur, ni souffle. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantApplyGameTests {

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void aloneNothingAppliesWithoutDeclaration(GameTestHelper helper) {
        Pig pig = EntityType.PIG.create(helper.getLevel());
        Vec3 at = helper.absoluteVec(new Vec3(0.5, 2, 0.5));
        pig.moveTo(at.x, at.y, at.z, 0, 0);
        helper.getLevel().addFreshEntity(pig);
        helper.runAfterDelay(40, () -> {
            boolean untouched = pig.getAttribute(ForgeMod.ENTITY_GRAVITY.get()).getModifiers().isEmpty();
            int air = pig.getAirSupply();
            pig.discard();
            helper.assertTrue(untouched, "the weight of a pig was changed");
            helper.assertTrue(air == pig.getMaxAirSupply(), "a pig loses air: " + air);
            helper.succeed();
        });
    }
}
