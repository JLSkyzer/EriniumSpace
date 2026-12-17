package fr.eriniumgroup.space.example;

import fr.eriniumgroup.space.api.client.PassageVeil;
import fr.eriniumgroup.space.api.client.RegisterSpaceClientEvent;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.api.client.UniverseChangedEvent;
import fr.eriniumgroup.space.core.Id;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** La même preuve que {@link ShapeCheck}, pour ce qui n'existe que sur un client. */
final class ShapeCheckClient implements PassageVeil {
    private boolean shown;

    static void declare(RegisterSpaceClientEvent event) {
        event.passage(new Id(EriniumSpaceExample.ID, "curtain"), new ShapeCheckClient());
    }

    static void use() {
        SpaceClientApi.get().ifPresent(space -> {
            Runnable stop = space.listen(() -> space.vessels().forEach(v -> space.requestDestinations(v.id())
                    .thenAccept(reply -> reply.entries().stream().findFirst()
                            .ifPresent(e -> space.requestTravel(v.id(), e.destination())
                                    .thenAccept(travel -> shown(travel.accepted()))))));
            space.vessels().forEach(v -> v.attachmentData(new Id(EriniumSpaceExample.ID, "drive")));
            space.objects().forEach(o -> o.radius());
            stop.run();
        });
    }

    private static void shown(boolean accepted) {
    }

    @SubscribeEvent
    static void universeChanged(UniverseChangedEvent event) {
        event.added().forEach(ref -> event.universe().poseOf(ref, 0));
    }

    @Override
    public void begin(Minecraft mc, CompoundTag data) {
        shown = true;
    }

    @Override
    public void cover() {
        shown = true;
    }

    @Override
    public void arrived(Minecraft mc) {
        shown = true;
    }

    @Override
    public void reveal() {
        shown = false;
    }

    @Override
    public void abort() {
        shown = false;
    }

    @Override
    public boolean render(Minecraft mc, double seconds) {
        return shown;
    }

    @Override
    public void stop() {
        shown = false;
    }
}
