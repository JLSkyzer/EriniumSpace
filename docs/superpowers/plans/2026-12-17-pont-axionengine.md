# Erinium Space moteur — plan du lot 2 (pont AxionEngine)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, **one task at a time** (they share files). Steps use checkbox (`- [ ]`) syntax for tracking. Ne pas commencer avant la fin de la relecture du lot 1.

**Goal:** un véhicule du moteur a un vrai corps AxionEngine : on le pilote dans son monde, on monte, on arrive dans l'espace aux commandes, on s'amarre, on redescend sur un autre astre, sans perte ni doublon.

**Architecture:** la logique de repère de vol (cases, recentrage, rapprochement, position d'univers) est en Java pur dans `space-core/.../flight`. `space-api` ne gagne que des interfaces (aucun type d'AxionEngine). Tout appel à AxionEngine reste dans `space-mod/.../bridge/axion/`. Le moteur orchestre (`server/Flights`, `server/Passages`), l'exemple fournit l'engin, son pilotage et le film.

**Tech Stack:** Java 17, Forge 1.20.1-47.4.23, ForgeGradle 6, JUnit 5.10.2, AxionEngine 1.0.0-SNAPSHOT (nouvelle épingle, tâche 1).

**Spec:** `docs/superpowers/specs/2026-12-17-planetes-pilotage-api-design.md` §4 et §9. **Limites traitées** (`docs/AUDIT-API-LIMITES.md`, identifiants de l'audit, à ne pas confondre avec les jalons d'AxionEngine) : M11 (véhicules), M13 (amarrage), et l'écart §5 du cahier (recentrage local). Ordre des lots : `2026-12-17-feuille-de-route.md`.

## Ce qu'AxionEngine offre aujourd'hui

Relevé en lecture seule au commit `6db09de6` (17/12, API `@Experimental`).

**Dépendance.** `space-mod/build.gradle` : `compileOnly dev.axion:axion-api:${axion_api_version}`, `runtimeOnly fg.deobf("dev.axion:axion:${axion_version}")`, dépôt `maven.eriniumlab.com/snapshots`. Épingle actuelle (`gradle.properties`) : api `1.0.0-20261217.063803-231`, mod `1.0.0-20261217.063803-224`. **Elle est trop ancienne** : ni `byId`, ni `all`, ni les vitesses imposées, ni l'environnement. Nouvelle épingle : api `1.0.0-20261217.164308-236`, mod `1.0.0-20261217.164308-229`, publiés par la CI depuis `6db09de6` (le passage CI est marqué en échec par son seul banc de rendu, dont la publication ne dépend pas). Aucune version numérotée n'est publiée.

| Ce que le lot 2 demande | API publique d'aujourd'hui | Suite |
|---|---|---|
| Moteur prêt | `AxionApi.getIfReady()`, `state()` | fait (`AxionBridge`) |
| Faire apparaître un engin | `AssemblyService.spawn(Level, DefinitionRef, Vec3, Quaternionf)` | utiliser |
| Déclarer modèle, definition, pilotage | `ContentProvider` par `InterModComms`, `ContentRegistrar.registerFolder`, `registerController` ; `ContentQuery.isLoaded` | utiliser (exemple) |
| Retrouver l'engin après redémarrage | `AssemblyService.byId(UUID)` (chargés seulement), `byEntity` | utiliser (nouvelle épingle) |
| Vie de l'engin | `AssemblyListener.added/removed(Cause)` | utiliser |
| Le marquer comme nôtre | `Assembly.customData()` | utiliser |
| Pose, vitesses lues et imposées | `transform()`, `linearVelocity()`, `angularVelocity()`, `setLinearVelocity`, `setAngularVelocity` | utiliser |
| Recentrer | `Assembly.teleport(Transform, false)`, `carried()` | utiliser ; le moteur déplace lui-même ceux qui sont debout dessus |
| Échelle de distance | `PhysicsService.setDistanceScale(dim, DistanceScale)`, `Assembly.distanceScale()` | utiliser. **Par dimension seulement** : d'où les cases de la tâche 3 |
| Espace sans pesanteur ni air | `PhysicsService.setEnvironment(dim, DimensionEnvironment)` | utiliser (l'environnement complet reste au lot 4) |
| Sièges | `seats()`, `occupant`, `seat(nom, entité)`, `eject`, `SeatListener` ; siège rendu à la reconnexion | utiliser |
| Énergie lue | `energy()` : `fuel`, `battery`, `stores()` | utiliser |
| Amarrage par attaches | `attachments().attach/detach/list` | utiliser (même dimension seulement) |
| Contact avec le sol | `vehicle().state().body().onGround()` et roues | utiliser |
| Immobiliser | `freeze(cause)`, `unfreeze` | utiliser |
| **Changer de monde, occupants compris** | **absent** (jalon M11 ; `capture()/restore()` : M10) | **`@Temporary(until = "AxionEngine M11")`** : recopie de l'entité par Minecraft (`Assembly.entity().teleportTo(autreMonde, …)`, essayée par AxionEngine : `adr183_unChangementDeMondeEmporteSesCorps`), puis `byId`, sièges et vitesses remis |
| **Joueur en apesanteur, marcher à bord** | **absent** (M13) | on ne quitte pas son siège en vol ; lot 9 |
| **Amarrage avec passage d'équipage** | **absent** (M13) | attache seule ; lot 9 |
| **Voler sans terrain chargé** | **absent** (M5b, CAP-112 non fait) : un chunk non chargé est un mur | un engin de l'espace sans personne à bord est immobilisé (réglage) ; simulation hors ligne : lot 5 |
| **Échelle par engin** | **absent** | demande générique à ajouter à `BESOINS-AXIONENGINE.md` (tâche 1) |

## Global Constraints

Celles du lot 1 restent (ni contenu ni interface dans le moteur, tout réglable, interfaces et builders pour les types évolutifs, javadoc, `space-core` sans Minecraft, services sur le fil serveur, code d'un mod qui lève : journalisé et refus pour les autorisations, données d'un type absent gardées, données versionnées, serveur faisant autorité). En plus :

- AxionEngine n'est jamais modifié ni copié. Aucun type `dev.axion.*` hors de `space-mod/.../bridge/axion/` et du contenu de l'exemple.
- **Un engin porte son état** (énergie, dégâts, variables) : le moteur ne retire son corps que sur `remove`. Jamais de destruction puis réapparition pour le déplacer.
- **Au plus un corps par véhicule** : tant qu'un corps est noté et introuvable, on attend ; on n'en recrée pas.
- AxionEngine absent, désactivé ou trop ancien : le moteur démarre, les données sont intactes, aucun corps, aucun lien effacé.
- Un provisoire est marqué `@Temporary` derrière la signature définitive (`gradlew listTemporary` le montre).
- Build et essais sur le mini PC par le lanceur ; lire `All N required tests passed`. Commit et push depuis `M:`.

**Preuve commune à toutes les tâches.** Essais cœur : `.\gradlew.bat :space-core:test`. En jeu avec AxionEngine : `.\gradlew.bat :space-mod:runGameTestServer`. En jeu sans : `.\gradlew.bat :space-mod:runGameTestServer -PaxionOff`. Chaque essai en jeu qui touche un corps a une branche « AxionEngine désactivé » qui affirme : aucun corps, `VesselService` ne lève pas, état et lien du véhicule inchangés. En fin de lot seulement : passe complète des quatre commandes (moteur et exemple, avec et sans).

## Review Focus

1. Arrêt brutal pendant un changement de monde : ni engin perdu ni engin en double (tâche 7).
2. Second corps créé parce que le premier n'est pas encore chargé (tâche 4).
3. Joueur éjecté dans le vide de la zone de vol (tâches 5 et 6).
4. Client modifié : monter, descendre en vol, amarrer le véhicule d'un autre sans droit (tâches 5 et 8).
5. AxionEngine désactivé ou plus ancien que l'épingle (tâches 1 et 4).
6. Recentrage ou téléportation comptés comme du chemin parcouru (tâches 3 et 6).

---

### Task 1: Épingle, garde de version et sondes

Les sondes décident de la suite : **si l'une échoue, arrêter et replanifier** (et noter le manque dans `BESOINS-AXIONENGINE.md`).

**Files:**
- Modify: `gradle.properties`, `space-mod/.../bridge/axion/AxionBridge.java`, `space-example/build.gradle` (`compileOnly "dev.axion:axion-api:${axion_api_version}"`, interrupteur `-PaxionOff` comme dans `space-mod`), `docs/BESOINS-AXIONENGINE.md` (relevé à `6db09de6`)
- Create: `space-mod/src/gametest/.../gametest/AxionProbeGameTests.java`, une dimension vide d'essai dans `space-mod/src/gametest/resources/data/eriniumspace/{dimension,dimension_type}/test_flight.json`

**Interfaces (Produces):** `static boolean AxionBridge.ready()` rend aussi `false`, avec une seule ligne d'erreur claire, quand l'API chargée n'a pas `AssemblyService.byId`, `Assembly.setLinearVelocity` et `PhysicsService.setEnvironment` (tous les instantanés se déclarent `1.0.0-SNAPSHOT` : `mods.toml` ne peut pas l'exiger).

