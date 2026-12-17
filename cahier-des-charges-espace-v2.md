# Cahier des charges — Mod spatial pour Minecraft

Version 2.1 (proposition), 2026-12-17. Ce document se suffit à lui-même.

## 0. À lire d'abord

- Tu construis **un mod à part**, dans un nouveau dossier et un nouveau dépôt.
- Il s'appuie sur **AxionEngine**, un autre de mes projets, par son API. **Tu ne modifies jamais AxionEngine.** Ce qui lui manque, tu l'écris dans un fichier de besoins que je lui rapporte.
- Avant tout code : relis ce document, pose-moi tes questions avec l'outil de question (par petites séries, autant qu'il en faut, avec ta recommandation et ce que la réponse change), signale ce qui est irréaliste, puis fais-moi approuver la conception. Une question que je saute n'est pas un oui.
- Les valeurs chiffrées ci-dessous sont des propositions à mesurer, pas des résultats.

## 1. Vision

Un système qui permet de créer et de faire vivre un univers spatial immense dans Minecraft, sans les limites de hauteur, de largeur et de stockage d'un monde vanilla. Un moddeur l'utilise pour son serveur ou son modpack.

Principes : univers sans limite arbitraire ; une zone vide ne coûte presque rien ; les objets existent et évoluent même sans observateur ; architecture modulaire ; le serveur fait autorité, le client affiche et envoie des commandes ; contenu défini par des données, sans code propre à un astre ou à un vaisseau.

## 2. Décisions prises

| Sujet | Décision |
|---|---|
| Forme | un mod distinct, au-dessus d'AxionEngine |
| Cible | Minecraft Java 1.20.1, Forge 47.x, Java 17 |
| Langage | **Java pur**, cœur compris : pas de moteur natif propre au mod (AxionEngine apporte le sien), pas de programme séparé |
| Serveur éteint | rien ne tourne ; au redémarrage le temps écoulé se rattrape (orbites, voyages) |
| Remplacement de Minecraft | **dans l'espace seulement** : dimension, stockage et dessin propres à l'espace ; l'Overworld et les autres dimensions restent normaux |
| Blocs | stations et bases construites en blocs : oui ; véhicules construits en blocs : non |
| Vaisseaux | modèles 3D (Blender), pilotés par la physique d'AxionEngine |
| Activation | on installe le mod ou non ; le moddeur et l'admin du serveur peuvent aussi le configurer ou le couper |

Désactivé, il ne doit ni bloquer le chargement du monde ni détruire des données sauvegardées.

## 3. Rapport avec AxionEngine

AxionEngine est un framework 3D, physique et véhicules (Java + Rust, Apache-2.0), dans `M:\srv\projet\AXIONENGINE` (`C:\srv\projet\AXIONENGINE` sur le mini PC), à lire seulement.

AxionEngine sort d'abord sa version 1.0 (son jalon M13). **Après**, son jalon M14 apportera ce qui fait voler un vaisseau : vol à six degrés de liberté, gravité par zone et apesanteur (joueurs compris), étages qui se séparent, amarrage, grands vaisseaux où l'on marche, passage de l'atmosphère à l'espace, très grandes distances et vitesses. Ce jalon se fait dans AxionEngine, par sa propre session, pas par toi.

Conséquences :
- tu ne refais pas ces fonctions ; vérifie dans son dépôt ce qui existe réellement avant de t'y fier ;
- ce qui ne dépend pas de lui (univers, secteurs, stockage, orbites, événements) peut se concevoir et se construire sans l'attendre ;
- AxionEngine ne dépendra pas de ton mod : c'est toi qui dépends de lui, et ce que tu lui demandes doit rester générique ;
- besoins probables à préciser : position astronomique vers position locale ; gravité en un point ; atmosphère (densité, pression, vent) ; zones ; transfert d'un vaisseau, de ses passagers et de sa vitesse entre dimensions ou secteurs, sans perte ni doublon ; reprise de l'état après un voyage simulé ; géométrie de collision des objets du monde ; événements qui frappent un véhicule ; budget et fils d'exécution.

## 4. Architecture

1. **Cœur spatial** : coordonnées, astres, orbites, secteurs, constructions, événements, horloge, persistance. Module Java qui n'importe ni Minecraft ni Forge et se teste sans eux.
2. **Adaptateur Forge (serveur)** : joueurs, inventaires, interactions, pont avec AxionEngine. Il ne duplique pas la logique du cœur et ne bloque pas le thread principal.
3. **Client** : dessin de l'espace, interfaces de navigation, effets, recentrage. Jamais autorité.

Modules envisagés du cœur : coordinates, sectors, storage, bodies, orbits, constructions, asteroids, events, simulation, world_generation, persistence, diagnostics.

## 5. Coordonnées

- Système propre, indépendant des XYZ de Minecraft ; identifiants uniques indépendants de la position.
- Proposition : entiers signés 64 bits pour les positions de référence, flottants 64 bits pour la physique, coordonnées locales relatives pour le dessin.
- Recentrage local (floating origin) : le joueur reste près de l'origine locale.
- Au moins plusieurs millions d'unités sur chaque axe, extensible sans changer le stockage.

## 6. Secteurs et stockage

- Secteurs 3D logiques, de taille configurable (essai : 256³ ; cellules de construction 16³).
- Stockage creux : jamais utilisé ou vide, aucun fichier. Index spatial, fichiers de région groupant plusieurs secteurs, journal, instantanés, sauvegardes, compactage.
- Un secteur n'est supprimé qu'après vérification : objets, références, événements prévus, constructions, état de simulation ; jamais immédiatement.
- États : inexistant, connu non généré, généré, chargé, actif, inactif, à compacter, supprimable. Priorité de chargement : joueurs, interactions, événements, physique, simulation simplifiée. Décharger ne supprime jamais.
- Le passage d'un objet d'un secteur à un autre est atomique ou récupérable après arrêt brutal.

