package fr.eriniumgroup.space.api.environment;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/** Les étiquettes de types d'entités que le moteur lit. Vides : un mod ou un data pack les remplit. */
public final class EnvironmentTags {

    /**
     * Les créatures qui n'ont pas besoin d'air (machines, robots) : le moteur ne les fait pas suffoquer. Les
     * morts-vivants de Minecraft en sont sans l'étiquette.
     */
    public static final TagKey<EntityType<?>> DOES_NOT_BREATHE = tag("does_not_breathe");

    /** Les morts-vivants qui ont besoin d'air quand même. */
    public static final TagKey<EntityType<?>> NEEDS_AIR = tag("needs_air");

    /**
     * Les créatures, autres que les joueurs, que le moteur expose aux dangers comme eux : dose de rayonnement, événement
     * et règles. {@code RegisterSpaceEvent.exposedEntities} le dit créature par créature.
     */
    public static final TagKey<EntityType<?>> EXPOSED = tag("exposed");

    /**
     * Les entités non vivantes dont le moteur corrige la chute comme celle des objets, en plus des objets, orbes, blocs
     * qui tombent, TNT, flèches et projectiles de Minecraft : bateaux, wagonnets, ou les vôtres si elles tombent de 0,04
     * bloc par tick au carré.
     */
    public static final TagKey<EntityType<?>> FALLS = tag("falls");

    /** Les entités dont le moteur ne change pas la pesanteur, vivantes ou non : un mod s'en charge lui-même. */
    public static final TagKey<EntityType<?>> KEEPS_ITS_GRAVITY = tag("keeps_its_gravity");

    private EnvironmentTags() {
    }

    private static TagKey<EntityType<?>> tag(String path) {
        return TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("eriniumspace", path));
    }
}
