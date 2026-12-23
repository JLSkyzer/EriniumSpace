package fr.eriniumgroup.space.example.client;

import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.Comparator;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * What a skiff's crew reads in a corner of the screen: the charge of the tanks and the distance to a body. It only
 * reads what the client already knows: the vessel's {@code clientData} (the server fills it, see {@code Skiffs.type()})
 * and the poses of the bodies.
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
        Optional<String> target = distance(space, data);
        target.ifPresent(text -> line(graphics, game, x, y + 11, text, GREY));
    }

    private static void line(GuiGraphics graphics, Minecraft game, int x, int y, String text, int color) {
        graphics.drawString(game.font, text, x, y, color, true);
    }

    private static String percent(CompoundTag data, String store) {
        return data.contains(store) ? Math.round(data.getDouble(store) * 100) + "%" : "-";
    }

    /** The distance to the autopilot's target, or to the nearest body when it has none. */
    private static Optional<String> distance(ClientSpace space, CompoundTag data) {
        Optional<SpacePos> from = space.viewpoint().map(Pose::position);
        if (from.isEmpty()) {
            return Optional.empty();
        }
        Optional<Body> body = data.contains("Target") ? space.universe().body(Id.parse(data.getString("Target")))
                : space.universe().bodies().stream().min(Comparator.comparingDouble(
                        candidate -> metres(space, candidate, from.get())));
        return body.map(found -> found.name().fallback() + ": " + format(metres(space, found, from.get())));
    }

    private static double metres(ClientSpace space, Body body, SpacePos from) {
        return space.poseOf(Ref.body(body.id())).map(pose -> pose.position().distanceTo(from))
                .orElse(Double.POSITIVE_INFINITY);
    }

    private static String format(double metres) {
        if (Double.isInfinite(metres)) {
            return "-";
        }
        return metres < 10_000 ? Math.round(metres) + " m" : String.format(java.util.Locale.ROOT, "%.1f km", metres / 1000);
    }
}
