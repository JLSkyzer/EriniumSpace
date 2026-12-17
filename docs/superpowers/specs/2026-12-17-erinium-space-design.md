# Erinium Space — conception

2026-12-17. Découle de `cahier-des-charges-espace-v2.md` (à la racine) et des réponses de Killian du 17/12.
Ce qui est marqué **[mon choix]** n'a pas été décidé par Killian : à corriger s'il ne convient pas.
Toutes les valeurs chiffrées sont des défauts configurables, non mesurés.

## 1. Intention

Un mod Forge qui donne à un moddeur un univers spatial immense, défini par des données, sans les limites d'un monde
vanilla. Première version : **un univers qu'on voit et où l'on vit**, sans vaisseau pilotable.

Principes (cahier §1) : zone vide presque gratuite ; les objets existent et évoluent sans observateur ; architecture
modulaire ; le serveur fait autorité ; aucun code propre à un astre ou à un vaisseau.

### Ce que la version 0.1 permet à un joueur

1. Partir de l'Overworld par un **bloc pas de tir** : il se retrouve dans la cabine de sa navette, en orbite.
2. Voir par les hublots le ciel spatial : étoiles, planètes et lunes à leur vraie position, qui bougent.
3. Ouvrir la **carte de navigation**, choisir une destination, voyager (quelques minutes, le voyage continue hors ligne).
4. Arriver à une **station** en blocs, y construire avec n'importe quel bloc (coffres, fours, blocs d'autres mods).
5. **Atterrir** sur un astre posable (dimension en blocs propre) et revenir.
6. Visiter un **champ d'astéroïdes**, miner un astéroïde qui reste ensuite modifié.

### Objectifs

- Cœur spatial en Java pur, testable sans Minecraft.
- Persistance sûre : un arrêt brutal ne corrompt ni ne duplique rien.
- Tout le contenu (astres, champs, événements, réglages) défini par des fichiers.
- Mod coupable par configuration sans bloquer le chargement ni détruire de données.

### Hors de la version 0.1

