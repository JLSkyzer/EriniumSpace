package fr.eriniumgroup.space.example.client;

import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.DestinationsReply;
import fr.eriniumgroup.space.api.client.MapEntry;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Looks;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * La carte de navigation : à gauche les destinations, à droite le système vu de dessus. Les distances au centre
 * sont en échelle logarithmique, sans quoi les lunes se confondraient avec leur planète. Tout ce qu'elle sait vient de
 * l'API cliente du moteur.
 */
public final class MapScreen extends Screen {
    private static final int ROW = 22;
    private static final int LIST_WIDTH = 190;

    private final UUID vessel;
    private List<MapEntry> entries = List.of();
    private int page;

    private MapScreen(UUID vessel) {
        super(Component.translatable("screen." + EriniumSpaceExample.ID + ".map"));
        this.vessel = vessel;
    }

    /** Ouvre la carte de cette navette et demande ses destinations au serveur. */
    public static void open(UUID vessel) {
        SpaceClientApi.get().ifPresent(space -> {
            MapScreen screen = new MapScreen(vessel);
            Minecraft.getInstance().setScreen(screen);
            space.requestDestinations(vessel).thenAcceptAsync(screen::received, Minecraft.getInstance());
        });
    }

    private void received(DestinationsReply reply) {
        if (Minecraft.getInstance().screen != this) {
            return;
        }
        if (!reply.accepted()) {
            refused();
            onClose();
            return;
        }
        entries = reply.entries();
        rebuildWidgets();
    }

