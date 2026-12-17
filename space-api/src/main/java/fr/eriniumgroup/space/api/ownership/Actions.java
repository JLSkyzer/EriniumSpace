package fr.eriniumgroup.space.api.ownership;

import fr.eriniumgroup.space.core.Id;

/**
 * Les droits sur une chose qui a un propriétaire. Un mod peut en définir d'autres.
 *
 * <p>Le moteur ne demande de lui-même que ce que les réponses par défaut des types demandent : {@link #PILOT},
 * {@link #BOARD}, {@link #BUILD} et {@link #INTERACT}. {@link #MANAGE} et {@link #TRANSFER} sont là pour les interfaces
 * des mods : les services qui renomment, cèdent ou retirent ne vérifient rien.
 */
public final class Actions {
    /** Commander un véhicule. */
    public static final Id PILOT = new Id("eriniumspace", "pilot");
    /**
     * Monter à bord. Demandé par {@code VesselService.mayBoard} seulement : {@code VesselService.board} fait monter sans
     * rien vérifier.
     */
    public static final Id BOARD = new Id("eriniumspace", "board");
    /** Poser et casser. */
    public static final Id BUILD = new Id("eriniumspace", "build");
    /** Utiliser blocs et entités. */
    public static final Id INTERACT = new Id("eriniumspace", "interact");
    /** Changer les réglages : nom, membres. */
    public static final Id MANAGE = new Id("eriniumspace", "manage");
    /** Céder ou supprimer. */
    public static final Id TRANSFER = new Id("eriniumspace", "transfer");

    private Actions() {
    }
}
