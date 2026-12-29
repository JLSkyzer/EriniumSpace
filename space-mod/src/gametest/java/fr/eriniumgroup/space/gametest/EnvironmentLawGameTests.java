package fr.eriniumgroup.space.gametest;

import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.data;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.overworld;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.remove;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.space;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.spot;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.zone;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.settings.SettingsService;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.api.environment.Environment;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les lois de l'environnement qu'un mod remplace une à une, pour un monde sans toucher aux autres. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentLawGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id WORLD = Id.parse("minecraft:overworld");
    private static final Id FLAT = new Id(EriniumSpace.ID, "test_flat_temperature");
    private static final Id NOON = new Id(EriniumSpace.ID, "test_noon");
    private static final Id NIGHT = new Id(EriniumSpace.ID, "test_night");
    private static final Id TWIN = new Id(EriniumSpace.ID, "test_twin");
    private static final Id PLUG = new Id(EriniumSpace.ID, "test_plug");
    private static final double PRESSURE = 101.325;

    static void declare(RegisterSpaceEvent event) {
        event.temperatureLaw(FLAT, point -> 1234);
        event.sunlightLaw(NOON, (level, query, body) -> 1);
        event.sunlightLaw(NIGHT, (level, query, body) -> 0);
        // La plus proche deux fois plus forte.
        event.starlightLaw(TWIN, (query, stars) -> List.of(stars.get(0).withShare(2)));
        event.leakLaw(PLUG, leak -> 42);
    }

    @GameTest(template = "empty", batch = "envLaws")
    public static void aModReplacesTheLawsOfOneWorld(GameTestHelper helper) {
        Settings.reset();
        SpaceService space = space(helper);
        ServerLevel level = overworld(helper);
        SettingsService settings = space.settings();
        Vec3 spot = spot(helper, 30);
        BlockPos at = BlockPos.containing(spot);
        Body home = space.universe().body(HOME).orElseThrow();
        List<String> wrong = new ArrayList<>();
        List<String> touched = new ArrayList<>();
        Zone[] zone = new Zone[1];
        try {
            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), BodyEnvironment.builder()
                    .atmosphere(new AtmosphereProfile(PRESSURE, 8500, 40_000,
                            Map.of(new Id(EriniumSpace.ID, "test_oxygen"), 0.21), 288)).build()).build());
            set(settings, touched, "environment.radiation.starDoseAtOneMetre", 1e20);

            set(settings, touched, "environment.laws.sunlight", NIGHT.toString());
            double night = space.environment().at(level, at).temperature();
            set(settings, touched, "environment.laws.sunlight", NOON.toString());
            double noon = space.environment().at(level, at).temperature();
            check(wrong, noon > night + 10, "noon " + noon + " is not warmer than night " + night);

            double single = space.environment().at(level, at).radiation();
            set(settings, touched, "environment.laws.starlight", TWIN.toString());
            double twin = space.environment().at(level, at).radiation();
            check(wrong, single > 0 && Math.abs(twin - 2 * single) <= 1e-9 * single,
                    "one star " + single + ", twice as strong " + twin);

            set(settings, touched, "environment.laws.temperature", FLAT.toString());
            double flat = space.environment().at(level, at).temperature();
            check(wrong, flat == 1234, "the flat law gives " + flat);
            set(settings, touched, "environment.laws.temperature", "eriniumspace:no_such_law");
            double fallback = space.environment().at(level, at).temperature();
            check(wrong, fallback == noon, "a missing law gives " + fallback + " instead of " + noon);

            CompoundTag leaking = data("pressure", 50);
            CompoundTag volume = new CompoundTag();
            volume.putBoolean("leaking", true);
            volume.putLong("since", level.getGameTime());
            leaking.put("volume", volume);
            zone[0] = zone(helper, spot, 5, 5, 5, leaking);
            Environment before = space.environment().at(level, at);
            check(wrong, Math.abs(before.pressure() - 50) < 5, "the pierced volume starts at " + before.pressure());
            set(settings, touched, "environment.laws.leak", PLUG.toString());
            double plugged = space.environment().at(level, at).pressure();
            check(wrong, plugged == 42, "the leak law gives " + plugged);
        } finally {
            remove(helper, zone);
            touched.forEach(path -> settings.reset(path, WORLD));
            space.bodies().reset(HOME);
        }
        helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
        helper.succeed();
    }

    private static void set(SettingsService settings, List<String> touched, String path, Object value) {
        touched.add(path);
        settings.set(path, WORLD, value);
    }

    private static void check(List<String> wrong, boolean ok, String what) {
        if (!ok) {
            wrong.add(what);
        }
    }
}
