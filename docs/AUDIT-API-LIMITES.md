# Audit des limites : API et moteur Erinium Space

17/12/2026. Exigence jugée : le mod est un moteur et une passerelle, sans contenu ni interface, et son API ne doit pas
limiter ce qu'un développeur construit.

## 0. Périmètre, méthode, étiquettes

- Code lu : toutes les sources Java de `space-core` et `space-mod` (essais et films compris) au commit `cbfadac`
  (identiques à `7fe0389`, qui ne change que le plan). Les numéros de ligne renvoient à ces fichiers. Le prototype de
  transition non commité a été lu aussi.
- Documents : cahier des charges, les deux conceptions, `MODDING.md`, `BESOINS-AXIONENGINE.md`, `tasks/`, et le plan
  `docs/superpowers/plans/2026-12-17-api-et-reglages.md` (version `7fe0389`). L'API n'est pas écrite : elle est jugée
  sur ce que la conception et le plan promettent.
- Étiquettes : **[code]** constaté dans le dépôt ; **[bytecode]** vérifié par `javap` sur le jar mappé
  `forge-1.20.1-47.4.23` ; **[plan]** tiré du plan ; **[non vérifié]** connaissance générale ou hypothèse.
- Rien n'a été compilé ni lancé.
- Efforts relatifs, sans mesure : **P** petit, **M** moyen, **G** gros, **TG** très gros.
- « Plan » : tâche du lot 1 qui traite le point (T1 à T10), lot 2 ou 3, ou « absent ».
- Chemins abrégés : `core/` = `space-core/src/main/java/fr/eriniumgroup/space/core/`, `mod/` =
  `space-mod/src/main/java/fr/eriniumgroup/space/`.

## 1. Les dix constats les plus graves

| n° | Constat | Plan |
|---|---|---|
| L01 | Stockage synchrone, sans cache ni transaction : un mod qui écrit souvent bloque le serveur | absent |
| L02 | Jour, nuit et météo communs à toutes les dimensions | absent |
| L03 | Toutes les dimensions ont la graine du monde : planètes procédurales identiques | absent |
| L04 | Aucun objet libre dans l'espace (débris, astéroïde, sonde, projectile, butin) | absent, pourtant promis |
| L05 | Aucune orientation, vitesse ni état de mouvement : pilotage et amarrage impossibles sur ces types | lot 3, à prévoir dans T3 |
| L06 | Synchronisation « tout à tous », sans filtre par joueur ni pagination | absent |
| L07 | Aucun environnement : ni gravité, ni air, ni température appliqués ou interrogeables | absent |
| L08 | Astres posés en cours de partie : non persistés, retrait non défini, univers entier reconstruit | T7, incomplet |
| L09 | Aucune requête spatiale ni collision : tout traverse tout | absent |
| L10 | Un véhicule n'a ni équipage, ni passagers, ni intérieur ; seuls des joueurs se transportent | T3/T9, incomplet |

Total : 68 constats en partie 1 (L01 à L68) et 35 capacités absentes en partie 2 (M01 à M35) ; certaines capacités
recoupent un constat.

## 2. Partie 1 : limites de l'API et du code

### 2.1 Bloquants

**L01. Stockage synchrone, sans cache ni transaction.** [code]
Un développeur ne peut pas tenir un état qui change souvent (carburant, position pilotée, cours d'une économie,
production). Chaque `commit` relit le fichier du fragment, le réécrit entier et force le disque sur le fil appelant
(`core/storage/RecordStore.java`, `DurableFiles.java:41`), avec jusqu'à 20 attentes de 25 ms (`DurableFiles.java:76`).
Chaque `get` relit et décompresse tout le fragment (pas de cache). La sauvegarde datée tient le verrou pendant toute la
copie (`RecordStore.java:123`). Le plan branche `SpaceStorage` directement là-dessus (T2) et les véhicules, régions et
événements aussi. Il n'expose aucune transaction : « débiter puis créer le véhicule » peut s'arrêter au milieu.
Levée (M) : cache en mémoire, écriture différée groupée (à la sauvegarde du monde et toutes les N secondes, sur un fil à
part), `storage.batch(tx -> …)` atomique couvrant plusieurs tables et les registres du moteur, choix durable ou différé
par appel. À décider avant T2 : la forme de `SpaceStorage` en dépend.

**L02. Jour, nuit, météo communs à toutes les dimensions.** [bytecode]
`DerivedLevelData`, employé pour toute dimension secondaire (datapack ou créée en jeu), renvoie l'heure et la pluie de
l'Overworld et ignore `setDayTime`, `setRaining`, `setThundering`, `setSpawn`, `setWorldBorder`. Un développeur ne peut
donc pas donner à une planète son jour propre (`rotationPeriod` reste décoratif côté serveur : monstres, cultures,
capteur de lumière, sommeil), ni une tempête locale. Seul un `fixed_time` par type de dimension existe.
Levée (M, sans mixin) : transformateur d'accès sur `ServerLevel.serverLevelData` et `Level.levelData` (tous deux
`final`), et un `ServerLevelData` propre par dimension, piloté par un `LevelClock`/`WeatherProvider` enregistrable.
`MinecraftServer.synchronizeTime` envoie l'heure par monde, le client suit. Faisabilité non essayée. À joindre à T8.

**L03. Une seule graine pour toutes les dimensions.** [bytecode]
`ServerLevel.getSeed()` rend la graine du monde et `ChunkMap` en tire `RandomState`. Deux planètes avec les mêmes
réglages de génération sont le même terrain : No Man's Sky, galaxie procédurale et « 200 lunes rocheuses » sont
impossibles avec les générateurs vanilla ou de mods.
Levée (P à M) : T8 construit lui-même les `ServerLevel` ; `create(key, stem, seed)` avec une sous-classe dont
`getSeed()` lit une table indexée par la clé de dimension (la méthode est appelée pendant le constructeur parent : un
champ de la sous-classe ne suffit pas). Non essayé. La graine doit être persistée avec la dimension.

