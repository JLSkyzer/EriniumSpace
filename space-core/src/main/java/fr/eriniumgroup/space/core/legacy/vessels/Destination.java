package fr.eriniumgroup.space.core.legacy.vessels;

import fr.eriniumgroup.space.core.Id;
import java.util.UUID;

/** Là où un vaisseau peut se tenir : en orbite basse d'un astre, ou à quai d'une station. */
public sealed interface Destination {

    record Orbit(Id body) implements Destination {
    }

    record Dock(UUID station) implements Destination {
    }

    /** Un astéroïde ({@code asteroid:champ#rang}) ou une épave ({@code wreck:événement}). */
    record Site(String key) implements Destination {
    }
}
