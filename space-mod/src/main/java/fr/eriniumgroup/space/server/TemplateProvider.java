package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.surfaces.SurfacePlan;
import fr.eriniumgroup.space.api.surfaces.SurfaceProvider;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.dimension.LevelStem;

/**
 * Le fournisseur de surface du moteur : le monde est celui d'un monde de data pack que la surface nomme par son champ
 * {@code template} (son type de dimension et son générateur). Le moteur ne livre aucun terrain : le modèle vient d'un data pack
 * ou d'un mod, et la graine, elle, est celle de la surface.
 *
 * <p>Rien n'est copié ici : le moteur écrit le stem par le codec de Minecraft à la création du monde, et en relit un stem neuf
 * (deux mondes du même modèle ne partagent donc aucun générateur).
 */
final class TemplateProvider implements SurfaceProvider {
    /** Le nom que les définitions et les réglages lui donnent. */
    static final Id ID = new Id("eriniumspace", "template");

    @Override
    public Id id() {
        return ID;
    }

    @Override
    public SurfacePlan plan(MinecraftServer server, Body body, Surface surface, long seed) {
        Id template = surface.template().orElseThrow(() -> new IllegalStateException("surface " + surface.id() + " of "
                + body.id() + " names no template: the eriniumspace:template provider needs one"));
        ResourceKey<LevelStem> key = ResourceKey.create(Registries.LEVEL_STEM,
                new ResourceLocation(template.namespace(), template.path()));
        LevelStem stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(key);
        if (stem == null) {
            throw new IllegalStateException("surface " + surface.id() + " of " + body.id() + " names the template "
                    + template + ", which no data pack declares as a world (data/" + template.namespace()
                    + "/dimension/" + template.path() + ".json)");
        }
        return SurfacePlan.of(stem);
    }
}
