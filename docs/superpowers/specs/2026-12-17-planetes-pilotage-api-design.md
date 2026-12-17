# Erinium Space 0.2 — le moteur : API, réglages, planètes finies, pilotage

2026-12-17. Complète `2026-12-17-erinium-space-design.md` ; en cas de désaccord, ce document l'emporte.
**[Killian]** = décidé par lui ; **[mon choix]** = à corriger s'il ne convient pas. Valeurs chiffrées non mesurées.

## 1. Intention

Erinium Space est **un moteur et une passerelle**, un outil de développement. D'autres mods l'activent et le font
vivre. **[Killian]**

- **Aucun contenu** : ni bloc, ni objet, ni astre, ni recette, ni texture, ni événement. **[Killian]**
- **Aucune interface** : ni carte, ni affichage de pilotage, ni ciel, ni planète dessinée, ni effet de transition. Le
  moteur donne les données, la logique et les points d'accroche ; chaque mod dessine. **[Killian]**
- Installé seul, il ne change rien au jeu.
- **L'API ne limite pas** ce qu'un développeur peut construire. **[Killian]** Toute règle du moteur a un réglage ou un
  remplacement.

## 2. Découpage

| Partie | Contenu |
|---|---|
| `space-core` | logique pure (orbites, vaisseaux, lieux, événements, stockage) |
| `space-api` | ce que les mods compilent : interfaces, événements Forge, types à enregistrer **[mon choix]** |
| `space-mod` | le moteur : branche le cœur sur Minecraft, applique les réglages, implémente l'API |
| `space-example` | mod séparé : tout le contenu et les visuels déjà faits, plus des recettes et textures. N'utilise que `space-api`. Sert de preuve, de modèle, de banc d'essai et de sujet aux films. **[Killian]** |

Outils d'administration conservés dans le moteur : réglages, horloge, contrôle, sauvegarde, mesures. **[mon choix]**

## 3. API

Numéro de version ; rien n'est retiré sans avoir d'abord été déprécié.

- **Lire** : univers, hiérarchie, positions à toute date, horloge, taille d'une planète et correspondance
  `x,z` ↔ latitude/longitude, vaisseaux, lieux, événements, zones en un point.
- **Réagir** (événements Forge, annulables avant l'action) : embarquement, départ, arrivée, atterrissage, décollage,
  création et suppression d'un lieu, événement spatial, protection, passage d'un bord du monde.
- **Agir** : créer et supprimer astres, systèmes, vaisseaux, lieux ; envoyer, piloter, poser ; déclencher un
  événement ; régler l'horloge.
- **Enregistrer et remplacer** : lois de mouvement (Kepler n'est que celle fournie), modèles de vol et de propulsion,
  règles de départ, types d'événements, de zones et d'objets avec leurs données sauvegardées, destinations,
  générateurs de lieux (forme et taille libres).
- **Côté client** : l'état synchronisé, les calculs de position apparente, l'entrée de pilotage et les moments d'un
  changement de monde (avant, pendant, terrain prêt), pour que le mod dessine ce qu'il veut.

Aucun plafond en dur : nombre de systèmes, d'astres, de vaisseaux par joueur ou faction, de stations, taille des
parcelles. Les valeurs de départ se règlent.

**Astres posables créés en cours de partie** : visé, pour ne pas borner les univers générés. Forge ne l'offre pas
tel quel ; la méthode est **à vérifier**. Sinon les astres posables se déclarent au chargement, et je le dirai.

## 4. Réglages

- `serverconfig/eriniumspace-server.toml` (par monde, synchronisé) : activation, planètes finies et mode de bord,
  limites, vitesses, protections, atterrissage, stockage et sauvegardes, résolution de la carte du globe.
- Data pack ou API, astre par astre : taille au sol, bord, règles d'atterrissage, mouvement, atmosphère. Événements,
  champs et zones de même.
- Aucune valeur de jeu figée dans le code ; un essai compare la liste des réglages à leur documentation.

## 5. Planètes finies

- Tour `C` par astre, par défaut `2π × rayon`, réglable ; `x` = longitude sur `[-C/2, C/2[`, `z` = latitude sur
  `[-C/4, C/4]`. **[mon choix]**
- **Tour du monde raccordé** **[Killian]** : près d'un bord, la génération mélange la valeur locale et celle de
  l'autre côté ; au-delà elle répète l'autre côté. Se fait sur le `NoiseRouter`, donc compatible en principe avec les
  mods de génération fondés sur lui. **À prototyper en premier ; non vérifié.** Repli : tour brut, et je le dis.
- Est/ouest : on réapparaît à l'autre bord, même vitesse, chunks préchargés. Nord/sud : on passe le pôle
  (longitude + 180°, demi-tour). **[mon choix]**
- Limites connues : structures et arbres peuvent différer au bord ; les constructions d'un côté ne se voient pas de
  l'autre ; seuls les chunks neufs sont raccordés.
- Mondes neufs seulement ; sur un monde existant, l'admin l'active. **[Killian]**

## 6. Carte du globe

Le moteur échantillonne les biomes du monde sur une grille, sans générer de chunks, la met en cache et l'offre par
l'API, côté serveur et client. Le mod en habille la sphère qu'il dessine. Coût à mesurer.

## 7. Pilotage

- Le moteur reçoit les commandes (poussée, tangage, lacet, roulis, frein), simule côté serveur, synchronise et
  interpole. Le mod fournit le poste, les touches et l'affichage. La cabine reste immobile et l'univers bouge autour.
  **[Killian]**
- Modèle de vol fourni : vitesse relative à l'astre dominant, sans mécanique orbitale à gérer ; remplaçable.
  **[mon choix]**
- Atterrir : le moteur donne le point visé et ses coordonnées, puis pose le vaisseau là ; ce qui marque le lieu est
  au mod.
- AxionEngine (M14) donnera plus tard un corps au vaisseau : c'est une implémentation de plus derrière l'API.

## 8. Ordre

1. Découpage moteur / exemple, API, réglages.
2. Prototype du raccord, puis tailles, passage des bords, carte du globe.
3. Pilotage et atterrissage en un point.
4. Documentation pour les développeurs, vidéo (avec l'exemple), jars.

Hors de ce lot : sortie en apesanteur, vaisseaux physiques, voir le relief approcher pendant la descente.

## 9. Vérification

JUnit (correspondance globe ↔ monde, continuité au bord, pilotage) ; le moteur seul ne change rien (essai) ; le mod
d'exemple compile contre `space-api` seul et ses GameTests passent ; films ; mesures de génération avec et sans
raccord.
