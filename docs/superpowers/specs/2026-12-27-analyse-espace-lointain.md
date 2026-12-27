# Un espace qui paraît immense en hauteur comme en largeur : a-t-on la bonne méthode ?

Analyse du 27/12/2026, lecture seule. Erinium Space au commit `c1e1ee6`, AxionEngine au commit `995bc4ac` (celui de
l'épingle). Rien n'a été lancé : ce qui vient d'un calcul ou d'une déduction est signalé.

## Verdict

**On garde la méthode, et on corrige ce qui l'empêche de se voir.**

- En vol, l'espace n'est pas limité à 4064 blocs de haut. Un vaisseau a une position en mètres, tenue à part du Y de
  Minecraft. Quand il s'éloigne dans la dimension de vol, on le ramène sans changer cette position. Il peut monter
  sans fin, comme il peut avancer sans fin.
- La limite de 4064 blocs concerne **les blocs**, pas les vaisseaux. Elle reste vraie au sol d'une planète et dans une
  station.
- L'impression d'un espace plus petit en hauteur a des causes réelles, mais ailleurs :
  1. la montée depuis une planète est très courte et rien ne change dans le ciel pendant qu'on monte ;
  2. en sortant, on n'est pas au-dessus de la planète : elle est surtout **sur le côté** ;
  3. tous les astres de l'exemple sont presque dans un même plan horizontal, donc il n'y a rien à rejoindre en haut ;
  4. rien ne défile près du vaisseau, donc on ne sent pas la vitesse, dans aucune direction ;
  5. le fond de la zone de vol est **bleu nuit** au lieu de noir ;
  6. le recentrage est réglé 32 fois plus serré en hauteur qu'en largeur.
- Empiler 1231 dimensions coûterait très cher et donnerait **moins** d'espace que ce qu'on a déjà : 5 000 000 de blocs,
  alors que l'orbite de Cinder, dans l'exemple, fait déjà environ 7 000 000 de mètres de large.

Un mod comparable, Genesis (Forge 1.20.1), a fait un choix proche : tout ce qui est dans l'espace est un dessin ou un
vaisseau, et sa page dit que la hauteur du monde n'y compte plus.

**À faire, dans l'ordre :** fond noir, planète sous le vaisseau à la sortie, recentrage symétrique, montée qui s'étire
avec un ciel qui change, puis repères de vitesse et astres hors du plan. Détail au § 5.

## 1. Ce que fait le système actuel

### 1.1 Deux positions pour un même vaisseau

| | Où | Limite |
|---|---|---|
| Place dans l'univers | `SpacePos` : mètres entiers sur 64 bits, plus une fraction, sur x, y et z | la même sur les trois axes |
| Place dans la dimension de vol | des blocs Minecraft | provisoire : le moteur la change quand il veut |

À chaque tick, `Flights.read` mesure le chemin fait en blocs, le multiplie par l'échelle qu'annonce AxionEngine et
l'ajoute à la place dans l'univers (`Flights.java:354-360`, `FlightMath.java:26-33`). Le calcul est le même sur x, y et
z. C'est une **origine flottante**, comme le demandait le cahier des charges (§5).

### 1.2 Le recentrage

Quand un groupe s'éloigne trop du centre de sa case, il y est ramené d'un bloc (`FlightGroups.java:206-227`). Sa place
dans l'univers ne change pas. Essai du dépôt, à l'horizontale : 709,27 m avec recentrage, 709,27 m sans
(`tasks/todo.md`, 18/12).

| Réglage | Horizontal | Vertical |
|---|---|---|
| Distance avant recentrage | 4096 blocs (`flight.recenterRadius`) | 128 blocs (`flight.recenterHeight`) |
| À 650 m/s, échelle 20, soit 32,5 blocs/s (calcul) | toutes les 126 s | toutes les 3,9 s |

**C'est la seule asymétrie de mécanique trouvée en vol.** Elle ne limite pas la distance, mais :

- un vaisseau qui monte est déplacé d'office 32 fois plus souvent ;
- le recentrage vertical ramène **aussi** x et z au centre (`FlightGroups.java:225`), donc une montée en biais provoque
  de grands sauts horizontaux ;
- à l'échelle 1 (deux vaisseaux proches), 650 m/s font 128 blocs en 4 ticks, moins que les 5 ticks de repos entre deux
  sauts (`Flights.java:61`) : le recentrage serait presque permanent (calcul).

Ce que le joueur voit pendant un recentrage n'est **pas vérifié**. AxionEngine traite un grand écart comme une
téléportation et tient l'image précédente jusqu'à l'arrivée (`Interpolation.java:665-698`) : un court arrêt est
possible.

**Risque en plongée (calcul, non observé).** Si les chunks d'arrivée ne tournent pas, le recentrage peut attendre 100
ticks (`Flights.java:68`, `:460`). À l'échelle 20 et à 650 m/s, le vaisseau descend de 162 blocs de plus : parti du
seuil Y = 0, il finit vers −162. Or Minecraft retire une entité sous « plancher − 64 », soit −128 ici (bytecode
d'`Entity.checkBelowWorld` et `onBelowWorld`), et aucune redéfinition n'a été trouvée côté AxionEngine. Les essais
existants couvrent une plongée à 200 m/s, pas ce cas ; aucun ne couvre une longue **montée**.

### 1.3 L'échelle

Dans la zone de vol de l'exemple (`flight/sol.json`), un vaisseau seul parcourt 20 m d'espace par bloc. L'échelle est
posée sur les trois axes (`AxionZones.java:28`, `Axes.ALL`) : aucune asymétrie. Elle retombe à 1 à moins de 2000 blocs
d'un autre objet **physique**. Un astre dessiné dans le ciel n'en est pas un : l'échelle ne change pas à son approche.

### 1.4 Monter, sortir, entrer

- Au sol, 1 bloc vaut 1 mètre : le moteur ne pose d'échelle que sur les zones de vol. On arrive à Y = 100 et on sort à
  Y = 500 (`bodies/*.json`). À 650 m/s, ces 400 blocs prennent **0,6 s** (calcul, hors accélération).
- Pour un vaisseau posé ou dans l'air, la position dans l'univers est **le centre de la planète**, quelle que soit
  l'altitude (`Flight.java:44-46`). Le ciel de l'exemple fait pareil (`ExampleSky.java:294`). Monter n'y change donc
  rien : ni ciel plus sombre, ni horizon courbe, ni planète qui s'éloigne.
- À la sortie, le vaisseau est placé en « orbite basse », à 2,5 rayons du centre, à un point qui dépend de **l'heure de
  l'univers** et non de l'endroit quitté (`Flight.java:103-106`, `Atmospheres.java:416`). L'orbite est inclinée de 0,35
  radian : la planète est donc surtout sur le côté, au plus à 20° au-dessus ou au-dessous. Le vaisseau garde pourtant
  sa vitesse vers le haut. C'est une vraie rupture : on monte, un voile blanc, et la planète n'est plus en bas.
- À 2,5 rayons, elle occupe 47° de large. Juste au-dessus du seuil d'entrée (1,26 rayon), elle en occuperait 105° (calcul).
- À l'entrée, on arrive toujours à Y = 100, en descente droite à 20 m/s au plus (`Atmospheres.java:187-191`), quel que
  soit l'angle d'approche.

### 1.5 Ce qui est dessiné au loin (mod d'exemple)

| Objet | Dessiné ? |
|---|---|
| Astres du système | oui, à toute distance : bonne direction et bonne taille apparente, sur une sphère de 100 blocs (`ExampleSky.java:369-381`), avec une taille minimale pour rester visibles |
| Étoiles | oui, 2200, fixes, réparties également dans toutes les directions |
| Stations | oui, silhouette ou point |
| Astéroïdes | les 24 plus proches, jusqu'à 250 km |
| Comètes, épaves | oui |
| **Autres vaisseaux** | **non** : `ExampleSky` ne les dessine pas, et l'entité d'AxionEngine n'est suivie que sur 6 chunks, 96 blocs (`AxionEntities.java:47`) |
| Poussière, traînées, repères proches | rien |

Le dessin est le même dans toutes les directions. Ce sont les **données** qui sont plates : inclinaisons de 0° (Terra),
2° (Cinder) et 5° (Luna) ; ceinture de 2 600 km de rayon pour 40 km d'épaisseur.

**Défaut constaté : fond bleu en vol.** Mesuré sur les films du dépôt : RVB (22, 30, 48) dans la zone de vol
(`6-pilotage-skiff.mp4`), (0, 0, 0) dans la dimension des stations (`1-ciel.mp4`). Cause lue : la correction qui met le
fond en noir ne vise que la dimension des stations, pas `flight` (`ExampleEffects.java:106`).

### 1.6 Où l'asymétrie Y / X-Z est réelle

| Lieu | Asymétrie |
|---|---|
| Position dans l'univers, échelle, dessin | aucune |
| Recentrage en vol | oui, 128 contre 4096 |
| Cases de vol | rangées en grille x/z seulement ; sans effet sur la distance |
| Sol d'une planète | oui : 4064 blocs de haut au plus, contre ±30 000 000 |
| Station en blocs | oui : même limite de hauteur |
| Contenu de l'exemple | oui : presque tout est dans un plan |

## 2. Les affirmations à vérifier

**(a) « L'altitude astronomique pourrait être découplée de Y pour le ciel pendant la montée. »** Possible, mais pas
fait. Aujourd'hui l'altitude n'entre pas du tout dans le ciel. `ViewpointService.set` permet déjà à un mod d'imposer un
point de vue ; le ciel des planètes de l'exemple devrait être modifié pour le lire.

**(b) « On pourrait accélérer la montée avec l'échelle de distance d'AxionEngine. » Faux, c'est l'inverse.** L'échelle
va de 1 à 10 000 et **divise** le chemin en blocs (`DistanceScale.java:7-15`). Elle ralentit la montée à l'écran et la
fait paraître plus haute. C'est justement utile : à l'échelle 20, les 400 blocs prendraient environ 12 s au lieu de
0,6 s, et vaudraient jusqu'à 8 km (calculs, sans le fondu près du sol). Deux précisions :
- sur une dimension, l'axe par défaut est horizontal ; il faut demander `ALL` ;
- on peut la poser **par vaisseau** : `Assembly.setDistanceScale` existe depuis le 18/12 (`90f98ea4`,
  `Assembly.java:312`). `docs/BESOINS-AXIONENGINE.md` (ligne D2) la donne encore comme absente : à corriger.

Pour aller vraiment plus vite, il faut relever le plafond de vitesse : 680 m/s par défaut dans une dimension
(`SpeedLimit.java:31`). Le moteur ne le règle nulle part, même pas dans la zone de vol.

**(c) « La zone de vol interpole l'échelle entre `near` et `far`. »** Vrai, avec deux nuances : c'est AxionEngine qui
le fait, par un fondu lisse en logarithme (`distance_scale.rs:139-149`), et la distance se mesure au plus proche objet
physique, jamais à une planète.

**Ailleurs :** la limite de 4064 blocs est exacte pour les blocs, mais une entité peut aller plus haut. Un engin
d'AxionEngine est monté à Y = 400 dans un monde construit jusqu'à 320 (`BESOINS-AXIONENGINE.md`, essai du 17/12), et sa
règle R-647 traite ce qui est hors de la hauteur de construction comme vide.

## 3. Les options

Les coûts sont des estimations, sauf mention contraire.

### A. Le système actuel, amélioré (recommandé)

- **Joueur** : pas de frontière, pas de chargement en vol, même ciel dans toutes les directions.
- **Coût** : une dimension de vol par système. Mesuré : 0,447 ms par tick pour dix engins (`tasks/todo.md`, 18/12).
- **AxionEngine** : tout ce qu'il faut est à l'épingle.
- **Contraintes** : respectées ; Java pur, aucun mixin de plus, réglages et événements déjà en place.
- **Risques** : visibilité du recentrage, plongée rapide (§ 1.2).

### B. Empiler environ 1231 dimensions

- **Joueur** : une montée continue si tout est parfait ; sinon une coupure à chaque frontière. À 32,5 blocs/s, une
  frontière toutes les 125 s ; à l'échelle 1 et 650 m/s, toutes les 6 s (calcul).
- **Ce que cela n'apporte pas** : les astres resteraient dessinés, car un plan lointain à 4 fois la distance d'affichage
  ne montre pas une planète à 100 km. La vue à travers la frontière ne servirait qu'aux objets très proches d'elle.
- **Coût** : Minecraft n'affiche qu'un monde à la fois. Immersive Portals y arrive en gardant plusieurs mondes chez le
  client, en réécrivant le suivi des chunks, en dessinant deux fois ce qui chevauche et en fusionnant les collisions
  des deux côtés. Son empilement de dimensions existe, mais son dépôt principal est pour Fabric, archivé et sans
  maintenance. Le reprendre demanderait des mixins très larges, contre notre règle.
- **AxionEngine** : la simulation est séparée par dimension. Un vaisseau à cheval sur deux n'existe pas dans son API ;
  aujourd'hui nos passages font descendre puis rasseoir les passagers et refont les attaches (provisoire jusqu'à son
  M11). Aucune vue à travers une frontière n'a été trouvée dans son API.
- **Serveur** : seules les dimensions occupées seraient chargées, mais `dimensions.maxLoaded` vaut 16 et chaque joueur
  à une altitude différente en occuperait une ou deux.
- **Verdict** : écarté. Killian avait raison de ne pas la retenir, et la raison principale est plus simple que le coût :
  la hauteur qu'elle ajouterait existe déjà.

### C. Origine flottante dans une seule dimension

C'est ce que fait déjà A. Variante envisagée : ne jamais recentrer en hauteur et laisser monter. Minecraft refuse de
téléporter au-delà de ±20 000 000 en Y, et un `BlockPos` compacté ne garde que 12 bits de hauteur : au-delà de ±2048,
des caches pourraient confondre deux hauteurs (déduction, non essayée). Mieux vaut recentrer, avec plus de marge.

### D. Compresser le lointain

Déjà en place pour les astres. C'est la bonne technique, car elle ne dépend ni de Y ni de la distance d'affichage. Il y
manque les plans intermédiaires : vaisseaux lointains, poussière qui défile, repères hors du plan. Coût : client
seulement, faible. Tout cela est du contenu, donc dans l'exemple.

### E. Planète haute de 4064 blocs et montée non linéaire

- Une dimension de 4064 blocs a 254 tranches par chunk contre 24 dans l'Overworld. Le coût en mémoire et en réseau
  n'est pas mesuré.
- Elle n'est **pas nécessaire** : on peut placer `exitY` au-dessus de la hauteur de construction. Ce qui donne
  l'impression de hauteur, c'est l'échelle qui grandit avec la distance au sol, plus un ciel qui suit.
- **Verdict** : on reprend la montée non linéaire, dans A, sans agrandir les mondes.

### F. Ce que font les autres mods

| Mod | Version vue | Méthode | Source |
|---|---|---|---|
| Genesis (Valkyrien Skies) | Forge 1.20.1, 0.7.3 du 13/04/2026 | téléporté dans l'espace à Y = 2048 (4096 selon un extrait de recherche) ; tout y est réduit à 1/16 ; planètes dessinées ou faites de vaisseaux ; la hauteur du monde n'y compte plus | [CurseForge](https://www.curseforge.com/minecraft/mc-mods/vs-genesis), [Modrinth](https://modrinth.com/mod/vs-genesis) |
| Starlance + Cosmic Horizons | 1.20.1 | les vaisseaux passent dans la dimension espace à Y = 560 et entrent dans une planète en la touchant | [CurseForge](https://www.curseforge.com/minecraft/mc-mods/starlance) |
| Ad Astra | branche 1.20.x | la fusée quitte la dimension à une hauteur réglable ; choix sur un écran de planètes | [configuration](https://raw.githubusercontent.com/terrarium-earth/Ad-Astra/1.20.x/common/src/main/java/earth/terrarium/adastra/common/config/AdAstraConfig.java) |
| Northstar Redux | 1.20.1 | fusée Create vers d'autres planètes ; fonctionnement du trajet non trouvé | [Modrinth](https://modrinth.com/project/northstar-redux) |
| Create: Aeronautics | NeoForge 1.21.1 seulement | sa page ne parle pas d'espace : non comparable | [Modrinth](https://modrinth.com/mod/create-aeronautics) |
| Immersive Portals | dépôt principal Fabric, archivé | plusieurs mondes chez le client, empilement possible | [dépôt](https://github.com/iPortalTeam/ImmersivePortalsMod), [fonctionnement](https://qouteall.fun/immptl/wiki/Implementation-Details.html), [empilement](https://qouteall.fun/immptl/wiki/Dimension-Stack.html) |

Parmi les mods regardés, aucun n'empile des dimensions pour agrandir l'espace. Pages consultées le 27/12/2026 ; ces mods
n'ont pas été essayés. Limites de Y : [Minecraft Wiki](https://minecraft.wiki/w/World_boundary).

## 4. Comparaison

| | Hauteur ressentie | Travail | Risque | Retenu |
|---|---|---|---|---|
| A. Actuel amélioré | sans limite | petit à moyen | faible | **oui** |
| B. 1231 dimensions | 5 000 000 de blocs | très grand | très fort | non |
| C. Une dimension sans recentrage vertical | limitée | petit | moyen | non, A fait mieux |
| D. Lointain compressé | sans limite | petit | faible | oui, dans A |
| E. Mondes de 4064 blocs | un peu mieux au sol | moyen | mémoire | seulement la montée non linéaire |

## 5. Ce qu'il faut faire, dans l'ordre

| n° | Quoi | Où | Taille | Quand |
|---|---|---|---|---|
| 1 | **Fond noir en vol** : viser aussi la dimension `flight` | exemple | très petite | tout de suite |
| 2 | **Planète sous le vaisseau à la sortie**, plus proche (environ 1,3 rayon au lieu de 2,5) : l'événement de sortie accepte déjà une autre place (`AtmosphereExitEvent.anchor`). Décider ensuite si cela devient le défaut du moteur, avec un réglage | exemple, puis moteur | petite | avant ou pendant le lot 4 |
| 3 | **Recentrage symétrique** : même marge vers le haut, le bas et les côtés, environ 1500 blocs ; ne plus toucher x/z quand seul Y dépasse. Il faut un plancher bien plus bas (`min_y` −2032) et une case vers Y = 0. Pour garder une dimension très mince, il faudrait lever notre propre refus d'une case au-dessus du toit (`Flights.java:211-212`) | moteur et données | petite | avant ou pendant le lot 4, après la sonde 1 |
| 4 | **Montée qui s'étire** : échelle verticale qui grandit loin du sol, une seule loi « hauteur en blocs → altitude en mètres » par planète, et un ciel qui s'assombrit puis montre la courbure | moteur (loi, réglage, lecture par le client), exemple (dessin) | moyenne | **loi à fixer dans le lot 4** |
| 5 | **Vitesse et profondeur** : poussière qui défile selon la position dans l'univers (donc insensible au recentrage), vaisseaux lointains dessinés | exemple | petite à moyenne | film du lot 4 |
| 6 | **Du contenu en hauteur** : un astre ou une ceinture très inclinés, une station au-dessus du plan | données de l'exemple | très petite | avec le 5 |

Le n° 4 est à décider **avant la tâche 2 du lot 4** : le plan y calcule gravité et pression selon l'altitude. Si la
pression lit des blocs et le ciel des mètres, les deux se contrediront. L'air d'AxionEngine dépend aussi de Y ; sa
hauteur d'échelle est réglable par dimension (`DimensionEnvironment.Air`).

Rien de tout cela ne demande une nouvelle fonction à AxionEngine.

**Ce qui restera limité :** la hauteur constructible au sol et dans une station (4064 blocs au plus), et un voile court
au passage entre planète et espace.

## 6. Ce qui n'est pas prouvé, et la sonde qui le dirait

| n° | Question | Sonde |
|---|---|---|
| 1 | Le recentrage se voit-il ? | vrai client filmé : montée de 60 s à 650 m/s avec `recenterHeight` à 128, puis à 1500 ; compter les images figées |
| 2 | Monter vaut-il avancer ? | essai serveur : même durée et même vitesse sur +Y, −Y et +X ; écart attendu quasi nul ; à l'échelle 20 et à l'échelle 1 |
| 3 | Un vaisseau peut-il être perdu en plongée ? | essai : 650 m/s vers le bas et en biais, chunks d'arrivée non prêts |
| 4 | AxionEngine se comporte-t-il bien à ±1500 blocs, hors de la hauteur de construction ? | essai : passagers assis et debout, attaches, recentrage |
| 5 | L'échelle verticale près du terrain est-elle agréable et sûre ? | échelle 20 `ALL` posée sur le vaisseau dans l'Overworld : durée, atterrissage, portance |
| 6 | Combien coûte une dimension de vol plus haute ? | mémoire et octets envoyés à 24, 128 et 254 tranches |

## 7. La vidéo en préparation

Elle est juste si elle montre que les astres sont placés bien au-delà de 4064 blocs. Elle tromperait sur trois points :

- montrer des astres lointains ne prouve pas qu'**on peut y aller en montant**. Il faut filmer un vaisseau piloté qui
  monte longtemps, avec sa position Y dans l'univers à l'écran ;
- un point de vue déplacé par commande ne prouve rien sur le vol ;
- les astres sont des images à la bonne taille et dans la bonne direction, pas des objets en blocs. Il faut le dire, et
  préciser que la limite de 4064 blocs reste vraie pour construire.
