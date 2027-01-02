# Mesures du vol spatial : orbite et grande vitesse

Mesuré le 30/12/2026. AxionEngine épinglé : API `1.0.0-…-263`, mod `…-256`. Rien n'a été changé dans AxionEngine.
Refait le 02/01/2027 avec l'API `-293` et le mod `-285`, **seulement** pour l'engin sans conducteur du § 3 ; tout le reste
date du 30/12 et de l'ancienne version.

## Machine et réglages

- Mini PC GMKtec NucBox M7 Ultra : AMD Ryzen 7 PRO 6850U (8 cœurs, 16 fils), 29 Go, Windows 11 Pro 26100. Les mesures
  passent seules sur la machine (lanceur commun, `-Sensible`).
- AxionEngine, réglages par défaut : `sim.fixed_dt` 1/60, `max_substeps` 4, `velocity_iterations` 4,
  `position_iterations` 1, `simulation_radius` 128, `budgets.sim_ns_per_tick` 3 ms.
- Orbite : GameTest (`OrbitGameTests`), serveur seul qui tourne aussi vite qu'il peut (pas à 20 ticks/s), pilotes
  simulés, distance de vue 2, Terra de rayon 10 km, `g` 9,81, sans air.
- Vitesse : monde de film du mod d'exemple, serveur intégré et vrai client avec fenêtre (aucune image enregistrée),
  Java 17.0.21.1, `-Xmx3G`, distance de vue 8, distance de simulation 12.

## 1. Orbite

Un engin sans propulsion, lancé à la vitesse de son orbite. « Montée » : ce que gagne le demi-grand axe en un tour.

### Avant correction (pesanteur relue et visée tous les 5 ticks), 1 passage

| Orbite | Montée par tour | Écart attendu par le calcul |
|---|---|---|
| Ronde, rayon 13 km (3 km d'altitude) | +431 m | 425 m |
| Ronde, rayon 19 km | +348 m | 351 m |

La cause est à nous : la force d'un tick visait l'astre depuis une place déjà dépassée.

### Étapes de la correction, 2 tours, sans arrêt de chunks

| Visée | Ronde 13 km | Ronde 19 km |
|---|---|---|
| recalculée à chaque tick, sans avance | +80 m par tour | +66 m par tour |
| recalculée à chaque tick, 11/24 de tick en avant (retenu) | −0,5 m par tour | non mesurée |

Le reste des 80 m vient des petits pas de la physique d'AxionEngine : la force reste celle donnée au début du tick
pendant que l'engin avance en 3 sous-pas de 4 itérations.

### Après correction, sans arrêt de chunks

| Orbite | Demi-grand axe après 1 tour | Périgée et apogée | Excentricité (attendue) |
|---|---|---|---|
| Ronde 13 km | −0,5 m | 12 986 à 13 013 m | 0,000066 (0) |
| Allongée 17 à 21 km, verticale | −0,7 m | 16 999 à 21 009 m | 0,105264 (0,105263) |

Essai qui le prouve : `anOrbitWithoutThrustKeepsItsShape`, ces deux orbites, un tour chacune, demi-grand axe tenu à
0,1 % près et apsides à 0,2 % près (les apsides se lisent sur la place d'un tick, soit environ ±14 m).

### Ce qui reste : les arrêts de chunks

Mesuré avant le bail (§ 3), qui les remplace par des attentes ; le tableau qui suit reste celui d'un engin sans bail.
Devant des chunks pas prêts, un engin s'arrête quelques ticks puis repart. Deux erreurs s'ajoutaient à chaque arrêt, et
se compensaient en partie :

1. **à nous** : le chemin fait dans un chunk qui ne « tourne » pas encore n'était pas ajouté à la position dans
   l'univers (`Flights.read`). Corrigé ;
2. **chez AxionEngine** : reparti, l'engin a la vitesse de l'arrêt moins la poussée d'un tick (0,28 m/s pour une poussée
   de 0,28). Le moteur lui rendait la différence au premier tick reparti (`AxionEnvironments.givenBack`) ; depuis
   `-293`/`-285`, AxionEngine garde cette poussée (demande D20) et ce provisoire est retiré.

Cinq orbites volées en même temps sur le serveur d'essais, qui multiplie les arrêts (1 000 à 7 000 ticks arrêtés par
orbite, de 0,18 à 0,9 tour), 1 passage avant, 1 après :

