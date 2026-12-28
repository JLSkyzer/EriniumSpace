package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Ce qu'une couche de l'environnement a dit d'un point, tel que le donne {@link EnvironmentService#explain}. Immuable.
 *
 * @param source  la couche : {@code eriniumspace:body}, {@code eriniumspace:region}, {@code eriniumspace:zone}, ou un {@link EnvironmentProvider}
 * @param after   les conditions après elle
 * @param changed les grandeurs qu'elle a dites : {@link #GRAVITY} et les autres constantes d'ici, et les identifiants
 *                des grandeurs propres aux mods
 */
public record Contribution(Id source, Environment after, Set<Id> changed) {
    /** La gravité. */
    public static final Id GRAVITY = new Id("eriniumspace", "gravity");
    /** La pression. */
    public static final Id PRESSURE = new Id("eriniumspace", "pressure");
    /** La composition de l'air. */
    public static final Id COMPOSITION = new Id("eriniumspace", "composition");
    /** La température. */
    public static final Id TEMPERATURE = new Id("eriniumspace", "temperature");
    /** Le rayonnement. */
    public static final Id RADIATION = new Id("eriniumspace", "radiation");

    /**
     * Copie les grandeurs, en gardant leur ordre.
     *
     * @param source  la couche
     * @param after   les conditions après elle
     * @param changed les grandeurs qu'elle a dites
     */
    public Contribution {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(after, "after");
        changed = Collections.unmodifiableSet(new LinkedHashSet<>(changed));
    }
}
