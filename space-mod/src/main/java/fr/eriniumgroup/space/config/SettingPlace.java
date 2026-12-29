package fr.eriniumgroup.space.config;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;

/**
 * Le lieu pour lequel un réglage est lu : un monde, un astre, les deux ou aucun.
 *
 * @param dimension le monde, ou {@code null} dans l'espace et pour une étoile
 * @param body      l'astre qui porte le lieu ou qui le domine, ou {@code null}
 */
public record SettingPlace(Id dimension, Body body) {

    /** Nulle part en particulier : seules les valeurs du serveur valent. */
    public static final SettingPlace NOWHERE = new SettingPlace(null, null);
}
