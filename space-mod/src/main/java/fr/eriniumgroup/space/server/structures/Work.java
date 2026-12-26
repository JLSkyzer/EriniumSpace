package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.api.structures.StructureJob;

/** Un travail que le service fait avancer à chaque tick : capture, pose, déplacement, retour arrière au démarrage. */
interface Work {
    /** Une part du travail, dans le tick du serveur. */
    void step();

    /** {@return vrai quand le travail est fini, de quelque façon que ce soit} */
    boolean ended();

    /** {@return le travail tel que l'API le montre} */
    StructureJob<?> job();
}
