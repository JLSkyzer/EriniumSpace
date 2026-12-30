# Audit des limites pour les moddeurs (29/12)

Rapport d'un agent en lecture seule, tel qu'il l'a rendu. Killian autorise à appliquer ses recommandations sans redemander
(29/12). Les numéros de ligne datent du moment de la lecture.

**Réponse courte : non, on limite encore le moddeur.** Les gros plafonds de l'audit de départ sont en grande partie levés. Il reste beaucoup de choix à nous, presque tous levables avec un effort petit ou moyen.

Audit en lecture seule : rien modifié, rien lancé. Un autre agent écrivait dans le dépôt, les numéros de ligne peuvent avoir bougé. Effort : P petit, M moyen, G grand.

**Racines des chemins**
- `S` = `M:\srv\projet\ModSpatial\space-mod\src\main\java\fr\eriniumgroup\space\server`
- `M` = `M:\srv\projet\ModSpatial\space-mod\src\main\java\fr\eriniumgroup\space`
- `A` = `M:\srv\projet\ModSpatial\space-api\src\main\java\fr\eriniumgroup\space\api`
- `C` = `M:\srv\projet\ModSpatial\space-core\src\main\java\fr\eriniumgroup\space\core`

## Passe 1 : L01 à L65

« Levé » = j'ai vu la signature ou le code. Je n'ai pas relu chaque implémentation ni rien essayé.

**Levés (45)**
L01 SpaceStorage.java:23 · L03 DimensionService.java:130 · L04 ObjectService.java:30 · L05 Pose.java:19 · L06 VesselType.java:70 · L07 EnvironmentService.java:37 · L08 BodyService.java:50 · L10 VesselService.java:210 · L12 VesselService.java:107 · L13 DestinationType.java:51 · L14 TrajectoryPlanner.java:86 · L15 ClientSpace.java:38 · L17 Flights.java:704 · L18 RegionService.java:77 · L19 RegionRequest.java:32 · L20 StructureService.java:68 (sauf engins, voir C) · L21 RegionService.java:204 · L22 Body.java:62 · L24 SpaceEventType.java:69 · L25 VesselService.java:196 · L26 TakeoffEvent.java:10 · L27 UniverseChangedEvent.java:13 · L28 RegionService.java:175 (reste `setBlock` direct, voir A) · L29 PlacementRequest.java:13 · L30 SkyView.java:31 · L31 RegisterSpaceEvent.java:79 · L33 RegisterSpaceEvent.java:222 · L34 SpaceConfig.java:195 · L36, L38 Body.java:117 · L37 Label.java:11 · L39 ZoneService.java:104 · L40 Vessel.java:62 · L42 ViewpointService.java:56 · L43 TransitRequest.java:44 · L45 ApiImpl.java:54 · L46 SpacePos.java:23 · L47 UniverseChangedEvent.java:13 · L48 MODDING.md:1274-1290 (vu dans la doc seulement) · L51 ShardCodec.java:52 · L54 RegisterSpaceEvent.java:231 · L56 VesselService.java:400 · L59 SpaceConfig.java:322 · L62 Flights.java:704 · L63 DimensionService.java:170

**Levés en partie (8)**
- L02 : jour et météo par monde, sauf l'Overworld (`S\Levels.java:209`).
- L16 : refus possible seulement pour les destinations d'un mod (DestinationType.java:77).
- L23 : les zones ne voient que joueurs et véhicules (`A\zones\SubjectKind.java:4`).
- L32 : plafond de vitesse réglable, mais une seule horloge (UniverseClock.java:6).
- L35 : le ciel voit toutes les étoiles, le rayonnement une seule (BodyLayer.java:219).
- L41 : toujours un seul point de vue par joueur (ViewpointService.java:24).
- L44 : pas de commande pour déplacer ou retirer un véhicule (SpaceCommands.java:91).
- L50 : les données des mods sont versionnées, un format du moteur inconnu est ignoré (`C\fleet\Fleet.java:73`).

**Encore là (12)**
- Lot 5 : L09 (SpatialService.java:11), L64 (Universes.java:287).
- Lot 6 : L11 (Scheduler.java:8).
- Lot 7 : L49 (CellAllocator.java:68), L52 (SpaceCommands.java:253), L53 (SpaceNetwork.java:32), L55 (ClientView.java:82), L65 (SkyView.java:74).
- Lot 8 : L57 (Surface.java:16), L61 (même lot, rien dans le code).
- Lot 10 : L60 (le moteur ne dessine rien).
- Notre choix, dans aucun lot à venir : L58 (Worlds.java:179), repris en A.

En plus : L66 levé (Visibility.java:242), L67 et L68 encore là (lot 7).