**L04. Aucun objet libre dans l'espace.** [code][plan]
`core/sectors/SectorStore` et `StaticObject.java:11` (type, position, expiration, octets) existent mais aucun code de jeu
ne les emploie et ni le plan ni `space-api` ne les exposent ; `core.sectors` n'est pas dans les paquets permis au mod
d'exemple. Un développeur ne peut pas laisser dans l'espace un débris, une cargaison larguée, une sonde, une balise, un
astéroïde miné persistant, un tir. La conception promet des « types d'objets avec leurs données sauvegardées » et le
cahier §6 et §12 des objets persistants.
De plus les objets sont immobiles dans le repère d'un astre, `near()` est linéaire (`SectorStore.java:122-134`) et chaque
changement écrit sur disque.
Levée (M) : `SpaceObjectService` (créer, déplacer, retirer, requête par rayon et par type), `SpaceObjectType`
enregistrable avec mouvement (`Motion`, T7), données, durée de vie, rappels d'expiration et de proximité, objets de
type inconnu conservés. Nouvelle tâche du lot 1.

**L05. Ni orientation, ni vitesse, ni état de mouvement.** [code][plan]
`core/vessels/Vessel.java:10`, station, `Viewpoint` (`mod/network/SpaceNetwork.java`), `Anchor`, puis dans le plan
`Vessel`, `Region`, `VesselView`, `SkyObjectView` : aucun n'a de quaternion ni de vitesse. `Status.Free(Anchor)` ne
décrit qu'un mouvement autour d'un astre fonction du seul temps : un véhicule piloté devrait réécrire un `Anchor` à
chaque tick (voir L01). `Universe` ne donne pas la vitesse d'un astre (`Orbits.velocityAt` existe, non exposé).
Levée (M) : `Pose(position, orientation, vitesse, vitesse angulaire)` dans `Vessel`, `Region`, `SkyObject` et le point
de vue dès T3, avec un état « piloté » tenu en mémoire et persisté à faible fréquence ; `universe().velocityOf`.
L'ajouter après casse les records publics et les formats.

**L06. Synchronisation « tout à tous ».** [code][plan]
Aujourd'hui : univers entier renvoyé à chaque changement, stations visibles limitées à 128 dans un seul paquet
(`mod/server/SpaceServer.java:203`), ciel et point de vue par joueur, horloge à tous. Le plan expose
`ClientSpace.vessels()` et `regions()` avec leurs données, sans règle de visibilité : un mod ne peut pas faire de
brouillard de guerre, de furtivité, de capteurs, ni cacher la soute d'autrui (un client modifié lit tout). Avec beaucoup
de véhicules ou de régions, un paquet serveur → client est limité à 1 048 576 octets [bytecode] et `SimpleChannel` ne le
découpe pas.
Levée (M) : `VesselType`/`RegionType`/type d'objet : `visibleTo(player)`, `clientData(player)` ; gestion d'intérêt
(portée, système courant), deltas, pagination ; `ClientSpace` avec écouteurs de changement.

**L07. Aucun environnement.** [code][plan]
`Body.surfaceGravity` est « informative », `Atmosphere` n'a que hauteur et couleur (`core/bodies/Atmosphere.java:3`),
`Zone` n'a qu'un message (`core/zones/Zone.java:8`). Le moteur n'applique rien et n'offre aucun moyen de demander
« quelle gravité, quel air, quelle température ici ». Chaque mod réinventera la sienne, et deux mods se contrediront.
Toutes les stations partagent une seule dimension et donc un seul type (`mod/server/SpaceDimension.java`) : pas
d'environnement par lieu.
Levée (M) : `EnvironmentService.at(level, pos)` rendant gravité, pression, composition, température, radiation, calculé
par une chaîne de `EnvironmentProvider` enregistrables (astre, région, zone, mod) ; application facultative et désactivée
tant que rien n'est déclaré : `ForgeMod.ENTITY_GRAVITY` pour les êtres vivants, `LivingBreatheEvent` pour l'air
[bytecode]. Objets, flèches et blocs qui tombent ont leur gravité écrite en dur (−0,04 ; 0,05) et il n'y a pas
d'événement de tick d'entité non vivante [bytecode] : compensation par parcours des entités à chaque tick.

**L08. Astres posés en cours de partie.** [plan][code]
T7 donne `putBody`/`removeBody` mais ne dit pas : (a) s'ils survivent au redémarrage ou à `/reload` (rien n'est écrit
sur leur persistance) ; (b) ce que deviennent les lunes, véhicules, régions, événements, zones et joueurs d'un astre
retiré : aujourd'hui `positionOf` lève une exception sur un astre inconnu (`core/bodies/Universe.java:142-144`) ;
(c) le coût : univers immuable reconstruit et renvoyé entier à chaque appel. Planète détruite, astre qui change
d'orbite, galaxie explorée au fil du jeu : indéfinis ou coûteux.
Levée (M) : astres d'exécution persistés par le moteur ; `BodyRemoveEvent` annulable avec politique (refuser,
réancrer au parent, mettre en attente) ; `positionOf` en `Optional` ; ajout et retrait incrémentaux et paquets delta ;
`putBodies` par lot.

