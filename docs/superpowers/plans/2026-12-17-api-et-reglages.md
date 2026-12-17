# Erinium Space moteur — plan du lot 1 (découpage, forme de l'API, socle)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, **one task at a time** (they share files). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** un moteur sans contenu ni interface dont l'API a sa forme complète, avec le socle qui la porte, et un mod d'exemple qui rend tout ce qui existe aujourd'hui.

**Architecture:** `space-core` (Java seul), `space-api` (interfaces, builders, événements ; aucun type d'AxionEngine), `space-mod` (moteur ; le jar embarque les trois), `space-example` (contenu, visuels, films ; ne voit pas `space-mod`). AxionEngine n'est touché que dans `space-mod/.../bridge/axion/`, Erinium Rank Renewed que dans `.../bridge/rank/`.

**Tech Stack:** Java 17, Forge 1.20.1-47.4.23, ForgeGradle 6, JUnit 5.10.2, AxionEngine 1.0.0-SNAPSHOT, Erinium Rank Renewed 1.0.1.

**Spec:** `docs/superpowers/specs/2026-12-17-planetes-pilotage-api-design.md`. **Limites traitées** (`docs/AUDIT-API-LIMITES.md`) : L01 L04 L05 L06 L08 L10 L12 L13 L14 L15 L16 L17 L18 L19 L22 L25 L26 L27 L30 L31 L33 L35 L36 L37 L38 L39 L40 L41 L42 L43 L45 L46 L47 L48 L50 L51 L54 L56 L62 L66 M16 M26 M27. Ordre des lots : `2026-12-17-feuille-de-route.md`.

## Global Constraints

- Le moteur n'a **ni contenu** (bloc, objet, astre, recette, texture, événement, zone, champ, cabine) **ni interface** (carte, affichage, ciel ou planète dessinés, effet). Installé seul avec AxionEngine, il ne change rien.
- Toute règle du moteur a un réglage ou un remplacement ; aucun plafond en dur.
- Types évolutifs en **interfaces et builders**, jamais en records publics : `Vessel`, `Region`, `Body`, `SpaceObject`, `Zone`, `SpaceEvent`, `Environment`. Records réservés aux valeurs fermées : `Id`, `Vec3d`, `Quat`, `SpacePos`, `GalacticPos`, `Pose`, `Ref`, `Anchor`, `Motion`, `Destination`, `Owner`, `Box`.
- Javadoc sur tout type et membre public de `space-api` et des paquets exposés du cœur (`-Xdoclint:all -Werror` dans `check`).
- `space-core` n'importe ni Minecraft, ni Forge, ni bibliothèque de Mojang. `space-example` n'importe que `space-api` et les paquets publics du cœur (liste dans le `build.gradle` de la racine).
- Les services ne s'appellent que sur le fil serveur (sinon `IllegalStateException`) ; `universe()` rend un instantané immuable lisible de partout.
- Le serveur fait autorité ; le client ne reçoit que ce que `visibleTo` permet. Code d'un mod qui lève une exception : journalisé ; protection, visibilité et autorisation **refusent**.
- Donnée d'un type absent : conservée telle quelle. Toute donnée persistée porte une version.
- Transformateur d'accès autorisé ; aucun mixin dans ce lot.
- Version non publiée : aucune migration des mondes d'essai.
- **La transition ne pose jamais au sol** : l'arrivée dans un monde est en altitude, à la position donnée, sans rabattement sur le terrain. Par astre, `exitY` (au-dessus, on repart) et `entryY` (arrivée) ; `entryY >= exitY` est refusé. La pose au sol de la navette d'essai reste dans l'exemple.
- La mécanique de passage part du prototype commité (`d1d1065`) : `server/Transits`, `client/{WorldPassage,PassageVeil,AtmosphereVeil}`.
- AxionEngine n'est jamais modifié. Versions épinglées dans `gradle.properties`.
- Build et essais sur le mini PC par le lanceur (`CLAUDE.md`). Essais en jeu : `.\gradlew.bat :space-mod:runGameTestServer` et `.\gradlew.bat :space-example:runGameTestServer`, lire `All N required tests passed`. Commit et push depuis `M:`.

## Review Focus

1. Arrêt pendant un lot de stockage : tout ou rien, jamais « débité sans véhicule » (tâche 4).
2. Mod d'exemple retiré puis remis : données intactes ; un joueur resté dans sa dimension est ramené par le **moteur** (tâche 13).
3. Une fonction d'un mod lève une exception : serveur debout, refus pour protection, visibilité et autorisation (tâches 5, 6, 9, 11).
4. Un client modifié demande par identifiant un véhicule invisible pour lui : aucune donnée, aucun ordre (tâche 11).
5. Bibliothèque native d'AxionEngine indisponible (`AxionApi.state()` ≠ `READY`) : le moteur démarre et ses données marchent (tâche 1).

---

### Task 1: Modules, dépendances, moteur dormant

**Files:**
- Create: `space-api/build.gradle`, `space-example/{build.gradle,src/main/resources/META-INF/mods.toml}`, `space-example/.../example/EriniumSpaceExample.java`, `space-mod/.../bridge/axion/AxionBridge.java`, `space-mod/.../bridge/rank/RankBridge.java`
- Modify: `settings.gradle`, `build.gradle`, `gradle.properties`, `space-mod/build.gradle`, `space-mod/.../META-INF/mods.toml`, `EriniumSpace.java`

**Interfaces (Produces):** `SpaceApi.VERSION = 1` ; `AxionBridge.ready()` ; `RankBridge.present()`.

- [ ] **Step 1: dépendances.**
```groovy
repositories { maven { url 'https://maven.eriniumlab.com/snapshots' }; maven { url 'https://maven.eriniumlab.com/releases' } }
compileOnly "dev.axion:axion-api:${axion_api_version}"                 // 1.0.0-20261217.063803-231
runtimeOnly fg.deobf("dev.axion:axion:${axion_version}")               // 1.0.0-20261217.063803-224
compileOnly fg.deobf("fr.eriniumgroup:erinium_rank_renewed:${rank_version}")   // 1.0.1
```
`mods.toml` : `axion` obligatoire `[1.0.0-SNAPSHOT,)`, `erinium_rank_renewed` facultatif `[1.0.1,)`, les deux `ordering="AFTER"`, `side="BOTH"`.
- [ ] **Step 2: modules.** `space-api` : ForgeGradle, `compileOnly` cœur, `maven-publish`. `space-mod` : `compileOnly` api et cœur, leurs sorties dans le jar, `mods { eriniumspace { source … } }` des trois, `prepareRun*` dépend de `:space-api:classes` et `:space-core:classes`. `space-example` : api et cœur seulement ; `forge.enabledGameTestNamespaces=eriniumspace_example` ; son propre `empty.nbt`. Tâche `checkPublicApiOnly` rattachée à `check` (échoue sur un import hors des paquets permis : le prouver avec un import interdit, puis le retirer). Les sources `film` passent dans `space-example` et compilent contre `space-mod` jusqu'à la tâche 12 seulement.
- [ ] **Step 3: essais en jeu.** `axionIsLoaded` (`AxionApi.getIfReady().isPresent()`, état `READY` sous Windows : vérifie que le jar publié porte la bibliothèque Windows) ; `exampleIsLoaded` ; les essais existants passent avec AxionEngine chargé.
- [ ] **Step 4:** Lancer un serveur GameTest avec `-Daxion.safe` ou la bibliothèque absente (réglage d'AxionEngine qui force `DISABLED`, à relever dans son guide d'installation) : le moteur charge, les essais de données passent.
- [ ] **Step 5: Commit** `build: modules, AxionEngine et Rank en dépendances`

### Task 2: Forme de l'API

Uniquement des types, de la javadoc et des builders : aucune implémentation. **Faire relire cette tâche avant de continuer.**

**Files:** `space-api/src/main/java/fr/eriniumgroup/space/api/**`, valeurs dans `space-core/.../{coordinates,motion,vessels,objects,regions,events,zones,bodies}`.

**Interfaces (Produces):**
```java
// Valeurs (cœur)
record SpacePos(Id system, long x, long y, long z)      // mètres dans un système
record GalacticPos(double x, double y, double z)        // années-lumière
record Pose(SpacePos position, Quat orientation, Vec3d velocity, Vec3d angularVelocity)
record Ref(Id kind, String key)                         // eriniumspace:{body,vessel,object,region}
record Motion(Id type, String params)
record Anchor(Ref around, Motion motion)
record Destination(Id type, String key)
record Owner(Id provider, String key)
record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
record Label(String key, String fallback)
interface MotionContext { double time(); Optional<Pose> poseOf(Ref ref); }
interface MotionType { Id id(); Function<MotionContext, Pose> read(Anchor anchor); }

interface Universe { Collection<StarSystem> systems(); Collection<Body> bodies(); Optional<Body> body(Id id);
    Optional<Body> bodyByDimension(Id dimension); Optional<Pose> poseOf(Ref ref, double time);
    Optional<Body> dominantBodyAt(SpacePos at, double time); }
interface Body { Id id(); Label name(); Id type(); Optional<Id> parent(); Id system(); Motion motion(); double radius();
    double gravity(); double sphereOfInfluence(); double rotationPeriod(); List<Surface> surfaces();
    Optional<String> component(Id key); static Builder builder(Id id); }   // composants : JSON ; typés par ComponentKey<T>(Id, Codec<T>)
record Surface(Id id, Id dimension, Box box, int arrivalX, int arrivalZ, int entryY, int exitY)   // entryY < exitY, sinon refusé

// Serveur
interface SpaceService { Universe universe(); double time(); void setTimeRate(double rate); BodyService bodies(); VesselService vessels();
    ObjectService objects(); RegionService regions(); EventService events(); SpaceStorage storage(); TransitService transits();
    ViewpointService viewpoints(); OwnershipService ownership(); }
interface BodyService { void put(Collection<Body> bodies); boolean remove(Id id, RemovalPolicy policy); }   // REFUSE, REATTACH_TO_PARENT
interface SpaceStorage { SpaceTable table(Id id); void batch(Durability d, Consumer<StorageBatch> work); void flush(); }  // DEFERRED, IMMEDIATE
interface SpaceTable { Optional<CompoundTag> get(String key); void put(String key, CompoundTag value); void remove(String key); Set<String> keys(); }
interface StorageBackend { Map<String, byte[]> read(String table, String shard); void commit(Transaction t); List<String> shards(String table); }

interface Vessel { UUID id(); Id type(); Optional<Owner> owner(); Label name(); VesselState state(); List<CrewMember> crew(); CompoundTag data(); int dataVersion(); }
sealed interface VesselState { Parked(Destination at); Travelling(Destination from, Destination to, double departure, double arrival, Pose start);
    Free(Anchor anchor); Driven(Pose pose); }
record CrewMember(UUID entity, Id role)
interface VesselType { Id id(); TrajectoryPlanner planner(); default int dataVersion() {…0} default CompoundTag upgrade(CompoundTag d, int from)
    default boolean mayCommand(ServerPlayer p, Vessel v)   // défaut : ownership
    default boolean visibleTo(ServerPlayer p, Vessel v)    // défaut : true
    default CompoundTag clientData(ServerPlayer p, Vessel v); default int crewCapacity(Vessel v); default void arrived(MinecraftServer s, Vessel v) }
interface TrajectoryPlanner { double duration(Vessel v, Pose from, Destination to, MotionContext c);
    default Pose position(Vessel v, VesselState.Travelling leg, double time, MotionContext c) }
interface DestinationType { Id id(); Optional<Anchor> anchor(String key, MotionContext c); Label name(String key);
    default List<Destination> list(Vessel v) { return List.of(); } default boolean allowed(ServerPlayer p, Vessel v, String key) { return true; } }
interface VesselService { Vessel create(Id type, Owner owner, Label name, Destination at); Optional<Vessel> get(UUID id); Collection<Vessel> all(); Collection<Vessel> ownedBy(Owner o);
    Vessel travel(UUID id, Destination to); Vessel redirect(UUID id, Destination to); Vessel abort(UUID id); Vessel park(UUID id, Destination at);
    Vessel release(UUID id, Anchor anchor); void drive(UUID id, Pose pose); Vessel transfer(UUID id, Owner to);
    boolean board(UUID id, Entity e, Id role); void leave(UUID id, Entity e); Vessel setData(UUID id, CompoundTag data); void remove(UUID id); }
interface VesselBody { Pose pose(); void teleport(Pose pose); void release(); }              // incarnation (AxionEngine au lot 2, ou autre)
interface VesselBodyProvider { Id id(); Optional<VesselBody> embody(Vessel v, ServerLevel level); }

interface SpaceObject { UUID id(); Id type(); Anchor anchor(); Optional<Owner> owner(); CompoundTag data(); int dataVersion(); double expiresAt(); }
interface SpaceObjectType { Id id(); default int dataVersion(); default boolean visibleTo(ServerPlayer p, SpaceObject o); default CompoundTag clientData(ServerPlayer p, SpaceObject o);
    default double radius(SpaceObject o) { return 0; } default void expired(MinecraftServer s, SpaceObject o) }
interface ObjectService { SpaceObject spawn(Id type, Anchor at, CompoundTag data, double lifetime); Optional<SpaceObject> get(UUID id); void move(UUID id, Anchor at);
    void setData(UUID id, CompoundTag data); void remove(UUID id); Collection<SpaceObject> within(SpacePos centre, double radius, Predicate<Id> types); }

interface Region { UUID id(); Id type(); Id dimension(); List<Box> boxes(); Optional<Owner> owner(); Label name(); Anchor anchor(); CompoundTag data(); int dataVersion(); double expiresAt(); }
interface RegionType { Id id(); default boolean mayModify(Player p, Region r, BlockPos at); default boolean mayInteract(Player p, Region r, BlockPos at);
    default boolean confines(ServerPlayer p, Region r) { return false; } default boolean visibleTo(ServerPlayer p, Region r); default CompoundTag clientData(ServerPlayer p, Region r);
    default boolean mirrored(); default void touched(Region r, BlockPos at) }
interface RegionService { RegionRequest request(Id type);   // .inSpace(Id space, int cellsX, int cellsZ) | .at(Id dimension, List<Box>) ; .owner .name .anchor .lifetime .data ; .create()
    Optional<Region> get(UUID id); Optional<Region> at(ServerLevel level, BlockPos pos); Collection<Region> all(); Region setBoxes(UUID id, List<Box> boxes); void remove(UUID id); }

interface OwnershipProvider { Id id(); boolean isMember(Owner o, UUID player); default boolean may(Owner o, UUID player, Id action) { return isMember(o, player); } Label name(Owner o); }
interface OwnershipService { Owner of(Player p); boolean may(Owner o, UUID player, Id action); Collection<Owner> ownersOf(UUID player); }
// actions intégrées : eriniumspace:{pilot,board,build,interact,manage,transfer}

interface TransitService { void move(Collection<Entity> who, ServerLevel to, BlockPos at, Predicate<Entity> stillValid, Consumer<List<Entity>> move, @Nullable Id effect, CompoundTag effectData); boolean pending(UUID entity); }
interface ViewpointService { void set(ServerPlayer p, Pose pose); void follow(ServerPlayer p, Ref ref); Optional<Pose> positionOf(ServerLevel level, BlockPos pos); Optional<Pose> lastPositionOf(UUID player); }
interface SpaceEvent { UUID id(); Id type(); double start(); double end(); Anchor anchor(); CompoundTag data(); }
interface SpaceEventType { Id id(); double interval(); double duration(); default Optional<Anchor> place(Universe u, Random r); default CompoundTag data(Random r); }
interface EventService { SpaceEvent start(Id type); boolean end(UUID id); Collection<SpaceEvent> active(); Collection<SpaceEvent> history(); }

// Client (api.client)
interface ClientSpace { Universe universe(); double time(); Optional<Pose> viewpoint(); Optional<Pose> poseOf(Ref ref);
    Collection<VesselView> vessels(); Collection<ObjectView> objects(); Collection<RegionView> regions(); void listen(Runnable changed);
    void requestDestinations(UUID vessel, Consumer<List<MapEntry>> reply); void requestTravel(UUID vessel, Destination to); }
// RegisterSpaceClientEvent.passage(Id effect, PassageVeil veil) remplace WorldPassage.use ; begin reçoit en plus les données (L43)
interface PassageVeil { void begin(Minecraft mc, CompoundTag data); void cover(); void arrived(Minecraft mc); void reveal(); void abort(); boolean render(Minecraft mc, double seconds); void stop(); }
```
**Formes déclarées maintenant, implémentées plus tard** (aucun accès depuis `SpaceService` avant leur lot) : `EnvironmentService.at(ServerLevel, BlockPos)` et `.at(Pose)`, `EnvironmentProvider` (interface `Environment` : gravity, pressure, composition, temperature, radiation) → lot 4 ; `SpatialService.raycast/within`, `ProximityEvent`, `CollisionEvent` → lot 5 ; `Scheduler.at/every(…)`, `ScheduledTask.run(server, data, missed)` → lot 6 ; `ZoneService`, `ZoneShape`, `ZoneType` → lot 4 ; `DimensionService.create(key, stem, seed, LevelClock)`, `unload`, `load`, `remove` → lot 3.

Événements Forge (tous les `…Create/Depart/Board/Leave/Transfer/Remove/Start` sont `@Cancelable`) : `VesselCreate/Depart/Arrive/Board/Leave/Transfer/Remove`, `AtmosphereExit`, `AtmosphereEntry` (annulables, publiés à la tâche 6 ; position d'arrivée modifiable), `Takeoff`, `Landing`, `BorderCross` (déclarés ici, publiés aux lots 2 et 8), `BodyRemove`, `UniverseChanged`, `RegionCreate/Remove`, `RegionProtection`, `ObjectSpawn/Remove`, `SpaceEventStart/End`.

`RegisterSpaceEvent` (bus du mod) : `system, body, motionType, component, vesselType, destinationType, vesselBodyProvider, objectType, regionType, eventType, ownershipProvider, clockPolicy, storageBackend, tableMigration`.

- [ ] **Step 1:** Écrire les types et leur javadoc (rôle, fil, ce qui lève, ce qui est conservé).
- [ ] **Step 2:** `.\gradlew.bat :space-api:javadoc` avec `Xdoclint:all`, `Werror` : sans avertissement.
- [ ] **Step 3:** Dans `space-example`, une classe `ShapeCheck` compilée (non enregistrée) qui implémente chaque interface remplaçable : elle prouve que rien n'exige `space-mod`.
- [ ] **Step 4: Commit** `feat(api): forme de l'API 0.2`

**Révision après relecture (17/12).** Les signatures ci-dessus sont celles d'avant : la javadoc de `space-api` et des
paquets publics du cœur fait foi. Ce qui change pour les tâches suivantes (décisions : conception §13) :

- Trajets : `TrajectoryPlanner` s'enregistre par identifiant ; `plan` (serveur) rend durée et paramètres,
  `position(leg, time, context)` tourne des deux côtés ; `VesselDepartEvent` peut changer de planificateur.
- Véhicules : état `Landed`, `WorldPos`, `VesselService.{request, land, bodyOf, attach, detach, mayBoard}` ;
  `VesselPlaceEvent` pour `park`, `abort`, `release`, `land` ; `drive` refusé (`BUSY`) en route ou dans un monde.
- Régions : les règles reçoivent un `Access` ; chevauchement si les deux types l'acceptent ; `allAt` ; `expired`.
- Propriété : `OwnershipService.{isOperator, allows}` ; les opérateurs passent toujours (tâche 7).
- Stockage (tâche 4) : versions conservées, donnée plus récente jamais réécrite, `StorageBackend.tables()`, refus de
  démarrer si le support configuré manque.
- Astres (tâches 3 et 5) : changements en jeu au-dessus des data packs, eux-mêmes au-dessus du code ; marque de retrait
  et `reset`.
- Passages : `TransitService.request(...)....start()`. Client : réponses avec raison de refus, filtre de visibilité
  (tâche 11), horloges et météos enregistrées (lot 3).
- Cœur public : la liste est dans le `build.gradle` de la racine (sans `events`, `zones`, `view`, `asteroids`, internes).

### Task 3: Univers (cœur)

**Files:** `core/{coordinates,bodies,motion,view,world_generation}`, `server/Definitions.java` ; Test : `UniverseTest`, `MotionTest`, `DefinitionLoaderTest`.

**Consumes:** types de la tâche 2. **Produces:** `Universe.of(systems, bodies, motions)`, `SkyView.of(universe, pose, time)` qui rend les astres du système **et toutes les sources de lumière**.

- [ ] **Step 1: essais.**
```java
assertEquals(List.of(), loader.loadBodies(Map.of(ID, surface("entryY", 320, "exitY", 320))).items());   // entryY >= exitY refusé, avec un message
// deux systèmes : aucune confusion entre eux
assertThrows(IllegalArgumentException.class, () -> inAlpha.relativeTo(inBeta));
assertEquals(4.2, universe.lightYears(inAlpha, inBeta), 1e-9);
assertEquals(2, SkyView.of(binary, pose, 0).lights().size());
assertNull(motions.at(new Anchor(ref, new Motion(Id.parse("gone:x"), "{}")), context));   // inconnu : ignoré
assertEquals(fromJson, fromBuilder);                       // un astre posé en code = le même par data pack
assertTrue(motions.at(hyperbolic, atLaterTime).position().distanceTo(focus) > start);      // loi hyperbolique fournie
assertEquals(2, body.surfaces().size());                   // surface et sous-sol
```
- [ ] **Step 2:** `:space-core:test` : échec attendu.
- [ ] **Step 3:** Implémenter. Un cycle de références entre mouvements (A autour de B autour de A) est refusé avec un message. Astres changés en jeu : reconstruction incrémentale ; ils l'emportent sur le data pack, qui l'emporte sur le code.
- [ ] **Step 4:** Vert.
- [ ] **Step 5: Commit** `feat(core): systèmes, poses et mouvements ouverts`

Écarts à l'exécution (17/12) :
- `Universe` est une interface publique (forme revue après relecture) : la construction est `core/universe/Universes.of(systems, bodies, motions)`, interne, comme `Motions` et `BodyLayers` (couches code, data pack, jeu).
- La reconstruction n'est pas incrémentale : un changement reconstruit tout l'instantané (coût linéaire en astres).
- `SkyView` et `BodyMesh` du prototype vont dans `core/legacy/view` ; le code du prototype lit le nouvel univers à travers `core/legacy/bodies/LegacyBodies`, jusqu'à la tâche 12.
- Nouveau format des data packs (toujours `format` 1, rien n'est publié) : angles en radians, `motion.{type,version,params}`, `surfaces`, `components` ; dossier `eriniumspace/systems`.

### Task 4: Stockage

**Files:** Create `core/storage/{CachedStore,RecordBackend}.java` ; Modify `simulation/SpaceSimulation`, registres ; Test `CachedStoreTest`.

**Produces:** `CachedStore(StorageBackend, Executor writer)` : `get` depuis la mémoire, écriture différée groupée en **une** `Transaction` (atomique par le journal existant de `RecordStore`), `batch(IMMEDIATE)` synchrone ; vidage à `LevelEvent.Save`, toutes les `storage.flushSeconds`, et à l'arrêt.

- [ ] **Step 1: essais.** Lot de 3 écritures sur 3 fragments avec `CommitHook` qui lève à `shard:1` : après réouverture, les 3 ou aucune (rejouée par le journal). `get` après `put` sans vidage rend la nouvelle valeur. 10 000 `put` sur la même clé = un seul commit. Migration de table v1→v2 appliquée une fois.
- [ ] **Step 2:** Échec attendu. **Step 3:** Implémenter ; les registres du moteur passent par le même lot (« débiter puis créer » atomique). **Step 4:** Vert.
- [ ] **Step 5: Commit** `feat(core): stockage en mémoire, écriture différée, lots atomiques`

Écarts à l'exécution (17/12) :
- `CachedStore` implémente l'interface interne `Records`, que les registres reçoivent à la place de `RecordStore` ; `VersionedTable` porte les versions des tables de mod.
- Les registres du prototype (stations, navettes, lieux, parcelles) écrivent tout de suite (`commitNow`), comme avant ; un échec y est signalé et retenté au lieu d'être levé.
- Le miroir des stations ne passe pas par la mémoire : volumineux et écrit d'autres fils, il va droit au support.

### Task 5: Moteur — enregistrement, services, cycle de vie

**Files:** `server/{SpaceServer,ApiImpl,Registrations}.java`, `config/SpaceConfig.java`, `SpaceCommands.java`.

`serverconfig/eriniumspace-server.toml` (`ModConfig.Type.SERVER`, **rien n'est lu avant son chargement**, surtout pas dans `Definitions`) : `enabled`, `storage.{flushSeconds,backupIntervalMinutes,backupsKept}`, `events.{history,catchUp}`, `travel.{defaultSpeed,minimumSeconds}`, `limits.{vesselsPerOwner,regionsPerOwner}` (0 = sans), `clock.maxRate`, `protection.enabled`. Actif = un enregistrement ou un fichier `data/*/eriniumspace/`.

- [ ] **Step 1: essais.** `DormantGameTests` (moteur seul) : `SpaceServer.get() == null`, pas de dossier `<monde>/eriniumspace`, `/space` indisponible (vert après la tâche 12, `required=false` jusque-là). Deux enregistrements du même identifiant → `IllegalStateException` nommant les deux mods. Appel d'un service hors fil serveur → `IllegalStateException`. `ClockPolicy` « 0 » : l'heure ne bouge pas après un arrêt. `/reload` publie `UniverseChangedEvent` avec ajouts et retraits, les astres posés par code restent.
- [ ] **Step 2–4:** échec, implémentation, vert. `everySettingIsDocumented` : chaque clé figure dans `docs/CONFIGURATION.md`.
- [ ] **Step 5: Commit** `feat: services, réglages serveur, moteur dormant`

Écarts à l'exécution (17/12) :
- La logique des astres changés en jeu vit dans le cœur (`core/simulation/LiveUniverse`, essayée sans Minecraft), le registre nommant les deux mods aussi (`core/registration/Registry`) ; `ApiImpl` les habille.
- `RegisterSpaceEvent` est publié à `FMLLoadCompleteEvent`, sur le bus de chaque mod, des deux côtés.
- Réglages ajoutés au plan : `storage.backend` et `clock.policy` (règles fournies `eriniumspace:elapsed` et `eriniumspace:paused`) ; ceux du prototype sont sous `[prototype]`. `events.catchUp` compte l'occurrence du moment et vaut au moins 1.
- `limits.*` existent mais ne sont pas encore appliqués (tâches 6 et 9). Véhicules, objets, régions, événements, passages, points de vue et propriété lèvent `UnsupportedOperationException`, marqués `@Temporary` avec leur tâche.
- `SpaceRefusedException.IN_USE` ajouté : retrait refusé tant qu'une station, un lieu ou une navette du prototype tient à l'astre, même en rattachement.
- Le moteur décide s'il dort au démarrage du serveur ; un `/reload` qui ajoute des fichiers à un moteur endormi ne le réveille pas avant le redémarrage.
- `DormantGameTests` reste facultatif et échoue : le jar du moteur porte encore ses astres (tâche 12).
- Le client du prototype ne reçoit que les astres du système par défaut ; la synchronisation filtrée est la tâche 11.

### Task 6: Véhicules, équipage, trajets

**Files:** `core/vessels/*`, `server/{VesselServiceImpl,Transits,Shuttles,Atmospheres}.java`. `Transits` (prototype) est le point de départ : préchargement des chunks d'arrivée par ticket, revérification jusqu'au départ, abandon ; il passe des joueurs aux entités et prend l'effet et ses données. La position reçue n'est jamais corrigée par le terrain.

Sortie : au-dessus de `exitY`, `AtmosphereExit` est publié. Par défaut un véhicule habité ou incarné repart (en orbite basse de l'astre, équipage transporté) ; une entité seule seulement si un mod le demande par l'événement **[mon choix]**. Entrée : arrivée à (`arrivalX`, `entryY`, `arrivalZ`) sauf position fournie.

- [ ] **Step 1: essais.**
```java
assertEquals(2, registry.ownedBy(owner).size());                  // plus d'une navette
registry.travel(a, moon); var mid = registry.abort(a);            // en route → Free à la position courante
assertInstanceOf(VesselState.Free.class, mid.state());
registry.drive(a, pose); assertEquals(pose, registry.poseOf(a, time));   // en mémoire, persisté au vidage
assertEquals(30, slowPlannerDuration(heavyVessel));               // le planificateur reçoit le véhicule
assertThrows(…, () -> service.travel(a, forbiddenByDestinationType));
assertEquals("gone:ship", reopened.get(c).orElseThrow().type().toString());
```
En jeu : une entrée place le joueur à `entryY` exactement, au-dessus d'un sol plus bas comme à l'intérieur d'un relief ; un véhicule au-dessus de `exitY` repart une seule fois et pas à son arrivée ; `AtmosphereExit` annulé → il reste. `VesselDepartEvent` annulé → le véhicule reste `Parked` ; `board` au-delà de `crewCapacity` → refusé ; `TransitService.request` emporte un joueur **et** un animal ; retrait d'un véhicule occupé → l'équipage reçoit `VesselLeaveEvent` d'abord.
- [ ] **Step 2–4:** échec, implémentation, vert. La navette reste dans `space-mod` mais passe par `VesselService`.
- [ ] **Step 5: Commit** `feat: véhicules multiples, équipage, poses, trajets ouverts`

Écarts à l'exécution (17/12) :

- Registre des véhicules dans `core/fleet` (paquet interne), pas `core/vessels` (paquet public, embarqué dans le jar
  d'API). `server/EngineTypes` fournit orbite, surface, rejoindre un véhicule ou un objet, et le trajet direct.
- La navette du prototype est un véhicule ordinaire (type `eriniumspace:shuttle`) ; ses véhicules d'avant ne sont
  pas convertis (version non publiée). `core/legacy/vessels` ne garde que ce que la carte et les pas de tir lisent.
- `TransitService` : l'effet demandé n'est pas transmis au client (le voile du prototype reste le seul), la
  synchronisation des véhicules aux clients est la tâche 11.
- La limite `limits.vesselsPerOwner` s'applique aussi à la cession, pas seulement à la création.

### Task 7: Propriété et permissions

**Files:** `server/OwnershipImpl.java`, `bridge/rank/RankBridge.java`.

Fournisseurs intégrés `eriniumspace:player` et `eriniumspace:team` (équipes vanilla). Avec Rank : `PermissionKeys.register` de `eriniumspace.vessel.max` et `eriniumspace.region.max` (entiers), `eriniumspace.command.*` ; lecture par `RankAPI.get(player, key)` ; la valeur par défaut est le réglage serveur. Sans Rank : réglages et niveau d'opérateur.

- [ ] **Step 1: essais.** Un membre d'une équipe propriétaire commande, un étranger non ; `transfer` change les droits ; un fournisseur qui lève → refus. Avec Rank chargé (profil GameTest supplémentaire) : `eriniumspace.vessel.max = 0` refuse la création.
- [ ] **Step 2–4:** échec, implémentation, vert, **avec et sans** Rank.
- [ ] **Step 5: Commit** `feat: propriété par groupes, permissions Rank facultatives`

Écarts à l'exécution (17/12) :
- Ajouts à la liste prévue : permission `eriniumspace.admin`, réglages `permissions.operator_level` et
  `permissions.default_owner`. Une limite de rang à -1 rend le réglage du serveur, 0 refuse tout.
- Une commande demande le plus haut de son niveau et de `operator_level`, ou la permission du rang. L'arbre des
  commandes est celui envoyé à la connexion : un rang changé en jeu s'y voit à la reconnexion.
- L'essai avec Rank (`-PrankOn`) passe par un rang par défaut temporaire : le serveur de GameTests n'a pas de cache de
  profils, `rank player …` y lève.

### Task 8: Objets libres

**Files:** `core/objects/{SpaceObjectImpl,ObjectRegistry}.java` (remplace `sectors/StaticObject`), `server/ObjectServiceImpl.java`.

- [ ] **Step 1: essais.** Créer, déplacer, requête par rayon (objets de deux systèmes : un seul rendu), expiration avec rappel, type inconnu conservé, `ObjectSpawnEvent` annulé → rien d'écrit. Un objet ancré à un véhicule le suit.
- [ ] **Step 2–4:** échec, implémentation (index par secteur, pas de parcours complet), vert.
- [ ] **Step 5: Commit** `feat(api): objets libres dans l'espace`

Écarts à l'exécution (17/12) :
- Dans `core/objects` (paquet interne) : `FreeObject` et `ObjectRegistry`. `core/sectors` et ses réglages
  `prototype.sectorSize` et `prototype.emptySectorGraceSeconds` disparaissent ; `objects.sectorSize` (1024 m) les
  remplace et ne change que la vitesse des recherches, il n'est pas figé par monde.
- Recherche : grille par secteur pour les objets posés à un point fixe d'un système, rangement par repère pour les
  autres. Ce n'est pas un index spatial complet des objets en orbite.
- Un objet dont le type est absent est gardé même au-delà de sa durée ; il expire, rappel compris, au retour de son mod.

### Task 9: Régions

**Files:** remplacer `core/stations`, `core/sites` par `core/regions/{RegionImpl,RegionRegistry,CellAllocator}.java` ; `server/{Stations,StationProtection,StationBlocks,Exploration,SpaceDimension}.java`.

Un espace : `data/<ns>/eriniumspace/spaces/<nom>.json` `{"format":1,"dimension":"…","cell_spacing":4096,"cell_size":512,"floor_y":96}`, figé dans le monde au premier usage ; une région occupe n × m cellules contiguës, **ou** des boîtes choisies dans n'importe quelle dimension. Les cellules libérées sont réutilisées après effacement. Le rappel aux bornes n'existe que si `confines` rend vrai.

- [ ] **Step 1: essais.** Deux régions de tailles différentes sans chevauchement ; boîte en Overworld protégée ; chevauchement refusé ; `mayModify` qui lève → pose refusée ; `RegionCreateEvent` annulé → aucune cellule prise ; joueur arrivé par `/tp` hors région dans un espace : laissé si `confines` est faux.
- [ ] **Step 2–4:** échec, implémentation, vert.
- [ ] **Step 5: Commit** `feat: stations et lieux deviennent des régions ouvertes`

Écarts à l'exécution (17/12) :
- `core/regions` (paquet interne) : `Cells`, `CellSpace`, `CellAllocator`, `RegionImpl`, `RegionRegistry`.
  `StationRegistry` et `SiteRegistry` disparaissent ; stations et lieux sont des régions de types
  `eriniumspace:station` et `eriniumspace:site` (`server/PrototypeRegions`), qui partiront avec le contenu. Les
  stations et lieux d'un monde d'essai antérieur ne sont pas convertis.
- `RegionProtection` remplace `StationProtection` et vaut dans toutes les dimensions. Dans `eriniumspace:space`, hors
  de toute région, seuls les opérateurs agissent ; les blocs de passage du prototype (pas de tir, console, sas, portes)
  restent utilisables. Qui peut utiliser un bloc sans pouvoir y bâtir ne s'y sert pas d'un objet.
- La propagation du feu et l'écoulement des liquides n'ont pas d'événement chez Forge : deux mixins ciblés
  (`mixin/FlowingFluidMixin`, `mixin/FireBlockMixin`) les couvrent depuis la tâche 11, jugés comme un piston (ce qui
  part de la région y agit, ce qui vient d'à côté non). Un liquide ou un feu de mod qui réécrit la propagation vanilla,
  la foudre et ce qui écrit directement dans le monde (`/fill`) passent ; une explosion n'a pas d'origine et est
  refusée par défaut.
- `touched` n'est appelé que pour les changements faits par un joueur.
- Un espace dans une dimension `minecraft:` est refusé : les parcelles rendues sont vidées.
- L'effacement prend 2 ms par tic, les plus petites régions d'abord, attend qu'il n'y ait personne et laisse ce qu'une
  autre région couvre. Une parcelle pas encore vidée n'est donnée à personne. Une région de plusieurs cases couvre les
  intervalles : son effacement se compte en minutes, pas en secondes.
- Le rappel (`confines`) ramène à la dernière place connue dans la région, vérifié tous les 5 tics, opérateurs exemptés.
- `limits.regionsPerOwner` compte aussi les stations du prototype.
- `visibleTo`, `clientData` et `mirrored` sont lus depuis la tâche 11.

### Task 10: Événements et zones sans type intégré

**Files:** `core/events/{EventManager,SpaceEventImpl}.java`, `zones`, `server/Exploration.java` ; `BuiltinEvents` part dans `space-mod` en attendant la tâche 12.

- [ ] **Step 1: essais.** Période rallongée → le type continue (curseur recalé) ; `end` avant terme ; données conservées au redémarrage ; `SpaceEventStartEvent` annulé ; fichier `events/<nom>.json` `{"format":1,"type":"a:b","enabled":false}` l'emporte sur le code.
- [ ] **Step 2–4:** échec, implémentation, vert.
- [ ] **Step 5: Commit** `feat(api): événements ouverts`

Écarts à l'exécution (17/12) :

- Pas de `ZoneService` : il est au lot 4 (conception 6, API), et le moteur ne fournit aucun type de zone. La zone de
  rayonnement du prototype partira avec le contenu (tâche 12).
- `EventManager` est remplacé par `EventRegistry` ; les types d'événements du prototype (`server/PrototypeEvents`) sont
  déclarés par la même voie que ceux d'un mod, en attendant la tâche 12. Le moteur n'annonce et ne dessine que les siens.
- `enabled: false` d'un data pack arrête les occurrences spontanées ; une demande d'un mod ou d'une commande reste servie.
- Une occurrence entièrement passée serveur éteint va à l'historique sans événement de début ni de fin.
- Les événements sauvegardés par le prototype (format 1) sont illisibles : signalés et laissés en place, non convertis.

### Task 11: Synchronisation filtrée et côté client

**Files:** `network/SpaceNetwork.java`, `client/{ClientUniverse,ClientEvents,WorldPassage}.java`, `server/Visibility.java`.

Par joueur, toutes les 20 ticks : ajouts, changements et retraits de ce que `visibleTo` permet, avec `clientData` ; paquets découpés sous 1 Mio ; univers envoyé entier à la connexion puis par différences. Le client interpole les poses. Toute demande revérifie visibilité, `mayCommand` et `allowed`. Sans voile enregistré, aucun écran n'est touché.

- [ ] **Step 1: essais.** En jeu, avec le faux joueur de `TestPlayers` (paquets relevés sur son canal) : un véhicule invisible n'apparaît dans aucun paquet ; devenu invisible → un retrait ; `requestTravel` sur lui → ignoré ; 5 000 objets visibles → plusieurs paquets, chacun sous la limite ; un astre ajouté → une différence, pas l'univers entier.
- [ ] **Step 2–4:** échec, implémentation, vert.
- [ ] **Step 5: Commit** `feat: synchronisation filtrée par joueur`

Écarts à l'exécution (17/12) :
- La logique des différences et la forme envoyée sont dans le cœur (`core/view/{ViewSync,ViewData,ViewCodec}`) ;
  `server/Visibility` pose les questions aux mods, `client/ClientView` est le `ClientSpace`.
- Paquets de 256 Kio au plus. L'intervalle (`clients.syncIntervalTicks`) et le nombre de demandes par seconde
  (`clients.requestsPerSecond`) sont des réglages.
- Une demande sur un véhicule invisible reçoit le refus `not_allowed`, comme pour un véhicule inexistant, plutôt
  qu'aucune réponse.
- `ViewpointService` est fait ici (il attendait cette tâche) ; dans les parcelles du prototype sans région ancrée, le
  point de vue vient encore du prototype (`@Temporary`).
- `mirrored` : `RegionView.miniature()` ajouté à l'API (le client n'avait aucun moyen de la recevoir). La miniature suit
  les sauvegardes de chunks du jeu.
- `DestinationType.anchor` est appelé aussi sur le client (contrat de l'API) ; les lieux `orbit` et `surface` du moteur
  y sont calculés sur les astres que le client connaît.
- Le voile n'est montré que si le passage le demande (`effect`) ; l'entrée et la sortie d'atmosphère demandent
  `eriniumspace:atmosphere`. Canal réseau passé en version 2.
- Le ciel et la carte du prototype gardent leurs propres paquets jusqu'à la tâche 12 ; les astres cachés sont retirés de
  ses définitions, mais ne sont renvoyées qu'à la connexion et au rechargement.
- Aucun essai avec un vrai client : réception, voile et point de vue ne sont vérifiés que sur le serveur, avec le code
  du client appelé sur les paquets relevés.

### Task 12: Le contenu et les visuels partent dans l'exemple

**Files:**
- Move to `space-example`: `content/*`, cabine et règles de `server/{Shuttles,Arrival,LandingSite}`, stations (noyau, quai, pont), astéroïdes et épaves, types d'événements, zone de Cinder, `client/{SpaceSky,SpaceEffects,MapScreen,AtmosphereVeil}` (`WorldPassage` et `PassageVeil` restent au moteur et à l'API), `core/view/BodyMesh`, tous les `assets/` et `data/`, essais de jeu correspondants, sources `film`, `tools/film*.cmd`, `tools/textures.py`
- Identifiants `eriniumspace_example:…`

- [ ] **Step 1:** Porter les essais (mêmes noms et assertions). Exécuter : échec attendu.
- [ ] **Step 2:** Déplacer et réécrire sur l'API seule ; ajouter les recettes et textures manquantes des blocs ; `film` perd sa dépendance à `space-mod`.
- [ ] **Step 3:** `checkPublicApiOnly` vert ; les deux GameTest verts ; `DormantGameTests` devient obligatoire ; sur le mini PC, `jar tf space-mod/build/libs/*.jar` : ni `assets/`, ni `data/`.
- [ ] **Step 4: Commit** `refactor: tout le contenu et les visuels dans le mod d'exemple`

### Task 13: Cycle de vie, matière du wiki, preuve

**Files:** `server/SpaceServer.java` (joueur orphelin), `docs/{CONFIGURATION.md,api/README.md,MODDING.md}`.

- [ ] **Step 1:** Le **moteur** renvoie au spawn de l'Overworld un joueur dont la dimension enregistrée n'existe plus (vérifier d'abord si Minecraft le fait déjà ; l'essai reste dans les deux cas).
- [ ] **Step 2:** Serveur dédié : lancer avec l'exemple, retirer, relancer, remettre ; vérifier véhicules, régions, objets, événements. Consigner dans `tasks/todo.md`. Données d'un moteur plus récent : refus net conservé (essai existant).
- [ ] **Step 3:** `docs/api/README.md` (une ligne par paquet, la classe de l'exemple qui l'emploie, fil et erreurs) et `MODDING.md` : matière du wiki, écrit au lot 10.
- [ ] **Step 4:** Build complet, deux GameTest, films de l'exemple relus image par image, copiés dans `C:\Users\killi\Videos\Erinium Space\`, images supprimées.
- [ ] **Step 5: Commit** `docs: socle 0.2`
