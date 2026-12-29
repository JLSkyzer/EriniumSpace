package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Le rangement des zones, essayé dans son paquet : ce qu'une recherche regarde. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ZoneInternalsGameTests {
    private ZoneInternalsGameTests() {
    }

    /** Les zones d'un monde fixées à un autre ne sont pas parcourues pour lui. */
    @GameTest(template = "empty", batch = "zoneInternals")
    public static void theOverridesOfAWorldAreNotSoughtAmongTheOthers(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Id here = new Id(EriniumSpace.ID, "test_zone");
        Id elsewhere = new Id("minecraft", "the_end");
        List<UUID> made = new ArrayList<>();
        CompoundTag data = new CompoundTag();
        data.putDouble("gravity", 1);
        for (int i = 0; i < 20; i++) {
            made.add(space.zones().create(EnvironmentOverride.TYPE,
                    new Anchor(Ref.level(elsewhere), Motion.fixed(i * 50, 100, 0)), ZoneShapes.sphere(2), data).id());
        }
        made.add(space.zones().create(EnvironmentOverride.TYPE,
                new Anchor(Ref.level(here), Motion.fixed(395000, 100, 0)), ZoneShapes.sphere(2), data).id());
        ZoneServiceImpl zones = SpaceServer.get().zones();
        zones.environmentalIn(here);
        long before = zones.examined();
        List<ZoneServiceImpl.Standing> found = zones.environmentalIn(here);
        long examined = zones.examined() - before;
        made.forEach(space.zones()::remove);
        long mine = found.stream().filter(zone -> made.contains(zone.zone().id())).count();
        helper.assertTrue(mine == 1 && examined == found.size(), examined + " zones looked at for " + found.size()
                + " of this world (" + mine + " of this test)");
        helper.succeed();
    }
}