**L09. Ni requête spatiale ni collision.** [code][plan]
Aucun moyen de demander « qu'y a-t-il dans ce rayon », de tirer un rayon, ni d'être prévenu d'une proximité ou d'un
choc. Un trajet traverse planètes et stations (`core/vessels/Vessel.java:24-30`, ligne droite adoucie). Combat,
ramassage, rendez-vous, capteurs, météorites et impacts sont à la charge de chaque mod, par parcours complet de listes.
Levée (M) : index spatial commun aux astres, véhicules, régions et objets ; formes simplifiées (sphère, boîte,
capsule) déclarées par type ; `raycast`, `within`, `ProximityEvent`, `CollisionEvent` annulable. La physique fine
relève d'AxionEngine ; la détection par formes simples, non.

**L10. Ni équipage, ni passagers, ni intérieur.** [code][plan]
Le `Vessel` du plan a un propriétaire unique, pas d'équipage, pas de lien vers son intérieur (le champ `parcel` actuel
disparaît). Le moteur ne sait donc pas qui est à bord : pas d'événement d'embarquement (pourtant promis par la
conception §3), pas de point de vue automatique pour les passagers, pas de garde-fou contre le retrait d'un véhicule
occupé. `TransitService.move` ne prend que des `ServerPlayer` : mobs, familiers, montures, wagonnets, objets au sol,
porte-armures restent sur place (`mod/server/Shuttles.java:183-184` pour l'existant).
Levée (M) : `crew` et rôles dans `Vessel` (ou fournis par `VesselType`), `board`/`leave` avec événements annulables,
lien `vessel ↔ region`, `move(Collection<Entity>, …)`.

### 2.2 Graves

| n° | Ce qu'un développeur ne peut pas faire | Origine | Levée (effort) | Plan |
|---|---|---|---|---|
| L11 | Simuler sans joueur (production, trafic PNJ, réparations, marché) : seuls l'horloge, les arrivées et les événements périodiques rattrapent le temps | `core/simulation/SpaceSimulation.java`, `core/events/EventManager.java:82` | planificateur persistant : « appeler à la date T », tâche récurrente avec nombre de périodes manquées, budget par tick (M) | absent |
| L12 | Détacher un trajet : ni changement de cap, ni annulation, ni interception d'un véhicule en route | `core/vessels/VesselRegistry.java:96-97` ; T3 ne dit pas si `travel` agit en vol | `redirect`, `abort` (position courante → `Free`), destination « véhicule » (P à M) | T3, à préciser |
| L13 | Viser un véhicule mobile ou un point qui dépend d'un autre objet : `Motion` est une fonction du temps seul | `MotionType.read(params)`, `DestinationType.anchor(key)` | contexte de résolution (univers, registres) passé au mouvement et à la destination (M) | T3/T7 |
| L14 | Calculer durée et trajectoire selon le véhicule (moteur, masse, carburant) : `duration(from, to)` et `position(leg, time)` ne reçoivent pas le `Vessel` | signature du plan | ajouter `Vessel` aux deux (P) | T3 |
| L15 | Afficher un véhicule en trajet côté client : `VesselView` donne un `Status`, pas sa position ; un mod devrait recalculer la loi | `ClientSpace` du plan | `ClientSpace.poseOf(id, time)` ; dire que planificateurs et mouvements s'enregistrent des deux côtés (P) | T9 |
| L16 | Refuser une destination au joueur : `list(viewer)` n'est qu'indicatif, un client peut demander n'importe quelle clé à `requestTravel` | T3/T9 | `DestinationType.allowed(vessel, player, key)` vérifié par le serveur (P) | absent |
| L17 | Vivre hors d'une parcelle ou sortir en apesanteur : tout joueur hors bornes est ramené (`keepInBounds`, toutes les 10 ticks) | `mod/server/Stations.java:157-194`, `SpaceServer.java:214` | en faire une règle de `RegionType`/d'espace, désactivable (P) | T6, non dit |
| L18 | Avoir des régions de tailles différentes, agrandir, fusionner, non carrées : une grille fixe par espace, écrite au premier usage ; la conception promet « forme et taille libres » | `core/stations/Parcels.java:8-13`, `ParcelLayout` du plan | région sur n × m cellules ou liste de boîtes, allocation libre ; recyclage des parcelles (`ParcelAllocator.java:10` ne les réutilise jamais) (M) | T6, partiel |
| L19 | Créer une région à un endroit choisi (base au sol, autour d'un site, en Overworld) : `create` prend un espace et le moteur choisit la parcelle | `RegionService.create` | surcharge avec boîte explicite dans toute dimension, protection comprise (M) | absent |
| L20 | Capturer une construction et la reposer ailleurs (base qui décolle, station remorquée, planète détruite) ; le miroir ignore les entités (cadres, porte-armures, tableaux) | `core/stations` miroir, `mod/server/StationBlocks.java:50,137-151` | `capture(region)`/`restore` avec entités et coordonnées relatives, étalé sur plusieurs ticks (M à G) | absent |
| L21 | Faire tourner une usine loin de tout joueur : aucune réservation de chunks | aucun usage de `ForgeChunkManager` [code], la classe existe [bytecode] | `RegionService.keepLoaded(region, ticket)` (P) | livré au lot 3 (tâche 5) : `ChunkHoldService` et `RegionService.keepLoaded` |
| L22 | Partager une dimension entre plusieurs astres, ou donner plusieurs dimensions à un astre (surface, sous-sol, couches d'une géante) ; un seul point d'atterrissage | `core/bodies/Universe.java:117-123`, `Surface.java:6` ; T7 garde `Surface` | `List<Surface>` et surface = (dimension, boîte) (M) | absent |
| L23 | Faire des zones autres qu'autour du centre d'un astre, les créer, déplacer ou faire grandir en jeu, ou demander « quelles zones ici » (promis par la conception §3) | `Zone.java:8` ; T5 ajoute les formes mais pas de `ZoneService` | `ZoneService` (créer, mouvement, requête, suivi des entrées et sorties d'un joueur **et** d'un véhicule) (M) | T5, partiel |
| L24 | Écrire un événement à conditions (joueurs présents, état d'une faction) ou à conséquences différées : `EventType` ne voit que `Universe` et `Random` ; rien ne dit si les rappels partent pendant le rattrapage après arrêt | `core/events/EventType.java:10-26` ; T5 | contexte serveur, `canStart`, drapeau « rattrapé » avec les dates réelles (P à M) | T5, partiel |
| L25 | Appliquer des permissions de faction, d'équipe ou de rang sur les véhicules ; transférer la propriété | `Station.java:13` rôles figés ; `Vessel` sans `setOwner` dans `VesselService` | `OwnershipProvider` enregistrable ; `transfer(id, owner)` pour véhicules et régions (P) | T3/T6, partiel |
| L26 | Observer ou refuser atterrissage, décollage, embarquement, passage d'un bord : événements promis, absents du lot 1 | conception §3 contre T3, T5, T6 | les déclarer dès maintenant, même déclenchés par les lots 2 et 3 (P) | absent |
| L27 | Être prévenu d'un rechargement ou d'un changement d'univers, côté serveur ou client | `mod/server/Definitions.java:65-77` | `UniverseChangedEvent` avec la liste des ajouts et retraits (P) | absent |
| L28 | Protéger contre les machines d'autres mods : la pose par un non-joueur n'est pas filtrée ; feu, fluides, mobs destructeurs non traités | `mod/server/StationProtection.java:131-133` | `RegionProtectionEvent` pour tout acteur, plus `EntityMobGriefingEvent`, `FluidPlaceBlockEvent`, feu (M) | T6 (feu, fluides, mobs) puis lot 3 T6 : faux joueurs jugés comme machines (`MachineOwners`), trémies (`ITEMS`), `RegionService.mayChange` ; **limite documentée** : tuyaux, convoyeurs et `setBlock` direct restent hors de portée (MODDING.md) |
| L29 | Modifier le monde d'un astéroïde ou d'un site sans gel du serveur, ou avec les états de blocs : `setBlock` en un tick (taille 24 : des dizaines de milliers de blocs), bloc désigné par son seul identifiant | `mod/server/Exploration.java:139-231` | service moteur de placement étalé (`StructurePlacer`) acceptant `BlockState` et entités (M) | déplacé en exemple (T6), défaut conservé |
| L30 | Importer `SkyView.Apparent` depuis un mod tiers : `ClientSpace.apparent` le renvoie mais `core.view` n'est pas dans les paquets permis ; de même `core.asteroids` alors que `limits.asteroidsPerField` reste au moteur | plan, contraintes globales contre T9 et T10 | ajouter les paquets à la liste ou déplacer les types dans `space-api` ; dire qui lit les champs d'astéroïdes (P) | contradiction à corriger |

### 2.3 Gênants

| n° | Limite | Origine | Levée |
|---|---|---|---|
| L31 | Orbites fermées seulement (pas de survol hyperbolique ni d'objet interstellaire), période toujours positive | `core/orbits/OrbitElements.java:15` | levé par les `MotionType` (T7) ; fournir une loi hyperbolique (P) |
| L32 | Une horloge unique, jamais à rebours, taux ≤ 100 000 ; pas de temps propre par système | `core/time/UniverseClock.java:5,27` | dilatation : impossible sans horloges multiples ; `Clock` par système (M) ; le plafond doit devenir un réglage |
| L33 | Le temps avance du temps réel pendant l'arrêt | `SpaceSimulation` | levé par `ClockPolicy` (T2) ; la méthode d'enregistrement manque dans `RegisterSpaceEvent` |
| L34 | Au plus 200 événements terminés en historique, 20 rattrapés par type | `core/events/EventManager.java:33,35` | réglages (T5) |
| L35 | Une étoile seule éclaire (la première) : étoiles binaires mal rendues | `core/view/SkyView.java:28` | `apparent` doit rendre toutes les sources avec luminosité (P) |
| L36 | Pas de masse, température, composition, ressources, biomes, étiquettes sur un astre ; champs JSON inconnus ignorés | `core/bodies/Body.java:10`, `DefinitionLoader` | T7 ajoute `extra` (chaîne) ; préférer des composants typés enregistrables avec `Codec` (M) |
| L37 | `name` est une chaîne : pas de nom traduisible pour les astres et les zones | `Body.java:10`, `Zone.java:8` | `Component` ou clé de traduction (P) |
| L38 | Le moteur garde des couleurs dans `Body` et `Atmosphere` : un mod n'a pas d'endroit typé pour texture, modèle, anneaux | `Body.java:10` | données client libres par astre (P) |
| L39 | Aucune donnée attachable à un astre, une zone ou un événement après leur création (terraformation, réserve d'un gisement) | plan : `data` sur véhicule et région seulement | `data` partout, avec synchronisation filtrée (P) |
| L40 | `Vessel.data` en `byte[]` mais `setData(CompoundTag)` : incohérence, et aucune version de données | plan T3 | un seul type, plus un entier de version par type (P) |
| L41 | Point de vue d'un joueur sans orientation ni décalage ; un seul par joueur, donc pas de caméra distante, de drone, de télescope | `ViewpointService` | `Pose`, et requêtes client depuis n'importe quel point (P) |
| L42 | Pas d'API pour obtenir la position astronomique d'un joueur hors ligne ou d'un bloc précis d'une région | `mod/server/SpaceServer.java:89` | `positionOf(level, pos)` et dernière position persistée (P) |
| L43 | Un voile de passage choisi par effet, sans donnée (destination, durée, couleur) | `TransitService.move(…, Id effect)` | ajouter un `CompoundTag` (P) |
| L44 | Commandes d'administration sans déplacement ni suppression de véhicule, annulation d'événement, diagnostic d'un mod, rechargement rapporté | `mod/server/SpaceCommands.java` | à ajouter avec les services (M) |
| L45 | Aucun contrat de fil ni de réentrance : les services sont-ils appelables hors du fil serveur, depuis un événement ? | plan | le documenter ; refuser hors fil ; accès en lecture sûr par instantané (P) |

### 2.4 Valeurs et formes figées dans le code

| Valeur | Fichier:ligne | Sort prévu |
|---|---|---|
| Parcelles : pas 4096, côté 512, Y 0, hauteur 256, quai Y 96, rayon 3 | `core/stations/Parcels.java:8-13` | T6 : grille par espace ; quai dans l'exemple |
| Un véhicule par joueur | `core/vessels/VesselRegistry.java:39,81` | T3 : levé |
| Destinations `sealed` (orbite, quai, site), réseau sur 3 octets | `core/vessels/Destination.java:7-17`, `mod/network/SpaceNetwork.java` | T3 : levé |
| Orbite basse : rayon × 2,5, inclinaison 0,35, période 600 ; phase 0,7 | `core/bodies/Anchor.java:10,14`, `core/vessels/Navigation.java:42` | non mentionné : en faire la valeur par défaut d'une destination remplaçable |
| `BodyType` = étoile, planète, lune | `core/bodies/BodyType.java:3` | T7 : `Id` |
| Un seul astre sans parent | `core/bodies/Universe.java:53` | T7 : levé |
| Champ : 5000 astéroïdes, taille 2 à 24, rayon ≤ 5e14, anneau circulaire | `core/world_generation/DefinitionLoader.java:81`, `AsteroidField` | plafond réglable (T10) ; taille et forme à ouvrir (générateur enregistrable) |
| Secteur 16 à 2^20, figé par monde | `core/sectors/SectorStore.java:62,84-86` | à documenter |
| Point d'atterrissage à ±30 000 000 | `DefinitionLoader.java:258` | limite de Minecraft |
| Noms de station 32 caractères ; silhouette 2000 cubes, ±128 | `core/stations`, `mod/server/Stations.java:116` | au type de région ; silhouette à paginer |
| Décalage d'orbite 0,012 × (n mod 500) | `mod/server/Stations.java:77` | au type de région |
| Types d'événements comète, tempête, épave ; épave seule visitable ; tout type non comète envoyé comme épave | `core/events/BuiltinEvents.java`, `mod/server/Exploration.java:108,306` | T5/T9 : levé |
| Objets du ciel : 3 genres numérotés | `mod/network/SpaceNetwork.java` (`SkyObject`) | T9 : `Id` |
| Cabine 7 × 7 × 4 et ses blocs | `mod/server/Shuttles.java:46-47` | T4 : exemple |
| Coordonnées en mètres entiers 64 bits, 1 unité = 1 m | `core/coordinates/SpacePos.java:7` | voir L46 |

**L46. Échelle de l'univers.** `long` en mètres : ±9,2e18 m, environ ±975 années-lumière ; un écart relatif en `double`
perd le mètre au-delà de 2^53 (environ 0,95 année-lumière). Une galaxie à l'échelle réelle (100 000 al) est impossible ;
seule une échelle compressée l'est. Levée (M, à décider maintenant car `SpacePos` est public) : repère à deux étages
(système : coordonnées galactiques ; position : mètres dans le système), ou facteur d'échelle par racine.

### 2.5 À corriger dans les signatures du plan avant de coder

1. `SpaceStorage` : lot atomique, écriture différée, cache (L01).
2. `Vessel`, `Region`, `SkyObjectView`, point de vue : `Pose` ; véhicule piloté (L05).
3. `VesselType` : visibilité, données client, équipage (L06, L10).
4. `TrajectoryPlanner` : recevoir le `Vessel` ; `ClientSpace.poseOf` (L14, L15).
5. `DestinationType` : vérification d'autorisation ; contexte de résolution (L13, L16).
6. `DimensionService.create(key, stem, seed, levelClock)` ; `unload` distinct de `remove` (L02, L03, L63).
7. `SpaceService` : astres persistés, `BodyRemoveEvent`, lots, événement de changement (L08, L27).
8. Nouveaux services : objets, environnement, requêtes spatiales, zones, planificateur (L04, L07, L09, L11, L23).
9. Événements promis absents : embarquement, atterrissage, décollage, bord (L26).
10. Paquets exposés : `core.view`, `core.asteroids` (L30).
11. `ApiSurfaceTest` (T10) interdit de retirer une ligne sans dépréciation : les records publics figent leurs
    composants. Préférer interfaces et builders pour `Vessel`, `Region`, `Body`, `Zone`, `SpaceEvent`.

### 2.6 Cycle de vie

| n° | Situation | Constat |
|---|---|---|
| L47 | `/reload` | l'univers est remplacé entier ; le sort des astres posés par code en jeu n'est pas défini (L08) ; les orbites modifiées déplacent d'un coup véhicules et stations ; aucun événement (L27) |
| L48 | Retrait d'un mod de contenu | le plan conserve les données de type inconnu (bien). Le renvoi à l'Overworld d'un joueur dont la dimension a disparu (T4) ne peut pas venir de l'exemple retiré : le mettre dans le **moteur**, ou vérifier que Minecraft le fait déjà [non vérifié]. Ses blocs dans les parcelles sont perdus (Minecraft). Ses astres disparus entraînent L08 (b) |
| L49 | Ajout sur un monde existant | moteur dormant → actif : convient. Une grille de parcelles est figée au premier usage : un mod ne peut plus la corriger (prévoir une commande de migration) |
| L50 | Mise à jour d'un mod | `SpaceStorage` et `data` sans version ni crochet de migration ; formats du moteur sans cadre de migration (`StationRegistry.java`, `VesselRegistry.java`, `EventManager.java` : format inconnu = enregistrement ignoré). La 0.1 peut s'en passer ; l'API publiée non |
| L51 | Version antérieure du moteur | refus net (`ShardCodec`) : convient |
| L52 | Restauration | `/space backup` copie les données du moteur sans les chunks des régions, et il n'y a pas de commande de restauration : une restauration manuelle peut désaccorder monde et registres |

### 2.7 Multijoueur et serveur dédié

| n° | Constat | Levée |
|---|---|---|
| L53 | Protocole exact `"1"` des deux côtés (`mod/network/SpaceNetwork.java`, `PROTOCOL::equals`) : client vanilla refusé même quand le moteur seul, côté serveur, suffirait (mod d'économie) | `acceptMissingOr` après T9 (P) |
| L54 | Un univers = un monde sur un serveur : pas de partage entre serveurs derrière un proxy, pas de stockage externe | interface de stockage remplaçable et messages inter-serveurs (TG) |
| L55 | L'affichage client extrapole l'horloge 3 s au plus, pas d'interpolation des objets mobiles | indispensable au pilotage : interpolation et prédiction (M, lot 3) |
| L56 | Demandes client : seule existe « choisir un cap » ; un mod ouvre son propre canal (possible), mais le moteur n'offre pas ses contrôles d'autorisation en service | exposer `mayCommand`, `member`, `allowed` (P) |

### 2.8 Compatibilité

| n° | Sujet | Constat |
|---|---|---|
| L57 | Génération du monde | raccord des planètes finies par le `NoiseRouter` **non vérifié** (lot 2). Il ne couvrira pas un `ChunkGenerator` propre (plat, monde-vide, générateurs de mods) ; structures et décorations dépendent de la position du chunk. Prévoir `WrappingProvider` que le générateur d'un mod peut implémenter, sinon le bord brut |
| L58 | Dimensions créées en jeu | absentes du registre `LEVEL_STEM` (choix du plan) : un mod qui parcourt ce registre ne les voit pas, un qui parcourt `getAllLevels` les voit [non vérifié au cas par cas] |
| L59 | Claims (FTB Chunks, etc.) | les protections passent par les événements Forge à priorité normale ; un claim et une région peuvent se contredire sans arbitrage. `RegionProtectionEvent` (T6) aide ; **lot 3 T6** : réglage `protection.priority`, abonnement au démarrage du serveur, jamais d'événement déjà annulé, refus de région posé après un `ALLOW` d'un tiers ; ordre documenté (MODDING.md), testé avec des écouteurs à nous à chaque rang, [non vérifié avec un mod réel] |
| L60 | Embeddium, Oculus, shaders | après T9 le moteur ne dessine rien : à la charge des mods. Un pack de shaders peut remplacer le ciel d'un `DimensionSpecialEffects` [non vérifié] |
| L61 | Cartes (JourneyMap, Xaero) | ignorent le repli d'un bord à l'autre [non vérifié] |
| L62 | Téléportation d'autres mods, `/tp` | arrivée libre dans la dimension spatiale, puis renvoi par `keepInBounds` (L17) |

### 2.9 Performances

| n° | Plafond | Origine |
|---|---|---|
| L63 | Chaque dimension créée reste chargée et est recréée à chaque démarrage : mémoire et temps de démarrage croissent avec le nombre de planètes visitées. `remove` détruit ou oublie ; il manque « décharger, recharger à la demande » | T8 |
| L64 | `dominantBodyAt` et `positionOf` : parcours linéaire et recalcul de la chaîne des parents | `core/bodies/Universe.java:140-168` |
| L65 | `SkyView` trie tous les astres à chaque image | `core/view/SkyView.java:42` |
| L66 | Définitions : un paquet par fichier, mais tout l'univers à chaque joueur et à chaque changement | `SpaceServer.java:232-234` |
| L67 | Tout le travail du moteur est sur le fil serveur, à 0,05 s fixes par tick quelle que soit la cadence réelle | `SpaceServer.java:212` |
| L68 | Mesures limitées à une moyenne de tick : ni par système, ni disque, ni réseau, contrairement au cahier §16 | `SpaceServer.java:229` |

L01 reste le premier plafond.

### 2.10 Vraies impossibilités (Minecraft 1.20.1, Forge)

Elles ne sont pas levables par le moteur seul ; la documentation doit les dire.

| Impossibilité | Preuve | Contournement |
|---|---|---|
| Hauteur d'une dimension : 4064 blocs, Y de −2032 à 2031, multiples de 16 | [bytecode] `DimensionType` (`Y_SIZE` = 2^12 − 32) | altitude astronomique hors monde (déjà le cas) |
| Horizontal : ±30 000 000 ; bordure ≤ 59 999 968 ; déplacement client borné à ±3e7 et ±2e7 en Y | [bytecode] | planète raccordée : rayon ≤ environ 9 549 km |
| Type de dimension, biome, type de dégâts nouveaux en cours de partie | [bytecode] registres synchronisés à la connexion | réserver au chargement des types génériques réutilisés par les dimensions créées |
| Pas d'orientation libre du corps : boîtes de collision droites, joueur debout ; gravité vers un centre quelconque, marche sur planète ronde | [non vérifié au bytecode] sans mixins | roulis de caméra seulement (`ComputeCameraAngles.setRoll` [bytecode]) |
| Bâtiment de blocs mobile où l'on marche | aucune collision de blocs mobiles en vanilla [non vérifié] | AxionEngine, ou cabine immobile (choix actuel) |
| Deux dimensions affichées à la fois, transition sans changement de monde | un seul `ClientLevel` [non vérifié] ; mixins type Immersive Portals | voile de passage |
| Distance de dessin : plan lointain à 4 × la distance de rendu en blocs (768 pour 12 chunks) | [bytecode] `GameRenderer.getDepthFar` | dessiner à l'échelle : à la charge du mod |
| Paquet : 1 Mio serveur → client, 32 767 octets client → serveur | [bytecode] | découper |
| Rien ne tourne serveur éteint | conception | rattrapage (L11) |

### 2.11 Jeux-épreuves

Avec le lot 1 tel qu'écrit, sans correction.

| Jeu | Possible | Ne pourrait pas |
|---|---|---|
| Hyperespace à la Star Wars | départ annulable, durée modifiable, voile propre, plusieurs systèmes | tunnel où l'on marche avec événements à mi-course et sortie forcée (L12, L24) ; interdicteur (L09, L12) ; flottes et PNJ (L01, L11) |
| Elite | plusieurs systèmes, stations, propriétaires libres | pilotage et combat (L05, L09) avant le lot 3 ; marché persistant sûr (L01) ; trafic PNJ (L11) ; furtivité et capteurs (L06, L09) ; distances réelles (L46) |
| No Man's Sky | astres et dimensions créés en jeu | terrains différents (L03) ; jour et météo par planète (L02) ; faune et flore par planète sans biomes déclarés au chargement ; centaines de planètes (L63, L08) ; voir le relief depuis l'orbite (impossible) |
| Kerbal | orbites képlériennes, horloge accélérable | assemblage de pièces, poussée, étages, manœuvres orbitales, atterrissage physique : AxionEngine ou lot 3 ; traînée et rentrée (L07) ; accélération physique cohérente avec le temps |
| Économie de stations | régions protégées, stockage de mod, événements | transactions (L01), production hors ligne (L11), chunks tenus (L21), factions (L25), tailles de stations (L18), stations en orbite déplaçables avec leurs blocs (L20) |
| Galaxie procédurale | `MotionType`, astres par code | graines (L03), persistance et coût d'ajout (L08), échelle (L46), envoi de tout l'univers (L66) |
| Anneaux | dessin libre ; champ d'astéroïdes circulaire | anneau à lacunes, épaisseur, minage persistant d'un bloc de glace (L04) |
| Étoiles binaires | deux mouvements autour d'un corps invisible ou deux racines | éclairage à deux sources (L35) ; trois corps réels (mouvement fonction du temps seul) |
| Trou noir | astre de type propre, zone sphérique | masse et attraction (L07), disque et lentille (au mod), temps ralenti près de l'horizon (L32), capture d'un véhicule (L09, L12) |
| Planète déplacée ou détruite | `putBody`, `removeBody` | retrait sûr et persistant (L08), sort de sa dimension et de ses occupants, débris (L04) |

## 3. Partie 2 : capacités absentes du moteur, domaine par domaine

« Moteur » veut dire données, règles remplaçables et accroches, jamais contenu ni interface. « CdC » : demandé par le
cahier des charges. « AxionEngine » : **non** = faisable maintenant ; **oui** = en dépend ; **partiel** = version simple
maintenant, version physique ensuite.

| n° | Domaine | Manque (absent du code et, sauf mention, de la conception 0.2) | CdC | AxionEngine |
|---|---|---|---|---|
| M01 | Gravité | champ de gravité par position, variation avec l'altitude, transitions entre influences, application aux vivants et aux objets | §11 | non pour les entités ; oui pour les assemblies |
| M02 | Gravité artificielle | volumes à gravité propre (pont de station, anneau tournant : intensité seulement, pas d'orientation) | §11 | non (intensité) ; orientation impossible |
| M03 | Apesanteur et sortie extravéhiculaire | sortie hors parcelle, mouvement libre, retour à bord ; « hors de ce lot » dans la conception §8 | §3 (M13) | partiel |
| M04 | Atmosphère et respiration | densité, pression, composition, respirabilité ; volumes étanches et pressurisés, fuite, combinaison (accroche) ; son dans le vide (`PlaySoundEvent`) | §8 | non |
| M05 | Température | valeur par lieu, ensoleillement et ombre, effets remplaçables | §8 | non |
| M06 | Radiations | intensité par zone et par étoile, blindage, dose cumulée par joueur et véhicule | §12 | non |
| M07 | Effets de zone | nébuleuses, débris, anomalies, turbulences, forte gravité, ressources rares : la zone n'émet qu'un message | §12 | non |
| M08 | Collisions | astres, véhicules, stations, astéroïdes, constructions, objets mobiles, formes simplifiées | §11 | partiel |
| M09 | Dégâts | points d'intégrité par véhicule, région, composant ; sources de dégâts ; réparation ; destruction et débris | §10 (état) | partiel (`axion-api/damage` pour les assemblies) |
| M10 | Combat | armes et projectiles spatiaux, portée, verrouillage, boucliers (accroches), mort dans l'espace et réapparition | — | partiel |
| M11 | Véhicules et composants | orientation, vitesse, masse, état, composants, propulsion, inventaire, équipage ; modèles de vol et de propulsion (promis conception §3, lot 3) | §10 | partiel : données maintenant, physique M14 |
| M12 | Masse, cargaison, énergie, carburant | grandeurs, capacités, consommation par trajet, production ; ponts vers les capacités Forge (énergie, objets, fluides) pour un véhicule ou une région | §10 | non |
| M13 | Amarrage | ports, alignement, attache entre véhicules et stations, mouvement solidaire, passage d'équipage | §3, §10 | partiel : amarrage logique maintenant ; `Attachments` d'AxionEngine ensuite |
| M14 | Véhicules porteurs | véhicule dans un véhicule (hangar), convois, flottes | — | non |
| M15 | PNJ et trafic autonome | pilotes non joueurs, ordres, itinéraires, simulation à trois niveaux (détaillé, simplifié, analytique) et passage entre eux | §10 | non |
| M16 | Factions et propriété | fournisseur de factions, alliances, rangs, territoires spatiaux, propriété transférable et partagée | — | non |
| M17 | Économie et ressources | gisements par astre et astéroïde avec réserve qui s'épuise, extraction hors ligne, transactions | §8 | non |
| M18 | Minage et astéroïdes | astéroïde modifié, miné ou déplacé devenu persistant sans expiration ; champs à forme, volume, densité, ressources, mouvement ; générateur de forme remplaçable | §12 | non (corps physiques : oui) |
| M19 | Météorites | apparition, trajet, entrée atmosphérique, impact, cratère, ressources | §12 | non pour la logique ; partiel pour les impacts sur véhicules |
| M20 | Météo et événements | météo spatiale et par planète liée à l'horloge ; événements avec zone, conditions, paramètres, conséquences, chaînes et scénarios | §9, §12 | non |
| M21 | Génération procédurale | graine d'univers offerte aux mods (elle existe dans `SpaceSimulation`, non exposée), fournisseur d'astres et de systèmes à la demande, chargement des systèmes par morceaux, déterminisme | §8 | non |
| M22 | Surfaces | états générable, généré, modifié, chargé, déchargeable ; reliefs, biomes, ressources, cavernes, océans déclarables par astre | §8 | non |
| M23 | Capteurs et communication | portée, détection, occlusion par un astre, signatures, délai de transmission, balises, réseaux | — | non |
| M24 | Navigation | calcul d'itinéraire, prédiction de position et d'arrivée, fenêtres de transfert, sauts et portails comme types de trajet, mécanique de manœuvre (poussée orbitale) | §10 (changements de cap) | non (modèle) ; partiel (vol) |
| M25 | Temps | planificateur persistant, temps par planète, dilatation par système | §9 | non |
| M26 | Lieu du joueur | rattachement persistant (planète, véhicule, station, espace libre), position hors ligne, réapparition à bord | §10 | non |
| M27 | Permissions | droits par action et par rôle, intégration aux mods de permissions (`PermissionAPI` de Forge [non vérifié au bytecode]), quotas par joueur ou faction | — | non |
| M28 | Stockage et secteurs | états de secteur utilisés, priorités de chargement, index spatial, regroupement en fichiers de région, compactage, passage atomique d'un secteur à l'autre | §6 | non |
| M29 | Constructions | orientation et dimensions d'une construction, chantiers, plateformes et bases déclarables, entités incluses | §7 | non |
| M30 | Sauvegarde | incrémentale, sans bloquer, restauration, contrôle d'intégrité étendu aux chunks | §17 | non |
| M31 | Réseau | différentiel, fréquences adaptées, priorités, compression, interpolation, numéros de séquence sur tous les messages | §13 | non |
| M32 | Performances | travail sur plusieurs cœurs, budgets par tâche, mesures par système, mémoire, disque, réseau | §16 | non |
| M33 | Administration et mise au point | inspecter et modifier objets, véhicules, régions, stockage ; téléportation en coordonnées spatiales ; journal des événements de l'API ; mode de trace ; vérification des définitions avec erreurs lisibles | §16 | non |
| M34 | Activation | couper le moteur ou un domaine sans détruire les données (`enabled` prévu T10) ; désactivation par système ou par mod | §2 | non |
| M35 | Essais pour les mods | utilitaires GameTest dans l'API (avancer l'horloge, faux véhicule, monde de secours), essais de charge à plusieurs joueurs | §18 | non |

**Écarts assumés avec le cahier des charges**, à confirmer par Killian plutôt qu'à implémenter d'office : dessin dans
l'espace et niveaux de détail (§14, sortis du moteur par sa décision) ; recentrage local (§5) remplacé par la cabine
immobile ; secteurs 3D comme support des constructions (§6, §7) remplacés par des parcelles dans une dimension.

### Ce qui dépend vraiment d'AxionEngine

Corps physique d'un véhicule (6 degrés de liberté, collisions fines), intérieur mobile où l'on marche, étages qui se
séparent, amarrage physique, traînée et portance, impacts qui déforment. Tout le reste (données, environnement,
requêtes simples, économie, PNJ abstraits, événements, permissions, administration) se fait maintenant.

`BESOINS-AXIONENGINE.md` (relevé au commit `63214be8`) est à relire : au commit `980a3f65`, `axion-api` déclare
`linearVelocity`, `angularVelocity`, `applyImpulse`, `applyForce`, `applyTorque`, `teleport(Transform, reset)`,
`setKinematicTransform`, `carried`, les sièges, l'énergie et une échelle de distance par dimension. S7 et une partie de
S4 semblent donc couverts (déclarations lues, comportement non essayé). Une recherche par nom ne trouve toujours ni
gravité par assembly (S5), ni milieu (S6), ni capture et restauration (S1, S2). Proposition générique : ne pas faire
dépendre `space-api` d'AxionEngine et offrir une interface `VesselBody` que le pont AxionEngine implémentera.

## 4. Ce qui n'a pas été vérifié

- Aucune exécution : les coûts (L01, L29, L63) sont lus dans le code, pas mesurés.
- Levées de L02 et L03 : lecture du bytecode seulement, à prototyper.
- Raccord par `NoiseRouter`, shaders, claims, cartes, mods de génération : non essayés.
- AxionEngine : noms de méthodes d'`axion-api`, pas leur comportement.
