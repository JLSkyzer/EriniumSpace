package fr.eriniumgroup.space.api.surfaces;

import fr.eriniumgroup.space.core.bodies.LawRef;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.world.level.dimension.LevelStem;

/**
 * Ce qu'un {@link SurfaceProvider} décide pour le monde d'une surface : son type de dimension et son générateur, et les lois de
 * son jour et de sa météo si elles ne sont pas déjà dans la définition de la surface.
 *
 * @param stem    le type de dimension (déjà déclaré : les clients ne connaissent pas un type né en cours de partie) et le
 *                générateur ; copié par le codec de Minecraft à la création
 * @param clock   l'horloge du monde ; {@code null} : celle que la surface déclare, sinon l'heure de Minecraft
 * @param weather sa météo ; {@code null} : celle que la surface déclare, sinon celle de Minecraft
 */
public record SurfacePlan(LevelStem stem, @Nullable LawRef clock, @Nullable LawRef weather) {

    /**
     * Refuse un plan sans stem.
     *
     * @param stem    le type de dimension et le générateur
     * @param clock   l'horloge, ou {@code null}
     * @param weather la météo, ou {@code null}
     * @throws NullPointerException si {@code stem} manque
     */
    public SurfacePlan {
        Objects.requireNonNull(stem, "stem");
    }

    /**
     * {@return un plan sans loi propre : le jour et la météo de la définition de la surface s'appliquent}
     *
     * @param stem le type de dimension et le générateur
     */
    public static SurfacePlan of(LevelStem stem) {
        return new SurfacePlan(stem, null, null);
    }
}