Vaisseaux pilotables, vol libre, apesanteur, gravité par zone ou par dimension, amarrage, collisions entre objets
mobiles, transition continue atmosphère → espace (tout cela attend le jalon M14 d'AxionEngine) ; planètes rondes ;
stations tournantes ; météorites à trajectoire et cratère visibles ; biomes et cavernes élaborés sur les astres
(la dimension d'exemple utilise un générateur par bruit simple) ; sauts instantanés.

### Contre-objectifs

Dupliquer ce qu'AxionEngine fournira ; modifier AxionEngine ; tout ce qui remplace le monde normal hors de l'espace ;
perdre des constructions de joueurs.

## 2. Contraintes

- Minecraft 1.20.1, Forge 47.x, Java 17, **Java pur** (ni natif, ni programme séparé).
- Paquet `fr.eriniumgroup.space`, `mod_id` `eriniumspace`, commandes `/space` **[mon choix : paquet et commande]**.
- Dépôt GitHub public, Apache-2.0.
- Builds, tests et essais de jeu sur le mini PC, par `lancer-minecraft.ps1 -Machine minipc` et ses verrous ;
  commit et push depuis le PC fixe.
- Dépôt AxionEngine en lecture seule.

## 3. Approches envisagées

### Stations en blocs

| Approche | Pour | Contre |
|---|---|---|
| **Vrais blocs dans une parcelle réservée (retenue)** | tous les blocs et mods marchent ; coût raisonnable | la station ne tourne pas visuellement ; machines arrêtées quand le chunk n'est pas chargé |
| Moteur de blocs maison | stations tournantes, stockage pur | très gros travail ; blocs d'autres mods inopérants |
| Décor vu de loin, construction plus tard | rapide | rien à faire dans l'espace |

### Surfaces

Une dimension Minecraft par astre posable (retenue) ; pas d'atterrissage ; planètes voxel rondes (jugé irréaliste).

### Stockage

Fichiers de région maison (retenu) contre SQLite (bibliothèque à code natif, contraire à « Java pur »).

## 4. Architecture

Projet Gradle à deux modules :

- **`space-core`** : Java 17 sans aucune dépendance Minecraft ni Forge (vérifié par le build). Coordonnées, horloge,
  astres, orbites, secteurs, stockage, journal, vaisseaux et voyages, stations (données), champs d'astéroïdes,
  événements, objets temporaires, diagnostics. Paquets nommés comme les modules du cahier §4.
- **`space-mod`** : le mod Forge. Côté serveur : adaptateur (joueurs, commandes, blocs, dimensions, réseau).
  Côté client : dessin du ciel, carte, interfaces. Il n'y a pas de logique métier hors du cœur.

Le cœur est aussi embarqué côté client : le client reçoit les définitions et l'heure, et **calcule lui-même les
orbites** pour interpoler. Il n'envoie que des demandes ; le serveur valide tout.

### Threads

La simulation du cœur vit sur le thread serveur pour les changements d'état (peu coûteux) ; lecture, écriture,
compression et compactage sur un thread d'entrées-sorties dédié, à partir de copies immuables. **[mon choix]**
On ne parallélise davantage qu'après mesure.

## 5. Modèle spatial

- **Positions** : `long` par axe, 1 unité = 1 bloc (1 m), soit largement plus que « plusieurs millions ».
  Physique et orbites en `double` relatifs au corps parent. Dessin en `float` relatifs à l'observateur.
- **Identifiants** : UUID pour les objets créés en jeu, identifiant `namespace:nom` pour le contenu déclaré.
- **Horloge** : temps universel en secondes de jeu (`double`), avance avec le serveur ; vitesse modifiable par un
  admin (`/space time rate`). Au redémarrage, on ajoute la durée réelle d'arrêt × la vitesse enregistrée (0 si
  l'horloge système a reculé) ; en solo, la pause n'avance pas le temps.
- **Orbites** : éléments képlériens (parent, demi-grand axe, excentricité, inclinaison, nœud, argument du périastre,
  anomalie à l'époque) et **période donnée explicitement** (échelle compressée : on ne la déduit pas de la masse).
  Position calculable à toute date. Sphère d'influence par astre.
- **Échelle** : compressée. Univers d'exemple : un soleil, une planète-mère (l'Overworld), une lune posable, une
  planète lointaine posable, une ceinture ; rayons de 2 à 40 km, distances de 50 à 5 000 km, périodes de 20 min à
  quelques heures. **[mon choix des valeurs]**

## 6. Contenu défini par des données

Fichiers JSON de datapack sous `data/<ns>/eriniumspace/` : `bodies/`, `fields/`, `events/`, plus un
`universe.json` (graine, taille de secteur, génération procédurale). Versionnés (`format`), validés au chargement avec
un message qui nomme le fichier et le champ ; un fichier invalide est ignoré, pas fatal. `/reload` reprend les
définitions.

**Astre posable** : sa définition nomme une dimension (`data/<ns>/dimension/…`, format vanilla). Comme Minecraft
déclare ses dimensions au chargement, **les astres procéduraux ne sont pas posables** : la graine ne complète que des
champs d'astéroïdes et des systèmes lointains visibles. Les fichiers priment toujours sur la graine.

## 7. Secteurs, stockage, sauvegarde

- **Deux rangements.** Tout ce qui bouge (navettes, stations en orbite, voyages, comètes) est stocké **par
  identifiant**, avec son corps parent et son orbite ou son trajet : sa position se calcule, rien n'est réécrit quand
  il avance. Les **secteurs** ne servent qu'à ce qui est immobile dans le repère d'un corps (astéroïdes modifiés,
  épaves, zones, objets abandonnés) ; leur clé est (corps parent, x, y, z). **[mon choix]**
- Secteurs cubiques de 256 unités (configurable à la création du monde ; la valeur est inscrite dans le monde, un
  désaccord est refusé avec un message, jamais migré en silence).
- Creux : un secteur sans rien n'a ni entrée ni fichier. Index en mémoire reconstruit depuis les en-têtes de région.
- Fichiers de région de 8×8×8 secteurs dans `<monde>/eriniumspace/` : en-tête versionné, table, enregistrements
  compressés (Deflate du JDK) avec CRC32.
- Toute écriture passe par un **journal** ; une opération sur plusieurs secteurs (passage d'un objet) est une seule
  transaction. Les fichiers de région sont remplacés par écriture dans un temporaire puis renommage. Au démarrage,
  le journal est rejoué (opération idempotente).
- Instantanés : copie datée du dossier à intervalle configurable, les N derniers conservés ; `/space backup` et
  `/space check` (intégrité). Un fichier corrompu est mis de côté, jamais écrasé, et signalé.
- La garantie « ni corruption ni doublon » porte sur les **données du mod**. Les sauvegardes de Minecraft (chunks,
  fiches de joueurs) ne sont pas atomiques avec ce journal : à la connexion, le lieu enregistré par le mod (navette,
  équipage) fait foi et la position du joueur est réalignée. **[mon choix]**
- États de secteur du cahier §6 ; suppression seulement après vérification des objets, références, événements prévus,
  constructions et simulation, et après un délai.
- Compactage : les régions sont réécrites sans trous à chaque remplacement ; les régions vides sont supprimées après
  le délai. **[mon choix : plus simple qu'un compactage séparé]**

## 8. Stations

- Dimension `eriniumspace:space`, vide, sans apparition de créatures. Chaque station reçoit une **parcelle** espacée
  de 4 096 blocs, limitée à 512×256×512. La limite est **logique** (aucun bloc de barrière) : on ne pose rien au-delà,
  un joueur qui en sort ou tombe sous la station est ramené au quai.
- Le joueur ressent la gravité normale. **[mon choix : remplace l'apesanteur, qui attend M14]** Les lits
  fonctionnent (pas d'explosion) ; à la mort, la réapparition suit les règles vanilla.
- Une station est créée **depuis la navette arrêtée** (pas en voyage) : elle prend une orbite autour du corps courant,
  à l'endroit de la navette. Elle naît avec un petit **quai protégé** muni d'un pas de tir. Privée par défaut
  (propriétaire et invités), elle peut être rendue publique ; seuls ceux-là la voient sur la carte et y vont.
  Les non-membres d'une station publique ne peuvent ni casser, ni poser, ni ouvrir les conteneurs. Trois stations au
  plus par joueur, réglable. **[mon choix]**
- **Les chunks de Minecraft font autorité.** Le mod tient un **miroir** au format du cahier §7 (identifiant,
  position, orientation, dimensions, blocs en palette par cellules 16³, données des blocs-entités, propriétaire)
  capturé à la sauvegarde et au déchargement. Il sert au dessin vu de loin, aux sauvegardes et à
  `/space station restore`, outil d'admin qui remet **la structure et les états, pas le contenu des inventaires**
  (sinon il dupliquerait des objets). **[mon choix]**
- Création par `/space station create <nom>` ou par un objet « noyau de station » utilisé depuis la navette.

## 9. Navette, voyages, astres

La navette n'est **pas un véhicule** : c'est un lieu provisoire en attendant les vaisseaux de M14.

- Cabine fixe, protégée, générée par le mod dans une parcelle : hublots, console de navigation, sas. Un joueur en a
  une ; ceux qui se tiennent avec lui sur le pas de tir au départ voyagent avec lui (ils y sont passagers).
  **[mon choix]**
- La navette **reste où elle est**, jamais de rappel instantané. Sur un pas de tir d'un corps ou d'un quai : si sa
  navette y est en orbite, on embarque ; sinon on l'appelle, elle fait le trajet (durée affichée) et on embarque à son
  arrivée. Un passager laissé sur place appelle ainsi la sienne. **[mon choix]**
- **Personne ne reste coincé** : le mod génère un pas de tir protégé au point d'atterrissage de chaque astre posable
  et sur le quai de chaque station. Retour sur l'Overworld : au pas de tir du dernier départ s'il existe encore,
  sinon au point de réapparition du joueur.
- Côté cœur, c'est un **vaisseau** (nom, propriétaire, position, orientation, vitesse, état, équipage) : M14 n'aura
  qu'à lui donner un corps.
- Voyage : le serveur calcule date d'arrivée et point de rencontre avec la cible mobile (vitesse de croisière
  configurable). Trois niveaux : détaillé (joueur à bord), simplifié (objet suivi), analytique (astres). Le voyage
  continue hors ligne et après redémarrage.
- À l'arrivée, le sas mène à la station, ou la console propose d'atterrir (dimension de l'astre, au point
  d'atterrissage déclaré) ; un pas de tir sur place ramène à la navette en orbite.
- Le pas de tir a une recette simple, désactivable par le moddeur. **[mon choix]**
- Un joueur est rattaché à un lieu (dimension, parcelle) ; à la reconnexion il y est replacé, et sa position
  astronomique est celle du lieu.

## 10. Astéroïdes, zones, événements, objets temporaires

- **Champ** : forme, volume, densité, ressources, mouvement. Astéroïdes générés par graine à la demande, sans
  stockage tant qu'ils sont intacts. La carte liste les astéroïdes les plus proches d'un champ ; on voyage jusqu'à
  celui choisi et on sort par le sas. Le visiter le matérialise en blocs dans une parcelle (avec un petit pas de tir
  d'accostage) ; modifié, il devient persistant.
- **Zones** logiques (volume, type, paramètres) : en 0.1 elles s'affichent sur la carte et avertissent à l'entrée.
- **Événements** : identifiant, type, date, zone, conditions, paramètres, état, conséquences, historique ; calculés
  sans joueur, conservés. Types de la 0.1 : comète visible, tempête solaire (avertissement), épave qui apparaît
  (un lieu visitable comme un astéroïde : petite structure fixe et table de butin).
  Les types sont enregistrables par un autre mod. **[mon choix des trois types]**
- **Objets temporaires** : chaque type a une durée de vie configurable ; ce qu'un joueur a construit, miné ou nommé
  n'expire jamais.

## 11. Réseau

Canal Forge versionné, messages binaires numérotés : définitions à la connexion, puis heure et différences (objets
proches, voyages, événements), fréquences selon la distance, compression des gros messages. Toute demande du client
est revérifiée (droits, distance à la console, état).

## 12. Dessin

Sur un astre posable, le ciel et le jour/nuit restent ceux de Minecraft ; on y ajoute seulement les astres voisins
à leur position. La rotation d'un corps ne sert qu'à son aspect vu de l'espace. **[mon choix]**

Dans la dimension spatiale, ciel remplacé : étoiles, soleil, astres en sphères texturées avec leur taille apparente
(atmosphère en halo), comètes, autres stations (silhouette du miroir, puis point), astéroïdes proches. Les objets
lointains sont projetés sur une sphère proche à l'échelle pour éviter les problèmes de profondeur. La station reste
droite ; c'est le ciel qui exprime les positions. Rien n'est construit pour ce qui est invisible.
La compatibilité shaders (Oculus/Embeddium) est **à vérifier**, non promise en 0.1.
Textures des astres d'exemple : produites par nous, procéduralement.

## 13. AxionEngine

La version 0.1 **ne dépend pas d'AxionEngine à l'exécution** : rien de ce qu'elle fait n'en a besoin, et les fonctions
de vaisseau n'existent pas encore. **[mon choix]** Le cœur expose une interface de vaisseau que l'adaptateur
branchera sur AxionEngine après M14. Les besoins sont écrits dans `docs/BESOINS-AXIONENGINE.md`, génériques.

## 14. Performances

Mesures intégrées (`/space stats` : temps par système, mémoire, disque, réseau, secteurs et objets actifs).
Aucun objectif chiffré avant mesure ; un essai de charge (milliers de secteurs) fait partie des tests.

## 15. Tests et vérification

- JUnit sur le cœur : coordonnées extrêmes, orbites (Kepler contre valeurs connues), rattrapage hors ligne, secteurs,
  reprise après coupure simulée à chaque étape d'écriture, fichiers corrompus, milliers de secteurs, voyages, parcelles.
- GameTests Forge pour les blocs et la protection. **À vérifier en premier** : le serveur GameTest de 1.20.1 charge-t-il
  les dimensions de datapack ?
- Un banc sur serveur dédié, relancé entre deux phases, pour le redémarrage, le mod désactivé et, si besoin, les
  dimensions.
- Essais à fenêtre et vidéos sur le mini PC pour tout lot visible, copiées dans `C:\Users\killi\Videos\Erinium Space\`.
- Les essais multijoueurs à plusieurs vrais clients ne sont pas garantis : ce qui ne sera pas vérifié sera dit.

## 16. Lots

1. Cœur : coordonnées, horloge, astres, orbites, chargement des définitions.
2. Cœur : secteurs, stockage, journal, reprise, sauvegardes.
3. Mod Forge : configuration marche/arrêt, persistance de l'univers, commandes, réseau de base.
4. Ciel spatial et dimension spatiale — première vidéo.
5. Stations : parcelles, protection, miroir, vue de loin.
6. Navette, carte, voyages, pas de tir, astres posables.
7. Champs d'astéroïdes, zones, événements, objets temporaires.
8. Mesures, charge, documentation moddeur, besoins AxionEngine, jar livrable.

## 17. Laissé au constructeur

Formats binaires exacts, noms des classes, disposition de la cabine, aspect des interfaces, textures, découpage fin
des tâches.
