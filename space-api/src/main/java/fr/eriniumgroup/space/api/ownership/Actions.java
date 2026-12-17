package fr.eriniumgroup.space.api.ownership;

import fr.eriniumgroup.space.core.Id;

/** Les droits que le moteur demande. Un mod peut en définir d'autres. */
public final class Actions {
    /** Commander un véhicule. */
    public static final Id PILOT = new Id("eriniumspace", "pilot");
    /** Monter à bord. */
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