- [ ] **Step 1: essais.** Engins d'essai : ceux que le jar d'AxionEngine enregistre lui-même (`axion:example/buggy` : siège `conducteur`, carburant, batterie, attache `attelage` ; `axion:example/winch_rope` : attache `sortie_cable`). Observateur : un joueur d'essai à vrai canal réseau posé à côté (sans observateur, tout corps dort).
  - `probeSpawnAndSpeed` : vitesse imposée 10 m/s, déplacé de 20 ± 3 blocs en 40 ticks.
  - `probeAboveBuildHeight` : chunk chargé, montée de y = 300 à y > 400 sans blocage.
  - `probeZeroGravity` : dimension d'essai, pesanteur et air nuls, déplacement < 0,1 bloc en 100 ticks.
  - `probeDistanceScale` : échelle 20, `near` 2000, `far` 4000, axes `ALL` ; seul : `distanceScale()` = 20 ± 0,5 et blocs parcourus = v·t/20 ± 10 % ; deux engins à 500 blocs : 1 pour les deux.
  - `probeWorldCopy` : après `entity().teleportTo(autreMonde)`, `byId` rend l'engin dans le monde d'arrivée, aucun dans le départ ; `customData`, quantité de batterie et de carburant, variable `sport` identiques.
  - `probeSeatSurvivesRelog` : joueur assis, déconnecté puis reconnecté : même siège.
