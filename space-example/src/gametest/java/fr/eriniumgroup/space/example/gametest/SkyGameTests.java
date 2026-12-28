package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.core.environment.BuiltinSkyVisibility;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * La sonde faite avant de remplacer le soleil du jeu : l'étoile de l'exemple est dessinée à partir de la part de jour du
 * monde ({@code Level.getTimeOfDay}) ; la lumière du monde doit suivre le même nombre, et le client doit recevoir
 * l'heure de son monde à lui.
 */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class SkyGameTests {
    private SkyGameTests() {
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }

    /** {@return la hauteur en degrés de l'étoile dessinée, après avoir vérifié que la lumière du monde la suit} */
    private static double litAsDrawn(ServerLevel level) {
        level.updateSkyBrightness();
        double elevation = Math.toDegrees(BuiltinSkyVisibility.elevation(level.getTimeOfDay(1)));
        check(level.getRainLevel(1) == 0 && level.getThunderLevel(1) == 0, "the probe needs a clear sky");
        // La lumière de Minecraft : pleine à plus de 14,5° de hauteur, au plus bas à plus de 14,5° sous l'horizon.
        if (elevation >= 15) {
            check(level.getSkyDarken() == 0, "day at " + level.getDayTime() + ", darkened " + level.getSkyDarken());
        } else if (elevation <= -15) {
            check(level.getSkyDarken() == 11, "night at " + level.getDayTime() + ", darkened " + level.getSkyDarken());
        }
        return elevation;
    }

    @GameTest(template = "empty", batch = "skyLight")
    public static void theLightOfAWorldFollowsTheTimeThatPlacesTheDrawnSun(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long before = level.getDayTime();
        int days = 0;
        int nights = 0;
        try {
            for (long time = 0; time < 24_000; time += 250) {
                level.setDayTime(time);
                double elevation = litAsDrawn(level);
                days += elevation >= 15 ? 1 : 0;
                nights += elevation <= -15 ? 1 : 0;
            }
            level.setDayTime(6000);
            check(litAsDrawn(level) > 89, "noon is not at the zenith");
            level.setDayTime(18_000);
            check(litAsDrawn(level) < -89, "midnight is not at the nadir");
        } finally {
            level.setDayTime(before);
            level.updateSkyBrightness();
        }
        check(days > 20 && nights > 20, "the probe saw " + days + " days and " + nights + " nights");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "skyMoon", timeoutTicks = 400)
    public static void aPlayerOnTheMoonIsSentTheMoonsOwnTime(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel moon = server.getLevel(Ids.level(Ids.id("moon")));
        check(moon != null, "no moon world");
        ServerLevel overworld = server.overworld();
        long before = overworld.getDayTime();
        EmbeddedChannel[] wire = new EmbeddedChannel[1];
        ServerPlayer player = TestPlayers.connected(helper, channel -> wire[0] = channel);
        Runnable leave = () -> {
            overworld.setDayTime(before);
            server.getPlayerList().remove(player);
        };
        // L'Overworld à l'opposé de la Lune : une heure prise à l'un ne passe pas pour celle de l'autre.
        overworld.setDayTime(moon.getDayTime() + 12_000);
        player.setNoGravity(true);
        wire[0].outboundMessages().clear();
        player.teleportTo(moon, 0.5, 200, 0.5, 0, 0);
        helper.startSequence().thenIdle(45).thenExecute(() -> {
            try {
                ClientboundSetTimePacket told = null;
                for (Object message : wire[0].outboundMessages()) {
                    if (message instanceof ClientboundSetTimePacket packet) {
                        told = packet;
                    }
                }
                check(told != null, "no time was sent");
                // Négative quand le cycle du jour est arrêté.
                long sent = Math.abs(told.getDayTime());
                check(apart(sent, moon.getDayTime()) <= 100, "sent " + sent + ", the moon is at " + moon.getDayTime());
                check(apart(sent, overworld.getDayTime()) > 6000,
                        "sent " + sent + ", the overworld is at " + overworld.getDayTime());
                litAsDrawn(moon);
            } finally {
                leave.run();
            }
        }).thenSucceed();
    }

    /** L'écart entre deux heures du jour, en ticks, par le plus court. */
    private static long apart(long a, long b) {
        long gap = Math.floorMod(a - b, 24_000L);
        return Math.min(gap, 24_000 - gap);
    }
}
