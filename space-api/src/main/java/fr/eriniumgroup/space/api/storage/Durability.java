package fr.eriniumgroup.space.api.storage;

/** Quand un lot doit être sur disque. */
public enum Durability {
    /** Avec la prochaine écriture groupée : le cas courant. */
    DEFERRED,
    /**
     * Avant le retour de l'appel : pour ce qu'un arrêt brutal ne doit pas perdre. Coûte une écriture disque. Si elle
     * échoue, l'appel lève {@link java.io.UncheckedIOException} ; les écritures restent en mémoire et sont retentées.
     */
    IMMEDIATE
}
