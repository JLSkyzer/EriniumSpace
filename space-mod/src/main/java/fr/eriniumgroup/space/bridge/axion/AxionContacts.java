package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.Contact;
import dev.axion.api.assembly.ContactListener;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleSupplier;
import net.minecraft.world.phys.Vec3;

/**
 * Les chocs qu'AxionEngine voit entre deux véhicules. Il appelle à la fin d'un tick, une fois par paire de formes et une
 * fois pour chaque engin, et retire un écouteur qui lève : on note seulement, et le moteur lit au tick suivant. De chaque
 * paire d'engins, seul le contact le plus fort du tick est gardé. Fil du serveur.
 *
 * <p>Tant que personne ne heurte rien, l'impulsion demandée est infinie : AxionEngine n'appelle pas.
 */
final class AxionContacts implements ContactListener {
    static final AxionContacts INSTANCE = new AxionContacts();

    private record Pair(UUID one, UUID other) {
        static Pair of(UUID one, UUID other) {
            return one.compareTo(other) <= 0 ? new Pair(one, other) : new Pair(other, one);
        }
    }

    private Map<Pair, AxionBridge.Touch> touches = new LinkedHashMap<>();
    /** Vrai une fois qu'AxionEngine a pris cet écouteur : sinon, c'est au moteur de juger tous les chocs. */
    private boolean registered;
    private boolean armed;
    private DoubleSupplier least = () -> 0;
    private DoubleSupplier clock = () -> 0;
    private boolean failed;

    void registered() {
        registered = true;
    }

    boolean listens() {
        return registered;
    }

    void arm(boolean wanted, DoubleSupplier least, DoubleSupplier clock) {
        this.armed = wanted;
        this.least = least;
        this.clock = clock;
        if (!wanted) {
            touches.clear();
        }
    }

    /** {@return ce qui a été noté depuis le dernier appel} */
    List<AxionBridge.Touch> take() {
        if (touches.isEmpty()) {
            return List.of();
        }
        List<AxionBridge.Touch> taken = new ArrayList<>(touches.values());
        touches = new LinkedHashMap<>();
        return taken;
    }

    @Override
    public double minimumImpulse() {
        return armed ? least.getAsDouble() : Double.POSITIVE_INFINITY;
    }

    @Override
    public void contact(Assembly assembly, Contact contact) {
        if (!armed || contact.kind() != Contact.Kind.ASSEMBLY || contact.otherAssembly() == null) {
            return;
        }
        try {
            UUID vessel = AxionBody.mark(assembly).orElse(null);
            UUID other = vessel == null ? null : AxionBody.mark(contact.otherAssembly()).orElse(null);
            if (other == null || other.equals(vessel)) {
                return;
            }
            Pair pair = Pair.of(vessel, other);
            AxionBridge.Touch known = touches.get(pair);
            if (known == null || contact.impulse() > known.impulse()) {
                Vec3 arm = contact.point().subtract(assembly.transform().position()).scale(assembly.distanceScale());
                touches.put(pair, new AxionBridge.Touch(vessel, other, clock.getAsDouble(), vec(arm),
                        vec(contact.normal()), contact.approachSpeed(), contact.impulse()));
            }
        } catch (RuntimeException e) {
            if (!failed) {
                failed = true;
                EriniumSpace.LOGGER.error("Could not read a contact of AxionEngine (said once)", e);
            }
        }
    }

    private static Vec3d vec(Vec3 v) {
        return new Vec3d(v.x, v.y, v.z);
    }
}
