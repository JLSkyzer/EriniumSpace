# Erinium Space 0.2 — le moteur : API, systèmes, planètes finies

2026-12-17, révisé après l'audit (`docs/AUDIT-API-LIMITES.md`). Complète `2026-12-17-erinium-space-design.md` ; en
cas de désaccord, ce document l'emporte. **[Killian]** = décidé par lui ; **[mon choix]** = à corriger s'il ne
convient pas. Valeurs chiffrées non mesurées.

## 1. Intention

Erinium Space est **un moteur et une passerelle**, un outil de développement. D'autres mods l'activent et le font
vivre. **[Killian]**

- **Aucun contenu** : ni bloc, ni objet, ni astre, ni recette, ni texture, ni événement. **[Killian]**
- **Aucune interface** : ni carte, ni affichage de pilotage, ni ciel, ni planète dessinée, ni effet. **[Killian]**
- Installé seul, il ne change rien au jeu (hors ses fichiers de réglages et son canal réseau, que Forge crée).
- **L'API ne limite pas** ce qu'un développeur peut construire. **[Killian]** Toute règle du moteur a un réglage ou un
  remplacement ; les vraies impossibilités de Minecraft sont documentées (audit §2.10).
- **Rien n'est publié avant que tout soit fait**, ici et dans AxionEngine. **[Killian]** Chaque limite de l'audit est
  à traiter, pas à reporter après publication.

## 2. Découpage

| Partie | Contenu |
|---|---|
| `space-core` | logique pure (univers, orbites, véhicules, lieux, objets, environnement, stockage…) |
| `space-api` | ce que les mods compilent ; sans dépendance à AxionEngine dans ses types **[mon choix]** |
| `space-mod` | le moteur : Minecraft, AxionEngine, réglages, implémentation de l'API |
| `space-example` | mod séparé avec tout le contenu et les visuels ; n'utilise que `space-api`. Preuve, modèle, banc d'essai, films. **[Killian]** |

## 3. Dépendances

- **AxionEngine obligatoire**, par son API, jamais modifié. **[Killian]** Ce qui manque va dans
  `docs/BESOINS-AXIONENGINE.md`.
- **Erinium Rank Renewed facultatif** : s'il est là, les droits passent par ses permissions typées (`RankAPI`,
  `PermissionKeys`) ; sinon, réglages et niveau d'opérateur. **[Killian]**
- Ses conventions sont reprises : documentation en français et en anglais sur un site, publication sur
  `maven.eriniumlab.com`, rupture d'API seulement en version majeure.

## 4. Partage avec AxionEngine — sans doublon **[Killian]**

| AxionEngine | Erinium Space |
|---|---|
| corps physiques des véhicules, vol, collisions, dégâts, déformation, réparation ; amarrage, apesanteur et intérieurs mobiles (M14) | position dans l'univers, trajets, changements de monde, passage entre véhicule chargé et objet simulé au loin |
| applique la gravité et l'air à ses véhicules | **calcule** l'environnement et le lui fournit |
| | collisions et dégâts de ce qu'il ne gère pas : astres, stations en blocs, objets non chargés |

**Le vol est confié à AxionEngine** ; le pilotage maison à cabine immobile est abandonné. **[Killian]** La navette
actuelle reste dans le mod d'exemple comme lieu provisoire.

### Code temporaire **[Killian]**

Ce qui attend une fonction qu'AxionEngine n'a pas encore reçoit une solution provisoire, marquée dans le code par notre
annotation `@Temporary(until = "jalon", reason = "…")`. Elle reste derrière la signature publique définitive : la
remplacer ne casse aucun mod. Une tâche Gradle liste ces marques et **interdit de publier** tant qu'il en reste.

## 5. Systèmes du moteur (données et logique, remplaçables)

Tous demandés par Killian :

- **Environnement** : gravité, air et respiration, température, radiations, zones et leurs effets.
- **Collisions et dégâts** hors véhicules d'AxionEngine.
- **PNJ et hors ligne** : véhicules sans joueur, ordres, trafic, planificateur persistant.
- **Économie** : gisements, extraction, cargaison, masse, énergie, carburant.
- **Capteurs et communication** : détection, occlusion, délais, ce que chacun a le droit de savoir.
- **Météo et météorites** : météo spatiale et par planète, scénarios, impacts.
- **Hangars et flottes.**
- **Propriété par groupes remplaçables** : un mod de factions se branche ; sans lui, joueur et équipes vanilla.

Et le socle relevé par l'audit : objets libres dans l'espace, pose et vitesse, équipage, requêtes spatiales,
sauvegarde groupée et mise en cache, visibilité par joueur, zones et événements ouverts.

## 6. API

- **Lire, réagir, agir, enregistrer et remplacer**, côté serveur ; état synchronisé et accroches de dessin côté
  client.
- Événements Forge annulables avant l'action.
- Aucun plafond en dur. Javadoc sur tout type public ; wiki en français et en anglais, vérifié contre le code, avec le
  mod d'exemple comme source d'extraits.
