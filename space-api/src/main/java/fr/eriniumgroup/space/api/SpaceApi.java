package fr.eriniumgroup.space.api;

/** Point d'entrée de l'API d'Erinium Space. */
public final class SpaceApi {
    /** La version de l'API contre laquelle un mod a été compilé. Change quand un appel existant cesse de convenir. */
    public static final int VERSION = 1;

    private SpaceApi() {
    }

    /** {@return la version de l'API du moteur installé, à comparer à {@link #VERSION}} */
    public static int version() {
        return VERSION;
    }
}
