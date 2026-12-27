package fr.eriniumgroup.space.api.surfaces;

/**
 * Où en est la surface d'un astre. L'état ne fait que monter : une surface où quelqu'un a bâti ne redevient jamais
 * {@link #GENERABLE} ni {@link #GENERATED}.
 */
public enum SurfaceLifecycle {
    /** La surface est déclarée, le moteur n'a encore rien créé pour elle : son monde se crée à la demande. */
    GENERABLE,
    /** Le monde de la surface existe et personne n'y a rien changé : il pourrait être refait à l'identique. */
    GENERATED,
    /**
     * Un joueur y a posé ou cassé un bloc, ou un mod l'a déclaré ({@link SurfaceService#markModified}). Le moteur ne
     * régénère ni ne retire jamais le monde d'une telle surface ; il peut le décharger au repos (ses fichiers restent) et
     * le recharge à la demande.
     */
    MODIFIED
}