## 7. Constructions

Stations, plateformes, chantiers, bases orbitales, habitats, en blocs, stockés au format du mod (identifiant, position, orientation, dimensions, blocs, propriétaire) : blocs simples, orientés, états, inventaires, blocs fonctionnels. Elles ne deviennent pas des vaisseaux.

## 8. Astres

- Planètes et lunes indépendantes : nom, position, rayon (variable), masse, gravité, atmosphère, rotation, période, température, composition, ressources, biomes, génération, sauvegarde. Étoiles, ceintures, stations, systèmes stellaires chargés par morceaux.
- Surface chargée à la demande : distinguer terrain générable, généré, modifié, chargé, déchargeable. Génération déterministe par graine quand c'est possible ; les modifications des joueurs priment. Reliefs, biomes, ressources, cavernes, océans.
- La hauteur d'une dimension Minecraft ne représente jamais l'altitude astronomique.

## 9. Orbites et temps

- Orbites analytiques ou semi-analytiques (corps parent, distance, excentricité, inclinaison, orientation, période, position, vitesse) : la position se calcule pour toute date. Interactions plus fines seulement si nécessaire.
- Horloge universelle propre : jour et nuit, rotations, révolutions, événements, météo, accélérations contrôlées.

## 10. Voyages et simulation

- Trois niveaux : détaillé (joueurs, interactions), simplifié (loin), analytique (astres). Changer de niveau ne téléporte rien et ne perd rien.
- Voyages longs : distance, trajectoire, durée, changements de cap, événements ; ils continuent sans joueur.
- Un joueur est rattaché à un lieu (planète, vaisseau, station, chantier, espace libre) ; sa position astronomique persiste hors ligne. Les vaisseaux sans équipage persistent.
- Vaisseau : nom, propriétaire, position, orientation, vitesse, masse, état, composants, équipage, inventaire, propulsion.

## 11. Gravité et collisions

Attraction vers le centre d'un astre, variation avec l'altitude, transitions entre influences, gravité artificielle. Collisions entre vaisseaux, stations, astéroïdes, planètes, constructions, objets mobiles, avec des formes simplifiées. Autorité serveur.

## 12. Astéroïdes, zones, événements

- Champs d'astéroïdes (position, forme, volume, densité, ressources, mouvement), générés à la demande ; un astéroïde modifié, miné ou déplacé devient persistant.
- Météorites : apparition, trajet, entrée atmosphérique, impact, cratère, ressources.
- Zones logiques : nébuleuses, débris, radiations fictives, anomalies, turbulences, forte gravité, dangers, ressources rares.
- Gestionnaire d'événements : identifiant, type, date, zone, conditions, paramètres, état, conséquences, historique. Calculés sans joueur, conservés après redémarrage (comète, tempête solaire, collision, anomalie, attaque, panne, épave, scénario).

## 13. Synchronisation et sécurité

Messages binaires versionnés entre serveur et clients, avec numéros de séquence : différentiel, fréquences adaptées, groupement, compression, priorités, interpolation. Le client ne peut imposer ni position, ni objet, ni construction, ni événement.

## 14. Dessin (dans l'espace)

Vide, étoiles, planètes, atmosphères, vaisseaux, stations, astéroïdes, constructions, débris, avec niveaux de détail selon la distance ; rien de complexe chargé s'il est invisible. Cohabitation avec les shaders et mods d'optimisation à vérifier. Les contraintes du moteur graphique de Minecraft restent.

## 15. Remplacé dans l'espace

Coordonnées, stockage, secteurs, orbites, physique spatiale, voyages, génération et persistance des objets, événements, dessin de l'espace ; caméra et contrôles adaptés. Conservés : inventaires, interfaces, audio, réseau et authentification de Minecraft.

## 16. Performances

Plusieurs cœurs pour orbites, trajectoires, génération, événements, sauvegarde, objets lointains ; fréquences distinctes par tâche ; mesures intégrées (temps par système, mémoire, disque, réseau, secteurs et objets actifs). Aucune optimisation tenue pour acquise sans mesure. À évaluer, non décidés : pools de threads de Java, ECS, SQLite (sa bibliothèque Java embarque du code natif), compression Deflate ou Zstandard.

## 17. Sauvegarde

Automatique, incrémentale et complète, sans bloquer ; journal ; restauration et contrôle d'intégrité ; opérations critiques atomiques ou récupérables.

## 18. Tests

Coordonnées extrêmes et recentrage ; création, suppression, compactage, reprise après crash, milliers de secteurs ; orbites, gravité, simulation hors ligne, événements ; connexion, reconnexion, redémarrage, interactions avec les blocs ; charge à plusieurs joueurs. Les objectifs chiffrés viennent après les prototypes.

## 19. Questions encore ouvertes (à me poser)

1. Surfaces des planètes : une dimension en blocs par planète, des planètes voxel rondes, ou pas d'atterrissage au début ?
2. Vol : libre en temps réel, voyages simulés ou sauts pour les longues distances ?
3. Gravité et physique : modèle simplifié ou calcul orbital poussé ?
4. Temps : accélération possible dans certains cas ?
5. Échelle de l'univers : compressée pour le jeu ou réaliste ?
6. Qui définit l'univers : fichiers du moddeur, génération procédurale, ou les deux ?
7. Format de stockage.
8. Objets temporaires : règles de nettoyage ?
9. Ce qui est développé avant que le jalon M14 d'AxionEngine existe.
10. Nom du mod, licence, dépôt public ou privé.
