package fr.eriniumgroup.space.core.storage;

import java.io.IOException;

/** Point d'observation des étapes d'écriture ; les tests y simulent une coupure. */
@FunctionalInterface
public interface CommitHook {
    void at(String step) throws IOException;
}
