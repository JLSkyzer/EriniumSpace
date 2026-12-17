# Erinium Space moteur — plan du lot 1 (moteur, API, mod d'exemple)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, **one task at a time** (they share files). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `eriniumspace` devient un moteur sans aucun contenu ni aucune interface, ouvert par une API ; tout le contenu et tous les visuels actuels vivent dans un mod d'exemple qui n'utilise que cette API.

**Architecture:** `space-core` (Java seul), `space-api` (interfaces, événements Forge, points d'enregistrement), `space-mod` (moteur : données et logique ; le jar embarque les trois), `space-example` (second mod : contenu, visuels, films ; compilé sans voir `space-mod`). Le moteur reste dormant tant qu'aucun mod ni data pack ne déclare quelque chose.

**Tech Stack:** Java 17, Forge 1.20.1-47.4.23, ForgeGradle 6, Gradle 8.8, JUnit 5.10.2.

**Spec:** `docs/superpowers/specs/2026-12-17-planetes-pilotage-api-design.md` (moteur sans contenu ni interface).

**Limites à lever :** l'inventaire exhaustif est dans `docs/AUDIT-API-LIMITES.md` (rédigé à part). Ce plan ne nomme que ce que son découpage traite ; **avant d'exécuter une tâche, y reporter les lignes de l'audit qui la concernent**.

## Global Constraints

- Aucun contenu dans le moteur (ni bloc, ni objet, ni astre, ni recette, ni texture, ni événement, ni champ, ni zone, ni cabine) et **aucune interface** (ni carte, ni affichage, ni ciel ou planète dessinés, ni effet de transition) : données, logique et accroches seulement. Installé seul, il ne change rien. L'API ne limite pas ce qu'on peut construire : toute règle a un réglage ou un remplacement ; aucun plafond en dur.
- **Javadoc sur tout type et membre public** de `space-api` et des paquets du cœur exposés, `package-info.java` compris : `javadoc` avec `-Xdoclint:all -Werror` fait partie de `check`. Un wiki complet sera écrit à partir d'elle, une fois l'API codée.
- Identifiants : moteur `eriniumspace` ; mod d'exemple `eriniumspace_example`, paquet `fr.eriniumgroup.space.example`.
- `space-core` n'importe ni Minecraft ni Forge. `space-api` ne voit jamais `space-mod`. `space-example` ne voit que `space-api` et les types valeur du cœur : `core.Id`, `core.bodies`, `core.coordinates`, `core.orbits`, `core.motion`, `core.zones`, `core.vessels`, `core.regions`, `core.events`.
- Le serveur fait autorité ; toute demande d'un client est revérifiée. Pas de mixin ; transformateur d'accès autorisé.
- Une erreur dans le code d'un mod client de l'API est journalisée et n'arrête pas le serveur ; une protection qui échoue **refuse**.
- Une donnée sauvegardée dont le type n'est plus enregistré est conservée telle quelle, jamais effacée.
- Version 0.1 non publiée : **aucune migration** des mondes d'essai (formats d'enregistrement incrémentés).
- Build et essais : seulement sur le mini PC par le lanceur (`CLAUDE.md`). Build : `-Build … -Commande ".\gradlew.bat build"`. Essais en jeu : `.\gradlew.bat :space-mod:runGameTestServer` (moteur seul) et `.\gradlew.bat :space-example:runGameTestServer` (avec l'exemple) ; lire `All N required tests passed`. Commit et push depuis `M:`.

## Review Focus

1. Mod d'exemple retiré puis remis sur le même monde : navettes, stations et lieux réapparaissent intacts ; entre-temps rien ne plante et un joueur resté dans sa dimension revient à l'Overworld (tâche 4).
2. Deux mods enregistrent le même identifiant : refus au chargement avec les deux noms de mods, jamais un écrasement silencieux (tâche 2).
3. Une fonction d'un mod lève une exception (planificateur, protection, type d'événement, voile de passage) : serveur debout, protection fermée, passage sans voile (tâches 2, 6, 9).
4. Dimension créée en cours de partie, serveur redémarré avec un joueur dedans : il y réapparaît (tâche 8).
5. Client sans le type de mouvement d'un objet reçu (versions différentes) : l'objet n'est pas dessiné, pas de déconnexion (tâche 7).

## Ce que le découpage lève

