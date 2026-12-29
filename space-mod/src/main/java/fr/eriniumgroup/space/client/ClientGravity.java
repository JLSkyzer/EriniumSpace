package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.environment.GravityApplier;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * La chute des choses chez le client : la même correction que le serveur, avec la part de pesanteur qu'il dit, sans quoi
 * le client les fait tomber comme sur Terre entre deux positions reçues.
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
public final class ClientGravity {
    private static final Map<Integer, Float> RATIOS = new HashMap<>();
    private static final GravityApplier APPLIER = new GravityApplier(
            entity -> EriniumSpace.registrations().pull(entity), (entity, ratio) -> {
            });

    private ClientGravity() {
    }

    /** La part de la pesanteur terrestre de cette entité ; {@code NaN} : celle de la Terre de nouveau. */
    public static void set(int entity, float ratio) {
        if (Float.isNaN(ratio)) {
            RATIOS.remove(entity);
        } else {
            RATIOS.put(entity, ratio);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (event.phase != TickEvent.Phase.END || level == null || Minecraft.getInstance().isPaused()) {
            return;
        }
        RATIOS.keySet().forEach(id -> {
            Entity entity = level.getEntity(id);
            if (entity != null) {
                APPLIER.track(entity);
            }
        });
        APPLIER.sweep(Integer.MAX_VALUE, entity -> {
            Float ratio = RATIOS.get(entity.getId());
            return ratio == null ? OptionalDouble.empty() : OptionalDouble.of(ratio);
        });
    }

    @SubscribeEvent
    public static void left(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            RATIOS.remove(event.getEntity().getId());
            APPLIER.forget(event.getEntity());
        }
    }
}
