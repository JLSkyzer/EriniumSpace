package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.config.ApplyMode;
import fr.eriniumgroup.space.core.Id;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Les conditions d'un point et ce que chaque réglage d'application peut en prendre. Une grandeur dont personne n'a rien
 * dit vaut zéro dans les conditions : elle ne doit jamais atteindre un être.
 *
 * @param environment les conditions
 * @param said        ce qu'une couche a dit
 * @param declared    ce que quelqu'un a déclaré
 */
public record Reading(Environment environment, Set<Id> said, Set<Id> declared) {

    /**
     * @param environment   les conditions
     * @param contributions qui a dit quoi
     * @param bodyDeclares  l'astre du lieu porte {@code eriniumspace:environment} : ce que disent les astres compte alors
     */
    public static Reading of(Environment environment, List<Contribution> contributions, boolean bodyDeclares) {
        Set<Id> said = new HashSet<>();
        Set<Id> declared = new HashSet<>();
        for (Contribution contribution : contributions) {
            said.addAll(contribution.changed());
            // L'activité d'une étoile n'est que ce que les astres disent, plus fort.
            boolean fromBodies = contribution.source().equals(BodyLayer.ID) || contribution.source().equals(SolarLayer.ID);
            if (bodyDeclares || !fromBodies) {
                declared.addAll(contribution.changed());
            }
        }
        return new Reading(environment, said, declared);
    }

    public boolean applies(ApplyMode mode, Id quantity) {
        return switch (mode) {
            case OFF -> false;
            case AUTO -> declared.contains(quantity);
            case ON -> said.contains(quantity);
        };
    }
}