## A. Nos choix, à lever (les plus gênants d'abord)

**Mondes, vols, passages**
1. L'Overworld ne peut avoir ni jour ni météo du moteur. `S\Levels.java:209`. Loi sur demande explicite. M
   - **Levé (29/12).** `setClock`, `setWeather`, la commande et les lois écrites par une surface acceptent l'Overworld ; les mondes sans loi la suivent. Sa graine reste celle de la partie (Minecraft).
2. Impossible de choisir la vitesse, l'orientation ou la surface d'une entrée d'atmosphère : chute verticale imposée. Seuils globaux. `S\Atmospheres.java:184-191, 245-257`. Accesseurs sur l'événement, réglage par astre. P
   - **Levé (29/12).** Composant d'astre `eriniumspace:atmosphere_entry` (seuil, vitesse, remise à plat, surface, voile, durée) ; `AtmosphereEntryEvent` choisit surface, endroit, vitesse, assiette, voile et durée.
3. Deux mods ne peuvent pas habiller l'entrée d'atmosphère : un seul voile par effet. `M\client\PassageVeils.java:24`, `S\Atmospheres.java:114,441`. Effet choisi par événement ou par astre. P
   - **Levé (29/12).** Le voile se choisit par astre ou par événement (entrée et sortie), avec ses données ; chaque mod déclare le sien sous son identifiant, la priorité des événements Forge départage.
4. Aucun passage de moins de 44 ticks, aucun trajet plus court que le minimum global. `S\Transits.java:45`, `S\VesselServiceImpl.java:546`. P
   - **Levé (29/12).** `TransitRequest.minimumTicks`, réglage `transit.playerMinimumTicks`, `TrajectoryPlanner.minimumDuration` et `travel.minimumSeconds` à `0`. Les passages d'atmosphère se règlent aussi par événement et par astre (ligne 2).
5. Impossible d'interdire à un joueur une destination du moteur (orbite, surface, véhicule, objet, région). `A\vessels\DestinationType.java:77`, `S\EngineTypes.java`. `VesselType.mayTravel`. P
   - **Levé (29/12).** `VesselType.mayTravel` et l'événement annulable `TravelPermissionEvent`, pour toute destination. Les opérateurs passent toujours, comme ailleurs.
6. Zones de vol et espaces à parcelles seulement par data pack. Sans zone de vol, un engin ne quitte pas son monde. `S\Flights.java:169`. Déclaration par code, aussi en cours de partie. M
   - **Levé (29/12)** : `RegisterSpaceEvent.flightZone` / `cellSpace` et `SpaceService.layouts()` (pose, retrait, retour) en cours de partie ; non sauvegardé, à redire au démarrage.
7. Vol groupé fermé : distances globales, algorithme non remplaçable, engin ramené à sa case. `S\Flights.java:203,474`. M
   - **Levé (29/12)** : une zone écrit ses distances et peut nommer un rangement de mod (`RegisterSpaceEvent.flightArrangement`) ; sans rien, les réglages `flight.*` et le rangement du moteur.
8. Orbite basse figée à 2,5 rayons. `C\fleet\Flight.java:27,103`. Donnée d'astre. P
   - **Levé (29/12)** : composant `eriniumspace:low_orbit` par astre (rayon, période, excentricité, plan, phase) ; sans lui, les valeurs d'avant.
9. Le type d'un véhicule ne change jamais, ses états sont une liste fermée, un véhicule amarré ne se pose pas seul. `C\vessels\VesselState.java:19`, `S\VesselServiceImpl.java:690`. P à G
   - **Levé en partie (29/12)** : `VesselService.retype`. Restent : deux véhicules amarrés ne se posent pas ensemble (les désamarrer, les poser, les réamarrer ; travail chez nous, pas une limite de Minecraft) ; la liste des états (`VesselState`) reste fermée, un mod garde les siens dans `data()`.
   - **Levé (30/12)** : ce qui est amarré se pose, vole, décolle, change de monde et voyage d'un bloc, avec les charges traînées ; reprise après arrêt ; `VesselTowEvent`, `VesselTowLoadEvent`, `vessels.dockedMoveTogether`. Un ancrage défait par un passage raté est refait (`PilotableBody.anchor`). Essais `DockingGameTests`, `PassageGameTests`. **Reste, choix à nous** : la liste des états (`VesselState`, où est un véhicule) est fermée ; un mod ajoute ses destinations (`DestinationType`), ses trajets (`TrajectoryPlanner`) et garde ses états dans `data()`.
   - **Levé (30/12, suite)** : `VesselState.Custom` (`VesselService.enter`, `VesselRequest.state`), sauvegardé et envoyé aux clients (protocole 10) ; le moteur le traite comme un véhicule abandonné à son ancrage. Essais `VehicleGameTests.aModPutsAVesselInAStateOfItsOwn`, `FleetTest`, `ViewCodecTest`.
