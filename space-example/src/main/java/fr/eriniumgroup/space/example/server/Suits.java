package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.example.common.Hazards;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Le casque fait respirer : le moteur refuse l'air du lieu (priorité haute), l'exemple le rend après lui à qui porte le
 * casque. Sous l'eau il ne sert à rien, et l'événement de Forge n'est pas le sien à décider.
 */
public final class Suits {
    @SubscribeEvent(priority = EventPriority.LOW)
    public void breathe(LivingBreatheEvent event) {
        if (!event.canBreathe() && Hazards.helmeted(event.getEntity()) && event.getEntity().getEyeInFluidType().isAir()) {
            event.setCanBreathe(true);
            event.setCanRefillAir(true);
        }
    }
}
