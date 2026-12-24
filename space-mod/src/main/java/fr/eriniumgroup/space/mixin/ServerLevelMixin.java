package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.LevelSeeds;
import java.util.OptionalLong;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : Minecraft n'a qu'une graine, celle du monde ({@code ServerLevel.getSeed()} la lit dans les données du serveur),
 * pour tous ses mondes. Le terrain d'un monde de data pack et celui d'un monde créé en jeu en dépendent ; sans cette
 * porte, deux mondes d'un même modèle auraient le même relief. Aucune autre voie : un monde créé par nous aurait pu
 * avoir sa sous-classe de {@code ServerLevel}, mais pas un monde que Minecraft crée lui-même au chargement, et la graine
 * est lue <em>pendant</em> la construction du monde ({@code ChunkMap}), avant que le moindre champ d'une sous-classe
 * soit posé : on ne lit ici que {@code dimension()}, déjà posé par {@code Level}.
 *
 * <p>Une seule injection, au début, qui ne change rien quand {@link LevelSeeds} n'a pas ce monde. Facultative : si un
 * autre mod remplace {@code getSeed}, les mondes gardent la graine du monde, dit au journal ({@link SpaceMixinPlugin}).
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Inject(method = "getSeed", at = @At("HEAD"), cancellable = true, require = 0)
    private void eriniumspace$seed(CallbackInfoReturnable<Long> seed) {
        OptionalLong own = LevelSeeds.of(((Level) (Object) this).dimension());
        if (own.isPresent()) {
            seed.setReturnValue(own.getAsLong());
        }
    }
}