10. Un corps de véhicule d'un mod qui ne « dure » pas n'emporte pas son équipage en trajet. MODDING.md:633. M
   - **Levé (29/12)** : `VesselBodyProvider.travelsWithCrew()` (faux par défaut).
11. Le corps AxionEngine du moteur ne peut pas être complété ; détection du sol en dur ; deux fournisseurs sans priorité. `M\bridge\axion\AxionBody.java:52-54`. M
   - **Levé (29/12)** : `VesselBodyProvider.priority()`, `RegisterSpaceEvent.pilotableBodyDecorator` et `ForwardingPilotableBody`, sur tout corps, celui d'AxionEngine compris.

**Univers**
12. Un seul générateur procédural à la fois. `S\Procedural.java:196`. Plusieurs, avec identifiant. M
    - **Levé (29/12).** `procedural.generator` est une liste, `SystemGenerator.automatic()` sert sans réglage (écarté par `procedural.excludedGenerators`), `ProceduralService.realize(générateur, …)`, `realized(générateur)`, `generators()`, racine d'identifiants par générateur (`idRoot()`).
13. Règle de l'« astre dominant » non remplaçable. `C\universe\Universes.java:287`. M
    - **Levé (29/12).** Composant `eriniumspace:dominance` (priorité, avant la taille de la sphère) et `RegisterSpaceEvent.dominanceRule`, appliquées après, côté serveur et client.
14. Pas d'axe incliné ; rotation et gravité négatives refusées ; rien ne tourne autour d'un véhicule ; la loi du ciel ne reçoit que 4 nombres. `C\bodies\Body.java:275,284`, `C\motion\Motion.java:19`, `C\environment\SkyVisibility.java:21`. P à M
    - **Levé (29/12).** Composant `eriniumspace:axial_tilt` et `BodySpin` ; gravité et rotation négatives acceptées (data pack et code), la gravité négative soulève entités et engins ; `SkyVisibility.visibility(SkyConditions)` reçoit astre, altitude, heure, temps et univers. « Rien ne tourne autour d'un véhicule » était **faux** pour les objets (ancre `Ref.vessel` + Kepler, essai `anObjectOrbitsAVehicle`) ; un astre, donnée de l'univers, ne tourne qu'autour d'un astre.
15. Ni régler ni faire sauter l'heure de l'univers. `A\SpaceService.java:44`. P
    - **Levé (29/12).** `SpaceService.setTime` (avant ou arrière), `/space time set|add`, `UniverseTimeSetEvent`.
16. Une loi de jour ou de météo changée dans un data pack est ignorée pour un monde qui en a déjà une. `S\Levels.java:145,154`. P
    - **Levé (29/12).** Constat confirmé. La loi déclarée remplace ou retire celle qu'elle avait posée ; celle d'un opérateur, d'un mod ou d'un plan de fournisseur reste.
17. Un monde créé subit la bordure, les règles de jeu et la difficulté de l'Overworld, et manque à la liste `LEVEL_STEM`. `S\Worlds.java:190`, `S\EngineLevelData.java:22`. Détour : nos propres données de monde. M
    - **Levé (29/12)** pour la bordure, les règles et la difficulté (`ownBorder`, `setGameRule`, `setDifficulty`, tout monde sauf l'Overworld). Restent de Minecraft : le client affiche la difficulté du serveur ; `LEVEL_STEM` n'est pas rempli (registre gelé et écrit dans `level.dat`, qui ne se relirait plus) : `DimensionService.stem(clé)` le remplace.

**Environnement**
18. Un seul fichier de réglages serveur pour tous les mods et tous les mondes, sans API. `M\config\SpaceConfig.java`. Surcharges par astre ou monde. M
    - **Levé (29/12).** Tout réglage se pose par un mod (`RegisterSpaceEvent.setting`, `SpaceService.settings()`), sans toucher au fichier ; l'environnement, la météo, les étoiles et les météorites peuvent en plus différer par monde ou par astre (composant `eriniumspace:settings`). Les limites et budgets de performance restent communs au serveur.
19. Plafonds en dur dans ces réglages (météorite 20 000 m/s, cratère 64, volume 1 000 000, préchargement 512 blocs) et quotas partagés entre mods (8 météorites, 16 événements). `SpaceConfig.java:542,590,605`, `S\Flights.java:69`. Relever les bornes, quotas par mod. P
    - **Levé (29/12).** Météorites jusqu'à 1e9 m/s et 100 000 en vol, cratère jusqu'à 192 (au-delà il ne tient plus dans un plan de construction, 2^26 places), volume jusqu'à 2^31, préchargement réglable (`flight.preloadBlocks`), quotas propres par espace de noms (`meteorQuota`, `eventQuota`).
20. En mode automatique, un seul astre d'un mod qui déclare un environnement active la gravité de tous. `S\EnvironmentServiceImpl.java:157`. Juger astre par astre. P
    - **Levé (29/12).** Le mode automatique juge chaque planète ou lune seule (sa surface, son espace) ; l'espace entre elles (celui de l'étoile) et au-delà compte dès qu'un astre du système déclare.
