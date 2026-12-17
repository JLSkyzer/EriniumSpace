# Erinium Space 0.2 — API, réglages, planètes finies, pilotage

2026-12-17. Complète `2026-12-17-erinium-space-design.md` ; en cas de désaccord, ce document l'emporte.
**[Killian]** = décidé par lui ; **[mon choix]** = à corriger s'il ne convient pas. Valeurs chiffrées non mesurées.

## 1. Intention

Un moddeur ou un administrateur peut **lire, réagir, agir et remplacer** depuis Java, et tout régler sans code.
Les planètes ont une taille au sol ; on tourne autour, on vise un point sur le globe et on s'y pose. **[Killian]**

Contre-objectifs : une API qui expose les classes internes ; une planète finie imposée par surprise à un monde
existant ; refaire les véhicules physiques d'AxionEngine.

## 2. Approches

| Sujet | Retenu | Écartés |
|---|---|---|
| Bord du monde | **Tour du monde raccordé** **[Killian]** | tour brut (rupture nette) ; mur |
| Vol | **Poste de pilotage**, la cabine immobile, l'univers bouge **[Killian]** | sortie en apesanteur (plus tard) ; attendre AxionEngine M14 |
| Monde existant | **Taille finie sur les mondes neufs seulement**, activable par l'admin **[Killian]** | partout |
| API | **module `space-api` séparé** **[mon choix]** : la frontière est vérifiée par la compilation | un paquet `api` dans le mod (frontière facile à franchir) |

## 3. API

Module `space-api` (dépend de `space-core` et de Minecraft/Forge, jamais de `space-mod`), publié en jar. Le mod
l'implémente. Numéro de version d'API ; rien n'est retiré sans avoir d'abord été déprécié.

- **Lire** : astres, hiérarchie, positions à toute date, horloge, taille et correspondance `x,z` ↔ latitude/longitude,
  navettes, stations, lieux visités, événements actifs, zones en un point.
- **Réagir** (événements Forge ; annulables quand c'est avant l'action) : embarquement, départ (durée modifiable),
  arrivée, atterrissage (point modifiable), décollage, création et suppression de station, événement spatial,
  matérialisation d'un lieu, contrôle de protection, passage du bord du monde.
- **Agir** : envoyer une navette, poser un joueur en `x,z`, créer une station, déclencher ou annuler un événement,
  régler l'horloge, enregistrer types d'événements, types de zones, destinations, règles de départ (carburant,
  autorisation). Astres ajoutés en code au démarrage ; à chaud seulement les non posables (Minecraft fige ses
  dimensions au chargement).
- **Remplacer** (côté client) : ciel d'un astre, effet de transition, affichage de pilotage, couches de la carte.
  Côté serveur : générateur de cabine, règles de propulsion.

**Preuve** : un petit mod d'exemple dans le dépôt, compilé contre `space-api` seul, qui utilise les quatre usages ;
ses GameTests passent avec le mod.

## 4. Réglages

- `serverconfig/eriniumspace-server.toml` (par monde, synchronisé au client) : activation, planètes finies et mode de
  bord, limites de stations et de parcelles, vitesses de vol et de croisière, carburant exigé ou non, transition
  (active, durée), protections, atterrissage libre ou limité, stockage et sauvegardes, résolution du globe.
- Data pack, astre par astre : taille au sol, bord, atterrissage (libre, points imposés, zones interdites), orbite,
  aspect, ciel, atmosphère. Aussi : événements (actif, fréquence, durée, butin), champs, zones, cabine (structure NBT
  remplaçable).
- Plus aucune valeur de jeu figée dans le code ; un essai compare la liste des réglages à leur documentation.

## 5. Planètes finies

- Tour `C` par astre, par défaut `2π × rayon` (Terra ≈ 63 000, Luna ≈ 12 500), réglable ; `x` = longitude sur
  `[-C/2, C/2[`, `z` = latitude sur `[-C/4, C/4]`. **[mon choix]**
- **Raccord** : près d'un bord, la génération mélange la valeur locale et celle de l'autre côté, pour valoir la même
  chose des deux côtés ; au-delà du bord elle répète l'autre côté, de sorte que ce qu'on voit devant soi est ce qu'on
  trouvera. Se fait sur le `NoiseRouter` de la dimension, donc compatible en principe avec les mods de génération
  fondés sur lui. **À prototyper en premier ; non vérifié.** Repli si c'est impossible : tour brut, et je le dis.
- Est/ouest : on réapparaît à l'autre bord, même vitesse, chunks préchargés. Nord/sud : on passe le pôle (longitude
  + 180°, demi-tour). Joueurs et leurs montures seulement. **[mon choix]**
- Limites connues : structures et arbres peuvent différer au bord ; les constructions d'un côté ne se voient pas de
  l'autre ; seuls les chunks neufs sont raccordés.
- Monde existant : désactivé tant que l'admin ne l'active pas. **[Killian]**

## 6. Globe

Le serveur échantillonne les biomes du monde sur une grille (défaut 512 × 256), sans générer de chunks, la met en
cache et l'envoie au client, qui en habille la sphère : **la géographie vue de l'espace est celle du sol**. Les
constructions des joueurs n'y figurent pas. **[mon choix]** Coût à mesurer.

## 7. Pilotage

- Poste dans la cabine : poussée, tangage, lacet, roulis, frein. Le serveur simule (cœur), le client interpole et
  dessine l'univers tourné autour de la cabine immobile. Assistance : vitesse relative à l'astre dominant, pas de
  mécanique orbitale à gérer. **[mon choix]**
- Le pilote est un seul joueur ; l'équipage voit la même chose. Le pilotage automatique actuel reste pour les longues
  distances.
- Près d'un astre, un réticule montre le point visé et ses coordonnées ; « atterrir » joue la transition et pose la
  navette là. Elle y dépose un pas de tir qu'elle reprend en partant, sans détruire de blocs. **[mon choix]**

## 8. Aussi corrigé

Au sol de Luna : étoiles visibles (pas d'atmosphère) et Terra au-dessus de l'horizon du point d'atterrissage.

## 9. Ordre

1. API et réglages (le reste s'appuie dessus).
2. Prototype du raccord, puis tailles, passage des bords, globe.
3. Pilotage et atterrissage en un point.
4. Mod d'exemple, documentation, vidéo, jar.

Hors de ce lot : sortie en apesanteur, vaisseaux physiques, voir le relief approcher pendant la descente.

## 10. Vérification

JUnit (correspondance globe ↔ monde, continuité au bord, pilotage), GameTests (passage des bords, atterrissage en
un point, événements annulés par le mod d'exemple), films, mesures du temps de génération avec et sans raccord.