Contenu et visuels sortis du moteur (tâches 4 à 7 et 9) ; véhicules en nombre libre, typés, sans cabine imposée, destinations et trajectoires ouvertes (3) ; événements et zones sans types intégrés (5) ; stations et lieux fondus en « régions » typées, grilles de parcelles déclarées (6) ; plusieurs systèmes et lois de mouvement enregistrables (7) ; dimensions créées en jeu (8). Le propriétaire d'un véhicule ou d'une région est un `UUID` quelconque (joueur, faction…) : c'est le type qui dit qui commande.

Restent après ce lot : un type de dimension, un biome ou des réglages de bruit nouveaux doivent exister au chargement du serveur (registres envoyés au client) ; une dimension créée en jeu n'entre dans la complétion des commandes qu'après reconnexion ; installé seul, le moteur laisse à Forge son fichier `serverconfig` et son canal réseau. La taille des planètes, la carte du globe (lot 2) et l'entrée de pilotage (lot 3) ne sont pas dans ce plan.

---

### Task 1: Modules `space-api` et `space-example`, moteur dormant

**Files:**
- Create: `space-api/build.gradle`, `space-api/src/main/java/fr/eriniumgroup/space/api/SpaceApi.java`
- Create: `space-example/build.gradle`, `space-example/src/main/resources/META-INF/mods.toml`, `.../example/EriniumSpaceExample.java`
- Modify: `settings.gradle`, `build.gradle` (ForgeGradle déclaré `apply false` à la racine), `space-mod/build.gradle`
- Delete: `space-mod/src/main/java/fr/eriniumgroup/space/api/SpaceEventTypes.java` (remplacé en tâche 5 ; jusque-là, déplacé dans `space-api`)

**Interfaces:**
- Produces: `SpaceApi.VERSION = 1` ; tâche `javadoc` de `space-api` stricte (`options.addBooleanOption('Xdoclint:all', true)`, `options.addBooleanOption('Werror', true)`), rattachée à `check` ; `static Optional<SpaceService> SpaceApi.get(MinecraftServer server)` ; `SpaceService` vide pour l'instant ; tâche Gradle `:space-example:checkPublicApiOnly`, rattachée à `check`.

