package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.damage.DamageOutcome;
import dev.axion.api.damage.ImpactFlag;
import dev.axion.api.damage.ImpactSpec;
import dev.axion.api.physics.RayHit;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.BodyHit;
import fr.eriniumgroup.space.api.vessels.BodyImpact;
import fr.eriniumgroup.space.api.vessels.BodyPart;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;

/**
 * Les chocs et la santé des pièces d'un engin d'AxionEngine. À n'appeler que si {@link AxionBridge#damages} : un AxionEngine
 * plus ancien n'a pas ces classes. Fil du serveur.
 */
final class AxionDamage {
    private AxionDamage() {
    }

    /** {@return faux si cet engin ne s'abîme pas : sa definition ne le dit pas, ou AxionEngine l'a coupé} */
    static boolean impact(Assembly assembly, BodyImpact impact) {
        try {
            if (AxionApi.get().damage().parts(assembly).isEmpty()) {
                return false;
            }
            ImpactSpec.Builder spec = ImpactSpec.builder().point(vec(impact.point())).normal(vec(impact.normal()))
                    .energy((float) Math.min(Float.MAX_VALUE, impact.joules()))
                    .flags(impact.kinds().stream().map(AxionDamage::flag).toArray(ImpactFlag[]::new));
            // Zéro veut dire inconnu, ici comme là-bas, mais AxionEngine refuse qu'on le lui dise.
            if (positive(impact.areaSquareMetres())) {
                spec.area(capped(impact.areaSquareMetres()));
            }
            if (positive(impact.massKg())) {
                spec.effectiveMass(capped(impact.massKg()));
            }
            impact.author().ifPresent(spec::author);
            boolean[] lost = new boolean[1];
            // Un choc qui ne peut pas aboutir est déjà répondu ; les autres le seront à la fin du tick.
            AxionApi.get().damage().apply(assembly, spec.build())
                    .whenDone(outcome -> lost[0] = outcome.status() == DamageOutcome.Status.LOST);
            return !lost[0];
        } catch (UnsupportedOperationException e) {
            EriniumSpace.LOGGER.debug("no impact on {}", assembly.id(), e);
            return false;
        }
    }

    private static boolean positive(double value) {
        return (float) value > 0;
    }

    private static float capped(double value) {
        return (float) Math.min(Float.MAX_VALUE, value);
    }

    private static ImpactFlag flag(BodyImpact.Kind kind) {
        return switch (kind) {
            case SHARP -> ImpactFlag.SHARP;
            case BLUNT -> ImpactFlag.BLUNT;
            case THERMAL -> ImpactFlag.THERMAL;
            case CONTINUOUS -> ImpactFlag.CONTINUOUS;
        };
    }

    /** {@return les pièces de cet engin qui ont une santé, qu'il soit encore dans un monde ou qu'il vienne d'en partir} */
    static List<BodyPart> parts(Assembly assembly) {
        try {
            return AxionApi.get().damage().parts(assembly).stream()
                    .map(part -> new BodyPart(part.name(), Math.max(0, Math.min(1, part.health())))).toList();
        } catch (UnsupportedOperationException e) {
            return List.of();
        }
    }

    static boolean setPart(Assembly assembly, String name, double health) {
        if (!(health >= 0 && health <= 1)) {
            throw new IllegalArgumentException("a health goes from 0 to 1: " + health);
        }
        try {
            if (AxionApi.get().damage().parts(assembly).stream().noneMatch(part -> part.name().equals(name))) {
                return false;
            }
            AxionApi.get().damage().setPartHealth(assembly, name, (float) health);
            return true;
        } catch (UnsupportedOperationException e) {
            return false;
        }
    }

    /** {@return où ce segment touche cet engin, vide si un autre est devant} */
    static Optional<BodyHit> raycast(Assembly assembly, Vec3d from, Vec3d to) {
        try {
            return AxionApi.get().physics().raycast(assembly.entity().level(), vec(from), vec(to), null)
                    .filter(hit -> hit.assembly().id().equals(assembly.id())).map(AxionDamage::hit);
        } catch (UnsupportedOperationException e) {
            return Optional.empty();
        }
    }

    private static BodyHit hit(RayHit hit) {
        return new BodyHit(vec(hit.point()), vec(hit.normal()), hit.distance(), hit.part(), hit.node(), hit.approximate());
    }

    private static Vec3 vec(Vec3d v) {
        return new Vec3(v.x(), v.y(), v.z());
    }

    private static Vec3d vec(Vec3 v) {
        return new Vec3d(v.x, v.y, v.z);
    }
}
