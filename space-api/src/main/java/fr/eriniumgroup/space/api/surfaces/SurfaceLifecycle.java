package fr.eriniumgroup.space.api.surfaces;

/**
 * Où en est la surface d'un astre. Tant que son monde existe, l'état ne fait que monter : le moteur ne fait jamais redescendre
 * une surface où quelqu'un a bâti, ni ne retire ni ne régénère son monde. La seule voie du retour à {@link #GENERABLE} est
 * un retrait <b>explicite</b> du monde ({@code DimensionService.remove}, qui met son dossier de côté sans l'effacer) : la
 * surface n'a plus de monde, et le moteur sait le refaire.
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
