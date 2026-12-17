# Erinium Space — suivi

Conception : `docs/superpowers/specs/2026-12-17-erinium-space-design.md` (approuvée par Killian le 17/12).
Exécution en autonomie, lot par lot.

| Lot | Contenu | État | Vidéo |
|---|---|---|---|
| 1 | Cœur : coordonnées, horloge, astres, orbites, définitions | fait | — |
| 2 | Cœur : secteurs, stockage, journal, reprise, sauvegardes | fait | — |
| 3 | Mod : configuration marche/arrêt, persistance, commandes, réseau | fait (3 GameTests) | — |
| 4 | Dimension spatiale et ciel | codé, à filmer | oui |
| 5 | Stations : parcelles, protection, miroir, vue de loin | fait (GameTests), à filmer | oui |
| 6 | Navette, carte, voyages, pas de tir, astres posables | fait (7 GameTests au total), à filmer | oui |
| 7 | Astéroïdes, zones, événements, objets temporaires | fait (8 GameTests au total), à filmer | oui |
| 8 | Mesures, charge, documentation, besoins AxionEngine, jar | à faire | — |

## Plan « API et réglages » (`docs/superpowers/plans/2026-12-17-api-et-reglages.md`)

| Tâche | Contenu | État |
|---|---|---|
| 1 | Modules, AxionEngine et Rank en dépendances, code provisoire `@Temporary` | fait |
| 2 | Forme de l'API 0.2 | fait, relue et corrigée le 17/12 (conception §13) |
| 3 | Univers ouvert : systèmes, poses, mouvements enregistrables, nouveau format des astres | fait |
| 4 | Stockage en mémoire, écriture différée, lots atomiques, tables versionnées | fait |
| 5 | Enregistrement, services (astres, heure, poses, stockage), réglages serveur, moteur dormant | fait |
| 6 | Véhicules multiples, équipage, poses, trajets ouverts | fait |
| 7 | Propriété par groupes, permissions Rank facultatives | fait (essais avec et sans Rank) |
| 8 | Objets libres | fait |
| 9 | Régions : stations et lieux ouverts, parcelles, protection, rappel | fait |
| 10 | Événements ouverts, plus de zones intégrées | fait |
| 11 | Synchronisation filtrée par joueur, côté client de l'API ; liquides et feu arrêtés aux régions | fait (essais serveur seulement) |
| 12 et suivantes | Déménagement du contenu dans l'exemple, suite du plan | à faire |

`gradlew listTemporary` liste le code provisoire ; `gradlew release` échoue tant qu'il en reste.

## Constaté

- Le serveur GameTest de 1.20.1 charge les dimensions de datapack (`eriniumspace:space`), constaté le 17/12.

## Reste à vérifier

- Une dimension de datapack ajoutée à un monde existant est-elle prise en compte ?
- Redémarrage et mod désactivé, sur un vrai serveur dédié (banc en deux phases).
- Sur un vrai serveur : démarrage refusé quand `storage.backend` nomme un support absent, support d'un mod réellement
  ouvert et fermé, moteur endormi sans dossier dans le monde (possible après la tâche 12 seulement).
- Côté client : rien de la tâche 11 n'a été essayé avec un vrai client (réception de la vue, `UniverseChangedEvent`,
  poses interpolées, voile d'atmosphère déclaré par `RegisterSpaceClientEvent`, demandes de carte).

- Régions (tâche 9) : protection jamais essayée avec un vrai client ; les créatures n'ont pas d'essai en jeu
  propre ; effacement d'une grande région (plusieurs cases) jamais mesuré.
- Mixins (liquides, feu) : essayés en jeu depuis les sources seulement, pas avec le jar construit sur un serveur.
- Synchronisation : coût par tic jamais mesuré (tout est réécrit et comparé par joueur à chaque envoi).
- Permissions Rank : l'arbre des commandes d'un joueur connecté après un changement de rang (non essayé).

## Décidé en cours de route

- `/space station create` et `go` restent des commandes d'opérateur : un joueur fonde sa station avec un noyau de
  station à bord de sa navette et s'y rend par la navette.
- La cabine a un plancher vitré au centre : sans lui, un astre situé sous la navette ne se voit pas.
- Messages destinés aux joueurs traduits (en_us, fr_fr) ; les commandes d'administration restent en anglais.
- Seuls les joueurs debout sur le pas de tir partent avec le propriétaire (la spec le disait ; un rayon de 3 blocs
  embarquait des passants). Un passager que le sas ne peut poser nulle part rentre chez lui.
- `/space station restore` ne rend des blocs à données que leur nom, sauf panneaux, bannières et têtes.
- Le pas de tir résiste aux explosions et aux pistons.
