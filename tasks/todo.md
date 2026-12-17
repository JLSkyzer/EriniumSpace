# Erinium Space — suivi

Conception : `docs/superpowers/specs/2026-12-17-erinium-space-design.md` (approuvée par Killian le 17/12).
Exécution en autonomie, lot par lot.

| Lot | Contenu | État | Vidéo |
|---|---|---|---|
| 1 | Cœur : coordonnées, horloge, astres, orbites, définitions | fait | — |
| 2 | Cœur : secteurs, stockage, journal, reprise, sauvegardes | fait | — |
| 3 | Mod : configuration marche/arrêt, persistance, commandes, réseau | fait (3 GameTests) | — |
| 4 | Dimension spatiale et ciel | codé, à filmer | oui |
| 5 | Stations : parcelles, protection, miroir, vue de loin | codé, GameTests à passer | oui |
| 6 | Navette, carte, voyages, pas de tir, astres posables | à faire | oui |
| 7 | Astéroïdes, zones, événements, objets temporaires | à faire | oui |
| 8 | Mesures, charge, documentation, besoins AxionEngine, jar | à faire | — |

## Constaté

- Le serveur GameTest de 1.20.1 charge les dimensions de datapack (`eriniumspace:space`), constaté le 17/12.

## Reste à vérifier

- Une dimension de datapack ajoutée à un monde existant est-elle prise en compte ?
- Redémarrage et mod désactivé, sur un vrai serveur dédié (banc en deux phases).

## Reporté au lot 6

- `/space station create` et `go` sont réservés aux opérateurs tant que la navette n'existe pas.