- **Positions à deux étages** : le système dans la galaxie, puis des mètres dans le système. **[Killian]**

## 7. Réglages

`serverconfig/eriniumspace-server.toml` (par monde, synchronisé) pour les règles globales ; data pack ou API, astre par
astre, pour le reste. Aucune valeur de jeu figée dans le code.

## 8. Modifications de Minecraft **[Killian]**

Transformateurs d'accès d'abord ; mixins ciblés seulement sans autre voie, chacun documenté avec sa raison. Pour le
jour, la météo et la graine propres à chaque planète (à prototyper).

## 9. Planètes finies

- Tour `C` par astre, par défaut `2π × rayon`, réglable ; `x` = longitude sur `[-C/2, C/2[`, `z` = latitude sur
  `[-C/4, C/4]`. **[mon choix]**
- **Tour du monde raccordé** **[Killian]**, par le `NoiseRouter` : **à prototyper, non vérifié.** Repli : tour brut.
- Est/ouest : autre bord ; nord/sud : passage du pôle. **[mon choix]**
- Mondes neufs seulement ; sur un monde existant, l'admin l'active. **[Killian]**
- **Carte du globe** : biomes échantillonnés sans générer de chunks, offerts par l'API ; le mod la dessine.

### Entrée et sortie d'atmosphère **[Killian]**

- La transition ne pose jamais au sol : on entre dans la dimension **en altitude**, et on descend soi-même. Le moteur
  prend la position d'arrivée qu'on lui donne, sans la rabattre sur le terrain.
- Deux hauteurs par astre, réglables (data pack et API) : `exitY`, au-dessus de laquelle on repart dans l'espace, et
  `entryY`, l'arrivée, placée sous `exitY` avec une marge pour ne pas repartir aussitôt. Le moteur refuse
  `entryY >= exitY`.
- La pose au sol actuelle n'existe que parce que la navette d'essai ne vole pas ; elle reste dans le mod d'exemple.
- Au-dessus de la hauteur de construction, Minecraft ferme son écran de chargement sans attendre le terrain : le
  passage doit avoir son propre critère « terrain prêt ».

## 10. Plusieurs serveurs

Plus tard : un serveur, un univers, mais le stockage est derrière une interface remplaçable. **[Killian]**

## 11. Ordre **[mon choix]**

1. Découpage, API et socle (ce qui change la forme de l'API d'abord).
2. Systèmes du §5 qui n'attendent pas AxionEngine.
3. Planètes finies et carte du globe.
4. Ce qui attend AxionEngine (M14).
5. Wiki, mod d'exemple complet, publication.

## 12. Vérification

Compatibilité à essayer avec Distant Horizons, pour voir le sol depuis une arrivée en altitude **[Killian]** ; le
moteur ne doit rien faire qui l'empêche. JUnit ; le moteur seul ne change rien (essai) ; le mod d'exemple compile contre `space-api` seul et ses GameTests
passent ; films ; mesures.

## 13. Comportements arrêtés à la relecture de la forme de l'API

17/12, **[mon choix]**. La javadoc de `space-api` fait foi pour le détail.

**Priorité des définitions d'astres et de systèmes.** Ce qui est changé en jeu (`BodyService`, sauvegardé avec le monde)
l'emporte sur les data packs, qui l'emportent sur les déclarations du code. Un retrait laisse une marque : l'astre ne
revient pas. `reset(id)` annule le changement. `put` ne peut pas échouer en silence.

**Opérateurs.** Ce qui n'a pas de propriétaire n'est, par défaut, qu'aux opérateurs. Les opérateurs peuvent toujours
intervenir, y compris sur ce qui a un propriétaire et quand son fournisseur a disparu. Qui est opérateur se règle :
`permissions.operator_level` (2 par défaut) ou la permission `eriniumspace.admin` avec Erinium Rank Renewed.

**Petits déplacements.** `SpacePos` garde des mètres entiers et, par axe, une fraction dans `[0, 1[` : un mouvement
de moins d'un demi-mètre n'est plus perdu.

Autres règles fixées au même moment, à corriger si elles ne conviennent pas :

- Un trajet se calcule sur le serveur (durée et paramètres) ; la pose se calcule des deux côtés à partir de
  l'enregistrement du trajet.
- Un trajet vers une surface finit dans son monde (état `Landed`, à l'altitude d'arrivée).
- Angles en radians partout ; avant d'un véhicule en `-Z` ; ce qui est fixé à un véhicule tourne avec lui.
- Deux régions ne se chevauchent que si les deux types l'acceptent ; la plus intérieure décide de la protection.
- Par défaut, une région laisse agir les mécanismes partis de chez elle (piston, liquide, feu, distributeur), pas ce
  qu'une entité fait ou porte : une créature entrée ne doit pas pouvoir y exploser.
- `drive` est refusé pour un véhicule en route, dans un monde ou doté d'un corps.