| Orbite | Excentricité avant → après (attendue) | Apogée avant → après | Demi-grand axe après |
|---|---|---|---|
| Ronde 13 km | 0,027 → 0,0047 (0) | 13 936 → 13 068 m | +7,4 m |
| Ronde 19 km | 0,026 → 0,0008 (0) | 19 503 → 19 012 m | +1,2 m |
| Ronde 25 km | 0,024 → 0,0067 (0) | 25 669 → 25 105 m | +2,7 m |
| Allongée 28 à 46 km | 0,255 → 0,245 (0,243) | tour incomplet | +33 m |
| Ronde 56 km | 0,0083 → 0,0007 (0) | 56 319 → 56 029 m | +1,0 m |

Une orbite ne reste donc pas exacte quand l'engin s'arrête, mais l'écart mesuré tient sous 0,6 % du rayon après des
milliers de ticks d'arrêt, contre 7 % avant.

### Perte de vitesse vue dans un film (traîneaux de 44 à 41 m/s)

Ce n'est ni la pesanteur ni l'air : c'est `physics.linear_damping` du fichier de l'engin, qu'AxionEngine applique aussi
dans le vide. Vide sans pesanteur, lancé à 45 m/s, après 200 ticks (1 passage) :

| Engin | `linear_damping` | Vitesse restante |
|---|---|---|
| deux sièges d'essai | 0 | 45,000 m/s |
| `axion:example/jet_sled` | 0,02 | 36,8 m/s |
| `axion:example/buggy` | 0,05 | 27,3 m/s |

Le moteur ne le corrige pas : aucune API ne donne ni ne règle cette valeur (choix 66, demande D18).

## 2. Vitesse dans le vide : 350 à 2000 m/s

Skiff d'exemple, un joueur assis au pilotage, 30 s par palier, sans pesanteur ni frein, plafond de la dimension porté à
3000 m/s. Son régulateur de vitesse est coupé pour la mesure (contrôleur désactivé par le gardien d'AxionEngine,
`-Daxion.vehicle.controller_budget_ns=1000`), sinon il bride vers 650 à 1100 m/s. Un bloc vaut 20 m (2,5 blocs par tick à 1000 m/s).

3 passages ; « a / b / c » : une valeur par passage.

