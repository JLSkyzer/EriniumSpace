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
| 12 | Tout le contenu et les visuels dans le mod d'exemple ; le jar du moteur n'a ni `assets/` ni `data/` | fait |
| 13 | Dimension disparue, serveur dédié, matière du wiki, film | fait — fin du lot 1 de l'API |

`gradlew listTemporary` liste le code provisoire ; `gradlew release` échoue tant qu'il en reste.

## Lot 3 : mondes et constructions (`docs/superpowers/plans/2026-12-24-lot-3-mondes-et-constructions.md`)

| Tâche | Contenu | État |
|---|---|---|
| 1 | Accès à Minecraft (transformateurs d'accès, mixin `getSeed`) et sondes | fait le 24/12 : les dix sondes passent (valeurs dans « Écarts à l'exécution » du plan) |
| 2 | Cœur : `Seeds`, `DayLaws`, `WeatherLaws`, `DimensionRecord`, `DimensionRegistry` (`space-core/.../dimensions`) | fait le 24/12 : 40 essais JUnit (rouges avec des coquilles, verts avec le code), `build listTemporary` vert |
| 3 | Jour, météo et graine propres aux mondes existants : `Levels`, `EngineLevelData`, lois du moteur, `/space dimension` | fait le 24/12 : 14 essais `LevelLawGameTests` (rouges avec une coquille, verts), passe complète 182 / `-PaxionOff` 182 / exemple 15 / moteur seul 3 ; non vérifié chez un vrai client (saccades, ciel, pluie) |
| 4 | Mondes créés en jeu : `DimensionService.create/load/unload/remove`, `Deferred`, `Worlds`, événements annulables, reprise au démarrage, limites `dimensions.maxCreated/maxLoaded` | fait le 25/12 après relecture : 11 défauts relus et corrigés, essais rouges avec les corrections neutralisées puis verts (voir « Tâche 4 : après relecture » du plan) ; `build listTemporary` vert (4 `@Temporary`), moteur 216 essais verts (217 après la correction), exemple 15, `-Palone` 3 ; `-PaxionOff` : rouge de `freedCellsLoseTheirEntitiesToo` élucidé et corrigé le 25/12 (`RegionServiceImpl.held` lisait `getChunkToSave().getNow(null)`, `null` pendant qu'un voisin fait remonter un morceau ; maintenant `getLastAvailable()`), essai `aChunkBroughtBackByItsNeighbourIsStillSeenByTheErasure` rouge → vert, moteur 217 / `-PaxionOff` 217 trois passes de suite / exemple 15 / `-Palone` 3 ; limite connue : dossiers mis de côté jamais purgés; **25/12, D8 livrée et pin changé** : AxionEngine a publié `20261225.130226` (api -253, mod -246 ; les pins `20261218.051325` et `20261225.085029` ont disparu de son dépôt), `AssemblyRuntime.levelClosed` y est (vérifié dans le jar), `build listTemporary --refresh-dependencies` vert (4 `@Temporary`) ; deux essais `DimensionGameTests` (monde fermé avec un engin dedans : ramassé 978 ms après la fermeture, rouvert avec l'engin à 0,0 bloc d'où il était ; monde où un engin a volé, par `unload` : ramassé 89 ms après) ; `PassageGameTests.climbingOutArrivesFlyingWithTheSameCrewAndState` ne tenait plus (une entité debout sur un engin n'est plus dans `Assembly.carried()` aux instantanés du 25/12, A/B sur le jar du 18/12 : portée à chaque tick) : essai rendu indépendant de ce portage (l'engin est tenu en altitude), demande D9 à AxionEngine ; passes sur le pin final, mini PC : moteur 219 essais (1ʳᵉ passe : 218, `FlightGameTests.aCraftFliesInChunksNobodyForced` a fait 874,7 m pour plus de 1 000 exigés ; rejoué seul trois fois de suite : 1 544,7 m à chaque fois, vert ; 2ᵉ passe complète : 219 sur 219, cet essai y a fait 1 124,8 m), `-PaxionOff` 219 sur 219, exemple 15 sur 15, `-Palone` 3 sur 3 |
| 5 | Chunks tenus (L21) : `ChunkHoldService`, registre `HoldLedger`, billets `ForgeChunkManager` posés `chunks.laidPerTick` par tick, validateur de chargement, `RegionService.keepLoaded`, `/space holds`, réglages `chunks.*` | fait le 25/12 : essais rouges avec des coquilles (JUnit 21 sur 22, jeu 15 sur 16) puis verts ; 15 + 7 essais JUnit, 16 essais `ChunkHoldGameTests` ; `build listTemporary` vert (4 `@Temporary`) ; passes : moteur 235 sur 235 (219 + les 16 de `ChunkHoldGameTests`, à la première passe, `FlightGameTests.aCraftFliesInChunksNobodyForced` et `ChunkWaitGameTests` verts), `-PaxionOff` 235 sur 235, exemple 15 sur 15, `-Palone` 3 sur 3, JUnit du cœur par `build` (dont les 22 essais `holds`) ; écarts dans « Tâche 5 » du plan : `ticking` suit la sémantique de Forge (les entités tournent aussi sans lui), un chunk tenu garde ses voisins chargés, `unload` refusé pour un monde qui a des prises, valeurs par défaut des plafonds et `laidPerTick` non mesurées |
| 6 | Protection contre les machines et les claims (L28, L59) : faux joueurs jugés comme machines (`Access.fakePlayer`, `MachineOwners`), `RegionService.mayChange`, trémies (`RegionType.ITEMS`, `HopperBlockEntityMixin`), `protection.priority`, ordre avec les claims documenté, rétention d'un faux joueur mesurée | fait le 25/12 : 16 essais `MachineProtectionGameTests` (13 rouges avec des coquilles, 2 rendus rouges par neutralisation, verts avec le code), passe complète 251 / `-PaxionOff` 251 / exemple 15 / moteur seul 3 ; non vérifié avec un vrai mod de claims ni sur un jar réobfusqué ; `protection.priority` NORMAL ou LOWEST : décision de Killian |
| 7 | Constructions : format `.bp` (`core/blueprint`), capture étalée verrouillant la zone (`CaptureJob`, `StructureLocks`), import et export des NBT vanilla, `/space structure`, `structures.*`, `RegionType.mayCapture` fait le 26/12 : 67 essais JUnit du cœur (rouges avec des coquilles : 61 en échec, puis verts), 12 essais `CaptureGameTests` (le rouge côté jeu n'a pas été vu, le code étant écrit avec les essais ; premier lancement 8 verts et 4 en échec, dont un vrai défaut corrigé : note de plan refusée seulement à l'écriture) ; `build listTemporary` vert (4 `@Temporary`), cœur 324 essais, moteur 263 sur 263, exemple 15, `-Palone` 3 ; **`-PaxionOff` : 262 sur 263**, `MachineProtectionGameTests.priorityIsConfigurable` (tâche 6) tombé une fois (« the priority was not taken: HIGHEST »), 20 sur 20 rejoué seul, passe complète non rejouée (lanceur en file plus d'une heure) : à rejouer ; écarts dans « Tâche 7 » du plan : engins refusés (coque hors zone non vue), vide ≠ air, réglages `structures.*` non mesurés, `blocksPerTick`/`jobsPerOwner`/`maxQueued` et la cause `eriniumspace:structure_job` à la tâche 8 |
| 8 | Pose, déplacement et retour arrière des constructions (L29) : `StructureService.place/move`, `PlacementRequest`, `MoveRequest`, `StructureResult`, événements `StructureStartEvent` / `StructureProgressEvent` / `StructureEndEvent`, journal d'annulation forcé avant chaque lot (`UndoJournal` du cœur, `PlacementJob`, `Undo`, `RecoveryJob`), `structures.blocksPerTick` / `jobsPerOwner` / `maxQueued`, cause `eriniumspace:structure_job` | fait le 26/12 : 40 essais JUnit du cœur (rouges avec des coquilles : 38 sur 48 en échec, puis verts), 24 essais `PlacementGameTests` ; **le rouge côté jeu n'a pas été vu avant le code** (écrit avant les essais), obtenu après coup par neutralisation (journal avant écriture, reprise, restauration, verrou, limites : vus rouges ; rotation des entités et retrait du bloc d'entité : **pas** vus rouges seuls) ; `build listTemporary --rerun-tasks` vert (4 `@Temporary`), cœur 364, moteur 287 sur 287, `-PaxionOff` 287 sur 287, exemple 15, `-Palone` 3 ; mesure d'une pose de 100 000 places dans « Tâche 8 » du plan (1,0 à 1,8 ms par tick, un pas de 10 à 22 ms à la fin de chaque travail, probablement l'écriture du registre des prises) ; réglages de départ **non mesurés** ; non vérifié : journal peu compressible, mémoire d'une grande pose, serveur réel sous charge ; pas de commande `/space structure place` ; **relecture indépendante du 26/12 traitée** (défauts B1, B2, I1 à I6 vus rouges sur l'ancien code, 21 essais en échec sur 40, puis corrigés : journal gardé jusqu'à la sauvegarde des mondes, retour arrière complet, joueurs et entités d'un déplacement ; détail et limites restantes dans « Tâche 8 : après relecture » du plan) ; passes finales : cœur 366, moteur 305 sur 305, `-PaxionOff` 305 sur 305, exemple 15, `-Palone` 3 ; fenêtre résiduelle de durabilité (latence de l'`IOWorker`) **non mesurée** |
| 9 | Univers procédural (M21) : `SystemGenerator`, `ProceduralService`, cellules de galaxie (`GalaxyGrid`, `CellSeed`, `RealizedCells`), couche « procédural » la plus basse de `BodyLayers`, `LiveUniverse.procedural/materialize`, `universe.seed`, `procedural.*`, `/space procedural` | fait le 27/12 : 36 essais JUnit du cœur de plus (402 sur 402 ; **rouge seulement de compilation**, pas vu en échec d'assertion), 9 essais de jeu (`ProceduralGameTests` 8 + mesure) ; `build listTemporary --rerun-tasks` vert (4 `@Temporary`), moteur 314 sur 314, `-PaxionOff` 314 sur 314 (mini PC), exemple 15 et `-Palone` 3 (passés sur le même code principal, mini PC) ; mesure : remplacement de la couche engendrée 33,6 ms (1 000 corps) et 127,6 ms (5 000), une valeur chacune ; réglages de départ **non mesurés** ; non vérifié : générateur retiré en cours de partie, très grand univers, balayage à la seconde sous charge |
| 9 bis | Pin AxionEngine `20261226.092924` (ABI 79, AXION-40) | fait le 27/12 : `build listTemporary` vert, aucun défaut de compilation ; **aucun `@Temporary` remplacé** : D5, D6, M11 et M13 n'ont pas de fonction nouvelle vérifiée dans l'API de ce pin (roues rétractables, réservoir largable, vitesse jusqu'à 1000 m/s n'y changent rien pour nous) ; à relire au prochain pin |
| 9 ter | Pin AxionEngine `20261227.130226` (api -261, mod -254, master `995bc4ac`, CAP-107 ; ABI 79, AXION-40 inchangés) | fait le 27/12 (`c1e1ee6`) : `build listTemporary --refresh-dependencies` vert, `@Temporary` = 4, aucune source publique changée (`git diff --stat` vide), donc D5, D6, M11, M13 sans fonction nouvelle ; **mais `FlightGameTests.aCraftFliesInChunksNobodyForced` échoue sur ce pin dans les passes larges** (moteur complet 360 essais, deux fois ; groupe de 73 essais une fois : « made only 15 m … speed 0.0 », AxionEngine journalise R-649 « tenue … le chunk devant elle ne suit pas encore d'entité » à 299 m/s) et **passe sur l'ancien pin** dans la même passe (1 511 m) ; seul ou à deux essais il passe sur les deux (1 544,7 m, 10 répétitions chacun) ; signalé à la session AxionEngine ; l'ancien pin n'est plus récupérable que du cache du mini PC (Maven ne garde que le dernier instantané) : pas de retour en arrière |
| 10 | Surfaces à la demande (M22, L63) : `SurfaceService`, états `GENERABLE`/`GENERATED`/`MODIFIED`, `SurfaceProvider` + `eriniumspace:template`, `Surfaces` (approche, départ, déchargement au repos), champs `template/seed/clock/weather/provider/keep_loaded`, `/space surface` | fait le 27/12 : `build listTemporary` vert (4 `@Temporary`, JUnit du cœur 413 essais, 0 échec), `All 14 required tests passed` (`SurfaceGameTests` + `SurfaceInternalsGameTests`, mini PC 06:31), `-PaxionOff` 3/3 ; rouge **par neutralisation** (10/17 JUnit, 13/14 jeu), pas avant le code ; détail dans « Tâche 10 » du plan ; **relecture indépendante du 27/12 corrigée** (I1 à I5, M1 à M9, essais manquants) : voir « Tâche 10 : après relecture indépendante » du plan |
| 11 | Exemple, documentation, mesures, passe complète, film | **fait** le 27/12 (clôture l'après-midi) : `StructureService.register` (plan fait par du code, rouge par assertion avant le code) et `Sites` (astéroïdes, épaves) posés par le service, essais `theAsteroidIsBuiltByTheStructureService` (rouge par assertion avant le code, 75 ticks de pose) ; rouge propre de la plate-forme par neutralisation de `PlacementJob` ; serveur dédié réel (démarrage 36 à 46 s, monde de planète créé à la demande, arrêt brutal pendant une pose puis redémarrage 28 s : pose défaite depuis le journal, monde rouvert avec son bloc, `/space check` propre) ; coût d'une surface à la demande mesuré (création à froid 737,9 ms dans un tick, réouverture 19,7 à 31,2 ms, charge machine non mesurée) ; film `Lot 3 - Mondes.mp4` (75,8 s, défauts dits dans le plan) ; passe complète : build + `listTemporary` 4 `@Temporary`, JUnit 447 sur 447, moteur 347 / `-PaxionOff` 347, exemple 21 / `-PaxionOff` 21, `-Palone` 3. Valeurs de la décision L : aucune changée, aucune validée par mesure de coût. **Non vérifié** : vrai client sur serveur dédié, pluie de Cinder à l'œil (assombrissement seulement), chunk tenu loin de tout joueur filmé, défauts du skiff du lot 2 |

Décisions de Killian le 26/12 (questions des tâches 5 et 6, toutes trois conformes à ce qui est livré) :
`protection.priority` reste `NORMAL` (la valeur n'est toujours pas mesurée avec un vrai mod de claims) ; un monde qui porte des
chunks tenus ne se décharge pas (`DimensionService.unload` refusé, `remove` les libère) ; les faux joueurs d'un mod de machines
sont rendus par ce mod, le moteur n'en fabrique pas et le documente.

## Lot 4 : environnement et événements (`docs/superpowers/plans/2026-12-27-lot-4-environnement-et-evenements.md`)

Plan rédigé le 27/12 (L07 L23 L24 L34 M01 M02 M04 M05 M06 M07 M19 M20 ; fournisseur d'environnement prêt pour AxionEngine = M5b). Le lot ajoute **un** `@Temporary` (gravité radiale, CAP-66) : compte 4 → 5.

| Tâche | Contenu | État |
|---|---|---|
| 1 | Sondes Minecraft/Forge (gravité des créatures, `LivingBreatheEvent`, objets, météorite vanilla) et AxionEngine à l'épingle (zones, plafond de 64, gravité par force) | **fait le 27/12** (voir « Écarts à l'exécution » du plan : P1 à P9, valeurs lues) ; deux corrections au plan (A4 : les zones d'un monde fermé restent chez AxionEngine ; tâche 10 : `hurtMarked` à chaque tic) ; aucun choix D1 à D11 contredit ; `@Temporary` toujours 4 |
| 2 | Cœur : lois de gravité, atmosphère, température, radiation et doses, chaîne de couches, `BodyEnvironment` ; ajout du 27/12 : loi hauteur → altitude | **fait le 27/12** : 46 essais nouveaux (42 cœur, 4 API), tous vus rouges ; `space-core:test` 460 sur 460, `space-api:test` 4 sur 4, `build listTemporary` vert, `@Temporary` 4 ; aucun effet en jeu (rien ne lit encore ces lois) ; écarts au plan notés |
| 2b | Espace lointain : fond noir en vol, planète sous le vaisseau à la sortie (exemple) | **fait le 27/12** : skiff à 1,3 rayon à l'aplomb (13 000 m, essai rouge à 25 000 m sur le côté), 5 essais du skiff et `build` verts ; fond noir **jamais vu** (voir « À voir à la main ») ; D2 corrigée ; `@Temporary` 4 |
| 2c | Espace lointain : recentrage symétrique, après sondes | **fait le 28/12** : sondes (un engin qui plongeait pouvait être perdu), marge de 1 500 blocs sur les côtés et en hauteur, hauteur corrigée d'abord et seule, plancher de la dimension de vol à −2032 ; essais ciblés 125 sur 127 (les 2 rejoués seuls, `twoCraftShareACell…` instable aussi sur la base), `@Temporary` 4 ; rien vu sur un vrai client |
| 3 | `EnvironmentService` et fournisseurs (L07, M01, M04, M05, M06), `/space environment` | **fait le 28/12** : 26 essais en jeu et 1 essai de cœur nouveaux, vus rouges ; ciblés 52 sur 52, `-Palone` 3 sur 3 (PC fixe), `build listTemporary` vert, `@Temporary` 4 ; aucun effet sur les êtres (tâche 6) ; rien vu sur un vrai client |
| 4 | Zones (L23, M07) : registre, entrées et sorties joueur et engin, data pack | **fait le 28/12** : `ZoneService`, `/space zone`, zones de data pack, `ClientSpace.zones()` (protocole 5) ; `GameTests` ciblés 59 sur 59, `Zone` 17 sur 17 sous `-PaxionOff`, `-Palone` 3 sur 3 (PC fixe), `build listTemporary` vert, `@Temporary` 4 ; recherche linéaire (environ 1 ms pour 1 001 zones) ; rien vu sur un vrai client |
| 5 | Volumes étanches, fuites, gravité propre d'un volume (M02, M04) | **fait le 28/12** : `VolumeService`, `AirtightRule`, `VolumeEvent`, zones `eriniumspace:environment_override` de forme `cells`, couche `eriniumspace:zone`, cinq réglages `environment.volume.*` ; 12 essais de cœur et 16 essais en jeu ; `GameTests` ciblés 66 sur 66, `Zone` et `Volume` 33 sur 33 sous `-PaxionOff`, `-Palone` 3 sur 3 (PC fixe), `build listTemporary` vert, `@Temporary` 4 ; rien vu sur un vrai client |
| 6 | Application aux êtres et aux objets (gravité, souffle, température, doses) ; relecture indépendante | **codée le 28/12** : gravité (créatures et objets), chute, souffle, froid, chaleur, vide, radiation et doses, protections et règles de mods, son du vide (client) ; 27 essais `EnvironmentApplyGameTests` (25 vus rouges ; l'essai de coût n'a pas d'assertion, celui de la flèche plantée n'est tombé que sur un code intermédiaire) et 1 essai `-Palone` (vert dès la coquille : le moteur y dort) ; verts 27 sur 27 (PC fixe), ciblés voisins 115 sur 115 (mini PC), `-PaxionOff` 26 sur 26 et `-Palone` 4 sur 4 (PC fixe), cœur 485, API 7, `build listTemporary` vert, `@Temporary` 4 ; **relecture indépendante à faire avant la tâche 7** ; rien vu sur un vrai client |
| 6b | Espace lointain : montée qui s'étire et ciel qui suit l'altitude (loi livrée en tâche 2) | **codée le 28/12** : échelle verticale par engin (`Stretches`), altitude au client (`localAltitude`), ciel et courbure dans l'exemple, Terra déclare sa loi ; `AltitudeGameTests` 11 sur 11, `-PaxionOff` 11 sur 11, exemple 32 sur 32, `build listTemporary` vert, `@Temporary` 4 ; **relecture avec la tâche 7** ; rien vu sur un vrai client |
| 6c | Ciel des planètes : visibilité selon la lumière et l'air, astéroïdes, comètes et stations vus du sol, notre étoile et nos lunes (traînée des météorites en tâche 10) | **faite le 28/12** : loi `eriniumspace:daylight`, `ClientSpace.localSky()`, ciel des sols de l'exemple ; `build listTemporary` vert, moteur ciblé 47 sur 47, exemple 35 sur 35, `@Temporary` 4 ; vu sur captures d'un vrai client (jour, nuit, Luna) ; **relecture avec la tâche 7** |
| 7 | Fournisseur d'environnement pour AxionEngine (M5b) : pont poussé, zones, gravité radiale `@Temporary` ; relecture indépendante | **codée le 28/12** : mondes, surfaces et zones poussés, gravité radiale provisoire, `environment.axion.*` ; `AxionEnvironmentGameTests` 18 sur 18 (17 vus rouges), `-PaxionOff` 18 sur 18, `build listTemporary` vert, `@Temporary` **5** ; air approché à 10,7 % près de la densité au sol ; **relecture indépendante à faire** ; rien vu sur un vrai client ; **relecture indépendante faite et corrigée le 28/12** (11 points et la reprise des scénarios de la tâche 8) |
| 8 | Événements à conditions, conséquences, enchaînements, scénarios, rattrapage par type (L24, L34, M20) | **faite le 28/12** : GameTests ciblés 27 sur 27 (rouge obtenu par neutralisation), exemple 35 sur 35, `build listTemporary` vert, `@Temporary` 5 ; **relecture indépendante faite et corrigée le 28/12 (voir « Relecture indépendante des tâches 8, 9 et 10 » du plan)** ; passe complète à la tâche 11 |
| 9 | Météo spatiale et planétaire (M20, M05, M06) | **faite le 28/12** : activité des étoiles, orages, couche `eriniumspace:solar`, loi `clock_linked`, vent/pluie/mouillé donnés à AxionEngine ; GameTests ciblés 110 sur 110 (7 sur 8 nouveaux vus rouges par neutralisation), `-PaxionOff` 37 sur 37, `-Palone` 5 sur 5, `build listTemporary` vert, `@Temporary` 5 ; rien vu sur un vrai client ; relecture indépendante faite et corrigée le 28/12 (voir « Relecture indépendante des tâches 8, 9 et 10 » du plan) ; passe complète à la tâche 11 |
| 10 | Météorites (M19) ; relecture indépendante | **faite le 28/12** : service, lois remplaçables, cratère posé comme une construction, impulsion sur les engins, annonce aux clients ; `MeteorGameTests` 17/17 (et `-PaxionOff` 17/17), `-Palone` 6/6, `build listTemporary` vert, `@Temporary` 5 ; rouge par neutralisation (6/7 cœur, 14/17 jeu) ; tic du choc 22 à 26 ms à chaud (16 à 121 au premier) ; rien vu sur un vrai client ; **relecture indépendante faite et corrigée le 28/12 (voir « Relecture indépendante des tâches 8, 9 et 10 » du plan)** ; passe complète à la tâche 11 |
| 11 | Exemple, documentation (anglais), mesures, passe complète, film `Lot 4 - Environnement.mp4` | **fait le 29/12**, film compris (`Videos\Erinium Space\Lot 4 - Environnement.mp4`, source `space-example/src/film`, scénario `environnement`) : contenu de l'exemple, pesanteur radiale décidée engin par engin (`radialGravityRule`), passes toutes vertes, 8 essais `EnvironmentExampleGameTests`, `MODDING.md`, mesures (« Écarts à l'exécution ») ; serveur dédié non fait (EULA) ; vu sur un vrai client solo par le film. Restent : la pluie planétaire ne se voit nulle part (biomes sans précipitations sur Cinder et Luna) ; dans la scène des vaisseaux lointains la vue fait un demi-tour d'environ 4 s, reproductible, coupé au montage (cause probable : le `look` du scénario sur la vue d'un siège, non vérifiée) ; poussière visible mais discrète |
| 12 | Frein de l'atmosphère sur les engins en vol (demandé par Killian le 29/12) : zones d'air par case de vol, `AtmosphereDragRule`, `environment.axion.atmosphereDrag` | **fait le 29/12** : 4 essais `AtmosphereDragGameTests` vus rouges puis verts ; skiff de l'exemple corrigé (traînée plafonnée, sinon il ne sortait plus de l'atmosphère) ; détail et passes dans le plan (« Ajout après le lot ») ; rien vu sur un vrai client |

Décisions prises en l'absence de Killian pour ce plan : D1 à D11 du plan (application aux créatures `AUTO`, pas de dégât par défaut, météorite = entité vanilla, gravité radiale provisoire, son dans le vide en réglage client). Quatre questions non bloquantes sont posées dans le plan.

**27/12, Killian** : pas d'empilement de dimensions en Y ; les six corrections de
`docs/superpowers/specs/2026-12-27-analyse-espace-lointain.md` sont ajoutées au lot 4 (section « Espace lointain » du plan),
avec la loi hauteur → altitude fixée avant la tâche 2.

**28/12, Killian** : « je t'autorise à utiliser le pc fixe et mini pc en respectant le verrou jusqu'à nouvel ordre ». Le
mini PC reste le lieu normal ; sur le PC fixe, même lanceur et mêmes règles, depuis une copie locale hors de `M:`.

**28/12, Killian** (rapporté par la session coordinatrice) : après la vidéo « Atterrissage et pesanteur », la loi
d'altitude de Terra est **validée telle quelle**, chute d'un engin longue puis brutale comprise. Rien à changer au code.

**28/12, Killian** (rapporté par la session coordinatrice, pendant la tâche 9) : « jusqu'à nouvel ordre, utilisation du
mini pc uniquement, on lâche le fixe ». **Remplace l'autorisation du PC fixe ci-dessus** : plus aucun build, essai, jeu
ni film sur le PC fixe ; si le mini PC est pris, attendre son tour par le lanceur. Git sur `M:` (commit et push depuis le
PC fixe) inchangé. La tâche 9 n'avait rien lancé sur le PC fixe.

**29/12, Killian** (rapporté par la session coordinatrice, pendant la tâche 11) : « autorisation d'utiliser le PC fixe et
minipc en respectant le verrou jusqu'à nouvel ordre avance en autonomie ». **Remplace « mini PC uniquement » ci-dessus** :
les deux machines, toujours par le lanceur commun et sa file ; sur le PC fixe depuis une copie locale hors de `M:`, retirée
à la fin. Les mesures et essais de la tâche 11 ont tourné sur le mini PC ; les deux dernières passes du moteur sur le
PC fixe (mini PC pris par les mesures d'une autre session).

### Tâche 11 : plan (28/12, un agent sans le film, qui est à un autre)

1. Contenu de l'exemple : environnement de Terra, Luna et Cinder ; zones de data pack (ceinture de radiation en coquille
   autour de Cinder, nébuleuse dans le premier compartiment de vol, gravité réduite sur Cinder) ; casque étanche, règle
   d'avertissement, fournisseur d'orage, loi solaire ; air des stations, cabines et pont ; orage, alerte puis pluie de
   météorites ; `/space habitat` ; traînées de météorites, poussière, vaisseaux lointains, ceinture inclinée ; skiff.
2. Essais `EnvironmentExampleGameTests` (les huit du plan).
3. Documentation (MODDING, CONFIGURATION, BESOINS, feuille de route), mesures `-Sensible`, passe complète, serveur
   dédié si possible sans accepter d'EULA, ménage.

## Décisions prises en l'absence de Killian, 28/12

Lot 4, tâche 3 (détail et raisons dans « Écarts à l'exécution » du plan ; option recommandée retenue, rien d'irréversible,
rien n'est publié) :

- Couches du moteur avant celles des mods : `body` -1000, `region` -500, mods 0.
- `EnvironmentQuery.dimension` devient `Optional`.
- Dans l'espace, le vide est dit ; sur une surface sans données, seule la gravité ; ailleurs, rien (lu comme zéro). La
  tâche 6 n'appliquera que ce qui est dit.
- Une loi de rayonnement et de température réglable : `luminosityScale` 1, `starDoseAtOneMetre` 0.
- `/space environment` sans argument reste ouvert à tous ; avec `[pos]`, il demande désormais le niveau opérateur
  (`permissions.operator_level`, 2 par défaut, ou la clé Rank `eriniumspace.command.environment`) : sans cela un joueur
  sondait l'air d'une base ennemie. Décidé avant la tâche 4 (option recommandée), à relire.
- `EnvironmentExposureEvent` reporté à la tâche 6.
- `invalidate()` et `explain(Pose)` ajoutés à l'API ; demandes emboîtées d'un fournisseur limitées à 8.
- Essais joués sur le PC fixe, le mini PC étant pris par une mesure sensible d'une autre session.

Lot 4, tâche 4 (zones ; détail dans « Écarts à l'exécution » du plan) :

- `/space zone list|info` au niveau opérateur, `create`, `remove`, `move` au niveau 3 ; clé Rank `eriniumspace.command.zone`.
- Formes `box` et `sphere` publiques dans `space-api` (`ZoneShapes`), pas dans le cœur.
- `create(Owner, …)` et `Zone.owner()` ajoutés ; `maxPerOwner` 256 (zones possédées), `maxTotal` 4096, 0 = sans limite ;
  pas de clé Rank pour relever la limite d'un joueur.
- `Ref.level(dimension)` pour fixer une zone dans un monde ; une zone autour d'un véhicule posé le suit dans son monde.
- Zones de data pack en lecture seule, non comptées.
- Rien n'est sauvegardé de qui est dedans : après un redémarrage, on entre à nouveau.
- Une zone autour d'un astre ou d'un véhicule n'empêche pas de le retirer.

Lot 4, tâche 5 (volumes étanches ; détail et raisons dans « Écarts à l'exécution » du plan) :

- Dehors = à ciel ouvert, hors des hauteurs du monde ou chunk non chargé ; au-delà de `maxBlocks`, non étanche. Dans une
  dimension à plafond (Nether), seule la limite de blocs arrête le balayage.
- Réparé, un volume retrouve sa pression aussitôt (un mod qui fait payer l'air le libère à `LEAKING`).
- Une fuite fait tomber pression puis composition et température ; la gravité et le rayonnement du volume restent.
- `leakPerSecond` 10 kPa/s ; `minRecheckTicks` 10 et `blocksPerTick` 20 000 ajoutés aux deux réglages du plan.
- Règles d'étanchéité chaînées (identifiant, priorité, `applies`) au lieu d'une règle unique : deux mods coexistent.
- Un volume ne se déplace pas et ne se reforme pas par `ZoneService` (refusé) ; il se libère.
- Les volumes ne sont pas envoyés aux clients (leurs blocs peuvent être nombreux).
- `Volume` est une interface, avec `cells()` en plus des quatre accesseurs du plan ; `pressurize(Owner, …)`,
  `setEnvironment`, `volumes()` et `leaking()` ajoutés à `VolumeService`.
- Pas de commande `/space volume` (le plan n'en prévoit pas) : seuls les mods pressurisent.
- Essais joués sur le PC fixe (copie locale), le mini PC étant pris par une mesure sensible d'une autre session.

Lot 4, tâche 6 (application ; détail et raisons dans « Écarts à l'exécution » du plan) :

- `AUTO` jugé par grandeur et par lieu (et non pour tout le serveur).
- `EnvironmentRule` reçoit une `Exposure` (risque, valeur, dose, secondes) au lieu d'un nombre.
- Ajouts à l'API : `dose` / `setDose`, `breathableGas` (et réglage `environment.breath.gases`), `ClientSpace.localPressure`, deux tags de types d'entités.
- Seuils de départ, réglables et non éprouvés en jeu : oxygène 10 kPa, froid 273,15 K, chaleur 323,15 K, vide 6,3 kPa, dose au plus 1 000 Sv sans décroissance, 256 sujets et 512 objets par tick.
- L'air n'est refusé que quand c'est certain ; morts-vivants, créatif, spectateur et faux joueurs épargnés.
- La chute suit la pesanteur (réglage `environment.gravity.fallDamage`).
- Objets : seules les choses de Minecraft qui tombent sont poussées ; transformateur d'accès sur `AbstractArrow.inGround`.
- Doses pour les joueurs et les engins seulement ; décroissance appliquée toutes les 10 s.
- Un auditeur de `EnvironmentExposureEvent` qui lève n'annule pas l'exposition.
- Essais de fin joués sur le PC fixe (copie locale retirée ensuite), le mini PC étant pris plus d'une demi-heure par une mesure sensible d'une autre session.
- Son du vide : abonnement du client (protocole réseau 6), rien d'envoyé sans demande ; musique, disques et interface restent.

Ré-épinglage d'AxionEngine du 28/12 (détail dans « Écarts à l'exécution » du plan du lot 4) :

- Épingle api -263 / mod -256 (`f96f9acb`) à la place de `9d3bd062`, à la demande de la session coordinatrice.
- Compilation et moteur complet sur le mini PC ; le reste sur le PC fixe (copie locale retirée ensuite), le mini PC
  étant pris par des mesures sensibles d'autres sessions.
- Mes propres serveurs d'essais figés par l'essai du balayage ont été arrêtés (un sur le mini PC, deux sur le PC
  fixe) ; `-PaxionOff` rejoué sans cet essai, joué à part.
- `AltitudeGameTests` exige désormais que le facteur lu retombe à 1 après le retrait de l'échelle (D10).
- Épingle commitée malgré `aCraftFliesInChunksNobodyForced` en échec hors cadence : l'ancienne épingle échoue pareil
  (3 sur 3 chacune, rejoué seul).
- [x] Corrigé le 28/12 (relecture) : `theSweepNeverExceedsItsBudget` tombe en passe large et laisse 2 000 objets,
  ce qui fige la passe ; attendre un balayage après le réglage et retirer les objets même en cas d'échec.
- [ ] Non mesuré : les forces du contrôleur du skiff sur un engin tenu devant un chunk (R-649).

### Lot 4, tâche 6b (montée étirée et ciel)

- **Une cause, `eriniumspace:altitude`**, posée par engin (`Assembly.setDistanceScale`, axes `ALL`) ; la petite l'emporte
  (AxionEngine) : un mod retient un engin à 1 en posant sa propre échelle de 1. Ajoutés à l'API : `PilotableBody.stretch`
  et `unstretch` (par défaut sans effet), `ClientSpace.localAltitude()` (`LocalAltitude`).
- **Ce que l'engin traîne** (attaché, hors véhicules) est mis à la même échelle, puis la perd une fois détaché : sans cela
  AxionEngine tient l'ensemble à 1.
- **Distances d'approche** : `environment.altitude.clearanceNear/Far` = 16 et 64 blocs, les défauts d'AxionEngine ;
  `tolerance` 0,01 ; redite toutes les 20 tics.
- **Le serveur retire l'échelle à son arrêt**, pour qu'aucun engin chargé ne la garde dans la sauvegarde si le moteur est retiré.
- **Le client reçoit l'astre et le Y d'altitude zéro** (entrée de vue `GROUND`, seulement pour un astre qui porte
  `eriniumspace:environment` et que le joueur voit) : le niveau de la mer d'un monde n'est pas connu du client.
- **Exemple : Terra seule** déclare `eriniumspace:environment` (air 101,325 kPa, hauteur d'échelle 8,5 km, plafond 40 km,
  288 K, loi `near` 50 / `far` 150 / 20 m par bloc). Effet de bord voulu par le plan de la tâche 11 : en `AUTO`, la gravité
  des astres s'applique alors (Luna 1,62 m/s², Cinder 3,7) ; Luna et Cinder n'ont ni loi ni air déclaré ici (tâche 11).
- **Ciel de l'exemple** : assombrissement de 1 000 à 6 000 m, astre sous l'horizon de 1 500 à 5 000 m (valeurs de départ,
  non jugées à l'œil).

### Lot 4, relecture des tâches 2 à 6 (28/12)

- **Une surcharge n'impose que ce qui est dit** : `Environment.says(grandeur)` et `Builder.leaveUnsaid` /
  `composition(Map)` ajoutés à l'API ; `toBuilder()` garde ce qui n'était dit par personne. Conséquence : un volume dont
  les conditions ne disent pas le rayonnement ne protège plus de celui du dehors (avant : 0 imposé).
- **Fuite sans pression dite dehors** : pression, température et composition ne sont plus dites dès la fuite (option
  retenue plutôt que « fuir vers le vide », qui inventait un vide dans un monde de Minecraft).
- **Retrait d'un monde refusé** (`IN_USE`) tant qu'une zone créée en jeu ou un volume y est fixé, et un monde de planète
  n'est pas repris dans ce cas : rien n'est effacé en silence. Les zones des data packs ne comptent pas.
- **Zones de surcharge cachées aux clients** sauf données `"visible": true` (défaut choisi : la forme dit où est une base).
- **Borne de la correction de pesanteur** : `environment.gravity.maxSpeed` 10 blocs/tick (une vitesse déjà plus grande
  est laissée) ; **dose après la mort** : `environment.radiation.resetOnRespawn`, `false` par défaut (comportement
  inchangé) ; un retour de l'End vivant n'est pas une mort.
- **`/space zone list`** : 10 zones par page ; cellules dites par leur nombre, longues valeurs coupées.
- **HUD de l'exemple** : altitude sur la surface d'un astre, distance **à la surface** (et non au centre) ailleurs.

### Lot 4, tâche 6c (ciel des planètes)

- **La loi de visibilité est nommée par l'astre** (champ `sky` de `eriniumspace:environment`, comme la loi d'altitude) ;
  la loi du moteur est `eriniumspace:daylight`. Planchers en réglage client : 0,25 (planètes et lunes), 0 (le reste).
- **La pluie ne cache que ce que l'air porte** (`1 − pluie·air`) : un monde sans air reste à 1.
- **Le ciel des sols tourne avec l'heure du monde** (étoile à la place du soleil du jeu, observateur à l'équateur) : la
  lumière, les phases et les places s'accordent. Pas de jour propre par planète au-delà de l'horloge de son monde.
- **L'exemple remplace le ciel de `minecraft:overworld`** (Terra), rend celui du jeu hors d'un astre connu ; réglage
  `sky.replaceSunAndMoon` (`true`) pour le garder.
- Sans `BodyEnvironment`, `localSky()` est vide : tout est visible (Luna et Cinder aujourd'hui, tâche 11).

### Lot 4, tâche 7 (environnement donné à AxionEngine)

- **Zones cachées aux joueurs non données à AxionEngine** par défaut (`environment.axion.hiddenZones`) : il les envoie
  aux clients.
- **Surfaces poussées aussi**, avec la pesanteur du sol ; deux surfaces d'un même monde qui diffèrent : rien.
- **Air d'une surface** : une seule exponentielle qui part de la densité du sol, choisie pour que son plus grand écart
  soit le plus petit (hauteur d'échelle 794 blocs pour la loi de l'exemple).
- **Zones accrochées à un engin ou à l'espace non données** (elles tireraient sur leur propre coque) : demande `D13`.
- **Gravité radiale** activée par défaut (`environment.axion.radialGravity`), comme le plan. **À savoir** : dans un
  monde de vol le skiff de l'exemple n'est plus en vol stationnaire près d'un astre, il tombe doucement vers lui
  (son contrôleur lit une gravité nulle).

Lot 4, relecture de la tâche 7 (détail dans « Écarts à l'exécution » du plan ; option recommandée, rien d'irréversible) :

- **Zones de cellules jamais données à AxionEngine**, même visibles : un engin ne sent une pièce pressurisée que si un
  mod déclare par-dessus une zone boîte ou sphère.
- **La radiale se tait aussi devant une région** qui dit la pesanteur, pas seulement une zone. Là où la zone n'a pas été
  donnée à AxionEngine (cachée, cellules, point de l'espace), l'engin n'a alors ni l'une ni l'autre.
- **`EnvironmentProvider.applyToWorld`** : un fournisseur existant ne touche plus les mondes entiers tant qu'il ne
  l'écrit pas (rien n'est publié).
- **Vent d'un autre mod dans un monde de vol** : il passe avant notre vent nul.
- Réglages neufs : `environment.axion.radialSampleTicks` 5, `events.scenarioRetrySeconds` 30 (attente, pas d'abandon ;
  non gardée après un redémarrage).

Lot 4, tâche 8 (événements ; détail dans « Écarts à l'exécution » du plan) :

- Condition fausse : l'événement n'a pas lieu (abandonné, compté, raison `CONDITION` pour une demande), pas reporté.
- La condition d'un enchaînement est jugée à la fin du premier ; rien que des données en attente.
- Scénarios : un seul en cours par identifiant, **aucun ne démarre seul** (API ou `/space scenario start`) ; à décider
  s'il faut un démarrage automatique.
- Départs : `events.maxActive` 16, `maxChainDepth` 8, `maxPending` 256, `tickSeconds` 1, `restartGraceSeconds` 30
  (non éprouvés en jeu).
- Au redémarrage, les événements en cours échappent 30 s à leurs conditions de durée.

Lot 4, tâche 9 (météo ; détail dans « Écarts à l'exécution » du plan) :

- Activité = loi de l'étoile + le plus fort orage en cours (les orages ne s'ajoutent pas entre eux), bornée à [0 ; 1] ; les
  orages survivent à un redémarrage.
- Le moteur seul ne change rien : activité 0, `radiationGain` 1 (sans effet tant que `starDoseAtOneMetre` vaut 0),
  `temperatureKelvins` 0 ; une étoile calme ne dit rien.
- Réglages par étoile dans la liste `weather.solar.stars`.
- `SolarLaw` dans `core/environment` ; `core/weather` reste interne.
- Pluie et mouillé d'un monde donnés à AxionEngine par une zone de toute la dimension (`weather.axionEngine`, `true`).
- Pas d'ombre portée (M05 : jour et nuit seulement) ni de condition d'activité solaire dans les scénarios JSON.

Lot 4, tâche 10 (météorites ; détail et raisons dans « Écarts à l'exécution » du plan) :

- Le moteur ne fournit ni bloc ni particule par défaut : une météorite sans apparence déclarée vole sans rien montrer
  (rien de contenu dans le jar) ; `/space meteor spawn` exige un bloc.
- États de fin `BURNED` (consumée) et `CANCELLED` en plus des quatre du plan.
- Un mod déclare sa propre trajectoire et sa propre loi de cratère (`meteorTrajectory`, `meteorCrater`) ; la protection
  des régions est appliquée par le moteur au plan de n'importe quelle loi.
- Les blocs à données (coffres, machines) restent dans le cratère (`meteors.destroyBlockEntities` faux) : leur contenu
  serait perdu.
- `meteors.maxPerChunkRadius` 3 = au plus 3 en vol à `meteors.areaChunks` (8 chunks) les unes des autres.
- Une météorite ne charge jamais un chunk : abandonnée quand son trajet demande les blocs d'un chunk absent ; au-dessus
  du haut du monde, elle vole sans chunk.
- Là où l'environnement ne dit ni pesanteur ni pression, celles de la Terre (`unsaidGravity`, `unsaidPressureKpa`).
- Un engin touché arrête la météorite par défaut (`setConsumed(false)` pour qu'elle continue) ; portée 4 blocs autour de
  la place de l'engin, pas de sa forme.
- L'annonce aux joueurs : toute la dimension, sans limite de distance, une position toutes les 20 tics
  (`meteors.announce`, `announceTicks`) ; protocole réseau 6 → 7 (le client doit être à la même version que le serveur).

Lot 4, tâche 11 (exemple, documentation, mesures ; le film est à un autre agent). Détail et chiffres dans « Écarts à
l'exécution » du plan.

- **Amortissement du skiff : retiré de la définition** (`linear_damping` 0,02 → 0). Dans l'espace plus rien ne le
  freine ; sous une pesanteur son contrôleur rend la même assistance (2 % de la vitesse par seconde), dans un gaz sans
  pesanteur une traînée (½ρv², C_dA 4 m²), et le pilote automatique laisse filer quand il n'a rien à corriger. Mesuré
  (mini PC, même essai Terra → Luna) : 7 760 tics et 6,46 L avant, 7 684 tics et **2,76 L** après.
- **Terra a une composition** (oxygène et azote de l'exemple) : à 15 000 m, l'altitude des stations, l'air ne se respire
  plus et la pesanteur est faible. Les stations, cabines et ponts **disent donc leur air et 9,81 m/s²** (réglage
  `stationGravity` de l'exemple).
- **Luna et Cinder sont sans air respirable** : il faut le casque de l'exemple (`eriniumspace_example:space_helmet`, fer
  et vitre), qui protège aussi du rayonnement, du froid et un peu du chaud. Il redonne le souffle par
  `LivingBreatheEvent` en priorité basse : rien n'a été ajouté au moteur.
- Valeurs de l'exemple, **choisies et non équilibrées** : orage 1,8 Sv/h (moins le bouclier), une pluie de 5
  météorites pendant 30 s ; en moyenne, alerte (1 min) toutes les 2 h 30 et orage (5 min) toutes les 1 h 30.
- Zones de l'exemple : ceinture de 3,6 Sv/h en coquille de 9 à 30 km autour de Cinder, nébuleuse de 250 blocs dans le
  monde de vol en (-900, 128, -900), pesanteur 1,0 m/s² sur un coin de Cinder. Ceinture d'astéroïdes du soleil inclinée
  de 0,6 rad.
- **Étape 4 (serveur dédié) non faite** : aucun dossier d'essai du mini PC n'a d'EULA acceptée et je n'en accepte ni
  n'en copie aucune. Commande pour la personne qui l'accepte : `tools\serveur-dedie.ps1 -AcceptEula` (mini PC).

## Décisions prises en l'absence de Killian, 27/12

Prises par la session qui a mené les tâches 10 et 11 pendant que Killian dormait (choix recommandé retenu à chaque fois ; à relire
à son réveil, aucune n'est irréversible) :

- **Matérialisation procédurale** : balayage chaque seconde de ce dont on se sert (tâche 9), au lieu d'un déclenchement par
  événement.
- **Tâche 10, `unloadable`** : `SurfaceState.unloadable` dit « rien ne retient ce monde » ; le délai d'inactivité
  (`dimensions.unloadIdleSeconds`, 600 s par défaut, 0 = jamais) ne vaut que pour le déchargement **automatique** ; un
  `SurfaceService.unload` explicite agit tout de suite si rien ne retient le monde.
- **Tâche 10, approche d'un engin** : détectée par `Surfaces.watch` (chaque seconde, `surfaces.prepareFactor` fois le rayon de la
  surface, 3 par défaut, « valeur de départ » non mesurée), pas dans le balayage de `Atmospheres`.
- **Tâche 10, lois déclarées** : appliquées à un monde de data pack seulement si son enregistrement n'a pas déjà de loi (une loi
  posée par un opérateur ou un mod n'est pas écrasée) ; retirer le champ ensuite ne retire pas la loi.
- **Tâche 10, états** : jamais oubliés quand un astre disparaît (un mod absent ne doit pas faire perdre un `MODIFIED`).

Tâche 11, session de clôture (27/12, Killian absent) :

- **API générique ajoutée : `StructureService.register(Id, Blueprint)`.** La consigne demandait de passer `Sites` par `StructureService` ; le service ne posait que des plans venus d'une capture ou d'un import, et un lieu fabriqué en code n'avait pas de plan. Plutôt qu'écrire un fichier à la main côté exemple (ce qui aurait laissé le moteur sans moyen pour un mod), le moteur accepte un plan bâti par `Blueprint.builder`. Réversible : une fonction de plus dans l'API, rien d'autre ne l'appelle que l'exemple.
- **Arrivée sur un lieu différée de la durée de la pose** (75 ticks mesurés pour un astéroïde) : le joueur ne quitte la navette qu'une fois le travail `DONE` (`Sites.whenReady`) ; si la pose échoue, un message dit que le lieu a disparu et le joueur reste à bord. Un astéroïde déjà bâti ne se rebâtit pas ; un lieu dont la pose a été interrompue (drapeau `Pending`) se refait à la visite suivante.
- **Plan effacé après usage** (`delete`) : un lieu n'a pas de fichier de plan qui traîne ; au besoin le moteur le refait de la graine.
- **Commandes d'exemple `/space base capture|place|cancel|forget`** (permission 2) : elles ne servent qu'au film et à la démonstration ; rien dans le moteur.
- **Valeurs de la décision L laissées telles quelles** : les mesures de coût (création 0,7 s à froid, réouverture 20 à 30 ms) ne tranchent pas entre 300 et 900 s d'oisiveté ni entre 2 et 5 rayons d'approche ; changer une valeur sans mesure de ce qui la justifie (vitesse des engins, mémoire d'un monde chargé réelle) serait aussi arbitraire que la garder.
- **Serveur dédié** : essayé sans client (commandes de la console), parce qu'un vrai client sur la même machine passait par la session ouverte et le film ; à refaire avec un client si Killian veut juger la sensation.

Après la relecture indépendante de la tâche 10 (27/12, session de correction, Killian absent) :

- **I1, joueur déconnecté dans un monde déchargé** : le moteur **rouvre** le monde de sauvegarde du joueur à `PlayerEvent.LoadFromFile` (avant que Minecraft cherche le monde) ; ce qu'il ne peut pas rouvrir (monde retiré, mod absent) retombe sur le déplacement vers l'apparition d'avant. Un lit d'un monde déchargé : le monde est rouvert à la mort du joueur (préchargement) et `Transits.toRespawn` rouvre sinon. Le comportement de Minecraft n'est **pas lu dans ses sources** (absentes ici ; seul le correctif de Forge a été lu) : la preuve est un essai de vraie connexion, rouge quand l'ouverture est neutralisée.
- **I2, plafonds** : `surfaces.evictWhenFull` **vrai par défaut** (décharger un monde de surface oisif et libre plutôt que refuser quand `dimensions.maxLoaded` est atteint ; jamais un monde retenu) ; `surfaces.reclaimUnvisited` **faux par défaut** (retirer un monde `GENERATED` que personne n'a jamais visité ni modifié pour tenir sous `dimensions.maxCreated` : détruit un dossier, même mis de côté, donc réservé à qui l'allume) ; « visité » est écrit dans le magasin (format 2) ; un enregistrement du format 1 compte comme visité (prudence). `evictGraceSeconds` (30) protège un monde touché récemment.
- **I3, chemin chaud** : index des astres par dimension dans `Universes` (`bodiesIn` en O(1)) ; `Atmospheres.tick` passe par les mondes chargés, pas par tous les astres. Mesures dans le plan.
- **I4** : un déchargement accepté est rejugé à son exécution (veto) ; un `prepare` du même tick défait un déchargement en attente.
- **I5** : le déchargement au repos ne vise que les mondes dont **toutes** les surfaces ont un modèle ou un fournisseur (le code était plus large que la documentation ; le code est corrigé, la documentation était juste). Un `unload` explicite reste permis pour tout monde créé.
- **M2** : un `DimensionService.remove` explicite d'un monde `MODIFIED` n'est **pas** refusé (c'est un ordre d'opérateur) ; ce que le moteur ne fait jamais, c'est le retirer ou le regénérer de lui-même ; `MODIFIED` est écrit durablement (écriture forcée).
- **M5** : `surfaces.watchTicks` (20) et `surfaces.retrySeconds` (30) remplacent les deux constantes ; **M8** : la signature des lois déclarées est notée au magasin, une loi retirée par un opérateur n'est reposée qu'au changement de la déclaration.

Après la relecture indépendante de la tâche 11 (27/12, session de correction, Killian absent ; à relire à son réveil, aucune décision n'est irréversible) :

- **I4, les durées des prises de chunks passent en secondes RÉELLES** (`ChunkHolds.now()` = `System.currentTimeMillis()/1000`, plus l'horloge de l'univers). Raison : une prise est une ressource du serveur (un chunk chargé), pas un événement du monde ; à la cadence ×300 d'un voyage, la prise de 120 s de l'exemple durait 0,4 s et celle de 3 600 s d'un travail du moteur 12 s, et un `skip` ou un rattrapage de l'horloge la libérait d'un coup. Pas de changement de format de fichier ; les prises d'une sauvegarde qui date d'avant ont une échéance en secondes d'univers (le plus souvent échue à la première vérification : libérées, ce qui est le comportement sûr d'une prise sans propriétaire). Le moteur n'est pas publié ; `ChunkHold.expiresAt` et `ChunkHoldRequest.lifetime` le disent.
- **I2, refus qui passent et refus définitifs** : `OVERLAP`, `LIMIT_REACHED`, `BUSY`, `UNREACHABLE` sont des refus qui peuvent passer (une zone tenue par un autre travail, un plafond atteint, un chunk pas encore là) : le lieu attend, jusqu'à une échéance en temps réel, `siteBuildWaitSeconds` (réglage de l'exemple, **30 s** par défaut, « valeur de départ » non mesurée), puis il est abandonné ; tout autre refus (`TOO_LARGE`, `IN_USE`, `NOT_ALLOWED`, `UNREADABLE`, `NEWER_DATA`…) l'abandonne tout de suite. Abandonner efface région, plan et prise, et prévient les visiteurs qui attendent.
- **I3, restes d'un arrêt brutal** : l'exemple efface, au premier tick d'un serveur et chaque minute, les plans `eriniumspace_example:site/*` qui n'appartiennent à aucun lieu en train de se bâtir, et les prises `building eriniumspace_example:site/…` sans lieu ; un lieu qui expire efface aussi son plan. Piège d'API documenté dans `docs/MODDING.md` : un plan enregistré **vit jusqu'à `delete`**.
- **M5, serveur dédié** : `-AcceptEula` est un paramètre explicite (jamais par défaut, jamais copié d'un autre projet) ; `-Dir` est refusé s'il n'est pas `C:\srv\qa-transient\ModSpatial-QA-*`. **Le script réécrit n'a pas été lancé** (accepter l'EULA est l'acte de Killian) : à lancer par lui ou avec son accord, `-AcceptEula` en main ; la reprise `Pending` est couverte par un essai de jeu en attendant.
- **M3, `/space base cancel`** n'annule que les travaux de celui qui l'a tapé (la console a les siens) et la liste est vidée à l'arrêt du serveur.
- **Commande d'exemple `/space site build`** (permission 2) ajoutée pour le script du serveur dédié : elle visite le premier astéroïde de la ceinture du soleil comme une navette, sans rien de plus.

(Réglé le 29/12 : la cause était la relecture du fichier de réglages, corrigée dans l'essai.) À rejouer (tâche 7) : passe complète `-PaxionOff`, où `MachineProtectionGameTests.priorityIsConfigurable` a échoué une fois
sur 263 (« the priority was not taken: HIGHEST », vert seul ×20).

## Constaté

- Le serveur GameTest de 1.20.1 charge les dimensions de datapack (`eriniumspace:space`), constaté le 17/12.

## Serveur dédié, jars construits (17/12)

Moteur + AxionEngine 1.0.0-20261217.063803-224 + exemple, un vrai client connecté :

| Passe | `/space stats` et `/space check` |
|---|---|
| Première partie | 5 astres (dont la petite lune ajoutée en jeu), 1 objet, 2 régions, 1 véhicule, 1 événement, aucun problème |
| Redémarrage | les mêmes nombres, l'heure a avancé |
| Exemple retiré | le monde ne se charge pas : Minecraft ne relit pas `level.dat` sans les dimensions, biomes et réglages de bruit de l'exemple |
| Exemple retiré, ses dimensions gardées par un data pack | le monde se charge, le moteur dort (plus rien ne le déclare) et ne touche à rien |
| Exemple remis | tout est là, mêmes nombres |
| Moteur seul, monde neuf, deux démarrages | « Erinium Space sleeps », pas de commande `/space`, aucune erreur |

## Fin du lot 1 : ce qui a été passé sur le dernier code (17/12)

- Build complet réussi ; moteur 35/35, exemple 9/9, moteur seul 1/1 (`-Palone`, « Erinium Space sleeps »).
  La correction du ciel sans air, faite après, a repassé le build et l'exemple (9/9).
- Films sur un vrai client (ciel, voyage, transit, exploration, serveur dédié), assemblés en
  `C:\Users\killi\Videos\Erinium Space\5-moteur-sans-contenu-et-exemple.mp4`. Ils ont montré deux défauts que
  les essais ne voyaient pas, corrigés puis refilmés : voile blanc figé 35 s en rembarquant depuis une station ou une
  épave (passage dans un même monde), nuages du jeu dans le ciel de Luna.

## Relecture du lot 1 : défauts corrigés (17/12)

Chacun reproduit par un essai tombé avant correction, puis passé : lot abandonné et registres, entités d'une parcelle
rendue, point hors du pavé d'une surface, clés trop longues, distributeurs, blocs tombants, explosions sur les entités,
commandes et astres cachés, envoi réparti sur l'intervalle, confinement après un passage, demandes en rafale, régions
en parcelles déplacées ou rétrécies, boîte posée sur une parcelle à vider, donnée de mod impossible à écrire, vue du
pont gardée après la déconnexion. Dernière passe : build complet (151 essais du cœur), moteur 48/48, exemple 10/10.

Restent :

- un bloc tombant relu du disque en plein vol n'a plus son point de départ : il se pose sans être jugé ;
- un composant d'astre dont le codec ne sait pas s'écrire ferait encore échouer l'envoi (seules les données montrées
  aux clients sont isolées) ;
- `/space check` et le journal des écritures ratées : essayés dans le cœur, pas en jeu ;
- le feu et les blocs tombants quand un autre mod remplace ce code : le message du journal n'a pas d'essai.

## Lot 2 : pont vers AxionEngine (`docs/superpowers/plans/2026-12-17-pont-axionengine.md`)

| Tâche | Contenu | État |
|---|---|---|
| 1 | Épingle, garde de version, sondes | fait ; épingle déplacée le 17/12 au soir (D1 et D3 livrées) |
| 2 | Forme de l'API du pilotage | fait, **non relue** |
| 3 | Repère de vol | fait (rapprochement à 1 000 / 1 500 m, D1 livrée) |
| 4 | Corps AxionEngine d'un véhicule posé | fait |
| 5 | Sièges et équipage | fait |
| Relecture de 1, 2, 4, 5 | Neuf défauts signalés et la forme de l'API (voir « Écarts à l'exécution » du plan) | fait |
| 6 | Zone de vol | fait (essais serveur ; à voir sur un vrai client) |
| 7 | Passages entre mondes, décollage, atterrissage | fait (essais serveur ; à voir sur un vrai client) |
| Relecture de 6 et 7 | Dix défauts (voile resté, note de passage, corps de mod, attaches, orientation, `grounded`, sortie retentée, `maxStep`, coût, qualité des essais) | fait le 18/12 (voir « Écarts à l'exécution » du plan) |
| 8 | Énergie et amarrage (service, événements, commandes, recentrage de groupe) | fait le 18/12 (essais serveur ; `Restored` relu par sondage `@Temporary` D6 ; gestes à voir sur un vrai client) |
| Relecture de 8 | Neuf défauts d'amarrage et d'énergie, plus la cadence de relevé des amarrages (voir « Écarts à l'exécution » du plan) | fait le 24/12 |
| 9 | Exemple qui vole (skiff, pilote automatique, zone de vol, doc `MODDING.md`) | fait le 23/12 sans le film (essais serveur ; voir « À voir à la main : le skiff ») |
| 10 | Film du lot 2 | à faire, après les correctifs de la tâche 8 |

**D1 et D3 livrées** (épingle `203940`, 17/12 au soir) : sièges suivis par `allowSwitch`/`switched` sans
surveillance à chaque tick ; sonde à 500 blocs obligatoire et verte ; rapprochement revenu à 1 000 / 1 500 m.

**D4 livrée** (`eee84441` d'AxionEngine, épingle `051325`, 18/12) : `removed` dit chaque sortie d'un engin, déchargement
ordinaire, fermeture d'un monde et arrêt du serveur compris. Un monde fermé dont l'engin n'est pas retiré fait lâcher le
corps sans épave ni « introuvable » ; la relecture de la place avant de lâcher un corps reste pour les fournisseurs qui ne
disent rien. Plus aucune demande D ouverte.

`RegionService.release(joueur)` ajouté ; le contournement `SENT` de l'exemple est retiré.

À vérifier sur un vrai client : monter et descendre au clic et au sneak, refus affichés, reconnexion assis ; arrêt
brutal du serveur avec un engin (journal d'AxionEngine) ; véhicule emporté par un joueur déconnecté.

## À voir à la main : le skiff (tâche 9, 23/12)

Les essais serveur passent (décollage, trajet Terre vers Lune en un seul engin, remorquage, branche sans AxionEngine) ; ils ne
jouent ni le clavier ni l'écran :

- pilotage au clavier (W/S/A/D, pavé numérique pour tangage, roulis, lacet) d'un skiff où l'on est monté ;
- monter au clic sur la coque (siège pilote) et sur les ailes (siège passager) ;
- affichage (`SkiffHud`) : carburant, batterie, distance à l'astre visé ;
- ciel de la dimension de vol (effets `space` réutilisés) et traversée visuelle de la limite d'atmosphère ;
- geste d'amarrage (`/space skiff dock`) et corde vus par un vrai client ; deuxième skiff remorqué ;
- `/space skiff goto` vu de dehors (l'orientation du pilote automatique) ;
- le carburant lu remontait en plein vol dans un trajet raté (voir `tasks/lessons.md`, 23/12), non élucidé.

**Film du lot 2 (24/12, `6-pilotage-skiff.mp4`, pilote automatique seul, solo)** : le concept marche (décollage, zone de vol,
croisière, pose sur la Lune, HUD qui suit la distance, carburant 100 % vers 74 %). Défauts vus à l'image, causes non cherchées :
- le skiff n'apparaît pas sur le pas de tir mais à côté (`Skiffs.spot` devrait le poser dessus, à ±6 blocs) ;
- en croisière, l'orientation varie beaucoup (nez en haut, de côté, à l'envers) et le joueur semble pendre sous la coque ;
- pose finale de travers sur une marche de terrain.
Non filmé : clavier, clic sur coque et ailes, amarrage et remorquage, serveur dédié (le corps peut dormir sans vrai canal réseau).

## Relecture des tâches 6 et 7 : mesures et restes (18/12)

- Vol : `flight cost` dix engins, service de vol 0,447 ms par tick (0,556 et 0,625 mesurés avant) ; l'essai exige moins de
  5 ms. `flight recentre` 709,27 m avec recentrage, 709,27 m sans (le recentrage est exact). `flight fast` 11 200 m en
  14 pas de 800 m (80 blocs par tick) sans être pris pour un saut. `flight unforced` 1 544,7 m en 120 ticks sans chunk forcé.
- D5 ouverte dans `docs/BESOINS-AXIONENGINE.md` : contact au sol de toute assembly (provisoire `@Temporary` dans `AxionBody.grounded`).
- Non vérifié : arrêt brutal réel avec deux mondes (seuls les cas « note effacée » sont rejoués) ; l'état d'abîme d'un
  engin (AxionEngine n'expose pas les dégâts à l'épingle) ; un équipier en transit qui retarde une descente (pas d'essai
  propre) ; `twovesselspassatonce` est tombé une fois sur quatre passes (« copies », sans le détail des nombres : le
  message les donne désormais).

## Lot 3 : ce qu'aucun essai ne joue (27/12)

- Saccades d'un jour accéléré (une horloge qui n'avance pas d'un tick par tick) : à juger avec un vrai client.
- Suggestions de commandes (`/execute in …`) d'un client déjà connecté quand un monde est créé après lui.
- Visuels de pluie et d'orage de Cinder (la loi est lue et posée, pas regardée) ; dormir dans un monde à horloge.
- Tuyaux, convoyeurs et capacités d'autres mods : jamais arrêtés par la protection (voie coopérative `mayChange` seulement).
- Un vrai redémarrage d'un serveur avec une surface créée à la demande (l'essai du lot relit le magasin, il ne redémarre pas).
- Terrain des planètes engendrées : comparé en hauteurs ; le film `mondes` (27/12) le montre, gris et crevassé comme Luna, donc peu distinct à l'œil ; la pluie de Cinder y assombrit le ciel mais aucune goutte ne se voit.
- Défauts du skiff du lot 2 (apparition à côté du pas de tir, assiette instable en croisière, atterrissage de travers) : non revérifiés par ce film.
- Un chunk tenu loin de tout joueur, filmé : non fait. Un vrai client sur un serveur dédié avec des mondes de surface créés à la demande : non fait.
- Un monde retenu par un engin AxionEngine : pas d'essai propre (seulement la lecture `assembliesIn` des tâches 4 et 10).
- Valeurs de départ non mesurées : `dimensions.unloadIdleSeconds` (600), `surfaces.prepareFactor` (3), `procedural.cellsPerTick`,
  `procedural.autoRadius`, `procedural.maxCells`, `protection.priority`.

## Lot 4, tâche 2b : à voir à la main (27/12)

- Fond noir dans la dimension de vol (`eriniumspace_example:flight`) : le code noircit désormais tout monde qui porte les
  effets de l'espace ; aucun essai ne joue le rendu et rien n'a été filmé (le bleu (22, 30, 48) était mesuré sur le film).
- Planète sous le skiff à la sortie d'atmosphère : la place est mesurée côté serveur, pas l'image (environ 100° de large,
  maillage de la planète vu de près, halo d'air, continuité avec le voile de passage).
- Au sol, les astres voisins tournent avec la rotation de l'astre (`ExampleSky.renderNeighbours`), pas dans l'espace : une
  lune vue au zénith au décollage peut se retrouver ailleurs une fois en vol (lu dans le code, pas regardé ; antérieur à la
  tâche 2b).

## Lot 4, tâche 2c : à voir à la main (28/12)

Rien de ce qui suit n'est joué par un essai : aucun vrai client.

- Voler au-dessus de y 320 et loin sous y 0 dans la dimension de vol : rendu de l'engin, du pilote et des chunks vides,
  brouillard et ciel à ces hauteurs.
- Le recentrage se voit-il, sur les côtés (désormais tous les 1 500 blocs) et en hauteur (x et z ne bougent plus) ?
- Coût d'une dimension de vol de 2 416 blocs de haut (151 sections par chunk au lieu de 28) : mémoire, lumière, octets
  envoyés. Non mesuré (tâche 11).
- Un monde déjà créé avec l'ancienne hauteur de la dimension de vol, rouvert avec la nouvelle : non essayé.
- Un joueur tombé d'un engin : toujours repêché après `flight.recallSeconds` (2 s) ; avec `0`, il tombe désormais bien
  plus longtemps avant d'atteindre le vide.

## Lot 4, tâche 6b : à voir à la main (28/12)

Rien de ce qui suit n'est joué par un essai : aucun vrai client.

- Le ciel de l'exemple en montant (voile noir, étoiles, soleil redessiné, astre sous l'horizon, halo d'air, brume) : couleurs,
  raccords avec le ciel du jeu et avec la vue de la planète à la sortie d'atmosphère, seuils de 1 000 à 6 000 m.
- La montée et la descente en skiff avec l'échelle : durée ressentie, fluidité au passage des 50 m et 150 m, atterrissage
  (la chute de la sonde arrive plus vite : 122 m/s contre 47 m/s sans la loi, depuis 110 blocs).
- La pesanteur de Luna (1,62 m/s²) désormais appliquée dans l'exemple : marche, saut, pose du skiff.
- Avec des shaders ou Sodium/Embeddium : le ciel de l'exemple n'a été essayé avec aucun.

## Lot 4, tâche 6c : à voir à la main (28/12)

Vu sur captures (client réel) : voir « Écarts à l'exécution » du plan. **Non vu** :

- Les couleurs et les tailles : halo d'Hélios (anneaux verdâtres sur fond noir), Luna petite et terne de nuit (un point
  d'environ 1° de large, que les nuages du jeu assombrissent), planètes pâles de jour. Valeurs de départ, non jugées.
- La pluie, le voile d'altitude de la montée par-dessus ce ciel, sous l'eau, dans la lave, sous la cécité.
- Une station dans le ciel d'un sol ; Cinder ; le Nether et l'End (inchangés, non essayés).
- Avec des shaders ou Sodium/Embeddium ; un autre mod qui remplace `minecraft:overworld`.

## Lot 4, tâche 7 : à voir à la main (28/12)

Rien n'a été vu sur un vrai client. **Non vu** :

- Le skiff en vol près d'un astre avec la gravité radiale : dérive, freinage, sensation, arrivée à la surface.
- Les zones d'environnement reçues par un client (AxionEngine les lui envoie) et ce qu'il en montre.
- Le vol d'un engin sur une surface avec l'air approché (traînée, portance, hélices) ; la Lune et sa pesanteur.
- Le coût : un passage toutes les 10 tics lit 33 hauteurs par surface chargée et toutes les zones de chaque monde ; non
  mesuré avec 1 000 zones.

## Reste à vérifier

- Sons du passage (les films sont muets), et aspect des films voyage, exploration et ciel en multijoueur.

- Sur un vrai serveur : démarrage refusé quand `storage.backend` nomme un support absent, support d'un mod réellement
  ouvert et fermé.
- Client : `requestDestinations` / `requestTravel` refusés par le serveur, à l'œil.
- Régions : protection jamais essayée avec un vrai client ; les créatures n'ont pas d'essai en jeu propre ;
  effacement d'une grande région jamais mesuré. Le vidage d'une parcelle d'une case prend jusqu'à une minute.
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

## Lot 4, tâche 11 : à voir à la main (29/12)

- Un mod peut désormais choisir, engin par engin, la pesanteur radiale (`radialGravityRule`) : joué en essai, pas en jeu.

- Sur Luna et Cinder sans casque on suffoque et on le voit ; casqué (`/give @p eriniumspace_example:space_helmet`) non.
- La marche et le saut sur Luna (gravité du joueur local, saccades).
- En vol : la poussière qui défile, les autres engins vus de loin, la nébuleuse (-900, 128, -900) et le frein qu'elle fait.
- La traînée d'une météorite de loin et son cratère ; la ceinture d'astéroïdes inclinée.
- `/space habitat` sur Luna : le mur cassé, la pression qui tombe (`/space environment`), réparé.
- La dose affichée sous la barre d'action dans la ceinture de Cinder ; le silence dans le vide (réglage client).
- Le pilote automatique sans amortissement : arrivée près de la Lune, dépassement éventuel.

## Frein de l'atmosphère en vol : à voir à la main (29/12)

- En vol près de Terra ou de Cinder : le skiff freine et tombe doucement ; il sort encore de l'atmosphère et rejoint la Lune.
- Un engin avec `aero` (la luge à réaction d'AxionEngine) : la traînée ressentie, à la montée et à la redescente.
- La zone d'air reçue par un client : AxionEngine prédit le même frein, sans saccade.

# Limites levées : mondes, vols, passages (audit A1 à A11, 29/12)

- [x] A1 à A8, A10, A11 levées ; A9 en partie (`retype` fait ; poser ensemble deux véhicules amarrés reste à faire,
  taille G, chez nous ; `VesselState` reste fermée). États et preuves : `docs/AUDIT-LIMITES-2026-12-29.md`.
- [x] Passes du 29/12 : moteur avec AxionEngine (un essai périmé, corrigé ensuite), `-PaxionOff` 578/578, `-Palone`
  6/6, exemple 43/43.
- [x] A12 à A17 (« Univers ») levées le 29/12 ; états et preuves : `docs/AUDIT-LIMITES-2026-12-29.md`. A17 en partie
  autrement : `LEVEL_STEM` n'est pas rempli (registre figé, écrit dans level.dat), `DimensionService.stem` à la place.
- [x] Passes du 29/12 après A17 (mini PC) : moteur avec AxionEngine 587/587, `-PaxionOff` 587/587, `-Palone` 6/6, exemple 43/43,
  `build listTemporary` vert (5 `@Temporary`).
- [x] A18 à A28 (« Environnement ») levées le 29/12 ; états et preuves : `docs/AUDIT-LIMITES-2026-12-29.md`. A28 pour la
  pesanteur seulement (`environment.axion.localGravity`, désactivé par défaut) : l'air des engins et la pesanteur lue par un
  contrôleur restent chez AxionEngine (D11, D13).
- [x] Passes du 29/12 après A28 (mini PC) : moteur avec AxionEngine 605/605, `-PaxionOff` 605/605, `-Palone` 6/6,
  exemple 43/43, `build listTemporary` vert (5 `@Temporary`) après correction de deux oublis de javadoc.
- [x] A29 à A33 (« Zones, météorites, événements ») levées le 29/12 ; états et preuves : `docs/AUDIT-LIMITES-2026-12-29.md`.
  Choix 29 à 37 dans `docs/CHOIX-A-VALIDER.md`. Piston ou explosion dans un volume étanche : vus sans demande
  depuis le 30/12 (`environment.volume.watchPistonsAndExplosions`).
- [x] Passes du 30/12 après A33 (mini PC) : moteur avec AxionEngine 622/622, `-PaxionOff` 622/622, `-Palone` 6/6, exemple
  43/43, `build listTemporary` vert (5 `@Temporary`, 6 depuis la demande D17 à AxionEngine). Une passe précédente avec AxionEngine a vu tomber une fois la sonde
  `FlightReachProbeGameTests.aSlantedPlungeIsNeverLostAtScaleOne` (engin pas remonté), verte 5/5 rejouée seule et dans la
  passe suivante. Cause trouvée le 30/12 : un chunk du trajet arrivé en retard faisait tenir l'engin par AxionEngine
  (R-649) ; l'essai charge maintenant son trajet.
- [x] A34 à A38 (« Protection, propriété, construction ») levées le 30/12 ; états et preuves dans l'audit, choix 38 à 46.
- [x] Passes du 30/12 après A38 et la surveillance des volumes (mini PC) : moteur avec AxionEngine 646/646,
  `-PaxionOff` 646/646, `-Palone` 6/6, exemple 43/43, `build listTemporary` vert (6 `@Temporary`). Deux passes
  `-PaxionOff` précédentes ont chacune vu tomber un essai de plafond (deux essais de mondes, puis le quota
  d'événements) : défauts des essais, corrigés.
- [x] A39 à A41 levées le 30/12 (messages adressés au joueur traduits, météorites rapides : l'ancien calcul brûlait
  plus que l'énergie de la traînée).
- [x] Reste de A9 (ensembles amarrés d'un bloc, reprise après arrêt), compléments A34 (entités non vivantes), A35
  (palette, changements naturels, neige), A38 (données de plus de 1 Mio), section « Limits » de `MODDING.md` réécrite.
- [x] Restes de la levée des limites (30/12) : motif d'un cratère en attente, messages des travaux et des données traduits,
  bateau qui tombe, section de chunk remplacée, `VesselState.Custom`, plafonds fixes (plans, météorites, parcelles,
  régions), attente du disque avant de clore les journaux, `RefillRule`. Choix 60 à 64.
  Passes finales sur le mini PC (30/12) : moteur 664/664 avec AxionEngine et 664/664 avec `-PaxionOff`, `-Palone` 6/6,
  mod d'exemple 43/43, `build`, `listTemporary` (6) et `compileFilmJava` verts.
- [x] Essais instables (31/12) : `aDisabledProviderIsSkipped` et `registerRefusesAPlanItCannotKeepAndWritesNothing`
  (réglages d'essai relus par Forge, tenus en mémoire maintenant), `anEntryFollowsWhatTheBodyWritesAndWhatAModDecides`
  (arrivée dans une montagne selon la graine, relevée à 300 dans les données d'essai) et les trois « still loaded »
  (engin qui recharge son propre chunk, demande D26, attente `Site.gone`). Causes et preuves dans `lessons.md`.
- [ ] À retirer quand AxionEngine livre D26 : la lecture du chunk dans `Site.gone` (`AxionBodyGameTests`).
- [ ] Le mod d'exemple arrive aussi à 100 dans l'Overworld : dans un monde où une montagne dépasse, l'engin apparaît dans
  la roche. Attend le choix 70.
- Restes à nous, dits dans l'audit : format d'un plan (un tableau Java : 2^31 places, 65 536 états), lots 5 à 10.
- [x] Ajouts trouvés en vérifiant : météo d'un monde sans ciel, changement de type d'un monde (`setStem`).
- [x] Film « Limites levées » (30/12, `tools/film-limites.cmd`). Trouvé en tournant et corrigé : un cratère dépassant
  le fond du monde n'était jamais posé (`CraterPlan`, essai `aCraterReachingBelowTheWorldIsStillDug`).
- Vus au tournage : ensemble amarré qui se pose et change de monde, messages en français, bateau et cadre protégés,
  pluie au-dessus du Nether. Toujours pas vus sur un client : éclair d'une météorite brûlée, grande miniature.

# Mesures du vol spatial : orbite et vitesse (30/12, `docs/MESURES-VOL-SPATIAL.md`)

- [x] Orbite mesurée avant correction, puis pesanteur visée à chaque tick et en avance (`radialLeadTicks`, choix 65).
- [x] Arrêts de chunks : chemin dans un chunk endormi compté (`Flights.read`), vitesse prise par l'arrêt rendue
  (`AxionEnvironments.givenBack`, provisoire, demande D20). Mesure : cinq orbites, un passage avant, un après.
- [x] Vitesse 350 à 2000 m/s, client à bord, skiff sans régulateur.
- [x] Passes complètes (667, 667, 6, 43 ; build et `listTemporary` : 7).
- [ ] Aucun essai ne provoque à coup sûr l'arrêt d'un engin **sans bail** : sa reprise n'est vue que par la mesure longue
  (`-Pmeasure=0,0.4583333,0.15,OFF`).

# Film « Orbite » (30/12, `tools/film-orbite.cmd`)

- [x] Cinq scènes sans poussée : orbite ronde (13 km, plus d'un tour), plus haut (19 km), allongée, trop lent, trop
  rapide. À gauche, la carte dessinée d'après les places relevées par le serveur ; à droite, la vue du jeu.
- [x] Défaut signalé « batterie du skiff à zéro, régulateur toujours là » : non reproduit (657 m/s chargé, 675 m/s à
  plat), essai `aFlatBatteryCutsTheSpeedGovernor` gardé.
- [ ] Vu au tournage : en monde de vol, l'engin est éclairé depuis le haut du monde et non depuis l'étoile ; vu par
  dessous il est presque noir (demande D21 à AxionEngine).

# Arrêts devant les chunks (30/12, `docs/MESURES-VOL-SPATIAL.md` § 3, demande D20)

- [x] Mesuré tick par tick, sans et avec bail : sans, l'entité quitte le monde (aucune ligne au journal) ; avec, R-649 la
  tient et rend sa vitesse. Sondes `HoldProbeGameTests` (`-Pmeasure=1`).
- [x] Bail demandé pour les engins en vol sans conducteur : `flight.trajectoryLoading` (UNDRIVEN), `flight.trajectoryTicks`,
  `TrajectoryLoadingRule`, `PilotableBody.loadAhead` ; choix 68.
- [x] Arrêts à 1000 et 2000 m/s : notre recentrage n'attendait pas la course devant l'arrivée ; corrigé, choix 69. Vrai
  client, 4 passages : plus d'arrêt en croisière.
- [x] Un engin tenu disait une vitesse presque nulle, et son chunk n'était plus demandé (`Flights.course`).
- [x] Passes complètes (31/12) : 681, 681 sans AxionEngine, 6 seul, 44 pour l'exemple ; build et `listTemporary` : 8
  (D22 en plus).
- [ ] `givenBack` reste provisoire : il sert encore aux engins sans bail (réglage coupé, `world.trajectory.allow_api` à
  faux, choix d'un mod).
- [ ] La marge de 0,1 s compte des mètres comme des blocs, comme la garde d'AxionEngine : à retirer avec D22.
- [ ] Non mesuré : plusieurs engins sans conducteur en même temps, un serveur dédié, un monde plein. Un engin passé
  d'un coup à 2000 m/s attend encore ses chunks (64 ticks dans un passage).
