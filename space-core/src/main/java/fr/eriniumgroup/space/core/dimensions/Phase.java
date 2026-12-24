package fr.eriniumgroup.space.core.dimensions;

/** Où en est la vie d'un monde ; écrite avant chaque étape pour que la reprise sache la finir. */
public enum Phase {
    /** En cours de création : peut exister à moitié après un arrêt brutal, la reprise l'achève. */
    CREATING,
    /** Chargé. */
    LOADED,
    /** Déchargé, ses fichiers sont là. */
    UNLOADED,
    /** En cours de retrait : la reprise met le dossier de côté. */
    REMOVING,
    /** Retiré : le dossier est mis de côté, la clé peut resservir. */
    REMOVED
}
