package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.example.EriniumSpaceExample;

/** Les gaz de l'exemple et l'air qu'on respire dans ce qu'il pressurise. Le moteur n'en connaît aucun. */
public final class Air {
    public static final Id OXYGEN = gas("oxygen");
    public static final Id NITROGEN = gas("nitrogen");
    /** La pression au niveau de la mer de Terra, en kilopascals. */
    public static final double PRESSURE = 101.325;
    /** La température d'un intérieur chauffé, en kelvins. */
    public static final double COMFORT = 293;

    private Air() {
    }

    private static Id gas(String name) {
        return new Id(EriniumSpaceExample.ID, name);
    }

    /** {@return ces conditions avec l'air d'un intérieur : pression, composition et température, le reste inchangé} */
    public static Environment.Builder indoors(Environment.Builder around) {
        return around.pressure(PRESSURE).gas(OXYGEN, 0.21).gas(NITROGEN, 0.79).temperature(COMFORT);
    }
}
