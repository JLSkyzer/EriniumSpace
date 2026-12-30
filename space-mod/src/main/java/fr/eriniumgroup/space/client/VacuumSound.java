package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.client.VacuumSoundRule;
import fr.eriniumgroup.space.config.SpaceClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Dans le vide, les sons du monde ne s'entendent pas ; ceux de l'interface, la musique et les disques restent. La
 * pression est celle que dit le serveur, qui ne l'envoie que si le client l'a demandée
 * ({@code environment.client.vacuumSound}, ou une {@link VacuumSoundRule} d'un mod, qui a le dernier mot).
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
public final class VacuumSound {
    private VacuumSound() {
    }

    @SubscribeEvent
    public static void play(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        // Au menu, les réglages ne sont pas encore lisibles et il n'y a pas de pression.
        if (sound == null || Minecraft.getInstance().level == null) {
            return;
        }
        boolean vacuum = ClientView.INSTANCE.inVacuum();
        // Le vide d'abord : hors de lui, le réglage n'a rien à dire.
        boolean muted = vacuum && !sound.isRelative() && sound.getSource() != SoundSource.MUSIC
                && sound.getSource() != SoundSource.RECORDS && SpaceClientConfig.VACUUM_SOUND.get();
        for (VacuumSoundRule rule : PassageVeils.INSTANCE.vacuumSounds()) {
            try {
                muted = rule.mutes(sound, ClientView.INSTANCE.pressureKpa(), vacuum, muted);
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("A vacuum sound rule failed", e);
            }
        }
        if (muted) {
            event.setSound(null);
        }
    }
}
