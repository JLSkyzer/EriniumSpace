package fr.eriniumgroup.space.api.client;

import net.minecraft.client.resources.sounds.SoundInstance;

/**
 * Ce qui décide des sons qu'on n'entend pas selon la pression autour du joueur. La règle du moteur (dans le vide, les
 * sons du monde se taisent si {@code environment.client.vacuumSound} le veut) est le point de départ ; les règles des
 * mods se suivent, chacune reçoit ce que disent les précédentes. Sur le client, au lancement de chaque son.
 */
@FunctionalInterface
public interface VacuumSoundRule {

    /**
     * {@return {@code true} si ce son ne doit pas s'entendre}
     *
     * @param sound       le son qui commence
     * @param pressureKpa la pression autour du joueur, {@code NaN} si personne ne la dit
     * @param vacuum      vrai sous le seuil du vide du serveur
     * @param muted       ce que disent la règle du moteur et les règles précédentes
     */
    boolean mutes(SoundInstance sound, double pressureKpa, boolean vacuum, boolean muted);
}
