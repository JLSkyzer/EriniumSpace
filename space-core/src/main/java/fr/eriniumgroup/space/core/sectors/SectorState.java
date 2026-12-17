package fr.eriniumgroup.space.core.sectors;

public enum SectorState {
    /** Rien n'y existe : ni entrée ni fichier. */
    ABSENT,
    /** Enregistré sur disque, pas en mémoire. */
    STORED,
    /** En mémoire. */
    LOADED,
    /** En mémoire et retenu par au moins une raison. */
    ACTIVE
}
