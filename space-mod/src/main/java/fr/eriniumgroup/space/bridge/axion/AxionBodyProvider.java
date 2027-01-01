package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Le corps que le moteur donne aux véhicules dont le type nomme une definition d'AxionEngine. */
final class AxionBodyProvider implements VesselBodyProvider {
    private final Function<Vessel, Optional<Id>> definitions;
    private final Function<UUID, Pose> poses;
    /** Les véhicules dont le refus est déjà au journal : on réessaie sans le redire. */
    private final Set<UUID> told = new HashSet<>();

    private final BiConsumer<UUID, Pose> relocate;

    AxionBodyProvider(Function<Vessel, Optional<Id>> definitions, Function<UUID, Pose> poses,
            BiConsumer<UUID, Pose> relocate) {
        this.definitions = definitions;
        this.poses = poses;
        this.relocate = relocate;
    }

    /** Le même engin en vol : la zone n'a ni sol ni pesanteur, il n'y a rien d'autre à faire. */
    @Override
    public Optional<PilotableBody> embodyInFlight(Vessel vessel, ServerLevel level, WorldPos at) {
        return embody(vessel, level, at).map(PilotableBody.class::cast);
    }

    @Override
    public Id id() {
        return AxionBridge.BODIES;
    }

    @Override
    public boolean persistent() {
        return true;
    }

    @Override
    public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
        Id definition = definitions.apply(vessel).orElse(null);
        if (definition == null || !AxionBridge.ready()) {
            return Optional.empty();
        }
        Quat q = at.orientation();
        Assembly craft;
        try {
            craft = AxionApi.get().assemblies().spawn(level,
                    new DefinitionRef(ResourceLocation.fromNamespaceAndPath(definition.namespace(), definition.path())),
                    new Vec3(at.position().x(), at.position().y(), at.position().z()),
                    new Quaternionf((float) q.x(), (float) q.y(), (float) q.z(), (float) q.w()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            // Definition inconnue, ou limite d'AxionEngine atteinte : le véhicule reste sans corps.
            if (told.add(vessel.id())) {
                EriniumSpace.LOGGER.error("No body for vessel {}: {}", vessel.id(), e.getMessage());
            }
            return Optional.empty();
        }
        told.remove(vessel.id());
        if (!AxionBody.mark(craft, vessel.id())) {
            EriniumSpace.LOGGER.error("The craft of vessel {} has no room left to be marked as its own", vessel.id());
        }
        return Optional.of(body(craft, vessel.id()));
    }

    @Override
    public Optional<VesselBody> find(Vessel vessel, ServerLevel level) {
        if (!AxionBridge.ready()) {
            return Optional.empty();
        }
        // D'abord celui qui est dans le monde où on le sait : après un arrêt brutal, un autre en a peut-être un second.
        return vessel.bodyKey().flatMap(key -> Optional.ofNullable(level.getEntity(key))
                        .flatMap(AxionApi.get().assemblies()::byEntity)
                        .or(() -> AxionApi.get().assemblies().byId(key)))
                .filter(Assembly::isValid)
                .map(craft -> body(craft, vessel.id()));
    }

    private VesselBody body(Assembly craft, UUID vessel) {
        return new AxionBody(craft, () -> poses.apply(vessel), pose -> relocate.accept(vessel, pose));
    }
}