    private static void refused() {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(
                    Component.translatable("message." + EriniumSpaceExample.ID + ".shuttle.refused"), true);
        }
    }

    private int perPage() {
        return Math.max(1, (height - 70) / ROW);
    }

    @Override
    protected void init() {
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (space == null) {
            return;
        }
        int per = perPage();
        page = Math.max(0, Math.min(page, (entries.size() - 1) / per));
        for (int i = page * per; i < Math.min(entries.size(), (page + 1) * per); i++) {
            MapEntry entry = entries.get(i);
            boolean current = isCurrent(space, entry);
            String suffix = current ? " •"
                    : entry.duration() > 0 && space.timeRate() > 0
                            ? "  " + duration(entry.duration() / space.timeRate()) : "";
            Button button = Button.builder(text(entry.name()).copy().append(suffix), b -> {
                space.requestTravel(vessel, entry.destination()).thenAcceptAsync(reply -> {
                    if (!reply.accepted()) {
                        refused();
                    }
                }, Minecraft.getInstance());
                onClose();
            }).bounds(10, 30 + (i - page * per) * ROW, LIST_WIDTH, 20).build();
            button.active = !current;
            addRenderableWidget(button);
        }
        if (entries.size() > per) {
            addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1))
                    .bounds(10, height - 30, 40, 20).build());
            addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1))
                    .bounds(10 + LIST_WIDTH - 40, height - 30, 40, 20).build());
        }
    }

    private boolean isCurrent(ClientSpace space, MapEntry entry) {
        return space.vessels().stream().filter(v -> v.id().equals(vessel)).map(VesselView::state)
                .flatMap(java.util.Optional::stream)
                .anyMatch(state -> state instanceof VesselState.Parked parked
                        && parked.at().equals(entry.destination()));
    }

    private void turn(int by) {
        int pages = (entries.size() + perPage() - 1) / perPage();
        page = Math.floorMod(page + by, pages);
        rebuildWidgets();
    }

    private static String duration(double real) {
        long seconds = Math.max(1, Math.round(real));
        return seconds < 60 ? seconds + " s" : seconds / 60 + " min " + seconds % 60;
    }

    private static Component text(Label label) {
        return label.key().isEmpty() ? Component.literal(label.fallback())
                : Component.translatableWithFallback(label.key(), label.fallback());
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
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (space != null) {
            chart(graphics, space, left, (left + right) / 2, (top + bottom) / 2,
                    Math.min(right - left, bottom - top) / 2 - 16, bottom);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    /** Le plan d'un système : celui d'où l'on regarde. */
    private record Plan(ClientSpace space, double time, Id system, double farthest, int cx, int cy, int radius) {
        SpacePos position(Body body) {
            return space.universe().poseOf(fr.eriniumgroup.space.core.motion.Ref.body(body.id()), time)
                    .map(Pose::position).orElseGet(() -> SpacePos.origin(system));
        }

        int[] project(SpacePos position) {
            Vec3d from = position.relativeTo(SpacePos.origin(system));
            double distance = Math.hypot(from.x(), from.z());
            if (distance == 0) {
                return new int[] {cx, cy};
            }
            double scaled = radius * Math.log1p(distance / 1e5) / Math.log1p(farthest / 1e5);
            return new int[] {cx + (int) (scaled * from.x() / distance), cy + (int) (scaled * from.z() / distance)};
        }

        /** Une lune est trop près de sa planète pour s'en séparer : on l'écarte à dessein. */
        int[] point(Body body) {
            Body parent = body.type().equals(Body.MOON)
                    ? body.parent().flatMap(space.universe()::body).orElse(null) : null;
            if (parent == null) {
                return project(position(body));
            }
            int[] at = project(position(parent));
            Vec3d from = position(body).relativeTo(position(parent));
            double angle = Math.atan2(from.z(), from.x());
            return new int[] {at[0] + (int) (18 * Math.cos(angle)), at[1] + (int) (18 * Math.sin(angle))};
        }
    }

    private void chart(GuiGraphics graphics, ClientSpace space, int left, int cx, int cy, int radius, int bottom) {
        double time = space.time();
        SpacePos here = space.viewpoint().map(Pose::position).orElse(null);
        Id system = here != null ? here.system()
                : space.universe().bodies().stream().findFirst().map(Body::system).orElse(null);
        if (system == null) {
            return;
        }
        List<Body> bodies = space.universe().bodies().stream().filter(body -> body.system().equals(system)).toList();
        Plan measure = new Plan(space, time, system, 1, cx, cy, radius);
        double farthest = bodies.stream().map(body -> measure.position(body).relativeTo(SpacePos.origin(system)))
                .mapToDouble(from -> Math.hypot(from.x(), from.z())).max().orElse(1);
        Plan plan = new Plan(space, time, system, Math.max(1, farthest), cx, cy, radius);
        for (Body body : bodies) {
            int[] at = plan.point(body);
            int size = body.type().equals(Body.STAR) ? 6 : body.type().equals(Body.MOON) ? 2 : 4;
            graphics.fill(at[0] - size, at[1] - size, at[0] + size, at[1] + size,
                    0xff000000 | Looks.colors(body).main());
            graphics.drawString(font, text(body.name()), at[0] + size + 3, at[1] - 4, 0xc8d0dc, false);
        }
        List<Body> belts = bodies.stream().filter(body -> Looks.RADIATION.read(body).isPresent()).toList();
        int line = bottom - 3 - 11 * belts.size();
        for (Body body : belts) {
            int[] at = plan.point(body);
            graphics.renderOutline(at[0] - 11, at[1] - 11, 22, 22, 0xffd9534f);
            graphics.drawString(font, Component.literal("□ ").append(Component.translatable(
                    "zone." + EriniumSpaceExample.ID + ".radiation", text(body.name()))), left + 6, line, 0xe0736e,
                    false);
            line += 11;
        }
        if (here != null) {
            Body orbited = space.vessels().stream().filter(v -> v.id().equals(vessel)).map(VesselView::state)
                    .flatMap(java.util.Optional::stream)
                    .filter(state -> state instanceof VesselState.Parked parked
                            && parked.at().type().equals(Destination.ORBIT))
                    .map(state -> Id.parse(((VesselState.Parked) state).at().key()))
                    .flatMap(id -> space.universe().body(id).stream()).findFirst().orElse(null);
            int[] at = orbited != null ? plan.point(orbited) : plan.project(here);
            graphics.renderOutline(at[0] - 8, at[1] - 8, 16, 16, 0xfff2c14e);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
