package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.api.generation.Generated;
import fr.eriniumgroup.space.api.generation.SystemGenerator;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.generation.GenerationContext;
import fr.eriniumgroup.space.core.motion.Motion;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Le générateur de systèmes de l'exemple : une étoile et une à trois planètes par cellule de la galaxie. Chaque planète a une
 * surface qui <b>nomme un modèle</b> ({@code template}) : son monde n'existe pas au démarrage, le moteur le crée la première
 * fois qu'un véhicule s'en approche, avec une graine tirée de celle de l'univers, donc un terrain bien à elle. Le modèle est
 * le monde de data pack {@code eriniumspace_example:moon} ; un mod qui veut un autre relief en déclare un.
 *
 * <p>Il ne sert que si le réglage {@code procedural.generator} le nomme ({@code eriniumspace_example:stars}) : sans cela, rien
 * n'est engendré. Une fonction pure : mêmes graine et cellule, mêmes astres, sur toutes les machines.
 */
public final class Stars implements SystemGenerator {
    public static final Id ID = Ids.id("stars");
    /** Le monde de data pack dont chaque planète copie le type et le générateur. */
    public static final Id TEMPLATE = Ids.id("moon");

    @Override
    public Id id() {
        return ID;
    }

    @Override
    public int dataVersion() {
        return 1;
    }

    @Override
    public List<Generated> generate(GenerationContext context) {
        SplittableRandom random = context.random();
        double side = context.cellLightYears();
        GalacticPos origin = context.origin();
        Id systemId = context.id("system");
        Id star = context.id("star");
        StarSystem system = StarSystem.builder(systemId).position(new GalacticPos(origin.x() + random.nextDouble() * side,
                origin.y() + random.nextDouble() * side, origin.z() + random.nextDouble() * side)).build();
        List<Body> bodies = new ArrayList<>();
        bodies.add(Body.builder(star).system(systemId).radius(7e8).luminosity(1).build());
        int planets = 1 + random.nextInt(3);
        for (int i = 0; i < planets; i++) {
            Id planet = context.id("planet" + i);
            // Le monde de la surface a la clé de la planète : un nom que personne d'autre ne prend.
            Surface surface = Surface.builder(Surface.MAIN, planet).box(new Box(-2000, 0, -2000, 2000, 511, 2000))
                    .heights(100, 500).template(TEMPLATE).build();
            bodies.add(Body.builder(planet).system(systemId).parent(star).radius(2e6 + random.nextDouble() * 6e6)
                    .gravity(2 + random.nextDouble() * 12).rotationPeriod(20_000 + random.nextInt(60_000))
                    .motion(Motion.fixed(5e10 * (i + 1), 0, 0)).surface(surface).build());
        }
        return List.of(new Generated(system, bodies));
    }
}