- [ ] **Step 1:** `space-api` : projet ForgeGradle, `compileOnly project(':space-core')`, `maven-publish` d'un jar non réobfusqué embarquant le cœur (artefact `eriniumspace-api`). `space-mod` : `compileOnly project(':space-api')`, `from api.sourceSets.main.output` dans `jar`, `source project(':space-api').sourceSets.main` dans chaque `mods { eriniumspace }`, `prepareRun*` dépend de `:space-api:classes` (même piège que pour le cœur).
- [ ] **Step 2:** `space-example` : `compileOnly` de `:space-api` et `:space-core` seulement ; ses runs chargent les deux mods ; `forge.enabledGameTestNamespaces = eriniumspace_example`. Copier `gametest/…/structures/empty.nbt` sous `data/eriniumspace_example/structures/`. Déplacer les sources `film` vers `space-example` (les films montrent l'exemple) ; jusqu'à la tâche 9, ce seul jeu de sources compile aussi contre `space-mod` et reste hors de `checkPublicApiOnly`.
- [ ] **Step 3:** `checkPublicApiOnly` : échoue si un fichier de `space-example/src` importe `fr.eriniumgroup.space.` hors des paquets listés dans les contraintes. Vérifier qu'il échoue avec un import de `fr.eriniumgroup.space.server.Definitions` ajouté pour l'essai, puis le retirer.
- [ ] **Step 4:** Build, puis les deux serveurs GameTest. Attendu : build réussi ; moteur : `All N required tests passed` avec les essais existants ; exemple : un essai `exampleIsLoaded` (`helper.assertTrue(ModList.get().isLoaded("eriniumspace_example"), …)`).
- [ ] **Step 5: Commit** `build: modules space-api et space-example`

### Task 2: Enregistrement, façade, événements Forge, stockage des mods, activation

**Files:**
- Create: `space-api/.../api/{SpaceService,RegisterSpaceEvent,SpaceStorage,ClockPolicy,SpaceEngine}.java`, `.../api/event/*.java`
- Create: `space-mod/.../server/{ApiImpl,Registrations}.java`
- Modify: `EriniumSpace.java`, `SpaceServer.java`, `SpaceCommands.java`, `space-core/.../simulation/SpaceSimulation.java`
- Test: `space-example/.../example/gametest/ApiGameTests.java`, `space-mod/.../gametest/DormantGameTests.java`

**Interfaces (Produces):**
```java
public final class RegisterSpaceEvent extends Event implements IModBusEvent { String modId(); }   // les méthodes d'enregistrement arrivent avec les tâches 3 à 7
public interface SpaceService { double time(); double timeRate(); void setTimeRate(double rate); SpaceStorage storage(Id table); }
public interface SpaceStorage { Optional<CompoundTag> get(String key); void put(String key, CompoundTag value); void remove(String key); Set<String> keys(); }
@FunctionalInterface public interface ClockPolicy { double catchUp(double savedTime, double rate, double realSecondsStopped); }
```
Posté par `ModLoader.get().postEvent(...)` depuis `FMLCommonSetupEvent.enqueueWork`. Actif = au moins un enregistrement **ou** un fichier sous `data/*/eriniumspace/`. Inactif : ni `SpaceServer`, ni dossier `<monde>/eriniumspace`, et `/space` porte `.requires(s -> SpaceServer.get() != null)`. Le moteur ne garde que les commandes d'administration (réglages, horloge, contrôle, sauvegarde, mesures) ; celles qui créent du contenu (station, observation) partent dans l'exemple avec leur tâche.

- [ ] **Step 1: essais qui échouent.**
```java
// ApiGameTests
var service = SpaceApi.get(helper.getLevel().getServer()).orElseThrow();
var table = service.storage(Id.parse("eriniumspace_example:scores"));
CompoundTag tag = new CompoundTag(); tag.putInt("n", 7); table.put("a", tag);
helper.assertTrue(table.get("a").orElseThrow().getInt("n") == 7, "stored value lost");
// DormantGameTests (moteur seul ; vert seulement après la tâche 7, marqué required=false jusque-là)
helper.assertTrue(SpaceServer.get() == null, "engine must stay idle alone");
helper.assertFalse(Files.exists(server.getWorldPath(new LevelResource("eriniumspace"))), "no data folder");
helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild("space").canUse(source) == false, "no command");
```
- [ ] **Step 2:** Lancer : échec de compilation attendu.
- [ ] **Step 3:** Implémenter. `SpaceStorage` écrit par `RecordStore`/`Transaction` (table préfixée `addon_`). Doublon d'identifiant à l'enregistrement : `IllegalStateException` nommant les deux mods. `SpaceSimulation.Settings` reçoit la `ClockPolicy`.
- [ ] **Step 4:** JUnit (`UniverseClockTest`) : politique « 0 » → l'heure ne bouge pas après un arrêt. GameTests verts.
- [ ] **Step 5: Commit** `feat(api): enregistrement, stockage des mods, moteur dormant`

### Task 3: Véhicules et destinations ouverts

**Files:**
- Modify: `space-core/.../vessels/{Vessel,Destination,VesselRegistry,Navigation}.java`, `space-mod/.../network/SpaceNetwork.java`, `server/Shuttles.java`
- Create: `space-api/.../api/vessel/{VesselType,DestinationType,TrajectoryPlanner,VesselService}.java`, événements `VesselDepartEvent`, `VesselArriveEvent`
- Test: `space-core/.../vessels/VesselsTest.java`, `ApiGameTests`

**Interfaces (Produces):**
```java
public record Destination(Id type, String key) { static Destination orbit(Id body); }          // type intégré eriniumspace:orbit
public record Vessel(UUID id, Id type, UUID owner /* nullable */, String name, Status status, byte[] data) {}
public sealed interface Status { record Parked(Destination at) … record Travelling(Destination from, Destination to, double departure, double arrival, SpacePos start, SpacePos end) … record Free(Anchor anchor) … }
public interface VesselType { Id id(); TrajectoryPlanner planner(); default boolean mayCommand(ServerPlayer p, Vessel v) { return p.getUUID().equals(v.owner()); } default void arrived(ServerLevel any, Vessel vessel) {} }
public interface TrajectoryPlanner { double duration(SpacePos from, SpacePos to); default SpacePos position(Status.Travelling leg, double time) { /* interpolation actuelle, adoucie */ } }
public interface DestinationType { Id id(); Optional<Anchor> anchor(String key); Component name(String key); default List<Destination> list(@Nullable UUID viewer, SpacePos from) { return List.of(); } }
public interface VesselService { Vessel create(Id type, UUID owner, String name, Destination at); Optional<Vessel> get(UUID id); List<Vessel> ownedBy(UUID owner); List<Vessel> all(); Vessel travel(UUID id, Destination to); Vessel park(UUID id, Destination at); Vessel free(UUID id, Anchor anchor); Vessel setData(UUID id, CompoundTag data); void remove(UUID id); }
```
`RegisterSpaceEvent.vesselType(VesselType)`, `.destinationType(DestinationType)`. `VesselDepartEvent` est `@Cancelable` et porte `getDuration()/setDuration(double)`.

- [ ] **Step 1: essais.**
```java
Vessel a = registry.create(TYPE, player, "a", Destination.orbit(HOME));
Vessel b = registry.create(TYPE, player, "b", Destination.orbit(HOME));
assertEquals(2, registry.ownedBy(player).size());                       // plus de limite à une
assertNull(registry.create(TYPE, null, "drone", Destination.orbit(HOME)).owner());
registry.free(a.id(), anchor);  assertInstanceOf(Status.Free.class, reopen().get(a.id()).orElseThrow().status());
// type inconnu : conservé
assertEquals(Id.parse("gone:ship"), reopen().get(c.id()).orElseThrow().type());
```
En jeu : un `VesselDepartEvent` annulé laisse le véhicule `Parked`.
- [ ] **Step 2:** `.\gradlew.bat :space-core:test` : échec attendu.
- [ ] **Step 3:** Implémenter ; enregistrement version 2 ; une exception du planificateur annule le départ. Le planificateur par défaut prend `travel.defaultSpeed` et `travel.minimumSeconds` ; `limits.vesselsPerOwner` (0 = sans limite, valeur par défaut). La navette actuelle devient un `VesselType` encore dans `space-mod`.
- [ ] **Step 4:** JUnit et les deux GameTest verts.
- [ ] **Step 5: Commit** `feat(api): véhicules et destinations ouverts`

### Task 4: La navette part dans l'exemple

**Files:**
- Move to `space-example`: `content/{LaunchPadBlock,AirlockBlock,NavConsoleBlock,SpaceContent}.java`, la cabine et les règles de `server/{Shuttles,Arrival,LandingSite}.java`, leurs ressources (textures, modèles, `lang`, recettes, `loot_tables/blocks`, tag `mineable`), `gametest/ShuttleGameTests.java`, `TestPlayers.java`, scénarios film `voyage`
- Create: `space-api/.../api/{TransitService,ViewpointService}.java` ; `space-example/.../example/shuttle/*`

**Interfaces:**
- Consumes: `VesselService`, `SpaceStorage`.
- Produces:
```java
public interface TransitService { void move(List<ServerPlayer> passengers, ServerLevel to, BlockPos at, Predicate<ServerPlayer> stillValid, Consumer<List<ServerPlayer>> move, @Nullable Id effect); boolean pending(UUID player); }
public interface ViewpointService { void set(ServerPlayer player, Anchor anchor); void follow(ServerPlayer player, UUID vessel); Optional<SpacePos> positionOf(ServerPlayer player); }
```
Le moteur ne connaît plus `Definitions.OVERWORLD` : retour chez soi, pas de tir de retour, pont d'observation et droit de piloter sont dans l'exemple (`SpaceStorage`, table `eriniumspace_example:return_pads`).

- [ ] **Step 1:** Porter les essais de `ShuttleGameTests` dans l'exemple (mêmes noms, mêmes assertions, identifiants `eriniumspace_example:…`) et ajouter :
```java
// deux navettes d'un même joueur, chacune à son pas de tir
helper.assertTrue(service.vessels().ownedBy(player.getUUID()).size() == 2, "second shuttle refused");
```
- [ ] **Step 2:** `:space-example:runGameTestServer` : échec attendu.
- [ ] **Step 3:** Déplacer et réécrire sur l'API, en ajoutant les recettes et textures qui manquent aux blocs (spec §2) ; `checkPublicApiOnly` vert. À `PlayerLoggedInEvent`, un joueur dans une dimension dont le mod n'est plus là va au spawn de l'Overworld.
- [ ] **Step 4:** Deux GameTest verts. Essai manuel du Review Focus 1 sur un monde de serveur dédié : lancer avec l'exemple, retirer, relancer, remettre ; consigner le résultat dans `tasks/todo.md`.
- [ ] **Step 5: Commit** `refactor: la navette devient du contenu d'exemple`

### Task 5: Événements et zones

**Files:**
- Modify: `space-core/.../events/{EventManager,EventType}.java`, `zones/Zone.java`, `world_generation/DefinitionLoader.java`, `server/Exploration.java`
- Delete: `core/events/BuiltinEvents.java` (→ `space-example`), `data/…/zones/` (→ exemple), `api/SpaceEventTypes.java`
- Create: `space-api/.../api/{EventService,SpaceEventHandler,ZoneShape,ZoneType}.java`, `SpaceEventStartEvent`, `SpaceEventEndEvent`

**Interfaces (Produces):**
```java
// EventType : interval() == 0 → jamais tiré tout seul ; ajout de  default byte[] payload(Random random)
public record SpaceEvent(UUID id, Id type, double start, double end, Anchor anchor, byte[] payload) {}
boolean EventManager.end(UUID id, double now);
public interface EventService { SpaceEvent start(Id type); SpaceEvent schedule(SpaceEvent event); boolean end(UUID id); List<SpaceEvent> active(); List<SpaceEvent> history(); }
public record Zone(Id id, String name, Id around, Id shape, String params, Id type) {}
public interface ZoneShape { Id id(); boolean contains(Vec3d fromCentre, String params); }        // intégrés : sphere, box
public interface ZoneType { Id id(); default void entered(ServerPlayer p, Zone z) {} default void left(ServerPlayer p, Zone z) {} }
```
Réglages par fichier `data/<ns>/eriniumspace/events/<nom>.json` : `{"format":1,"type":"ns:nom","enabled":true,"interval":3600,"duration":1800}` ; prioritaires sur le code.

- [ ] **Step 1: essais** (`EventManagerTest`, `DefinitionLoaderTest`) :
```java
manager.advance(universe, List.of(type(100)), 1000);                    // curseur au rang 10
var changes = manager.advance(universe, List.of(type(500)), 1600);      // période rallongée : rang 3 < 10
assertFalse(changes.isEmpty(), "a longer interval must not silence the type");
assertTrue(manager.end(id, 1700));  assertEquals(SpaceEvent.State.ENDED, manager.get(id).orElseThrow().stateAt(1700));
assertEquals(List.of(), loader.loadEvents(Map.of(ID, "{\"format\":1,\"type\":\"a:b\",\"interval\":-1}")).items());
```
- [ ] **Step 2:** `:space-core:test` : échec (aujourd'hui le curseur reste à 10 et rien n'arrive).
- [ ] **Step 3:** Implémenter : si `due < last`, curseur = `due - 1` ; `HISTORY` et `CATCH_UP` deviennent des paramètres du constructeur (`events.history`, `events.catch_up`). Comète, tempête, épave, leurs textes et la zone de Cinder passent dans l'exemple.
- [ ] **Step 4:** Tout vert.
- [ ] **Step 5: Commit** `feat(api): événements et zones ouverts`

### Task 6: Régions (stations, lieux) et espaces

**Files:**
- Replace: `core/stations/{Station,StationRegistry,Parcels}.java`, `core/sites/{Site,SiteRegistry,SiteKeys}.java` → `core/regions/{Region,RegionRegistry,ParcelLayout}.java`
- Modify: `StationMirror`, `ParcelAllocator`, `server/{Stations,StationBlocks,StationProtection,Exploration,StationCommands}.java`
- Create: `space-api/.../api/region/{RegionType,RegionService}.java`, `RegionCreateEvent`, `RegionRemoveEvent`, `RegionProtectionEvent`
- Move to `space-example`: noyau de station, quai, pont, astéroïdes (accostage, `LISTED`, `DRAWN`, `SIGHT`), épave et son butin, `loot_tables/chests`, essais Station et Exploration

**Interfaces (Produces):**
```java
public record ParcelLayout(int spacing, int size, int floorY) { int centerX(int i); int centerZ(int i); int indexAt(int x, int z); }
public record Region(UUID id, Id type, Id space, int parcel, UUID owner, Set<UUID> members, boolean open, String name, Anchor anchor, double expiresAt, byte[] data) {}
public interface RegionType { Id id(); default boolean mayModify(Player p, Region r, BlockPos pos); /* défaut : propriétaire ou membre */
    default boolean mayInteract(Player p, Region r, BlockPos pos); default boolean mirrored() { return false; } default void touched(Region r, BlockPos pos) {} }
public interface RegionService { Region create(Id type, Id space, UUID owner, String name, Anchor anchor, double lifetime); Optional<Region> get(UUID id); Optional<Region> at(ServerLevel level, BlockPos pos); List<Region> all(); Region update(Region region); void remove(UUID id); BlockPos center(Region region); }
```
Un espace : `data/<ns>/eriniumspace/spaces/<nom>.json` `{"format":1,"dimension":"…","parcel_spacing":4096,"parcel_size":512,"floor_y":96}`. La grille est **écrite dans le monde au premier usage** ; un fichier qui la change ensuite est ignoré avec un message. Hauteur : celle de la dimension. Noms et rôles : au type. Limite : `limits.regionsPerOwner` (0 = sans limite), que `RegionType` peut remplacer (`default int limit(UUID owner)`).

- [ ] **Step 1: essais** (`core/regions/RegionsTest`) :
```java
var small = new ParcelLayout(1024, 256, 64);
for (int i = 0; i < 200; i++) assertEquals(i, small.indexAt(small.centerX(i), small.centerZ(i)));
assertThrows(IllegalArgumentException.class, () -> new ParcelLayout(256, 512, 64));   // parcelle plus grande que le pas
assertEquals(first, registry.layout(SPACE, small));                                    // la grille du monde gagne
```
En jeu : `RegionType.mayModify` qui lève une exception → la pose est refusée ; `RegionCreateEvent` annulé → aucune parcelle réservée.
- [ ] **Step 2:** Échec attendu.
- [ ] **Step 3:** Implémenter ; porter les essais Station et Exploration dans l'exemple.
- [ ] **Step 4:** Tout vert.
- [ ] **Step 5: Commit** `feat(api): régions typées et espaces déclarés`

### Task 7: Univers ouvert et contenu astronomique hors du moteur

**Files:**
- Modify: `core/bodies/{Body,Universe,Anchor,BodyType}.java`, `core/view/SkyView.java`, `DefinitionLoader`, `Definitions`, `SpaceNetwork`, `ClientUniverse`, `SpaceDimension` (supprimé : `buildDeck` dans l'exemple), `SpaceEffects`
- Create: `core/motion/{Motion,MotionType,Motions}.java`, `space-api/.../api/body/BodyBuilder.java`
- Move to `space-example`: `data/eriniumspace/{eriniumspace,dimension,dimension_type,worldgen}/**`, sous `eriniumspace_example`

**Interfaces (Produces):**
```java
public record Motion(Id type, String params) { static Motion kepler(OrbitElements o); static Motion fixed(Vec3d offset); }
public interface MotionType { Id id(); DoubleFunction<Vec3d> read(String params); }
public record Anchor(Id body, Motion motion) { SpacePos position(Universe u, double time); }
public record Body(Id id, String name, Id type, Id parent, Motion motion, SpacePos origin /* racines */, double radius, double surfaceGravity, double sphereOfInfluence, double rotationPeriod, Atmosphere atmosphere, Surface surface, int color, int secondaryColor, String extra) {}
public final class BodyBuilder { static BodyBuilder body(Id id); /* un setter par champ */ String toJson(); }
```
`RegisterSpaceEvent.motionType(MotionType)`, `.body(BodyBuilder)` ; `SpaceService.universe()`, `putBody(BodyBuilder)`, `removeBody(Id)`. Un astre posé en code passe par le **même JSON** que les data packs (chargement et envoi au client inchangés) ; un fichier de même identifiant l'emporte. Les accesseurs sont stables, **les constructeurs des records ne le sont pas** : construire par les builders.

- [ ] **Step 1: essais :**
```java
var built = Universe.of(List.of(star("a:sun", origin(0)), star("b:sun", origin(1_000_000_000L))), motions);
assertEquals(2, built.universe().roots().size());  assertEquals(List.of(), built.problems());
assertTrue(SkyView.of(built.universe(), observerNearA, 0).stream().noneMatch(s -> s.body().id().namespace().equals("b")));
motions.register(spiral); assertEquals(spiral.read("{}").apply(10), motions.at(new Motion(spiral.id(), "{}"), 10));
assertEquals(bodyFromJson, bodyFrom(BodyBuilder.body(ID)./* mêmes valeurs */.toJson()));
assertTrue(motions.at(new Motion(Id.parse("gone:x"), "{}"), 0) == null);   // inconnu : non dessiné, pas d'erreur
```
- [ ] **Step 2:** Échec attendu (`one body may have no parent`).
- [ ] **Step 3:** Implémenter ; déplacer les données ; retirer `required=false` de `DormantGameTests`.
- [ ] **Step 4:** Moteur seul : `All N required tests passed`, dormant compris. Vérifier sur le mini PC que le jar du moteur ne contient aucun `data/` : `jar tf space-mod/build/libs/*.jar` (les `assets/` disparaissent à la tâche 9).
- [ ] **Step 5: Commit** `feat: univers ouvert, le moteur ne livre plus aucun contenu`

### Task 8: Dimensions créées en cours de partie

Vérifié sur le jar 1.20.1-47.4.23 (lecture du bytecode, pas exécuté) : `MinecraftServer.forgeGetWorldMap()` et `markWorldsDirty()` sont publics ; `createLevels` fabrique chaque dimension secondaire avec `new ServerLevel(...)` + `DerivedLevelData`, l'ajoute à la table, pose l'écouteur de bordure et publie `LevelEvent.Load`. Le client n'a besoin que du **type** de dimension (`handleRespawn`). `executor`, `storageSource`, `progressListenerFactory` sont inaccessibles : transformateur d'accès.

**Files:**
- Create: `space-mod/src/main/resources/META-INF/accesstransformer.cfg`, `space-mod/.../server/RuntimeDimensions.java`, `space-api/.../api/DimensionService.java`
- Modify: `space-mod/build.gradle` (`accessTransformer`), `SpaceServer.java`
- Test: `space-example/.../gametest/DimensionGameTests.java`

**Interfaces (Produces):**
```java
public interface DimensionService { ServerLevel create(ResourceKey<Level> key, LevelStem stem); boolean remove(ResourceKey<Level> key, boolean deleteFiles); Set<ResourceKey<Level>> created(); }
```
La liste est gardée par le moteur (NBT : `LevelStem.CODEC` avec `RegistryOps`) et recréée à `ServerStartingEvent`, avant tout joueur. On ne touche pas au registre `LEVEL_STEM` (pas de dégel).

- [ ] **Step 1: essai :**
```java
var key = dimensionKey("eriniumspace_example:runtime_test");
ServerLevel made = service.dimensions().create(key, stemLikeMoon(server));
helper.assertTrue(server.getLevel(key) == made, "not registered");
player.teleportTo(made, 0.5, 120, 0.5, 0, 0);
helper.assertTrue(player.level() == made, "teleport failed");
helper.assertFalse(service.dimensions().remove(key, true), "a dimension with players must not be removed");
```
- [ ] **Step 2:** Échec attendu.
- [ ] **Step 3:** Implémenter ; noms SRG du transformateur tirés du fichier de correspondance du build, pas devinés ; retrait hors de l'itération des mondes (fin de tick) : sauvegarder, `LevelEvent.Unload`, fermer, retirer, `markWorldsDirty`.
- [ ] **Step 4:** GameTest vert, puis **serveur dédié** : créer, se placer dedans, redémarrer, se reconnecter au même endroit ; consigner dans `tasks/todo.md`.
- [ ] **Step 5: Commit** `feat(api): dimensions créées et retirées en jeu`

### Task 9: Aucune interface dans le moteur

Le prototype d'entrée d'atmosphère a déjà la bonne frontière : `client/WorldPassage` (le moteur décide quand), `client/PassageVeil` (le mod décide à quoi ça ressemble), `client/AtmosphereVeil` (l'effet). S'il n'est pas commité ou pas retenu par Killian, faire la même séparation et ne porter dans l'exemple que ce qu'il a accepté.

**Files:**
- Move to `space-example`: `client/{SpaceSky,SpaceEffects,MapScreen,AtmosphereVeil}.java`, `core/view/BodyMesh.java`, tous les `assets/` restants, `tools/film*.cmd`, `tools/textures.py` ; le jeu de sources `film` perd sa dépendance à `space-mod` et entre dans `checkPublicApiOnly`
- Keep in `space-mod`: `ClientUniverse`, `WorldPassage`, `ClientEvents`, `SpaceNetwork`, `core/view/SkyView`
- Create: `space-api/.../api/client/{SpaceClient,ClientSpace,PassageVeil,RegisterSpaceClientEvent}.java`

**Interfaces (Produces):**
```java
public final class SpaceClient { public static Optional<ClientSpace> get(); }
public interface ClientSpace {
    Universe universe(); double time(); Optional<SpacePos> observer(double time);
    List<VesselView> vessels(); List<RegionView> regions(); List<SkyObjectView> objects();
    List<SkyView.Apparent> apparent(SpacePos from, double time);
    void requestDestinations(UUID vessel, Consumer<List<MapEntry>> reply); void requestTravel(UUID vessel, Destination to);
}
public record VesselView(UUID id, Id type, UUID owner, String name, Status status, CompoundTag data) {}
public record RegionView(UUID id, Id type, String name, Anchor anchor, byte[] silhouette, CompoundTag data) {}
public record SkyObjectView(Id kind, Anchor anchor, CompoundTag data) {}   // remplace les trois genres numérotés
public record MapEntry(Destination target, Component label, int seconds, boolean current) {}
public interface PassageVeil { void begin(Minecraft mc); void cover(); void arrived(Minecraft mc); void reveal(); void abort(); boolean render(Minecraft mc, double seconds); void stop(); }
// RegisterSpaceClientEvent (bus du mod) : void passage(Id effect, PassageVeil veil);
```
Le paquet de transit porte l'identifiant d'effet de `TransitService.move`. Sans voile enregistré, `WorldPassage` ne touche à aucun écran. Le ciel d'une dimension s'enregistre par l'événement de Forge (`RegisterDimensionSpecialEffectsEvent`) : le moteur ne l'intercepte pas. Demandes du client revérifiées : `VesselType.mayCommand`.

- [ ] **Step 1: essais.** En jeu : `service.transits().move(…, null)` téléporte et `pending` retombe ; une demande de trajet d'un joueur que `mayCommand` refuse laisse le véhicule à sa place. Aucun essai automatisé ne couvre le dessin : le film de la tâche 10 le remplace.
- [ ] **Step 2:** Implémenter ; chaque appel à un voile est entouré d'un `try` : journalisé, voile arrêté, passage normal. Dans l'exemple, ajouter les étoiles au sol des astres sans atmosphère et la phase qui met Terra au-dessus de l'horizon de Luna.
- [ ] **Step 3:** Vérifier sur le mini PC : `jar tf space-mod/build/libs/*.jar` ne montre ni `assets/` ni `data/` ; les deux GameTest verts ; `javadoc` vert.
- [ ] **Step 4: Commit** `refactor: le moteur ne dessine plus rien`

### Task 10: Réglages, documentation, preuve

**Files:**
- Modify: `config/SpaceConfig.java`, `docs/MODDING.md`, `README.md`
- Create: `docs/CONFIGURATION.md`, `docs/api/README.md`, `space-api/api.txt`, `space-api/src/test/java/…/ApiSurfaceTest.java`

**Interfaces:**
- Consumes: tout ce qui précède.
- Produces: `serverconfig/eriniumspace-server.toml` (`ModConfig.Type.SERVER`, chargé par Forge avant le démarrage et envoyé au client ; **ne rien lire avant**, surtout pas dans `Definitions`) : `enabled`, `storage.sectorSize`, `storage.emptySectorGraceSeconds`, `storage.backupIntervalMinutes`, `storage.backupsKept`, `events.history`, `events.catchUp`, `limits.asteroidsPerField`, `limits.vesselsPerOwner`, `limits.regionsPerOwner`, `travel.defaultSpeed`, `travel.minimumSeconds`, `protection.enabled`. Les réglages propres au contenu (durée de vie des lieux, butin) vont à l'exemple. Planètes finies, atterrissage et carte du globe ajouteront les leurs aux lots 2 et 3.

- [ ] **Step 1:** `ApiSurfaceTest` : liste triée des signatures publiques de `fr.eriniumgroup.space.api..` comparée à `api.txt` ; une ligne disparue échoue (on déprécie avant de retirer), une ligne ajoutée demande de mettre `api.txt` à jour.
- [ ] **Step 2:** GameTest `everySettingIsDocumented` : chaque clé de `SpaceConfig.SPEC` figure dans `docs/CONFIGURATION.md` (lu depuis `../../../docs/`).
- [ ] **Step 3:** `docs/MODDING.md` réécrit pour un développeur : activer, déclarer, véhicules, destinations, régions, événements, dimensions, client ; chaque section renvoie à la classe de l'exemple qui l'emploie.
- [ ] **Step 4: matière du wiki.** `docs/api/README.md` : une ligne par paquet public, les points d'entrée, et pour chacun la classe de l'exemple qui l'emploie ; `.\gradlew.bat :space-api:javadoc` sans avertissement, jar `javadoc` publié à côté de l'API. Le wiki complet sera écrit par un autre agent à partir de ces deux sources.
- [ ] **Step 5:** Build complet, deux serveurs GameTest, films de l'exemple sur le mini PC (dont le trajet avec transition), relus image par image, copiés dans `C:\Users\killi\Videos\Erinium Space\`, images supprimées.
- [ ] **Step 6: Commit** `docs: moteur 0.2, réglages et guide des développeurs`