21. Loi solaire d'un mod activable seulement par le réglage serveur. `S\SolarChoices.java:24`. API par étoile. P
    - **Levé (29/12).** Une étoile porte sa loi (`weather.solar.law` et ses nombres) dans son composant `eriniumspace:settings`, ou un mod la pose par `SpaceService.settings()`.
22. Liste des dangers fermée (radiation, froid, chaud, vide). `A\environment\Hazard.java:9`. Dangers déclarables. M
    - **Levé (29/12).** `Hazard` est un identifiant, les quatre du moteur en sont des constantes ; `RegisterSpaceEvent.hazard` en ajoute, relevés comme les autres.
23. Les créatures ne sont jamais exposées ; les zones les ignorent. `S\EnvironmentEffects.java:128`, `A\zones\SubjectKind.java:4`. M
    - **Levé (29/12).** Étiquette `eriniumspace:exposed` ou `RegisterSpaceEvent.exposedEntities` : dose, événement et règles comme un joueur. Un type de zone qui le demande (`tracksEntities`) suit n'importe quelle entité. Par défaut, rien ne change.
24. Température jour/nuit, soleil sans latitude, une seule étoile, fuite linéaire : lois non remplaçables une à une. `C\environment\ThermalModel.java:11-13`, `S\environment\BodyLayer.java:109,219`. M
    - **Levé (29/12).** `TemperatureLaw`, `SunlightLaw` (latitude), `StarlightLaw` (plusieurs étoiles) et `LeakLaw`, chacune choisie par monde ou par astre (`environment.laws.*`) ; les lois du moteur restent par défaut.
25. Un protecteur ne peut que réduire un danger ; seuils et air respirable globaux ; les morts-vivants ne suffoquent jamais. `S\environment\Protections.java:26`, `S\environment\BreathApplier.java:66`. P
    - **Levé (29/12).** Un facteur au-delà de 1 aggrave ; les seuils et les gaz se règlent par monde et par astre (A18) ; `BreathRule` dit qui respire, quoi et à quelle pression ; l'étiquette `eriniumspace:needs_air` fait suffoquer un mort-vivant.
26. Le client ne reçoit que pression, altitude et ciel : pas de HUD de température ou de radiation. `A\client\ClientSpace.java:105-125`. M
    - **Levé (29/12).** `ClientSpace.watchEnvironment()` / `localEnvironment()` : pesanteur, pression, composition, température, rayonnement, dose et grandeurs des mods, envoyés seulement à qui les demande (protocole réseau 8).
27. Bateaux, wagonnets et entités de mods gardent la gravité terrestre ; objets et flèches corrigés par à-coups côté client. `S\environment\GravityApplier.java:211`. Enregistrement par type, calcul aussi chez le client. P à M
    - **Levé (29/12).** Étiquette `eriniumspace:falls` et `RegisterSpaceEvent.fallingEntities(id, traction)` ; le client reçoit la part de pesanteur et calcule la même chute (bateau conduit compris). La fluidité à l'écran n'a pas été regardée en jeu.
28. Les engins ne sentent ni les régions, ni les zones attachées à un engin ou à un point, ni plus de 64 zones ; la gravité de surface ne baisse pas avec l'altitude ; l'air est approché ; le contrôleur lit une gravité nulle. MODDING.md:1235-1262, CONFIGURATION.md:440-470. Détour : le moteur pousse lui-même des forces, comme pour la gravité radiale. M
    - **Levé pour la pesanteur (29/12).** Réglage `environment.axion.localGravity` (désactivé par défaut, par monde ou astre) : chaque engin d'AxionEngine reçoit la pesanteur dite là où il est (régions, zones attachées ou de l'espace, cachées, au-delà de 64, altitude), poussée comme une force ; il ne sent pas ses propres zones. **Restent chez AxionEngine** : l'air (approché, sans les régions ni les zones attachées) et la pesanteur lue par un contrôleur de véhicule (`VehicleView.environment()`) : D11 et D13 de `BESOINS-AXIONENGINE.md`.

