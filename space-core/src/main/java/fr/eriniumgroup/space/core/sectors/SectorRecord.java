package fr.eriniumgroup.space.core.sectors;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.util.Objects;
import java.util.Set;

/**
 * Un secteur que quelqu'un a rempli, tel qu'il est gardé. Les autres n'ont pas d'enregistrement.
 *
 * @param size         l'arête des secteurs de ce monde, en mètres
 * @param filledBy     les remplisseurs qui y sont passés
 * @param lastActivity quand il s'est endormi, en secondes de l'univers ; l'infini tant qu'il est éveillé
 * @param touched      vrai si autre chose qu'un remplisseur a changé son contenu : il n'est alors jamais repris
 */
public record SectorRecord(SectorKey key, int size, Set<Id> filledBy, double lastActivity, boolean touched) {
    public SectorRecord {
        Objects.requireNonNull(key, "key");
        filledBy = Set.copyOf(filledBy);
        if (size <= 0) {
            throw new IllegalArgumentException("a sector needs a positive size, not " + size);
        }
        if (Double.isNaN(lastActivity)) {
            throw new IllegalArgumentException("the last activity of a sector cannot be NaN");
        }
    }

    public boolean awake() {
        return lastActivity == Double.POSITIVE_INFINITY;
    }

    SectorRecord with(Set<Id> fillers) {
        return new SectorRecord(key, size, fillers, lastActivity, touched);
    }

    SectorRecord at(double time) {
        return new SectorRecord(key, size, filledBy, time, touched);
    }

    SectorRecord changed() {
        return new SectorRecord(key, size, filledBy, lastActivity, true);
    }
}