| Visé | 350 | 500 | 1000 | 2000 |
|---|---|---|---|---|
| Vitesse tenue, médiane (m/s) | 350 | 500 | 1000 | 2000 |
| Vitesse tenue, minimum (m/s) | 350 | 500 | **0** | **0** |
| Retenues (engin à l'arrêt) | 0 | 0 | 1 / 1 / 1 | 2 / 1 / 2 |
| Plus long arrêt (ticks) | — | — | 12 / 20 / 92 | 19 / 92 / 35 |
| Ticks arrêtés sur 600 | 0 | 0 | 12 / 20 / 92 | 25 / 92 / 45 |
| Chunks complets par seconde | 23 | 33 | 91 / 96 / 90 | 134 / 143 / 160 |
| Complet → entités, p50 (ms) | 52 à 59 | 50 à 54 | 55 / 58 / 55 | 50 / 55 / 49 |
| Complet → entités, p95 (ms) | 81 à 86 | 71 à 85 | 93 / 181 / 3632 | 800 / 119 / 312 |
| Complet → entités, max (ms) | 91 à 101 | 89 à 126 | 2563 / 2793 / 3796 | 1021 / 4676 / 1021 |
| Tick serveur p50 (ms) | 5,8 à 6,2 | 5,6 à 6,2 | 9,8 / 9,9 / 8,1 | 20 / 23 / 19 |
| Tick serveur p95 (ms) | 37 à 41 | 37 à 42 | 46 / 49 / 49 | 49 / 50 / 48 |
| Tick serveur p99 (ms) | 53 à 54 | 42 à 54 | 131 / 136 / 125 | 57 / 53 / 56 |
| Tick serveur max (ms) | 57 à 75 | 56 à 92 | 233 / 232 / 203 | 787 / 1037 / 796 |
| `follow_hold_ticks` | 0 | 0 | 12 / 19 / 91 | 19 / 92 / 44 |
| `unready_stops` | 0 | 0 | 0 | 0 |
| Corrections de prédiction (client) | 0 | 0 | 0 | 0 |
| Pas du client : médiane ; max (blocs/tick) | 0,71 ; 1,5 à 2,1 | 1,0 ; 2,2 à 2,5 | 2,0 ; 35 / 19 / 4,4 | 4,2 ; 30 / 33 / 45 |
| Pas du client en arrière | 0 | 0 | 3 / 0 / 0 | 0 / 1 / 1 |

La durée de tick compte tout le serveur, physique comprise. Un passage de plus où la dimension de vol est déclarée sans
terrain à AxionEngine (`setDimensionTerrain(NONE)`) ne montre pas de différence nette : 350 et 500 tenus, un arrêt de
86 ticks à 1000, deux (117 ticks) à 2000, ticks et chunks du même ordre. Une première série, avant la correction du
chemin perdu (§ 1), donnait le même tableau à la variation des arrêts près (de 17 à 124 ticks arrêtés à 1000 et 2000).

En clair, avant la correction du § 3 : jusqu'à 500 m/s tout tenait ; à 1000 et 2000 m/s la vitesse restait bonne mais
l'engin **s'arrêtait net** par moments (jusqu'à 4,6 s) pendant que les chunks devant lui n'avaient pas leurs entités,
puis repartait à la même vitesse. Le client voit ces arrêts, et parfois des sauts et des retours en arrière, dont la
cause n'a pas été cherchée. Aucune ligne « moved too quickly » ni « moved wrongly » au journal.

## 3. Les arrêts : leurs causes, avant et après

Deux arrêts différents se ressemblaient. Relevés tick par tick : `docs/BESOINS-AXIONENGINE.md`, D20.

| Engin | Cause | Journal | Ce que le moteur fait maintenant |
|---|---|---|---|
| Piloté (véhicule conduit), 1000 et 2000 m/s | **à nous** : ramené au milieu de sa case (à 1500 blocs d'elle), il y arrivait devant des chunks absents, et AxionEngine le tenait. À 350 et 500 m/s, il n'atteignait pas 1500 blocs en 30 s | R-649 | il attend que toute la course devant l'arrivée soit prête, puis se déplace ; 100 ticks au plus, et un rayon de recentrage de plus au plus, pour qu'un engin très rapide ne sorte pas de sa case ; remonté ou redescendu sur place, il n'attend rien |
| Sans conducteur | son entité quitte le monde en entrant dans un chunk dont les entités ne sont pas chargées, et perd la poussée de ce tick | aucune ligne, ni R-649 ni ADR-212 | il demande à AxionEngine de charger sa course (`flight.trajectoryLoading`) : l'engin attend au bord, R-649, et repart avec toute sa vitesse |

Un troisième défaut, à nous, a été trouvé en chemin : tenu, un engin dit une vitesse presque nulle, et le moteur cessait
de demander le chunk qu'il attendait. Il garde maintenant la course d'avant.

### Engin piloté, vrai client

Même skiff qu'au § 2, 30 s par palier. « Avant » : sans la marge ni l'attente de la course, 1 passage ; « après » : réglages
du moteur, 4 passages (le premier avant que le moteur garde la course d'un engin tenu).

| | Avant, 1000 | Avant, 2000 | Avant avec bail, 1000 | Avant avec bail, 2000 | Après, 1000 | Après, 2000 |
|---|---|---|---|---|---|---|
| Arrêts | 1 | 1 | 1 | 2 | 0 / 0 / 0 / 0 | 0 / 0 / 1 / 0 |
| Ticks arrêtés sur 600 | 37 | 41 | 36 | 24 | 0 | 0 / 0 / 8 / 0 |
| Vitesse minimale (m/s) | 0 | 0 | 0 | 0 | 1000 | 2000 / 2000 / 0 / 2000 |
| Retours au milieu de la case | 1 | 1 | 1 | 1 | 1 | 1 / 2 / 1 / 1 |
| Tick serveur p50 (ms) | 8,3 | 20,8 | 8,6 | 20,2 | 8,5 à 9,1 | 20 à 22 |
| Tick serveur p95 (ms) | 40 | 48 | 40 | 48 | 40 à 42 | 47 à 49 |
| Pas du client en arrière | 5 | 0 | 0 | 4 | 0 | 0 |

Le seul arrêt « après » est la fin de la tenue du lancement : passé d'un coup à 2000 m/s, l'engin a attendu 64 ticks
(3,2 s) des chunks que rien n'annonçait. Le bail ne change rien pour un engin conduit : AxionEngine charge déjà sa course. Mesuré avant les deux dernières
retouches (la borne d'un rayon, l'exception de la hauteur), qui ne jouent pas sur ce trajet ; pas remesuré depuis.

### Engin sans conducteur, avec et sans bail

`HoldProbeGameTests`, `-Pmeasure=1`, 1 passage, engin occupé mais sans conducteur, échelle 20, poussé de côté de 0,5 m/s
par tick (celui de 3 minutes finit donc vers 1 800 m/s, d'où ses chunks de plus en plus nombreux, avec ou sans bail).

| Vol | Bail | Arrêts | Sorties du monde | Tick p50 / p95 (ms) | Chunks chargés, au plus |
|---|---|---|---|---|---|
| 1500 m/s, serveur sans pause, 800 ticks | non | 18 | 18 | 2,5 / 32 | 1 923 |
| 1500 m/s, serveur sans pause, 800 ticks | oui | 24 | **0** | 1,6 / 3,4 | 2 251 |
| 270 m/s à 20 ticks/s, 3 minutes | non | 0 | 0 | 4,5 / 31 | 1 244 à 2 179 en vol |
| 270 m/s à 20 ticks/s, 3 minutes | oui | 0 | 0 | 4,5 / 31 | 2 160 à 2 487 en vol |
| 2000 m/s à 20 ticks/s, 20 s | non | 0 | 0 | 10,4 / 31 | 2 577 à 2 636 en vol |
| 2000 m/s à 20 ticks/s, 20 s | oui | 1 (9 ticks, au lancement) | 0 | 7,1 / 36 | 2 350 à 2 491 en vol |

Une série antérieure, avant la marge de la garde, comptait 33 arrêts sans bail et 21 avec : c'est celle des relevés tick
par tick de `BESOINS-AXIONENGINE.md`.

Avec le bail, les arrêts ne disparaissent pas quand le monde ne suit pas : ils deviennent des attentes, à vitesse gardée.
À 20 ticks/s, il n'y a plus d'arrêt en croisière avec ou sans bail.

#### Refait le 02/01/2027, AxionEngine `-293`/`-285`

Même essai, 1 passage, seul sur la machine, serveur d'essais à `-Xmx8G`, réglages d'AxionEngine d'origine. Ceux du 30/12
étaient des réglages plus anciens, restés dans le dossier d'essai (64 chunks tenus par engin au lieu de 192) : les deux
tableaux ne diffèrent donc pas que par la version, et ne se comparent pas chiffre à chiffre.

| Vol | Bail | Arrêts (ticks arrêtés) | Sorties du monde | Tick p50 / p95 (ms) | Tick max (ms) | Chunks chargés, au plus | Chunks de course tenus, au plus |
|---|---|---|---|---|---|---|---|
| 1500 m/s, serveur sans pause, 800 ticks | non | 26 (444) | 26 | 5,2 / 49 | 333 | 1 612 | 0 |
| 1500 m/s, serveur sans pause, 800 ticks | oui | 16 (615) | **0** | 3,3 / 9,9 | 34 | 1 831 | 54 |
| 270 m/s à 20 ticks/s, 3 minutes | non | 0 | 0 | 6,6 / 50 | 1 307 | 2 950 | 0 |
| 270 m/s à 20 ticks/s, 3 minutes | oui | 0 | 0 | 7,7 / 49 | 2 435 | 4 921 | 146 |
| 2000 m/s à 20 ticks/s, 20 s | non | 0 | 0 | 16,2 / 53 | 716 | 3 128 | 0 |
| 2000 m/s à 20 ticks/s, 20 s | oui | 1 (2, au lancement) | 0 | 14,8 / 68 | 105 | 3 903 | 155 |
| 2000 m/s à 20 ticks/s, 20 s, rien demandé au-delà de la garde | oui | 0 | 0 | 27,1 / 75 | 117 | 4 698 | 192 |
| Vide, 270 m/s à 20 ticks/s, 20 s | oui | 0 | 0 | 4,7 / 23 | 47 | 1 277 | 19 |

La conclusion du 30/12 tient : avec bail, l'engin ne quitte plus le monde, et à 20 ticks/s il n'y a pas d'arrêt en
croisière. Les ticks sont plus longs dans tous les cas, avec ou sans bail ; la cause n'a pas été cherchée, ni celle des
ticks isolés de plus d'une seconde des vols de 3 minutes. Le dernier cas (rien demandé au-delà de la garde) atteint le
plafond d'AxionEngine, `chunks_per_vehicle` 192.

**Défaut trouvé par cette mesure, chez nous.** À 1500 m/s sans bail, l'engin finit à 147,5 m/s de côté pour 177,5 donnés : à
chaque arrêt, il repart avec une vitesse vieille de quelques ticks. Le moteur cesse de noter la vitesse d'un engin dès que
son chunk ne tourne plus, alors qu'il avance et accélère encore ; puis, quand l'engin revient avec son chunk, il dit zéro un
instant et `Flights.resume` lui rend cette vieille vitesse. Relevé dans un essai : 5,0 m/s perdus au pire pour une poussée de
0,5 m/s par tick. Il faut pour cela que l'engin quitte le monde : avec bail, aucune sortie n'a été relevée.

Corrigé le jour même : la vitesse est notée tant que l'engin avance, et un engin revenu a deux ticks pour dire la sienne
avant qu'on la lui rende. Même essai (`aCraftStoppedByAChunkKeepsItsLastPush`), 19 arrêts : 0,00006 m/s d'écart au pire.
Le tableau ci-dessus date d'avant cette correction et n'a pas été refait.

### Cinq orbites, avec et sans bail

`-Pmeasure=0,0.4583333,0.15,OFF` ou `UNDRIVEN`, 1 passage de chaque, les cinq engins en même temps, de 0,18 à 0,9 tour.
Montée : ce que gagne le demi-grand axe depuis le lancement.

| Orbite | Montée sans → avec bail | Excentricité sans → avec bail (attendue) | Ticks tenus avec bail |
|---|---|---|---|
| Ronde 13 km | +7,9 → −1,4 m | 0,0069 → 0,0007 (0) | 47 |
| Ronde 19 km | +1,1 → −0,2 m | 0,0008 → 0,0008 (0) | 23 |
| Ronde 25 km | +2,4 → +0,2 m | 0,0051 → 0,0007 (0) | 23 |
| Allongée 28 à 46 km | +32,7 → +0,4 m | 0,2449 → 0,2433 (0,2432) | 4 |
| Ronde 56 km | +1,5 → +0,7 m | 0,0007 → 0,0002 (0) | 10 |

Les deux passages ne sont pas tout à fait pareils : avec bail, l'essai laisse 50 ms au chargement des chunks à chaque
tick tenu, comme un vrai serveur ; sans bail il ne le fait pas, et compte bien plus de ticks arrêtés (5 651 pour la
première). Sans cette pause, un premier passage avec bail est mort par manque de mémoire (84 800 chunks, 8 Go) : le
serveur d'essais, toujours en retard, ne charge ni ne décharge presque plus rien. Avec elle, de 12 600 à 14 300 chunks
pour les cinq engins, stables.

L'essai `anOrbitWithoutThrustKeepsItsShape`, un tour entier, passe avec le réglage d'origine : −0,5 m (ronde 13 km,
excentricité 0,00007) et −0,8 m (17 à 21 km, 0,105255 pour 0,105263 attendue).

**Ce que coûte le bail** (mesures du 30/12, où AxionEngine tenait au plus 64 chunks par engin ; son réglage d'origine est
maintenant de 192, et 768 par dimension). Ces chunks et leurs voisins : de 300 à 900 chunks
chargés de plus pour un engin avec un passager, sans différence de durée de tick mesurable. Un engin **vide** qui vole
seul (`flight.holdUnmanned` coupé) coûte bien plus : il reste simulé loin de tout joueur, 961 chunks → 2 600, tick p50
2,0 → 7,0 ms, p95 3,2 → 25 ms. Par défaut, le moteur retient un engin sans personne et ne demande rien pour lui.

## Limites de ces mesures

- Pas refait sur `-293`/`-285` : les orbites (§ 1, et les cinq orbites du § 3), l'engin piloté avec un vrai client (§ 2 et
  § 3). Leurs chiffres valent pour `-263`/`-256`.
- Coût du bail : un seul engin à la fois ; plusieurs engins sans conducteur en vol en même temps n'ont pas été chronométrés.
- Une seule machine, un seul joueur, un seul engin, serveur et client dans le même processus : rien sur le réseau, la
  latence ou plusieurs joueurs.
- Vitesse : 3 passages de 30 s par palier ; rien au-delà de 2000 m/s, rien sur un long trajet ni dans un monde déjà
  généré (les chunks de la dimension de vol sont vides).
- Orbite : serveur d'essais qui ne tient pas 20 ticks/s mais tourne au plus vite, ce qui crée plus d'arrêts de chunks
  qu'en jeu ; aucun vrai client ; rayons de 13 à 56 km, pas plus loin.
- Un arrêt sans bail se provoque dans un essai depuis le 02/01/2027 (`aCraftStoppedByAChunkKeepsItsLastPush`) ; avec bail,
  `TrajectoryLoadingGameTests` le fait.
- L'avance de visée (11/24 de tick) suppose 3 sous-pas de 4 itérations : avec d'autres `sim.fixed_dt` ou
  `velocity_iterations`, il faut la régler (`environment.axion.radialLeadTicks`) ; non essayé.
- Les arrêts sont mesurés à la distance parcourue (moins de 5 % de la visée), pas à ce qu'AxionEngine déclare.

## À transmettre à AxionEngine

> **Suite du 30/12 au soir, D20.** Les réponses demandées (ligne du journal, vitesse et force tick par tick) sont dans
> `docs/BESOINS-AXIONENGINE.md`, section « Réponses d'AxionEngine à D18, D19 et D20 ». En bref : sans bail, ni R-649 ni
> ADR-212, l'entité quitte le monde et garde la vitesse du tick d'avant ; avec bail, R-649, vitesse rendue entière. Les
> retenues à 1000 et 2000 m/s ci-dessous venaient de notre recentrage, corrigé. Demande nouvelle : D22, la garde et la
> course prévue comptent des mètres comme des blocs.

Message envoyé avant cette suite :

> Erinium Space, mesures du 30/12 (mod `-256`, API `-263`, réglages par défaut, Ryzen 7 PRO 6850U, 29 Go, serveur
> intégré et un client, Java 17, `-Xmx3G`, vue 8, simulation 12, skiff à un joueur dans une dimension vide, sans
> pesanteur, `setDimensionSpeedCap` 3000, contrôleur coupé, 3 passages de 30 s).
>
> **Grande vitesse.** 350 et 500 m/s : vitesse tenue, aucune retenue, 23 et 33 chunks/s, complet → entités p95 < 90 ms
> (max 126 ms), tick p99 < 55 ms. 1000 m/s : une retenue R-649 par passage, de 12 à 92 ticks, 90 à 96 chunks/s,
> complet → entités p95 0,09 à 3,6 s, max 2,6 à 3,8 s. 2000 m/s : 1 à 2 retenues, jusqu'à 92 ticks, 134 à 160
> chunks/s, p95 0,1 à 0,8 s, max 1,0 à 4,7 s, tick p50 19 à 23 ms. `unready_stops` 0 et `prediction.corrections` 0
> partout. Des ticks serveur isolés de 0,8 à 1,0 s accompagnent le palier 2000 (cause non cherchée). Déclarer la
> dimension sans terrain ne change rien de net (1 passage).
>
> **D18.** `physics.linear_damping` freine aussi là où la densité d'air est nulle (jet_sled 0,02 : 45 → 36,8 m/s en
> 200 ticks sans pesanteur ni air), et un mod ne peut ni le lire ni le régler. Est-ce voulu ?
>
> **D19.** Une force qui dépend de la place (pesanteur d'un astre) n'est donnée qu'une fois par tick, et la physique
> avance en sous-pas : visée de la place de l'engin, une orbite ronde à 13 km de l'astre monte de 80 m par tour. Peut-on
> avoir le champ radial de D11 intégré à chaque sous-pas, ou au moins lire `sim.fixed_dt` et `velocity_iterations` ?
>
> **D20.** Un engin sans conducteur arrêté par un chunk pas prêt repart avec la vitesse lue pendant l'arrêt **moins la
> poussée d'un tick**, qu'une force lui ait été donnée ou non au tick de la reprise (mesuré : 0,28 m/s pour 0,28). Sur
> une orbite, chaque arrêt change sa forme. Peut-il repartir avec sa vitesse entière, forces du tick comprises ?
