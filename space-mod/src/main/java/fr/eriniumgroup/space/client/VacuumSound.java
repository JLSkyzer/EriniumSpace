package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceClientConfig;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Dans le vide, les sons du monde ne s'entendent pas ; ceux de l'interface, la musique et les disques restent. La
 * pression est celle que dit le serveur, qui ne l'envoie que si le client l'a demandée
 * ({@code environment.client.vacuumSound}).
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
public final class VacuumSound {
    private VacuumSound() {
    }

    @SubscribeEvent
    public static void play(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        // Le vide d'abord : au menu, les réglages ne sont pas encore lisibles.
        if (sound != null && ClientView.INSTANCE.inVacuum() && !sound.isRelative()
                && sound.getSource() != SoundSource.MUSIC && sound.getSource() != SoundSource.RECORDS
                && SpaceClientConfig.VACUUM_SOUND.get()) {
            event.setSound(null);
        }
    }
}
