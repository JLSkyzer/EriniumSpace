package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * La carte de navigation : à gauche les destinations, à droite le système vu de dessus. Les distances au centre
 * sont en échelle logarithmique, sans quoi les lunes se confondraient avec leur planète.
 */
public final class MapScreen extends Screen {
    private static final int ROW = 22;
    private static final int LIST_WIDTH = 190;

    private final List<SpaceNetwork.MapEntry> entries;
    private final List<SpaceNetwork.MapZone> zones;
    private int page;

    private MapScreen(List<SpaceNetwork.MapEntry> entries, List<SpaceNetwork.MapZone> zones) {
        super(Component.translatable("screen.eriniumspace.map"));
        this.entries = entries;
        this.zones = zones;
    }

    public static void open(List<SpaceNetwork.MapEntry> entries, List<SpaceNetwork.MapZone> zones) {
        Minecraft.getInstance().setScreen(new MapScreen(entries, zones));
    }

    private int perPage() {
        return Math.max(1, (height - 70) / ROW);
    }

    @Override
    protected void init() {
        int per = perPage();
        page = Math.min(page, (entries.size() - 1) / per);
        for (int i = page * per; i < Math.min(entries.size(), (page + 1) * per); i++) {
            SpaceNetwork.MapEntry entry = entries.get(i);
            String suffix = entry.current() ? " •" : entry.seconds() == 0 ? "" : "  " + duration(entry.seconds());
            Button button = Button.builder(entry.label().copy().append(suffix), b -> {
                SpaceNetwork.requestTravel(entry.target());
                onClose();
            }).bounds(10, 30 + (i - page * per) * ROW, LIST_WIDTH, 20).build();
            button.active = !entry.current();
            addRenderableWidget(button);
        }
        if (entries.size() > per) {
            addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1))
                    .bounds(10, height - 30, 40, 20).build());
            addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1))
                    .bounds(10 + LIST_WIDTH - 40, height - 30, 40, 20).build());
        }
    }

    private void turn(int by) {
        int pages = (entries.size() + perPage() - 1) / perPage();
        page = Math.floorMod(page + by, pages);
        rebuildWidgets();
    }

    private static String duration(int seconds) {
        return seconds < 60 ? seconds + " s" : seconds / 60 + " min " + seconds % 60;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, 10, 0xffffff);
        int left = LIST_WIDTH + 24;
        int right = width - 10;
        int top = 30;
        int bottom = height - 10;
        graphics.fill(left, top, right, bottom, 0xc0050810);
        int cx = (left + right) / 2;
        int cy = (top + bottom) / 2;
        int radius = Math.min(right - left, bottom - top) / 2 - 16;
        double time = ClientUniverse.time();
        double farthest = 1;
        for (Body body : ClientUniverse.universe().bodies()) {
            farthest = Math.max(farthest, distance(ClientUniverse.universe().positionOf(body.id(), time)));
        }
        for (Body body : ClientUniverse.universe().bodies()) {
            int[] at = project(ClientUniverse.universe().positionOf(body.id(), time), farthest, cx, cy, radius);
            // Une lune est trop près de sa planète pour s'en séparer : on l'écarte à dessein.
            if (body.type() == BodyType.MOON) {
                at = moonOffset(body, time, at);
            }
            int size = body.type() == BodyType.STAR ? 6 : body.type() == BodyType.MOON ? 2 : 4;
            graphics.fill(at[0] - size, at[1] - size, at[0] + size, at[1] + size, 0xff000000 | body.color());
            graphics.drawString(font, body.name(), at[0] + size + 3, at[1] - 4, 0xc8d0dc, false);
        }
        int line = bottom - 3 - 11 * zones.size();
        for (SpaceNetwork.MapZone zone : zones) {
            Id around = Id.parse(zone.body());
            if (ClientUniverse.universe().body(around).isPresent()) {
                int[] at = bodyPoint(around, time, cx, cy, radius);
                graphics.renderOutline(at[0] - 11, at[1] - 11, 22, 22, 0xffd9534f);
                graphics.drawString(font, "□ " + zone.name(), left + 6, line, 0xe0736e, false);
                line += 11;
            }
        }
        ClientUniverse.observer(time).ifPresent(here -> {
            SpaceNetwork.MapEntry current = entries.stream().filter(SpaceNetwork.MapEntry::current).findFirst()
                    .orElse(null);
            int[] at = project(here, currentFarthest(time), cx, cy, radius);
            if (current != null && current.target() instanceof Destination.Orbit orbit) {
                at = bodyPoint(orbit.body(), time, cx, cy, radius);
            }
            graphics.renderOutline(at[0] - 8, at[1] - 8, 16, 16, 0xfff2c14e);
        });
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private double currentFarthest(double time) {
        double farthest = 1;
        for (Body body : ClientUniverse.universe().bodies()) {
            farthest = Math.max(farthest, distance(ClientUniverse.universe().positionOf(body.id(), time)));
        }
        return farthest;
    }

    private int[] bodyPoint(Id id, double time, int cx, int cy, int radius) {
        Body body = ClientUniverse.universe().body(id).orElse(null);
        if (body == null) {
            return new int[] {cx, cy};
        }
        int[] at = project(ClientUniverse.universe().positionOf(id, time), currentFarthest(time), cx, cy, radius);
        return body.type() == BodyType.MOON ? moonOffset(body, time, at) : at;
    }

    private static int[] moonOffset(Body moon, double time, int[] at) {
        double angle = 2 * Math.PI * time / moon.orbit().period() + moon.orbit().meanAnomalyAtEpoch();
        return new int[] {at[0] + (int) (18 * Math.cos(angle)), at[1] + (int) (18 * Math.sin(angle))};
    }

    private static double distance(SpacePos position) {
        return Math.hypot(position.x(), position.z());
    }

    private static int[] project(SpacePos position, double farthest, int cx, int cy, int radius) {
        double distance = distance(position);
        if (distance == 0) {
            return new int[] {cx, cy};
        }
        double scaled = radius * Math.log1p(distance / 1e5) / Math.log1p(farthest / 1e5);
        return new int[] {cx + (int) (scaled * position.x() / distance),
                cy + (int) (scaled * position.z() / distance)};
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