- [ ] **Step 2:** lancer avec l'ancienne épingle : échec de compilation attendu (`byId`).
- [ ] **Step 3:** monter l'épingle, écrire la garde.
- [ ] **Step 4:** les deux passes vertes ; relever dans le plan (section « Écarts à l'exécution ») ce que chaque sonde a montré.
- [ ] **Step 5: Commit** `build(axion): épingle du 17/12 au soir, garde de version et sondes du pont`

### Task 2: Forme de l'API du pilotage

Types, javadoc et stockage seulement. **Faire relire avant de continuer.**

**Files:** `space-api/.../api/{vessels,event}/**`, `space-core/.../vessels/VesselState.java`, `space-core/.../fleet/{Fleet,FleetVessel}.java`, `space-core/.../internal/Wire.java`

**Interfaces (Produces):**
```java
// cœur : un véhicule qui vole avec son corps (étiquette 5 dans la flotte)
record VesselState.Flying(Ref around, Vec3d offset, Quat orientation, Vec3d velocity, WorldPos at)
   // offset : mètres depuis « around » ; velocity : mètres d'espace par seconde réelle ; at : place dans la zone de vol

// api/vessels
interface PilotableBody extends VesselBody {
    Vec3d velocity();                       // dans son monde, m/s
    Vec3d angularVelocity();
    double distanceFactor();                // mètres d'espace par bloc parcouru au dernier tick, 1 sans échelle
    boolean grounded();
    void setMotion(Vec3d velocity, Vec3d angularVelocity);
    void moveTo(WorldPos at, boolean keepMotion);                       // même monde, ceux qui sont dessus suivent
    Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at);   // vide : refusé, corps inchangé
    void hold(Id cause);
    void unhold(Id cause);
    List<String> seats();
    Optional<UUID> occupant(String seat);
    boolean sit(String seat, Entity entity);
    void unseat(Entity entity);
    Optional<EnergyReading> energy();
    DockResult dock(String socket, PilotableBody other, String otherSocket);
    void undock(String socket);
    List<BodyLink> links();                 // record BodyLink(String socket, UUID otherVessel, String otherSocket)
}
interface EnergyReading { List<Store> stores(); record Store(String name, String carrier, double amount, double capacity) {} }
enum DockResult { DOCKED, UNKNOWN_SOCKET, INCOMPATIBLE, SOCKET_BUSY, UNREACHABLE, REFUSED, NO_BODY }

// ajouts à l'existant (tous avec valeur par défaut)
VesselBodyProvider: default boolean persistent()                                            // false
                    default Optional<VesselBody> find(Vessel v, ServerLevel level)          // vide
                    default Optional<PilotableBody> embodyInFlight(Vessel v, ServerLevel level, WorldPos at)  // vide
VesselType:         default Optional<Id> definition(Vessel v)                               // vide : pas de corps AxionEngine
                    default Id role(Vessel v, String seat)                                  // eriniumspace:<siège>
                    default boolean mayLeaveSeat(ServerPlayer p, Vessel v, boolean inFlight) // !inFlight
                    default void bodyLost(MinecraftServer s, Vessel v)                      // rien
Vessel:             boolean wrecked()
VesselService:      Vessel repair(UUID id);
                    DockResult dock(UUID vessel, String socket, UUID other, String otherSocket);
                    void undock(UUID vessel, String socket);
                    List<BodyLink> links(UUID vessel);

// api/event
VesselBodyLostEvent(Vessel) ; VesselDockEvent(Vessel a, String socketA, Vessel b, String socketB)  // annulable
VesselUndockEvent(Vessel vessel, String socket, UUID other)
```
`FleetVessel` gagne un lien de corps facultatif (fournisseur, monde, position, épave). Version non publiée : pas de migration.

- [ ] **Step 1: essais** (`FleetTest`) : `Flying` et le lien de corps écrits puis relus à l'identique ; `drive` refusé (`BUSY`) sur un véhicule `Flying` ou à corps persistant ; une étiquette inconnue reste gardée et ignorée ; `refersTo` vrai pour `Flying` autour de l'astre.
- [ ] **Step 2–4:** échec, types, vert ; `.\gradlew.bat check` (javadoc, `checkPublicApiOnly`).
- [ ] **Step 5: Commit** `api: forme du pilotage (corps pilotable, état en vol, amarrage, énergie)`

### Task 3: Le repère de vol (Java pur)

Une seule dimension de vol par système. L'échelle d'AxionEngine vaut pour toute la dimension et ramène chaque engin séparément : des engins éloignés occupent des **cases** distinctes ; deux engins proches passent dans la même case, à leur écart réel (échelle 1 entre eux, `near` > distance de rapprochement).

**Files:** Create `space-core/src/main/java/fr/eriniumgroup/space/core/flight/{FlightZone,FlightGrid,FlightMath}.java` et leurs essais.

**Interfaces (Produces):**
```java
record FlightZone(Id dimension, Id system, int cellSpacing, int height, double scale, double near, double far)
    static FlightZone parse(String json)   // data/<ns>/eriniumspace/flight/<nom>.json, "format": 1
record FlightGrid.Cell(int x, int z)
Cell FlightGrid.free(Set<Cell> used)                                   // en spirale depuis l'origine
WorldPos FlightGrid.origin(FlightZone zone, Cell cell)
static Vec3d FlightMath.advance(Vec3d offset, Vec3d before, Vec3d now, double factor, double maxStep)
static Optional<Vec3d> FlightMath.recentre(Vec3d fromOrigin, double radius)   // décalage à appliquer à tout le groupe
static boolean FlightMath.join(double metres, double joinDistance)
static boolean FlightMath.split(double metres, double splitDistance)
static Vec3d FlightMath.reanchor(Vec3d offset, Vec3d oldCentre, Vec3d newCentre)
```
Exemple : `{"format":1,"dimension":"mymod:flight","system":"mymod:sol","cell_spacing":16384,"height":128,"scale":20,"near":2000,"far":4000}`.

- [ ] **Step 1: essais.** `parse` refuse : dimension `minecraft:`, `scale` hors [1 ; 10000], `near >= far`, `cell_spacing < 2 * far`, format inconnu, champ absent (message qui nomme le champ). `advance` : 10 blocs à facteur 20 ajoutent 200 m ; un saut de plus de `maxStep` n'ajoute rien ; facteur 1 ajoute les blocs. `recentre` : vide sous le rayon, sinon ramène à l'origine en hauteur et en plan. `join`/`split` : à 1200 m, ni l'un ni l'autre avec 1000/1500 (hystérésis). `free` : jamais une case prise ; `reanchor` conserve la position absolue.
- [ ] **Step 2–4:** échec, code, vert.
- [ ] **Step 5: Commit** `core: repère de vol (zones, cases, recentrage, rapprochement)`

### Task 4: Le corps AxionEngine

**Files:**
- Create: `space-mod/.../bridge/axion/{AxionBodyProvider,AxionBody,AxionLifecycle}.java`
- Modify: `EriniumSpace.java` (écouteurs d'AxionEngine envoyés à `InterModEnqueueEvent`, fournisseur `eriniumspace:axion` essayé **après** ceux des mods), `server/VesselServiceImpl.java`
- Test: `space-mod/src/gametest/.../AxionBodyGameTests.java` (+ type de véhicule d'essai dans `TestDeclarations` dont `definition` rend `axion:example/buggy`)

**Comportement :**
- `embody` : `spawn`, puis `customData` `eriniumspace` = identifiant du véhicule ; lien noté. Definition inconnue ou limite d'AxionEngine atteinte : journalisé une fois, véhicule sans corps.
- Lien présent : seulement `find` (`byId`). Jamais de second corps. Le lien suit la position à chaque `tickBodies`.
- Corps persistant : ni `travel`, ni `park`, ni `release`, ni `land`, ni `leaveWorld` n'appellent `release()` ; seul `remove` le fait.
- Détruit (`Cause.DESTROYED`, ou introuvable 100 ticks après le chargement des entités de sa place) : `wrecked`, `VesselBodyLostEvent`, `VesselType.bodyLost`. La fiche reste ; `repair` rend un corps neuf.
- Doublon (journal d'AxionEngine après un arrêt brutal) : un engin chargé portant l'identifiant d'un véhicule dont le corps noté est **aussi chargé ailleurs** est retiré et journalisé ; dans le doute il est immobilisé, jamais supprimé.

- [ ] **Step 1: essais.** `aLandedVesselGetsOneAssembly` (un seul engin, `customData`) ; `theSavedBodyIsFoundNotRespawned` (chunk déchargé puis rechargé : même UUID, un seul) ; `travelNeverDestroysTheBody` ; `removingTheVesselRemovesTheAssembly` ; `aDestroyedBodyLeavesAWreck` puis `repair` ; `aTooManyOrUnknownDefinitionKeepsTheVessel` ; les essais de `test_hull` restent verts. Sans AxionEngine : aucun engin, lien inchangé après dix `tickBodies`.
- [ ] **Step 2–4:** échec, code, les deux passes vertes.
- [ ] **Step 5: Commit** `feat(axion): un véhicule posé a son assembly, retrouvée et jamais doublée`

### Task 5: Sièges et équipage

**Files:** Create `bridge/axion/AxionSeats.java` ; modify `server/VesselServiceImpl.java`. Test : `AxionSeatGameTests.java`.

**Comportement :** `allowEnter` applique `mayBoard`, `crewCapacity` et `VesselBoardEvent` (refus : clé de traduction) ; `entered` inscrit à l'équipage avec `VesselType.role` ; `exited` retire, sauf déconnexion et déplacement fait par le moteur ; `allowExit` suit `mayLeaveSeat` (le moteur passe `inFlight`). `VesselService.board` assoit aussi le joueur au premier siège libre ; `leave`, retrait du véhicule et mort l'éjectent. Passagers non joueurs : mêmes règles sans `mayBoard`.

- [ ] **Step 1: essais.** `sittingBoardsAndLeavingLeaves` ; `aRefusedPlayerDoesNotSit` (règle fausse, événement annulé, règle qui lève) ; `boardSeatsTheEntity` ; `theCrewSurvivesARelog` (équipage et siège) ; `inFlightTheDefaultRuleKeepsThePilotSeated` ; `removingTheVesselFreesTheSeats`. Sans AxionEngine : `board`/`leave` comme au lot 1.
- [ ] **Step 2–4:** échec, code, les deux passes vertes.
- [ ] **Step 5: Commit** `feat(axion): les sièges et l'équipage d'un véhicule ne font qu'un`

### Task 6: La zone de vol

**Files:**
- Create: `server/Flights.java`, `bridge/axion/AxionZones.java`
- Modify: `server/{SpaceServer,Definitions,VesselServiceImpl,Places}.java`, `config/SpaceConfig.java`, `network/*`, `client/*` (vues), `docs/CONFIGURATION.md`
- Test: `FlightGameTests.java` + `data/eriniumspace/eriniumspace/flight/test.json` des essais

**Réglages :** `flight.recenterRadius` 4096, `flight.joinDistance` 1000, `flight.splitDistance` 1500, `flight.maxStep` 64 (blocs par tick), `flight.holdUnmanned` true, `flight.recallSeconds` 2, `clients.flightSyncTicks` 2. Au chargement, une zone incompatible avec eux est refusée avec la raison : `join < split < near` et `cell_spacing - 2 * recenterRadius - 2 * split > far`.

**Comportement :**
- Au démarrage : environnement nul et échelle de la zone posés sur sa dimension (le fichier de réglage d'AxionEngine du serveur l'emporte ; le calcul utilise `distanceFactor()` réellement lu).
- Chaque tick, par véhicule `Flying` chargé : `offset = FlightMath.advance(...)`, `velocity` = vitesse réelle × facteur, repère changé quand l'astre dominant change.
- Recentrage du groupe (case + attaches), rapprochement et séparation ; les débouts sur l'engin suivent, et ce déplacement n'est pas compté comme du chemin.
- Sans personne à bord ni à proximité : `hold("eriniumspace:unmanned")`, vitesse rendue au retour.
- Joueur dans la zone ni assis ni porté depuis `recallSeconds` (hors créatif et spectateur) : rassis dans son véhicule, sinon renvoyé à son point de réapparition.
- Point de vue d'un équipage en vol : état envoyé tous les `flightSyncTicks`, interpolé côté client.
- Sans fichier de zone pour un système : rien ne change par rapport au lot 1.

- [ ] **Step 1: essais.** `aFlyingCraftMovesFartherThanItsBlocks` (position d'univers = blocs × 20 ± 10 %) ; `itDoesNotFall` ; `recentringKeepsTheUniversePosition` (écart < 1 m, passager toujours assis, entité debout toujours dessus) ; `twoCraftShareACellWhenClose` (écart en blocs = écart en mètres ± 2 ; `distanceScale()` = 1 pour les deux en moins de 40 ticks, y compris à 500 blocs) puis `splitWhenTheyLeave` ; `anUnmannedCraftWaits` ; `aStrayPlayerIsBroughtBack` ; `aSecondStartFindsTheSameZoneAndState` (état relu). Essai cœur : l'interpolation ne dépasse jamais la dernière position reçue. Sans AxionEngine : aucune zone posée, un véhicule `Flying` relu garde sa pose.
- [ ] **Step 2–4:** échec, code, les deux passes vertes. Mesurer et noter le temps de tick avec `near` 2000 et dix engins (une valeur, pas un objectif).
- [ ] **Step 5: Commit** `feat: zone de vol (échelle, recentrage, rapprochement des véhicules)`

### Task 7: Passages entre mondes, décollage et atterrissage

**Files:**
- Create: `server/Passages.java`
- Modify: `bridge/axion/AxionBody.java`, `server/{Atmospheres,Transits,VesselServiceImpl}.java`, `core/fleet` (passage en cours)
- Test: `PassageGameTests.java`

**Comportement :**
- `AxionBody.changeWorld`, **`@Temporary(until = "AxionEngine M11", reason = "recopie de l'assembly par Minecraft ; sièges, attaches et vitesses remis par le moteur")`**.
- `Passages`, dans l'ordre : précharger l'arrivée (billet des transits) ; noter « passage de A vers B » et les sièges (écriture immédiate) ; détacher les attaches (`VesselUndockEvent`) ; immobiliser ; éjecter et emmener les occupants avec le voile habituel ; `changeWorld` ; reposer orientation et vitesses ; rasseoir ; effacer la note. Tout échec laisse l'engin et l'équipage au départ. Une note trouvée au démarrage est résolue par l'endroit où est réellement l'engin.
- Sortie : au-dessus de `exitY`, avec une zone pour le système, `AtmosphereExitEvent` comme au lot 1 puis passage dans une case libre, état `Flying` autour de l'astre à l'ancre de l'événement.
- Entrée : à moins de `radius × flight.entryFactor` (1,2) d'un astre à surface, `AtmosphereEntryEvent`, arrivée à `(arrivalX, entryY, arrivalZ)`, vitesse vers le bas bornée par `flight.entrySpeed` (20 m/s). Jamais au sol. La sortie pose le véhicule au-delà du seuil d'entrée.
- Trajets : un véhicule à corps part dans la zone puis est immobilisé (`Travelling`) ; à l'arrivée il est `Flying` à la position de la destination, ou passe en surface. Sans zone de vol, un corps persistant rend le trajet impossible (`UNREACHABLE`). `park`, `release`, `land` déplacent le corps.
- `TakeoffEvent` : plus aucun contact depuis 10 ticks et 2 blocs gagnés ; annulé : engin reposé à sa dernière place au sol, vitesse nulle. `LandingEvent` : contact depuis 10 ticks après un vol.

- [ ] **Step 1: essais.** `climbingOutArrivesFlyingWithTheSameAssembly` (même UUID, batterie, carburant, variables, `customData`, équipage aux mêmes sièges, un seul engin au total) ; `enteringArrivesAtTheEntryHeight` ; `noBounceBetweenExitAndEntry` (200 ticks, un passage) ; `aRefusedWorldChangeLeavesEverythingWhereItWas` (arrivée annulée par `EntityTravelToDimensionEvent`) ; `aPassageInterruptedBeforeTheCopyResolvesAtStart` et `...AfterTheCopy` (note forcée, redémarrage du service) ; `aTripCarriesTheBodyWithIt` ; `takeoffCanBeRefused`, `landingIsAnnouncedOnce` ; les essais de sortie et d'entrée du lot 1 (véhicules sans corps) inchangés. Sans AxionEngine : sortie et entrée se comportent comme au lot 1.
- [ ] **Step 2–4:** échec, code, les deux passes vertes ; `.\gradlew.bat listTemporary` montre `AxionBody.changeWorld`.
- [ ] **Step 5: Commit** `feat: un engin passe d'un monde à l'espace avec son équipage et son état`

### Task 8: Amarrage et énergie

**Files:** Modify `bridge/axion/AxionBody.java`, `server/VesselServiceImpl.java`, `command/SpaceCommands.java` (`dock`, `undock`, lecture d'énergie : administration seulement). Test : `DockingGameTests.java`.

**Comportement :** `dock` exige deux corps du même monde, publie `VesselDockEvent`, traduit `AttachResult` en `DockResult` (`CYCLE`, `CHAIN`, `NOT_ANCHORABLE`, `MAGNET_OFF`, `REFUSED` : `REFUSED`). Le droit (`mayCommand` sur les deux) est vérifié quand un joueur demande. L'attache est rétablie par AxionEngine après rechargement ; `links` la relit.

- [ ] **Step 1: essais.** Treuil `sortie_cable` et buggy `attelage` : `DOCKED`, `links` des deux côtés ; `UNKNOWN_SOCKET`, `UNREACHABLE` (deux mondes), `NO_BODY`, `REFUSED` (événement annulé) ; le groupe se recentre ensemble ; un changement de monde détache et le dit ; `energy` rend deux réserves du buggy avec capacité 20 (carburant) et 1 (batterie), vide pour un corps sans énergie. Sans AxionEngine : `NO_BODY`, aucune exception.
- [ ] **Step 2–4:** échec, code, les deux passes vertes.
- [ ] **Step 5: Commit** `feat: amarrage par attaches et lecture de l'énergie`

### Task 9: L'exemple vole, documentation, vidéo

La navette à cabine immobile **reste** (lieu provisoire, déjà `@Temporary`). On ajoute un petit engin.

**Files:**
- Create: `space-example/src/main/resources/axion/definitions/skiff.json` (deux sièges `pilote` conducteur et `passager`, énergie, une attache), `space-example/.../example/content/SkiffController.java` (`VehicleController` : poussée, tangage, roulis, lacet ; maintien en altitude sous pesanteur, amortissement sans), `data/eriniumspace_example/{dimension,dimension_type}/flight.json`, `data/eriniumspace_example/eriniumspace/flight/sol.json`
- Modify: `EriniumSpaceExample.java` (contenu envoyé à AxionEngine), le type de véhicule et la commande de l'exemple (créer un skiff au pas de tir, amarrer), l'affichage (énergie, distance à l'astre visé), `space-example/src/film/.../Scenarios.java`, `docs/{MODDING,CONFIGURATION}.md`, `tasks/todo.md`
- Create: `tools/film-pilotage.cmd`
- Test: `space-example/src/gametest/.../SkiffGameTests.java`

Modèle : reprendre par référence celui de la luge d'AxionEngine (`axion:models/example/jet_sled.glb`) ; si une definition d'un autre espace de noms ne peut pas le désigner, faire un modèle propre à l'exemple. Aucun fichier d'AxionEngine n'est copié.

- [ ] **Step 1: essais.** `theSkiffDefinitionLoads` (`ContentQuery.isLoaded`) ; `theSkiffTakesOffOnCommand` (`vehicle().drive`, monte de 10 blocs) ; `theSkiffReachesSpaceAndComesDownOnTheMoon` (bout en bout, un seul engin, énergie décroissante) ; les essais de la navette inchangés. Sans AxionEngine : l'exemple charge, la création d'un skiff garde un véhicule sans corps.
- [ ] **Step 2–4:** échec, code, les quatre passes complètes vertes (moteur et exemple, avec et sans).
- [ ] **Step 5: film** `pilotage`, dans un vrai client (assis en passager, l'engin conduit par le scénario via `drive`, refusé quand un joueur conduit) :
  1. au pas de tir, le skiff posé, on monte à bord ;
  2. décollage, montée au-delà de `exitY`, voile ;
  3. dans l'espace : pas de chute, Terra qui s'éloigne, vol vers Luna à l'échelle (distance et énergie affichées), recentrages invisibles ;
  4. approche d'un second skiff, amarrage, remorquage court, désamarrage ;
  5. entrée sur Luna en altitude, descente, atterrissage.

  Vérifier la vidéo (images tirées aux cinq moments), la copier dans `C:\Users\killi\Videos\Erinium Space\` (10 au plus), puis supprimer les images extraites, les brouillons et le monde de film. Prévenir Killian. **Le dire dans le brief du sous-agent.**
- [ ] **Step 6:** essai à la main par Killian conseillé (le clavier n'est joué ni par les essais ni par le film) : noter dans `tasks/todo.md` ce qui reste à essayer.
- [ ] **Step 7: Commit** `feat(exemple): un engin qui décolle, vole dans l'espace, s'amarre et se pose`

---

## Ce que le lot 2 laisse

| Manque | Attend |
|---|---|
| Changement de monde propre (remplace le `@Temporary`) | AxionEngine M11 (`capture()/restore()` : M10) |
| Marcher à bord, apesanteur des joueurs, amarrage avec passage d'équipage | AxionEngine M13, lot 9 |
| Engin sans personne qui continue sa route | lot 5 (simulation), AxionEngine CAP-112 |
| Pesanteur, air, vent, entrée chauffante | lot 4 |
| Collisions avec les objets et régions de l'espace | lots 7 et 8 |

## Écarts à l'exécution

### Sondes de la tâche 1 (17/12, épingle `164308`)

| Sonde | Résultat |
|---|---|
| `probeSpawnAndSpeed` | passe : 19,98 blocs en 40 ticks à 10 m/s |
| `probeAboveBuildHeight` | passe : y = 400,5 dans un monde bâti jusqu'à 320 |
| `probeZeroGravity` | passe : 0 bloc en 100 ticks |
| `probeDistanceScale` | seul : passe (échelle 20,0 ; 19,98 blocs). Deux engins : 1 à 200 blocs, **échec à 500 blocs** (20 et 20) |
| `probeWorldCopy` | passe : identifiant, données, batterie, carburant et variable conservés ; les passagers descendent |
| `probeSeatSurvivesRelog` | passe : même siège |

- **Cause de l'échec :** AxionEngine juge `near` dans la grappe de simulation de l'engin (ADR-207 D1), dont la portée est
  `2 × sim.simulation_radius + 64`, soit 320 blocs par défaut. Demande D1 de `docs/BESOINS-AXIONENGINE.md`.
- **Conséquence :** la prémisse « deux engins proches passent dans la même case, à l'échelle 1 entre eux, `near` >
  distance de rapprochement » ne tient que sous 320 blocs, alors que les réglages prévus rapprochent à 1 000 m et
  séparent à 1 500 m. Comme le plan le demande, la ligne du repère de vol est arrêtée : **tâche 3 non faite**, à
  replanifier avec les tâches 6 et 7 (rapprochement sous la portée d'une grappe, ou attente de D1).
- La sonde à 500 blocs reste, facultative (`probeDistanceScaleBeyondACluster`) : elle passera au vert quand D1 sera là (fait le soir même : obligatoire et verte).
- Les engins d'exemple d'AxionEngine ne se chargent que sous `axion.content.examples=true` (posé pour les essais du moteur).

### Tâches 2, 4 et 5 (17/12)

- **Tâche 2 :** pas de relecture par une personne avant la suite. Ajouts hors forme prévue : `VesselBody.key()` et
  `Vessel.bodyKey()` (le lien d'un corps qui dure). Le lien s'écrit en section finale facultative : le format de la
  flotte reste 1 et les fiches du lot 1 se relisent.
- **Tâche 4 :** les fiches des véhicules retirés gardent l'identifiant de leur engin (table `fleet_abandoned`), pour le
  retirer s'il reparaît. Sans zone de vol (tâche 7), un véhicule à corps qui dure ne quitte pas son monde : `travel`,
  `park`, `release` sont refusés (`UNREACHABLE`), `land` dans le même monde déplace l'engin (`@Temporary`).
- **Tâche 5 :** un changement de siège dans le même engin ne passe par aucun écouteur d'AxionEngine (demande D3) : le
  poste de l'équipage ne le suit pas. `VesselService.board` assoit au premier siège libre, quel que soit le poste.
- L'état `Flying` n'est atteint par aucun chemin avant les tâches 6 et 7 : l'essai « en vol » le pose dans la flotte.

### Replanification du vol après la sonde à 500 blocs (17/12, levée le soir : D1 livrée)

- **On n'attend pas D1** (règle « jamais à l'arrêt ») : le rapprochement passe sous la portée d'une grappe, soit 200 m pour
  se rejoindre et 280 m pour se séparer au lieu de 1 000 et 1 500. Ce sont des réglages : un serveur qui agrandit
  `sim.simulation_radius` peut les relever, et les défauts reviennent quand D1 arrive.
- **Ce que ça change en jeu :** un autre véhicule n'apparaît comme corps (vu, percuté, amarrable) qu'à moins d'environ
  200 m.
- La tâche 3 reprend telle quelle : les distances sont des paramètres, pas des constantes du cœur.
- Tâche 6, à vérifier en premier : deux engins venus de cases éloignées et téléportés côte à côte passent bien à
  l'échelle 1. Si ce n'est pas le cas, arrêter et replanifier.
- Tâche 7 inchangée.
- Tâche 6, limite verticale : le rayon de recentrage (4 096) est une sphère alors qu'un monde de vol n'a que sa hauteur.
  Un engin qui descend doit être recentré en hauteur bien avant le vide de Minecraft (plancher moins 64) : limite
  verticale séparée, avec un essai « un engin qui plonge longtemps ne prend aucun dégât du vide ».

### Relecture des tâches 1, 2, 4 et 5 (17/12)

Neuf défauts signalés : huit reproduits par un essai tombé avant correction, puis corrigés.

- **Équipage et chunks (signalé, non reproduit) :** au déchargement d'un chunk, Minecraft marque les passagers retirés
  avant leur véhicule, et le moteur ignorait déjà leur descente. Rien n'est changé ; l'essai reste comme garde.
- **Détruit n'est pas introuvable :** une épave ne vient plus que d'une destruction dite par AxionEngine ou de
  `VesselService.wreck`. Un corps qui manque est `Vessel.bodyMissing` ; `repair` en demande un autre, et l'ancien,
  s'il reparaît, est figé et jamais retiré (table `fleet_replaced`).
- **Sièges :** le siège de conduite donne `CrewMember.PILOT` et demande `mayCommand` ; `board` assoit au siège du poste
  demandé, jamais un passager aux commandes ; un poste propre à un mod est gardé.
- **Retour :** un assis qui revient et n'est pas rassis quitte l'équipage après `vessels.reseatSeconds` (15).
- **Forme de l'API changée** (rien n'est publié) : `BodySeat`, `BodyCause`, `BodyLink` en interface à builder,
  `DockResult` en classe, `dock`/`undock` avec le joueur, événements de corps, de siège et de couplage, énergie en
  écriture. La tâche 8 reste à faire : `dock` rend `REFUSED` et `undock` `false`.
- **D1 et D3 livrées dans la journée** (`dbbff3ae`, instantanés `203940`) : épingle déplacée ; la garde de version
  exige `allowSwitch` ; les changements de siège passent par les écouteurs (plus de surveillance à chaque tick, seuls les
  rassis de mémoire sont jugés au tick suivant) ; la sonde à 500 blocs est obligatoire et verte. La replanification
  ci-dessous ne tient plus : 1 000 m pour se rejoindre, 1 500 m pour se séparer, pas de `flight.clusterReach`.
- **Nouvelle demande D4** (`docs/BESOINS-AXIONENGINE.md`) : AxionEngine ne dit pas le déchargement ordinaire. **Livrée le 18/12** (`eee84441`, épingle `051325`).

### Tâche 6 : la zone de vol (18/12)

**Sondes faites avant tout code** (la prémisse tient) :

| Sonde | Résultat |
|---|---|
| Deux engins venus de cases distantes de 16 384 blocs | échelle 20 tous les deux |
| Téléportés à 300 blocs l'un de l'autre | celui qui arrive lit 1,0 aussitôt, celui au repos garde 20 jusqu'à ce qu'il bouge ; 1,0 pour les deux au 2e tick |
| Renvoyés dans leurs cases | 20 tous les deux |
| Engin figé et sans observateur | compte comme voisin (1,0 à 600 blocs) |
| Engin téléporté en vol | garde sa vitesse (190 puis 181 m/s), le joueur assis reste assis |

**Ce qui diffère du texte de la tâche :**

- La vitesse d'univers est la vitesse réelle du corps (m/s), pas « vitesse × facteur » : AxionEngine donne déjà des
  mètres par seconde ; le facteur ne sert qu'à convertir le chemin en blocs.
- `flight.recenterHeight` (128) est la limite verticale, comptée sur l'engin le plus bas du groupe.
- Réglages ajoutés : `flight.nearbyRadius` (256), qui dit ce que « à proximité » veut dire, et `flight.preloadSeconds`
  (2) : les chunks devant un engin rapide sont demandés d'avance.
- API ajoutée : `VesselService.fly`, `VesselType.holdWhenUnattended`, `FlightStrayEvent`. En vol, `body.pose()` n'est
  pas lu : la place dans l'espace est l'état `Flying`. `VesselBody.teleport` la change.
- La logique de groupes (rapprocher, séparer, recentrer) est en Java pur dans `space-core/.../flight/FlightGroups`.
- Dans une case, un engin dont la place en blocs ne correspond plus à sa place en mètres (déplacé dans l'espace par un
  mod, `fly` ou `teleport`) y est remis, à 2 blocs près : le plan ne prévoyait pas ce cas.
- `AxionBody.links()` est écrit dès cette tâche : ce qui est attaché se déplace ensemble.
- Un engin n'est pas déplacé tant que ses chunks ne tournent pas, ni avant 5 ticks après un saut (ce qui est debout
  dessus n'est de nouveau « porté » qu'après s'y être reposé), ni avant que les chunks d'arrivée tournent (5 s au plus).
  Sans cela un engin déplacé s'arrêtait net ou laissait son monde sur place (vu en essai).
- L'échelle vaut 1 dès qu'un joueur debout, qui n'est pas de l'engin, est à moins de `near` (2 000 blocs) : c'est la
  règle d'AxionEngine. Le calcul suit le `distanceFactor()` lu, la position reste donc juste.

### Tâche 7 : passages, décollage, atterrissage (18/12)

- Ordre d'un passage : arrivée chargée, note écrite sur le disque, attaches défaites, engin immobilisé, sièges quittés,
  `changeWorld`, **puis** les occupants sont emmenés (le plan les éjectait avant de savoir si l'engin partirait : un
  refus n'a ainsi rien à ramener d'un autre monde).
- La note est lue « par l'endroit où est l'engin » au redémarrage, sans dépendre du moment de l'arrêt.
- `travel`, `park`, `release`, `land`, `fly` et `abort` refusent (`BUSY`) un véhicule dont l'engin est entre deux mondes.
  `travel` donne l'état `Travelling` avant que l'engin ne soit parti, et le reprend si le passage échoue.
- `AxionBody.undock` est écrit dès cette tâche (un passage défait les attaches) ; `dock` reste à la tâche 8.
- Réglages ajoutés : `flight.levelOnEntry`, `takeoffTicks`, `takeoffHeight`, `landingTicks` en plus de `entryFactor` et
  `entrySpeed`.
- Une sortie ou une entrée qui échoue est retentée après 100 ticks.
- Le corps d'un mod qui ne sait pas changer de monde (`changeWorld` vide) et ne dure pas est retiré puis redemandé à son
  fournisseur dans le monde d'arrivée ; personne n'est emmené si le véhicule arrive sans corps possible.
- Une créature n'est emmenée que si elle est assise (ou debout sur l'engin) au moment du passage : son siège
  se prend au tick qui suit `board`. L'essai de l'équipage créature utilise donc la définition à deux sièges.
- `takeoffTicks` et `landingTicks` se comptent en ticks du jeu : la surveillance du sol tourne tous les dix ticks et
  ajoute le temps écoulé depuis son dernier passage (elle comptait ses appels, cent ticks pour dix).
- Au-dessus du ciel, un engin sans personne à bord passe aussi dans l'espace avec son véhicule ; l'essai « l'engin n'est
  pas une entité seule » le vérifie maintenant (il attendait avant que l'engin reste en l'air).
- Les essais qui changent un réglage passent par `Settings.hold` et `Settings.release` : Forge relit le fichier de
  réglages après chaque `set` et la relecture d'une écriture intermédiaire rendait l'ancienne valeur (voir `tasks/lessons.md`).

### Relecture des tâches 6 et 7 : défauts corrigés (18/12)

- Un passage qui échoue après la demande du voile envoie `TRANSIT_ABORT` à chaque joueur voilé (sur tous les chemins
  d'échec) ; l'essai vérifie qu'un `SWAP` est toujours suivi d'un `ABORT`.
- **Sonder avant d'agir** : `PilotableBody.canChangeWorld(to, at)` (défaut `false`, `AxionBody` répond selon l'assembly)
  est demandé avant de défaire une attache, de quitter un siège ou de lever le voile. Un corps durable qui ne sait pas
  partir reste en place, sans événement d'attache ni équipage éjecté ; un corps qui ne dure pas ne porte personne dans
  la zone (ses passagers restent où ils sont). Une attache défaite pour un passage qui échoue ensuite est refaite
  (`dock`, réel dans `AxionBody` : `Attachments.attach`), les liens ancrés à un bloc ne sont pas refaits.
- L'orientation, les décalages des passagers et la vitesse de rotation se lisent **à la copie**, pas à la demande : le
  voile dure 44 ticks au moins.
- La note de passage porte l'état de départ et le monde d'où l'engin part, et reste jusqu'à la sauvegarde des deux
  mondes ; `resolve` rend à l'engin retrouvé dans le monde de départ son état d'avant, et deux engins pour un même
  véhicule sont figés (`eriniumspace:duplicate`), jamais retirés. Limite : si un seul des deux mondes est sauvegardé,
  l'engin n'existe plus que dans l'autre et la note le décrit : c'est ce cas que la note couvre.
- `grounded()` de `AxionBody` ne valait que pour un véhicule : un provisoire `@Temporary(until = "AxionEngine D5")` lit les
  collisions sous la boîte de l'engin (demande générique D5 dans `docs/BESOINS-AXIONENGINE.md`). Essai avec un vrai
  `AxionBody` (une caisse décolle et se repose).
- `Atmospheres.descend` rend `STARTED`, `BUSY` ou `REFUSED` ; un équipier en transit retarde la descente sans refaire
  l'événement (sans essai propre) ; la sortie refusée n'est retentée qu'après le délai de reprise (comptés en ticks du jeu).
- `flight.maxStep` n'est plus une limite brute : `FlightMath.stepLimit` l'élargit à 1,5 fois le pas que la vitesse
  d'AxionEngine permet ; un engin à 16 000 m/s avance de 80 blocs par tick sans être pris pour un saut (essai).
- Coût : la lecture de `refresh()` est en cache, les zones sont calculées une fois par balayage, l'état de vol est écrit
  à chaque tick comme avant (l'espacer cassait treize essais). `tenCraftTogether` : service de vol 0,44 ms par tick pour
  dix engins (0,56 et 0,63 mesurés avant), borne vérifiée à 5 ms.
- `recentringKeepsTheUniversePosition` : 709,27 m en 80 ticks avec recentrage et 709,27 m sans : le recentrage est exact, les
  11 % sous les 800 m idéaux sont la traînée de l'air ; l'essai compare désormais les deux (5 %), non plus 550-850 m.
- Deux essais instables : causes dans `tasks/lessons.md` (parcelle voisine peuplée par un événement spatial ; fluides
  attendus avant que les chunks ne tournent).

### Essai instable `twoVesselsPassAtOnce` : pas un doublon (18/12)

- Reproduit en jeu (`-Ptests=PassageGameTests.twoVesselsPassAtOnce -Prepeat=N`, nouveau, voir `TestFilter`) : il ne tombe
  que sur le premier essai d'un serveur froid, avec « copies: 0 and 1 » et non 2. Le décompte (`getAllEntities`) ne voit pas
  un engin dont le chunk n'a pas encore ses entités chargées (les cases de la zone sont sur un bord de chunk : l'engin
  se pose à ±4·10⁻¹⁰ du bord) ; il se montre quelques ticks plus tard (7 ticks relevés), sans que le moteur ait rien perdu
  ni dédoublé. Le serveur d'essais enchaîne ses ticks sans attendre le chargement des chunks.
- Corrigé dans l'essai (le moteur n'a pas changé) : le décompte attend que l'engin se montre, et vérifie à part qu'il n'y en a
  jamais eu deux, tick par tick (`Trip.oneCopy`, `Trip.neverTwo`). Aucun doublon n'a été vu sur les lancements rejoués.
- Les cinq corrections de la relecture ont été défaites une à une : chaque essai associé tombe sans elle (voie du voile,
  note jusqu'à la sauvegarde, reprise depuis le départ, sonde `canChangeWorld`, attaches refaites, jumeaux immobilisés).
  Deux trous comblés : un essai pour le refus immédiat d'un trajet par `passTo` (`aTripOfABodyThatCannotChangeWorldIsRefusedAtOnce`),
  et l'essai des jumeaux vérifie maintenant qu'ils sont immobilisés, pas seulement qu'ils existent encore.

### Tâche 8 : amarrage et énergie (18/12)

- **Écrit :** `VesselService.dock`, `undock` et `links` pour le corps d'AxionEngine comme pour celui d'un mod (le corps
  d'un mod s'amarre au corps d'AxionEngine par sa `key()` ; ses liens ne disent que `otherBody`, le service retrouve
  `otherVessel` par la flotte, y compris pour un corps pas chargé) ; l'énergie (`energy`, `setEnergy`, `fillEnergy`) existait
  dans `AxionBody` depuis la tâche 4 et n'a rien demandé de plus.
- **Ordre de `dock` :** véhicules existants (sinon `IllegalArgumentException`), le même deux fois : `UNREACHABLE`, un corps
  absent ou épave : `NO_BODY` (AxionEngine absent ou désactivé de même, sans exception), le premier corps qui n'amarre pas :
  `REFUSED`, un véhicule entre deux mondes : `REFUSED`, deux mondes ou plus loin que `vessels.dockReach` :
  `UNREACHABLE`, **puis** `VesselDockEvent` (annulé : `REFUSED`), **puis** le corps. Les mods ne sont donc interrogés que
  pour un amarrage possible.
- **Réglage ajouté, absent du plan : `vessels.dockReach` (64 blocs, `0` sans limite).** AxionEngine n'a aucun contrôle de
  distance à l'attache : sans lui, deux engins de deux cases de la zone, à des millions de blocs, s'amarraient.
  `vessels.linkWatchTicks` (10) règle la relecture dont il est question plus bas.
- **Droits :** `dock(ServerPlayer, ...)` vérifie `mayCommand` sur **les deux** véhicules (le plan ne le faisait que sur le
  premier) : le joueur qui commande son buggy ne l'amarre pas au treuil d'un autre. `undock(ServerPlayer, ...)` vérifie
  celui qu'il nomme. Aucun paquet client n'amarre : la demande forgée d'un client n'a pas de chemin ; l'essai est celui
  des formes du service (joueur sans droit, sur un seul des deux, opérateur).
- **Correspondance des refus d'AxionEngine :** `UNKNOWN_SOCKET`, `INCOMPATIBLE`, `SOCKET_BUSY`, `UNREACHABLE` gardent leur
  nom, `CYCLE`, `CHAIN`, `NOT_ANCHORABLE`, `MAGNET_OFF` et le reste sont `REFUSED`, comme le plan le dit ; le message
  d'AxionEngine est journalisé au niveau debug. **Non essayés :** aucune definition d'AxionEngine à deux prises n'existe
  (le buggy et le treuil n'en ont qu'une chacun, et un nom de prise est celui d'un node de l'asset qui porte
  `axion.role = socket` : E-7001 pour une definition d'essai qui en nomme une autre), donc ni `CYCLE`, ni `CHAIN`, ni
  `MAGNET_OFF`, ni `NOT_ANCHORABLE` ne se produisent dans nos essais.
- **`VesselLinkEvent.Broken` et `Restored`, plus `@Temporary` :** `Broken` porte maintenant `cause()` (la cause d'AxionEngine :
  `detached`, `broken`, `misaligned`, `magnet_off`, `removed`). Il est publié une fois par véhicule concerné, au tick du
  serveur qui suit (`AxionLinks` note, le service lit), jamais pour ce que `dock` ou `undock` ont fait eux-mêmes (compteur
  silencieux autour des appels). L'essai : un `detach` direct d'AxionEngine donne `detached` des deux côtés, le retrait d'un
  véhicule amarré donne `removed` à celui qui reste, et dock puis undock par le service ne disent rien.
  **`Restored` n'a pas de signal d'AxionEngine** (une attache relue de la sauvegarde n'appelle aucun écouteur, une attache
  suspendue dont l'autre bout est déchargé non plus : lu dans `AttachmentRuntime`, `restoring`, `SUSPENDED`) : le service
  relit les liens tous les `vessels.linkWatchTicks` ticks et dit « rétabli » celui qu'il n'avait pas vu
  (`VesselServiceImpl.watchLinks`, **`@Temporary(until = "AxionEngine D6")`**, demande D6 de `docs/BESOINS-AXIONENGINE.md`).
  Ce qui a été défait par un geste, un autre mod ou le service est retenu au passage pour ne pas être redit. Un corps lâché
  (`gone`) fait oublier ses liens : à son retour, ils sont rétablis.
- **Gestes et amarrage venus d'AxionEngine :** `AxionLinks` est aussi `InteractionListener` : un joueur qui ne commande pas
  l'engin ne s'attache ni ne se détache par un clic (clé de traduction `eriniumspace.dock.not_allowed`, traduite dans
  l'exemple), et une attache entre deux engins de nos véhicules (geste ou autre mod) passe par `VesselDockEvent`
  annulable (`by` : le joueur du même tick, vide pour un mod). **Limite :** la détache par un geste n'offre pas
  `VesselUndockEvent` (AxionEngine n'a pas de `allow` pour elle, ni ne donne le joueur à `detached`) : D6. Non essayé en
  jeu : aucune essai ne clique (le chemin du geste n'a pas d'essai).
- **Recentrage en groupe :** `Flights.arrange` groupait déjà les engins liés (par `links()`), mais `AxionBody.moveTo` n'emmenait
  que ceux qui sont debout sur son propre engin : AxionEngine déplace l'ensemble attaché d'un bloc et laisse sur place
  ceux qui sont debout sur les autres. `moveTo` emmène maintenant ceux qui sont debout sur, ou assis dans, tout
  l'ensemble. Essai : deux véhicules amarrés en vol, un saut de 300 blocs, un armor stand sur le treuil ; **sans ce
  changement l'essai tombe** (« the one standing on the winch was left at (16384.0, 71.3, 0.0) for (16390.0, 128.0, 0.0) »).
- **Passage entre mondes :** `Passages.detach` et `redock` lisent `linksOf` (liens nommés par véhicule, y compris pour un
  corps de mod) et le disent au service (`unlinked`, `relinked`), pour qu'un passage ne soit pas relu comme un amarrage
  rétabli ; l'essai existant des attaches d'AxionEngine passe toujours.
- **Commandes :** `/space dock <vehicule> <prise> <autre> <prise>`, `/space undock <vehicule> <prise>`, `/space links
  <vehicule>`, `/space energy <vehicule>` ; opérateurs, ou `eriniumspace.command.dock|undock|links|energy` avec Erinium Rank.
- **Essais :** `DockingGameTests` (14 essais) ; un lot d'essais tourne ensemble, donc chaque écouteur d'événement ne répond
  qu'aux véhicules de son essai (`own`). `-Prepeat` ne vaut pas pour eux : les copies prennent la même parcelle.
- **Essais instables des premiers lancements à froid :** corrigés dans `Chunks`/`Chunks.Await` (voir `tasks/lessons.md`) ;
  l'échec « naturel » n'a pas été reproduit sur une machine au repos, la preuve est l'essai de régression `ChunkWaitGameTests`
  (trois échecs sur trois avec une attente en ticks) et cinq lancements à froid verts.


### Tâche 9 : l'exemple vole (23/12, sans le film)

Faite : le skiff (deux sièges, carburant, batterie, une prise), son contrôleur, sa zone de vol, ses commandes, son affichage,
ses essais et le pas-à-pas de `docs/MODDING.md`. Pas de film : `Scenarios.java` et `tools/film-pilotage.cmd` restent à faire.
Rien n'a changé dans `space-api`, `space-core` ni `space-mod/src/main` : l'exemple tient sur l'API publique
(`checkPublicApiOnly` vert), plus l'API d'AxionEngine pour son propre contenu.

- **Modèle :** `tools/skiff-model.py` (Python, bibliothèque standard) écrit `axion/models/skiff.glb` ; le `jet_sled` d'AxionEngine
  n'a qu'un siège et aucune prise, et aucun fichier d'AxionEngine n'est copié. La fiche (`axion/definitions/skiff.json`, schéma
  18) a été validée contre `definition-18.json` : 0 erreur.
- **Énergie :** `energy.stores` (carburant `eriniumspace_example:fuel` 20, batterie `axion:electricity` 1), et non `energy.fuel` :
  les deux ne se mêlent pas. La poussée est une tuyère déclarée qui brûle le carburant ; le contrôleur n'en brûle pas (ses
  forces sont gratuites) et la batterie, passive, ne fait que couper ses assistances quand elle est vide. Le pas-à-pas le dit.
- **Vitesse :** la dimension de vol plafonne à 680 m/s tant qu'aucun plafond n'est posé (`physics.max_speed` de la fiche
  la borne aussi) : le régulateur du contrôleur tient 650 m/s et le pilote automatique ferme la Lune à 350 m/s relative
  (elle va à 314 m/s).
- **Décollage :** un couple seul ne cabre pas un skiff posé (sa queue s'enfonce, 1 008 N·m contre ~2 350) : dès que le pilote
  demande poussée ou tangage, le contrôleur porte le poids, au sol comme en l'air (`SkiffFlight`, essai JUnit).
- **Pilote automatique :** `/space skiff goto <astre>` ; il conduit par l'entrée du conducteur (`Assembly.vehicle().drive`),
  jamais contre un joueur au volant. Il suppose que les axes d'une cellule de vol sont ceux de l'univers : vrai à l'essai
  (le skiff atteint la Lune).
- **Budget d'un contrôleur :** AxionEngine coupe pour la session un contrôleur qui dépasse 50 µs vingt fois de suite
  (`E-1011`) ; sur la machine d'essai il a coupé le nôtre. `space-example/build.gradle` lève ce budget pour ses essais, comme
  le fait AxionEngine pour les siens.
- **Essais (`SkiffGameTests`, `Chunks`, `TestFilter` copiés dans l'exemple) :** `theSkiffDefinitionLoads`,
  `theSkiffTakesOffOnCommand`, `theSkiffReachesSpaceAndComesDownOnTheMoon` (un seul engin, passager observateur sur un vrai
  canal, carburant jugé sur son niveau le plus bas lu), `aSecondSkiffTiedToTheFirstFliesWithIt` (le bonus) et
  `withoutAxionEngineASkiffIsAVesselWithoutACraft` (branche sans AxionEngine). Les essais de la navette sont inchangés.
- **Constaté, non élucidé :** lors d'un trajet raté (la poursuite qui s'éloignait), le carburant lu remontait de temps en temps,
  à peu près aux recentrages de cellule ; sur le trajet réussi, qui n'en a pas eu, il décroît d'un bout à l'autre. Le pont ne
  remet aucune énergie : à regarder si un vol plus long le montre encore.


### Relecture de la tâche 8 : défauts corrigés (24/12)

Neuf défauts signalés, chacun avec son essai vu rouge avant le correctif ; un dixième trouvé en route. AxionEngine n'a pas
été touché, l'API publique n'a changé que sur ce qui suit (javadoc, plus un refus `BUSY` nouveau pour `land` et `fly`).

| # | Défaut | Correctif | Essai (rouge, puis vert) |
|---|---|---|---|
| 1 | `watchLinks` rangeait dans `known` la carte qu'il parcourait : un `undock` dans un écouteur de `Restored` levait `ConcurrentModificationException` hors de `ModCalls.tell` et coupait la relecture des autres corps | on parcourt une copie, on range une autre | `aModUndockingInItsRestoredListenerDoesNotCutTheReadingShort` |
| 2 | `land` (même monde) et `fly` (dans la zone de vol) déplaçaient un véhicule amarré seul : son partenaire suivait d'un bloc dans AxionEngine mais gardait son état | refus `BUSY` avant tout événement tant que le véhicule a des amarrages (`undock` d'abord) ; un passage vers un autre monde défait toujours les amarrages lui-même ; `Flights.ready` attend aussi les chunks d'arrivée des engins attachés | `aDockedVesselIsNotLandedElsewhereAlone`, `aDockedVesselIsNotFlownElsewhereAlone` |
| 3 | un passage refusé refaisait l'amarrage en silence et depuis le bout en transit : les paramètres de l'autre prise l'emportaient, la corde repartait de la distance du moment | `Passages.detach` retient qui avait fait chaque attache (`VesselServiceImpl.initiated`) ; `redock` la refait depuis ce bout et la dit `Restored` aux deux véhicules | `aRefusedPassageRedocksFromTheEndThatMadeTheLinkAndSaysSo`, `aRefusedWorldChangeGivesTheEngineLinkBackAsItWasAndSaysSo` |
| 4 | `AxionBody.moveTo` ne faisait que translater ceux qui sont debout : si l'orientation change, l'ensemble tourne d'un bloc et eux restaient là | position tournée autour de l'engin déplacé | `whoStandsOnADockedPartnerTurnsWithTheUnit` |
| 5 | `AxionLinks.allow` laissait passer (`true`, `null`) quand le jugement levait | un jugement qui échoue refuse | `aJudgementThatFailsRefusesTheAttachAndTheGesture` |
| 6 | le joueur d'un clic restait retenu pour tout le tick : prêté à l'attache d'un autre engin, d'un autre mod | retenu avec l'engin cliqué, rendu à `interacted` | `aClickThatFindsNobodyDoesNotLendItsPlayerToAnotherModsAttach` |
| 7 | `VesselDockEvent` publié avant `AxionBody.dock` pour des attaches qu'AxionEngine refusait ensuite | pour un corps d'AxionEngine, publié depuis `allow`, une fois l'attache jugée possible (le moteur appelle `allow` après toutes ses validations) ; pour un corps de mod, avant, et la javadoc le dit | `theModsAreAskedOnlyAboutADockThatCanHappen` |
| 8 | `Restored` d'un seul côté pour un rechargement plus court qu'un relevé ; `Restored` en trop quand `body.links()` lève (repli sur une liste vide) ; cause `teleported` absente de la javadoc | un corps qui lève est ignoré à ce relevé ; un corps lâché fait oublier ses amarrages aux deux bouts ; javadoc | `aBodyThatCannotReadItsLinksIsNotTakenForUndocked` (le rechargement d'un seul côté : pas d'essai, voir plus bas) |
| 9 | `vessels.dockReach` : seulement `VesselService.dock`, mesuré entre les origines des corps | documenté (`CONFIGURATION.md`, `MODDING.md`, javadoc de `dock`) ; `theDockReachIsMeasuredBetweenBodyOriginsAndRefusesFarVessels` | vert d'emblée (comble un manque) |
| 10 | `vessels.linkWatchTicks = 10` donnait une lecture tous les 100 ticks : `watchLinks` comptait ses appels, et `tickBodies` n'est appelé que tous les 10 ticks | compté sur `getTickCount()` | mesuré par `aBodyThatCannotReadItsLinksIsNotTakenForUndocked` (lecture ≤ 30 ticks après l'amarrage) |

Deux défauts n'ont pas d'essai direct : le rechargement d'un seul côté plus court qu'un relevé (il faut des chunks lointains
et une durée au hasard) et `Flights.ready` pour les engins attachés (rien d'observable sans charger des chunks de la zone).
Les essais de manques comblés (`aWreckHasNoBodyToDock`, `aVesselChangingWorldCannotBeDocked`, `dockReach`) étaient verts
d'emblée : ils gardent le comportement.

Deux leçons d'essai : un essai d'amarrage qui monte un engin attaché doit monter l'autre du même pas (la corde cède pendant
le voile sinon), et les deux engins d'un ensemble passent la limite en même temps, chacun fait son passage.