**Zones, météorites, événements**
29. Zones : la plus petite l'emporte toujours ; celles d'un data pack sont en lecture seule ; un type de zone ne modifie pas l'environnement. `S\ZoneServiceImpl.java:671,330`, `A\zones\ZoneType.java`. P à M
    - **Levé (29/12).** Priorité par zone (`Zone.priority`, `ZoneService.setPriority`, champ `priority` d'un data pack) :
      la plus haute puis la plus petite. Une zone de data pack se déplace, se change et se retire ; la version changée est
      sauvegardée et l'emporte sur le fichier jusqu'à `ZoneService.restore` (`/space zone restore`). Un type de zone
      modifie les conditions (`ZoneType.changesEnvironment` et `environment`), monde et espace, AxionEngine compris pour
      les zones fixées à un monde (avec ce qu'elles changent en leur centre : AxionEngine n'a qu'une valeur par zone).
30. Météorites : elles traversent joueurs et créatures, ne se dévient pas, sont abandonnées hors chunks chargés, et le filtre de cratère s'impose aux lois des mods. `S\MeteorFlight.java:312`, `A\meteors\Meteor.java:73`, `S\CraterPlan.java:200`. P à M
    - **Levé (29/12).** Une météorite rencontre joueurs et entités (`MeteorEntityHitEvent`, réglage
      `meteors.stopAtEntities`, faux) ; elle se dévie, se déplace et change de masse (`Meteor.setVelocity`, `setPosition`,
      `setMass`) ; devant un chunk non chargé elle est perdue, attend ou le charge (`meteors.unloadedChunks`, ou
      `MeteorSpec.unloadedChunks`) ; un cratère d'un mod passe outre les protections qu'il nomme
      (`MeteorCrater.ignores` : régions, incassables, blocs à données).
31. Un seul déroulement de scénario par identifiant pour tout le serveur ; conditions de data pack fermées ; une chaîne ne transmet ni lieu ni données ; événement non prolongeable ; cadence d'une seconde en dur. `S\EventServiceImpl.java:645`, `S\ScenarioLoader.java:73-93`, `S\SpaceServer.java:704`. P à M
    - **Levé (29/12).** Un scénario tourne autant de fois qu'il y a de noms (`ScenarioStart`), avec sa place et ses
      données ; une étape peut garder celles de la précédente (`keep_place`, `keep_data`) ; un enchaînement les transmet
      (`EventChain.at`, `.with`) ; un mod ajoute ses conditions de data pack (`eventCondition`) ; `setEnd` prolonge ou
      écourte un événement ; la cadence est le réglage `events.checkTicks`.
32. Tempête déclenchée ni annulable ni supérieure à 1 ; pluie en tout ou rien à 0,5 (Minecraft accepte une intensité). `A\weather\SpaceWeatherService.java:53`, `S\Levels.java:325`. P
    - **Levé (29/12).** Un orage peut dépasser 1 et porte un nom qui le règle ou l'annule (`boost`, `cancelBoost`, `calm`,
      `boosts`) ; une loi d'étoile aussi dépasse 1 ; la pluie et l'orage d'un monde prennent la force exacte que dit sa
      loi (mixin sur le plafond du tick météo de Minecraft).
33. Pas de revérification d'un volume étanche à la demande. `S\VolumeServiceImpl.java`. P
    - **Levé (29/12).** `VolumeService.recheck(volume)` le recontrôle tout de suite ; `recheck(level, pos)` marque à revoir
      les volumes autour d'un bloc qu'un mod a changé.
    - **Complété (30/12).** Un piston ou une explosion qui perce ou rebouche un volume est vu seul
      (`environment.volume.watchPistonsAndExplosions`) : plus besoin de `recheck` pour eux.

**Protection, propriété, constructions**
34. Joueurs et monstres jamais protégés par une région ; un chevauchement exige l'accord des deux types ; les opérateurs passent partout. `S\RegionProtection.java:401`, `S\RegionServiceImpl.java:367-376`, `S\VesselServiceImpl.java:1630`. P
   - **Levé (30/12).** `RegionType.protects` (joueurs et monstres protégeables) et `mayHarm` (tout dégât d'une entité vivante, `LivingAttackEvent`) ; chevauchement tranché par un `OverlapRule` avant les types ; opérateurs soumis aux droits par `permissions.operator_bypass` ou `operatorsBypass` du type (régions, véhicules, pose, capture, rappel). Reste une limite de Forge : les entités non vivantes n'ont pas d'événement de dégât (gestes, projectiles et explosions sont couverts). Essais `ProtectionRulesGameTests` (rouges code neutralisé).
   - **Complété (30/12)** : cette « limite de Forge » levée par un mixin sur `Entity.isInvulnerableTo` : cadres, tableaux, bateaux, wagonnets, cristaux, objets, orbes et porte-armures passent par `mayHarm`. Reste : un bateau qui se brise en tombant (Minecraft le détruit sans dégât) et une entité de mod qui ne demande pas à Minecraft si elle est insensible.
   - **Complété (30/12, suite)** : le bateau qui se brise en tombant passe par `mayHarm` (mixin `BoatFallMixin`, essai `MechanismGameTests.aFallDoesNotBreakABoatOfARegion`). Reste, de Forge : une entité non vivante d'un mod qui ne demande jamais à Minecraft si elle est insensible se détruit par son propre code ; rien ne le voit (dit dans « Limits »).
35. Un `setBlock` direct d'un autre mod n'est pas arrêté. Possible avec un mixin optionnel (coût en performance à mesurer). MODDING.md:1264. M
   - **Levé (30/12).** Mixin optionnel sur `LevelChunkSection.setBlockState` : un type qui le demande (`guardsModChanges`) juge chaque changement fait par un mod, avec qui agissait (geste de joueur, entité, bloc) ; `RegionService.actingAs` pour le reste ; les zones d'un travail de construction le refusent aussi. Mesuré au mini PC : environ 21 µs par `setBlock` jugé contre 0,5 à 0,8 µs ailleurs (un seul passage). Reste : une écriture directe dans la palette d'une section (`getStates().set`) n'est pas vue. Essais `BlockGuardGameTests`.
   - **Complété (30/12)** : écritures dans la palette d'une section jugées (mixin sur `PalettedContainer`, 18 µs jugée contre 1,4 µs sinon, une passe) ; ce que Minecraft change seul depuis l'extérieur, et la neige et la glace de la météo, jugés pour les types qui le demandent (`guardsNaturalChanges`). Reste : un mod qui remplace l'objet section d'un chunk (écriture de tableau Java, aucun point d'accroche).
   - **Complété (30/12, suite)** : une section de chunk remplacée est vue à la fin du tick (comparaison des objets section des chunks chargés, seulement si un type surveille), jugée, et les blocs refusés remis. Essai `BlockGuardGameTests.aReplacedSectionIsPutBack`. Reste : jusqu'à la fin du tick la section du mod est celle du monde, et l'auteur n'est pas connu.
36. Limites de véhicules et de régions par réglage ou Rank seulement ; pas de permissions Forge. `S\VesselServiceImpl.java:425`, `S\RegionServiceImpl.java:388`, `S\Permissions.java:23`. P
    - **Levé (30/12).** `RegisterSpaceEvent.ownerLimit` : un mod décide les plafonds (véhicules, régions, zones, chunks tenus, poses en cours) pour n'importe quel propriétaire ; nœuds de permission Forge `eriniumspace.admin`, `.command.*`, `.limit.*` pour un gestionnaire sans Erinium Rank. Essais `OwnerLimitGameTests` (un gestionnaire qui accorde un nœud n'est pas essayé).
37. Parcelle libérée toujours vidée (inventaires compris) ; région à parcelles non sortable de ses parcelles ; miniature limitée à 2000 cubes. `S\RegionServiceImpl.java:823`, `S\RegionMirrors.java:47`. P
    - **Levé (30/12).** `releaseCells` (vider, laisser, garder) et `RegionRemoveEvent.setCells` ; `reservedCells`, `inReserved`, `freeReserved` ; `CellEraseEvent` garde un bloc ou une entité ; `mayLeaveCells` ; `miniatureCubes` (jusqu'à 60 000, la maille grandit au lieu de perdre des blocs ; un paquet plus grand attend A39) ; `limits.regionCellsPerSide` (64 était en dur). Essais `CellReleaseGameTests`, `BlockMirrorTest` ; la miniature réglée par un type n'est pas essayée en jeu.
38. Pose et capture : pas de traitement bloc par bloc, pas de relecture d'un plan, voisins non mis à jour, laisses perdues, chunk non chargé refusé. `S\structures\Cells.java:26`. P à M
    - **Levé (30/12).** `processor` (bloc et entité, en capture, pose, déplacement), `StructureService.read`, `updateNeighbors`, laisses portées, `loadChunks` et `structures.chunkWaitTicks`. Essais `StructureOptionsGameTests`. Restent, propres à Minecraft : une place absolue écrite dans des données (bloc de commande, aimant) n'est pas réécrite (`processor` permet de le faire) ; une laisse tenue hors de la zone n'est pas copiée.
    - **Complété (30/12)** : les données d'un bloc ou d'une entité n'ont plus de plafond fixe de 1 Mio (`structures.maxDataBytes`, 16 Mio par défaut, réglable sans plafond).

**Client, réseau, divers**
39. Liste de destinations coupée sans le dire (1000 / 512 Kio), envoi limité à 256 Kio : découper en plusieurs paquets. `S\ClientRequests.java:35-36`, `S\Visibility.java:53`. P
    - **Levé (30/12).** Plus de plafond : envois découpés en plusieurs paquets dans les deux sens (protocole réseau 9), demandes d'un client reconstituées jusqu'à `clients.maxRequestBytes` ; miniature au-delà de 60 000 cubes (la maille grandit), données de météorite sans taille maximale. Essais `FragmentsTest`, `ViewSyncTest`, `SyncGameTests`.
40. Attentes de passage (35, 8, 60 s), cadences et son dans le vide figés. `M\client\WorldPassage.java:33-36`, `M\client\VacuumSound.java:26`. P
    - **Levé (30/12).** Attentes par voile (`PassageVeil`), réglages `transit.timeoutSeconds`, `vessels.passageTimeoutSeconds`, `passageRetryTicks`, `tripCheckTicks`, `watchTicks`, `clients.clockSyncTicks`, `maxExtrapolationSeconds`, `miniatureTicks` ; `VacuumSoundRule` (`RegisterSpaceClientEvent.vacuumSound`). Le rendu sur un vrai client n'a pas été regardé.
41. Moteur endormi si rien n'est déclaré au démarrage ; pas de `setSeed` dans l'API ; commandes en anglais non désactivables ; une déclaration d'un autre mod ne se remplace pas. `S\SpaceServer.java:763`, `C\registration\Registry.java:27`. P
    - **Levé (30/12).** `RegisterSpaceEvent.keepAwake()` / réglage `keepAwake` ; `DimensionService.setSeed` ; `permissions.disabled_commands` ; messages des commandes en clés de traduction (français dans le mod d'exemple) ; `RegisterSpaceEvent.replacing(...)`.

## Restes à nous au 30/12, après la seconde passe
- Un plan de construction tient dans un seul tableau Java : au plus 2 147 483 639 places et 65 536 états différents (deux
  octets par place). Le lever demande un autre format de plan en plusieurs tableaux (lecture, écriture, pose, cratère).
  La mémoire reste la vraie borne : deux octets par place, plusieurs copies pendant un travail. Les réglages
  `structures.maxVolume` et `meteors.maxCraterRadius` (défauts inchangés) la décident.
- Une section de chunk remplacée par un mod n'est jugée qu'à la fin du tick (voir A35).
- Les raisons de refus détaillées des exceptions (lecture d'un fichier, arguments d'API) restent en anglais : ce sont
  des messages de programmeur, donnés tels quels dans l'argument d'un message traduit.
- Tout ce que dit la section B ci-dessous : déclaré ou annoncé par l'API et pas encore fourni.

## B. Prévu dans un lot à venir
1. **Lot 5** : requêtes spatiales et collisions. `SpatialService` n'est fourni par aucun accès ; `ProximityEvent` et `CollisionEvent` ne sont jamais publiés. Un mod qui les écoute ne reçoit rien, sans erreur. `A\spatial\SpatialService.java:11`. G
2. **Lot 5** : dégâts et combat. G
3. **Lot 6** : planificateur déclaré mais inaccessible. `A\scheduling\Scheduler.java:8`. M
4. **Lot 6** : une horloge par système ; véhicule dans un véhicule, flottes, économie. G
5. **Lot 7** : commandes d'administration, restauration, migration, interpolation, performances. M à G
6. **Lot 8** : planètes finies. `BorderCrossEvent` n'est jamais publié. G
7. **Lot 9** : engin à plusieurs corps, étages. G
8. **Lot 10** : ciel face aux shaders, gel de l'API. M

## C. En attente d'AxionEngine
**Aucune demande nouvelle à faire.**

| Limite | Importante ? |
|---|---|
| 1. Capturer, poser ou déplacer une zone contenant un engin est refusé (`S\structures\StructureServiceImpl.java:895-901`). | Moyennement (base qui décolle avec ses engins). Déjà à leur jalon M10. Un détour par la sauvegarde de l'entité est à essayer, non vérifié. |
| 2. Passage entre mondes non atomique en cas d'arrêt brutal (M10). | Peu : réparation manuelle prévue. |
| 3. Pas de dégât d'impact sur un engin (M6). | Moyennement. Le mod peut réagir à l'événement de météorite. |
| 4. Marcher dans un vaisseau en vol, étages, apesanteur, atmosphère vers espace (M13). | Oui, mais déjà à leur feuille de route. |
| 5. La taille d'un engin est inconnue. | Peu. |
| 6. Une attache à un bloc n'est pas refaite après un passage raté. | Peu. |

La gravité centrée, le profil d'air et les 64 zones ne sont pas ici : on peut les contourner chez nous (A28).

## D. Imposé par Minecraft
1. Nouveau type de dimension, biome ou type de dégâts en cours de partie ; type d'un monde fixe.
2. Hauteur de 4064 blocs, ±30 millions en horizontal.
3. Gravité orientée, corps tourné, marche sur une planète ronde (très coûteux).
4. Deux mondes affichés à la fois ; distance de dessin.
5. Rien ne tourne serveur éteint.
6. Tuyaux et convoyeurs d'autres mods invisibles aux protections.
7. Courte fenêtre d'écriture disque ; monde d'un mod retiré qui ne charge plus. (« Pas de météo sans ciel » y figurait à tort : levé le 30/12, un monde sans lumière du ciel ou sous plafond prend la météo d'une loi.)

Les astres ronds sont une décision du propriétaire, pas comptée.

## Ajouté le 30/12 (trouvés en vérifiant la section « Limits »)
- **Levé** : le type de dimension d'un monde créé ne pouvait changer qu'en perdant ses blocs (`setStem`).
- **Levé** : la météo refusée aux mondes sans ciel.

## Levé le 30/12, seconde passe
- Pression d'un volume rebouché : `RefillRule` (débit, coût, refus) ; sans règle, aussitôt comme avant.
- Attente du disque avant de clore les journaux (travaux et passages) : chunks changés écrits à la fin du tick de la
  sauvegarde, puis fils d'écriture des chunks et des entités vidés. N'était pas une limite de Minecraft.
- Cratère en attente : motif lisible (`Meteor.craterProblem`, `MeteorCraterEvent`, `awaitingCrater`).
- Messages des travaux, des captures et des problèmes de données : clés de traduction (`Notice`).
- Plafonds à nous que l'audit n'avait pas listés : entités, ancrages, notes et longueurs de texte d'un plan ; rayon et
  particules d'une météorite ; blocs qu'elle apporte (65 536) ; raison d'une tenue de chunks (256) ; taille et pas des
  parcelles (65 536 et 1 048 576, et un minimum de 16) ; rayon de `GalaxyGrid.around` (50). Et un défaut : une région de
  plus de 100 000 boîtes se créait puis ne se relisait plus.

## Phrases de la doc à changer
**Fait (30/12)** : « Limits » de `MODDING.md` réécrite, elle ne liste que ce que Minecraft, Forge ou AxionEngine empêchent.
Elles présentent comme impossible ce qui vient de nous.

`M:\srv\projet\ModSpatial\docs\MODDING.md`
- « Limits » (1206 et suite) :
  - `LEVEL_STEM`, bordure, règles, difficulté (A17).
  - Parmi les « seven things » : points 4, 6 et 7 (A28, A33, A30).
  - Point 2 : ce n'est pas une limite pour le moddeur.
  - Points 3 et 5 : préciser que cela vient d'AxionEngine.
  - Gravité des objets et des entités (A27) ; engins et régions (A28) ; `setBlock` (A35) ; voisins (A38).
- Hors « Limits » : 607 (zone de vol), 633 (équipage), 645 (Overworld), 656 (« from 0.5 »), 960 (voisins, laisses, « limits, not bugs »).

`M:\srv\projet\ModSpatial\docs\CONFIGURATION.md`
- 46 (512 blocs), 255 (laisses), 298 (parcelles), 440-470 (engins et environnement).
- Les maxima des tableaux de réglages (A19).
- 278 (données de bloc de plus de 1 Mio) : origine de la limite à vérifier.

## Compte
- **A** : 41 lignes, plusieurs regroupant plusieurs points.
- **B** : 8.
- **C** : 6.
- **D** : 7.

## Non vérifié
- Rien compilé, essayé ni joué. Les détours proposés n'ont pas été essayés.
- La passe 2 vient surtout de trois sous-agents. Je n'ai recoupé qu'une partie de leurs constats (entre autres A1-A5, A12, A15, A17, A19, A20, A22, A23, A34, et les services non fournis). Le reste, avec ses numéros de ligne, est repris d'eux.
- `MODDING.md` et `CONFIGURATION.md` : parcourus par sections et recherche de mots, pas lus en entier.
- AxionEngine : seuls des noms de fichiers et de méthodes de son code actuel, pas la version épinglée.
- La liste A n'est pas garantie complète : commandes, mixins et parties du pont AxionEngine ont été peu lus.
