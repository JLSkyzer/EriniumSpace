package fr.eriniumgroup.space.example.client;

import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SkiffReadout;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * What a skiff's crew reads in a corner of the screen: the charge of the tanks, and the altitude or the distance to a
 * body. It only reads what the client already knows: the vessel's {@code clientData} (the server fills it, see
 * {@code Skiffs.type()}), the poses of the bodies and the local altitude.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, value = Dist.CLIENT)
public final class SkiffHud {
    private static final int WHITE = 0xFFFFFF;
    private static final int GREY = 0xAAAAAA;

    private SkiffHud() {
    }

    @SubscribeEvent
    static void render(RenderGuiEvent.Post event) {
        Minecraft game = Minecraft.getInstance();
        if (game.player == null || game.options.hideGui) {
            return;
        }
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (space == null) {
            return;
        }
        VesselView skiff = space.vessels().stream().filter(vessel -> vessel.type().equals(Ids.SKIFF))
                .filter(vessel -> vessel.crew().stream().anyMatch(member -> member.entity().equals(game.player.getUUID())))
                .findFirst().orElse(null);
        if (skiff == null) {
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        CompoundTag data = skiff.clientData();
        int x = 8;
        int y = 8;
        line(graphics, game, x, y, "Fuel " + percent(data, "fuel") + "   Battery " + percent(data, "battery"), WHITE);
        Optional<String> target = distance(space, data, game.player.getY());
        target.ifPresent(text -> line(graphics, game, x, y + 11, text, GREY));
    }

    private static void line(GuiGraphics graphics, Minecraft game, int x, int y, String text, int color) {
        graphics.drawString(game.font, text, x, y, color, true);
    }

    private static String percent(CompoundTag data, String store) {
        return data.contains(store) ? Math.round(data.getDouble(store) * 100) + "%" : "-";
    }

    /** The altitude, or the distance to the autopilot's target or to the nearest body: see {@link SkiffReadout}. */
    private static Optional<String> distance(ClientSpace space, CompoundTag data, double y) {
        return SkiffReadout.line(space.universe(),
                body -> space.poseOf(Ref.body(body)).map(Pose::position), space.viewpoint().map(Pose::position),
                space.localAltitude(), data.contains("Target") ? Optional.of(Id.parse(data.getString("Target")))
                        : Optional.empty(), y);
    }
}
