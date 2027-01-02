# Erinium Space moteur — plan du lot 5 (physique abstraite)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, **une tâche à la fois** (chacune lit ce que la précédente a posé). Steps use checkbox (`- [ ]`) syntax for tracking. Plan rédigé le 31/12/2026 sur `8f0274d`, sans lancer ni build ni jeu : ce qui est dit « lu » vient du code ou des jars, ce qui est dit « à prouver » attend la tâche 1.

**Goal:** le moteur sait dire ce qu'il y a autour d'un point de l'univers, ce qui s'y heurte, ce que cela abîme, ce qu'on y détecte et ce qu'on s'y transmet, sans monde chargé, et chaque règle appartient au mod.

**Architecture:** la géométrie (formes, balayage, occlusion), l'index spatial, les secteurs, l'intégrité, la détection et l'acheminement sont en Java pur dans `space-core`. `space-api` gagne les services `spatial()`, `sectors()`, `integrity()`, `sensors()`, `comms()` et `combat()`, des règles enregistrées par `RegisterSpaceEvent` et des événements Forge. `space-mod` relie le tout aux registres existants, à Minecraft et à AxionEngine. Une seule déclaration par chose, `PhysicalProfile`, dit sa forme, ses points d'intégrité et ses signatures : sans elle, le moteur ne fait rien.

**Tech Stack:** Java 17, Forge 1.20.1-47.4.23, JUnit 5.10.2, GameTest, AxionEngine (épingle actuelle `axion_api_version=1.0.0-20261228.073108-263`, `axion_version=1.0.0-20261228.073108-256`).

**Spec:** `cahier-des-charges-espace-v2.md` §6, §10, §11 ; `docs/superpowers/specs/2026-12-17-erinium-space-design.md` §7 ; `2026-12-17-planetes-pilotage-api-design.md` §4 et §5 ; `docs/AUDIT-API-LIMITES.md` lignes **L09 L64 M08 M09 M10 M23 M28** ; `docs/AUDIT-LIMITES-2026-12-29.md` section B (lot 5) ; « Ce que le lot 4 laisse ».

Notation : `server/` = `space-mod/src/main/java/fr/eriniumgroup/space/server/`, `bridge/` = `space-mod/…/space/bridge/axion/`, `core/` = `space-core/src/main/java/fr/eriniumgroup/space/core/`, `core-tests/` = `space-core/src/test/java/fr/eriniumgroup/space/core/`, `api/` = `space-api/src/main/java/fr/eriniumgroup/space/api/`, `gametest/` = `space-mod/src/gametest/java/fr/eriniumgroup/space/gametest/`, `example/` = `space-example/src/main/java/fr/eriniumgroup/space/example/`.

## Ce qui existe déjà (ne pas refaire)

| Sujet | État lu à `8f0274d` | Ce que le lot fait |
|---|---|---|
| Requêtes (L09) | `api/spatial/{SpatialService, Hit}` : `raycast` et `within` **déclarés seulement** ; `api/SpaceService` n'a pas de `spatial()` | tâche 3 |
| `api/event/{CollisionEvent, ProximityEvent}` | déclarés, jamais publiés ; `CollisionEvent` est annulable et dit « l'annuler les laisse se traverser » | tâche 5 |
| Objets libres | `core/objects/ObjectRegistry` : table `objects` (FORMAT 1), fichiers par premier caractère de l'UUID, **grille** pour ce qui est fixe dans un système, **groupes** parcourus en entier pour le reste ; `ObjectService.within` | l'index commun remplace grille et groupes (tâche 3) ; la table ne change pas |
| Zones | `core/zones/ZoneGrid` indexe déjà celles d'un **monde** ; celles de l'**espace** et des véhicules sont parcourues une à une (`ZoneServiceImpl.keep`) | tâche 3 pour l'espace seulement |
| Régions | `core/regions/RegionRegistry` indexe par carrés de 256 blocs **dans un monde** ; `RegionServiceImpl.pose` donne leur place dans l'espace | l'index commun prend celles qui ont une ancre |
| Véhicules | `core/fleet/Fleet`, sans index ; états `VesselState` (`Parked`, `Landed`, `Travelling`, `Free`, `Flying`, `Custom`, `Driven`) ; `VesselService.{wreck, repair, abort, redirect}` | réutilisés comme réponses |
| Astres (L64) | `core/universe/Universes.Snapshot.dominantBodyAt` : parcours de tous les astres, pose calculée seulement pour qui gagnerait ; `poseOf` refait la chaîne des parents à chaque appel | mesuré (tâche 1), corrigé (tâche 3) |
| Lois de mouvement | `core/universe/Motions.at(anchor, context)` **relit le JSON des paramètres à chaque appel** ; `Motions.compile(anchor)` rend une loi réutilisable, dont seul `ZoneServiceImpl` se sert. Lois intégrées : `fixed`, `kepler`, `hyperbolic` | cache de lois, loi `linear` (tâches 2 et 3) |
| Précision | `SpacePos` = trois `long` + trois `double` ; `relativeTo` est exact pour des voisins, même loin de l'origine ; deux systèmes ne se comparent pas | toute la géométrie travaille en différences, jamais en coordonnées absolues |
| Stockage | `core/storage/{CachedStore, RecordStore}` : lots, `onRollback`, `afterCommit`, journal, fichier réécrit sans trou, fichier vide supprimé | passage d'un secteur à l'autre et compactage : prouvés, pas réécrits (tâche 4) |
| Météorites | `server/MeteorFlight.hitVehicle` : `MeteorVehicleHitEvent`, impulsion, **aucun dégât** | tâche 7 |
| Ce qu'un client sait | `api/VisibilityFilter` (système, astre, composant, champ de véhicule), `visibleTo` des types, `server/Visibility`, protocole réseau `10` | étendu, jamais contourné (tâches 6, 8, 10) |
| Garde-fous | `server/ModCalls.{ask, tell, allows, publish, accepted}`, `SpaceServer.guard`, `SpaceConfig` (`global`/`placed`), `Settings`, `Chunks`, `TestPlayers`, `TestDeclarations` | employés tels quels |

**Défauts trouvés en lisant (non exécutés), corrigés par ce lot :**

1. `ObjectRegistry.candidates` : avec un rayon infini, accepté par la garde `radius >= 0`, `high.x() - low.x()` déborde, le volume calculé vaut 0 et la boucle court de `Long.MIN_VALUE` à `Long.MAX_VALUE`. Dès qu'un objet fixe existe dans le système, `ObjectService.within(…, Double.POSITIVE_INFINITY, …)` **figerait le serveur** (tâches 1 et 3).
2. `MeteorFlight.hitVehicle` prend les engins dans l'ordre de la table, pas du plus proche au plus loin, et compare le trajet de la météorite à la place de l'engin **en fin de tick** : un engin rapide peut être manqué (tâche 7).

## Ce que Minecraft, Forge et AxionEngine permettent

**Lu** : dans le code, ou par `javap` sur `axion-api-…-263.jar` et `axion-…-256.jar` du dépôt Gradle. **À prouver** : une sonde de la tâche 1 en décide.

| # | Fait | Preuve | Conséquence |
|---|---|---|---|
| A1 | À notre épingle, **rien n'applique un dégât** : `dev.axion.api.damage` ne contient que `ImpactSpec`, `ImpactSource`, `ImpactFlag` et leur fabrique ; ni `AxionApi.damage()` ni `applyImpact` | `javap` | dégâts d'un engin : nos points seuls jusqu'à la tâche 7 |
| A2 | AxionEngine a **écrit depuis** l'API du dommage : `DamageService.{apply, parts, setPartHealth, repair, recent}`, `DamageListener`, `DamageTicket`, `Assembly.touchingGround()`, `PhysicsService.{sweep, overlap}` | sources de `a9c42842` (29/12, ADR-243), présent dans leur `master` ; M6 y est encore « en cours » | la tâche 7 déplace l'épingle |
| A3 | Un instantané plus récent est publié : api `-285`, mod `-277` (30/12, 20 h 35 UTC) | `maven-metadata.xml` ; jar **non ouvert** | son contenu est supposé d'après la date des commits : sonde P7 |
| A4 | `ContactListener` existe à l'épingle : un événement par paire et par tick, avec `impulse`, `approachSpeed`, `point`, `normal`, l'autre assembly, l'entité ou le monde ; `minimumImpulse()` filtre avant tout calcul | `javap`, javadoc à `f96f9acb` | les chocs physiques deviennent des `CollisionEvent` (tâche 5) |
| A5 | `PhysicsService.raycast(level, from, to, excluded)` touche les vraies formes d'un engin et nomme la part ; il a un budget par tick, au-delà il se dit `approximate` | `javap`, javadoc | affine un tir sur un engin incarné (tâche 10) |
| A6 | `Assembly.massProperties()` donne la masse | `javap` | énergie d'un choc quand l'engin est incarné |
| A7 | Aucune forme de collision posée par un mod sans assembly ni blocs (S8, CAP-115, prévu à leur M13) | `BESOINS-AXIONENGINE.md` | un engin ne bute pas physiquement sur un objet libre : impulsion calculée chez nous, `@Temporary` |
| A8 | La vitesse d'approche d'un choc sous une échelle de distance (20 en vol) est-elle en mètres ou en blocs ? | **à prouver** (P3) | conversion dans le pont |
| F1 | `PlayerEvent.PlayerRespawnEvent` arrive **après** la réapparition ; aucun événement de Forge 47.4 ne choisit la place avant | connu, **à prouver** (P6) | on déplace le joueur juste après, comme `Transits.toRespawn` |
| F2 | `LivingDeathEvent` et `LivingDropsEvent` sont annulables et disent la cause | lu (`SpaceServer.died` pour le premier) | mort dans l'espace : un événement à nous, plus riche, posé dessus |

**Qui fait quoi.** Une paire de choses relève d'**AxionEngine** quand les deux sont des corps incarnés du même monde et, dans un monde de vol, de la même case (`FlightGrid.at`). **Tout le reste relève du moteur** : engin contre astre, objet libre, station ou zone ; engins non chargés, en voyage, ou dans deux cases différentes ; objets entre eux. Une paire n'est jamais jugée deux fois.

**Vraies limites**, à écrire dans `docs/MODDING.md` (« Limits ») : pas d'arrêt physique d'un engin sur une forme sans blocs avant CAP-115 ; pendant un pas de temps, une chose se déplace en ligne droite et garde l'orientation de la fin du pas ; deux systèmes différents ne se touchent ni ne se voient (mais se parlent) ; un projectile en vol ne survit pas à un arrêt du serveur.

## Choix faits

À recopier dans `docs/CHOIX-A-VALIDER.md` à la tâche qui les réalise. L'option recommandée est prise ; rien n'attend de réponse.

| # | Choix fait | Autre possibilité |
|---|---|---|
| 71 | Pour trouver vite ce qui est proche, le moteur range les choses par ce autour de quoi elles tournent : une lune qui avance n'oblige à rien réécrire. Un mod peut fournir son propre rangement | une grille unique de taille fixe : simple, mais inefficace entre un caillou d'un mètre et une orbite d'un milliard de kilomètres |
| 72 | Sur le disque, un objet reste rangé par son identifiant, pas par son secteur : changer de secteur ne peut donc ni le perdre ni le dédoubler | un fichier par secteur : un fichier par caillou quand l'espace est presque vide |
| 73 | Rien n'entre en collision tant qu'un mod n'a pas dit que cette sorte de chose a une forme et ce qu'elle heurte | tout se heurte par défaut : les mods existants changeraient de comportement |
| 74 | Deux véhicules présents au même endroit d'un monde se heurtent par la physique d'AxionEngine ; tout le reste est jugé par le moteur, jamais les deux à la fois. Un frôlement à moins de 0,5 m/s n'est pas annoncé (réglable) | tout juger nous-mêmes : chaque choc compterait double |
| 75 | Un choc sans règle de mod prévient les mods et ne change rien : les deux choses se traversent | un rebond par défaut, qu'il faudrait désactiver |
| 76 | Un astre se heurte et cache toujours comme une boule parfaite | laisser un mod lui donner une autre forme |
| 77 | Une chose sans masse déclarée ne reçoit pas de rebond calculé ; un astre et une construction comptent comme immobiles | supposer une masse d'après la taille |
| 78 | Aucune chose n'a de points de vie tant qu'un mod n'en déclare pas. À zéro : un véhicule devient une épave, un objet disparaît, une construction reste debout et n'est que signalée | casser les blocs d'une station détruite |
| 79 | Quand le véhicule est dans un monde et que le mod a relié ses points aux pièces d'AxionEngine, c'est la santé des pièces qui compte | garder deux santés séparées |
| 80 | On passe à la version d'AxionEngine qui sait abîmer un véhicule pendant ce lot | rester à l'ancienne et n'avoir que nos points jusqu'au lot 9 |
| 81 | Une météorite abîme le véhicule qu'elle touche selon son énergie : un point par mégajoule, réglable | ne donner qu'une poussée, comme aujourd'hui |
| 82 | Les capteurs ne cachent rien d'eux-mêmes : un mod décide si ce qui n'est pas détecté disparaît de la carte des joueurs | cacher par défaut tout ce qui n'est pas détecté |
| 83 | Une chose se détecte quatre fois moins bien deux fois plus loin, et un message voyage à la vitesse de la lumière ; les deux règles se remplacent | portée fixe et messages instantanés |
| 84 | Un message en route survit à un redémarrage, un projectile en vol non | tout garder : un tir reprendrait des heures plus tard |
| 85 | Un projectile file tout droit ; le mod peut lui donner une orbite ou un guidage | lui appliquer la pesanteur des astres par défaut |
| 86 | Mourir dans l'espace fait réapparaître au lit, comme dans Minecraft, sauf si un mod choisit un vaisseau, une station ou un lieu | réapparaître d'office dans le dernier vaisseau |
| 87 | Ce qu'un mod fait naître en approchant d'un coin d'espace n'est retiré que si le réglage l'autorise et que personne n'y a touché | tout retirer après un délai |

## Global Constraints

Celles des lots 1 à 4 restent. Rappel de ce qui mord le plus ici :

- **Moteur sans contenu ni interface** ; toute règle a un réglage ou un remplacement par l'API. Aucune arme, bouclier, capteur, signature, canal ou type de dégât dans le jar.
- **Le moteur seul ne change rien** : sans profil ni règle déclarés, ni paire observée, ni index rempli, ni octet envoyé (essai `-Palone`).
- `space-core` sans Minecraft ni Forge ; services sur le fil du serveur ; **AxionEngine jamais modifié** (`M:\srv\projet\AXIONENGINE`, lecture seule).
- **Tout état en mémoire à côté d'une table a son `onRollback`** et son essai « lot abandonné » ; ce qui sort du lot (impulsion, événement, envoi) attend `afterCommit`.
- **Après tout appel à du code de mod, relire l'état** : la règle a pu retirer la chose. Ne jamais parcourir une structure que ce code peut modifier ; fin idempotente.
- Une règle qui lève : journalisée par `ModCalls`, valeur précédente gardée, jamais d'exception dans le tick. Une valeur non finie est refusée de même.
- **Mod retiré** : ses données restent, ses effets s'arrêtent, rien n'est réécrit sous une autre version (`Blob` plus récent gardé et signalé).
- **Aucune limite de notre fait.** Chaque plafond de ce plan (`combat.maxShots`, `combat.maxShotsPerShooter`, `combat.maxShotSeconds`, `comms.*`, `sensors.maxContacts`, `damage.maxDebris`, `collisions.maxPairsPerTick`, `collisions.maxPieces`, `sectors.fillPerTick`…) accepte `0` = sans limite, comme les réglages des lots 1 à 4, et a un essai avec `0`. Un nombre écrit en dur qui se voit d'un mod (8 reports d'un message, une montée de rang toutes les 20 attentes, 32 avancées d'un balayage) devient un réglage ou un paramètre de l'API. Ce qui est refusé dit pourquoi au mod.
- Plafonds vérifiés à la création **et** à la relecture. Délais de service en `server.getTickCount()` ; faits du monde en temps d'univers.
- Nouveaux paquets publics du cœur ajoutés à `publicCorePackages` (`build.gradle`) ; les internes restent dans un paquet à part.
- `:space-api:javadoc` (`-Werror`, `@param` sur chaque composant d'enregistrement) après toute touche à `space-api`.
- **Aucun chiffre de performance inventé** : les valeurs par défaut ci-dessous sont des points de départ **non mesurés** jusqu'à la tâche 11 ; une mesure dit combien de fois le travail mesuré a eu lieu.
- Essais : réglages par `Settings.hold/settled/reset`, chaque nouveau réglage ajouté à `Settings.TOUCHED` ; lot (`batch`) propre si l'essai compte une ressource partagée ; rouge vu sur une **assertion**, sinon par neutralisation, dite comme telle ; aucune boucle sans borne.
- Fichiers lourds dans un dossier ignoré par git, mesurés et supprimés en fin de tâche. Un commit par tâche, en français, poussé depuis `M:`.

**Lancer.** Toujours sur le mini PC, par le lanceur (skill `lancer-minecraft`), un seul lancement groupé par vérification :

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File "$HOME\.claude\outils\lancer-minecraft.ps1" -Build -Machine minipc -Projet ERINIUMSPACE -Dossier C:\srv\projet\ModSpatial -Commande ".\gradlew.bat :space-core:test :space-api:javadoc build"
powershell -NoProfile -ExecutionPolicy Bypass -File "$HOME\.claude\outils\lancer-minecraft.ps1" -Machine minipc -Projet ERINIUMSPACE -Dossier C:\srv\projet\ModSpatial -Commande ".\gradlew.bat :space-mod:runGameTestServer -Ptests=<Classe>"
```

Preuve : la ligne `All N required tests passed`, et `filter '…': N test(s)` pour le nombre. Dans les tâches, « **cœur** `X` » veut dire `:space-core:test --tests "*X*"` et « **jeu** `X` » `-Ptests=X`. Les passes complètes attendent la tâche 11, sauf celles qu'exige le changement d'épingle (tâche 7).

## Review Focus

1. **Saut de temps, accélération, téléportation** : aucun choc inventé sur le trajet sauté, aucun choc manqué parce qu'un pas dure une heure d'univers. → `aTimeJumpInventsNoCollision`, `aHugeStepIsCutInPieces` (tâche 5).
2. **Règle de mod qui supprime ce qu'on lui montre** (elle retire l'autre véhicule, ou l'abîme jusqu'à le détruire, dans son propre appel) : pas de double destruction, pas d'exception, les autres paires du tick jugées. → `aRuleThatRemovesTheOtherSideIsSafe` (tâche 5), `aRuleThatDestroysTwiceDestroysOnce` (tâche 6).
3. **Le même choc compté deux fois** quand deux engins passent de deux cases à une seule pendant qu'ils se touchent. → `aPairChangingHandsHitsOnce` (tâche 5).
4. **Fuite d'information** : un joueur apprend par un contact, un tir ou un point d'intégrité l'existence d'une chose qu'un filtre lui cache. → `aHiddenThingNeverReachesTheClient` (tâches 6, 8 et 10).
5. **Arrêt brutal entre la destruction et ses débris** : au redémarrage, ou bien la chose est là sans débris, ou bien les débris sont là sans elle. → `destructionAndDebrisAreOneBatch` (tâche 6).

---

### Task 1: Sondes et mesures de départ

**But :** remplacer chaque « à prouver » par un fait et avoir un point de comparaison avant de toucher à quoi que ce soit. Aucun code du moteur.

**Files:**
- Create: `gametest/SpatialProbeGameTests.java`, `gametest/SpatialMeasureGameTests.java` (sous `-Pmeasure=1`, sans effet sur les passes ordinaires).
- Modify: ce plan (« Écarts à l'exécution »).

**Interfaces:**
- Consumes: `Settings`, `TestPlayers`, `Chunks.Await`, `TestDeclarations`, la piste `sky.runway(id, blocs)` de `FlightGameTests`.
- Produces: le tableau « Sondes de la tâche 1 », que lisent les tâches 3, 5, 7 et 10.

- [x] **Step 1: mesures de départ** (médiane de 200 appels après 2 000 appels de chauffe, nombre d'appels écrit dans le journal) :
  - M1 `dominantBodyAt` et `poseOf` d'une lune, avec 10, 100, 1 000 et 10 000 astres d'un même système, point au centre et point hors de toute influence.
  - M2 `Motions.at` contre la loi rendue par `Motions.compile`, pour `fixed`, `kepler` et `hyperbolic`.
  - M3 `ObjectService.within` (rayon de 10 km, puis tout le système) avec 1 000 et 10 000 objets, fixes puis en orbite autour de l'étoile ; `ZoneService.at(SpacePos)` avec 1 000 zones de l'espace.
- [x] **Step 2: sondes** :
  - P1 : **fait** (31/12, `96bf91a`). Un rayon infini gelait `ObjectRegistry.within` ; corrigé, gardé par `anImmenseOrInfiniteRadiusReturnsTheWholeSystemAtOnce`. À retenir pour `SpatialService.within` et `raycast` (tâches 2 et 3) : le même essai, un rayon et une portée infinis rendent la main.
  - P2 `probeContactListener` : deux engins à 5 puis 50 m/s, puis un engin posé au repos : nombre d'événements par choc et par côté, fil, `impulse`, `approachSpeed`, bruit au repos en 200 ticks.
  - P3 `probeContactUnderDistanceScale` : le même choc à l'échelle 1 et 20 : `approachSpeed` en m/s réels ou en blocs par seconde ?
  - P4 `probeRaycastOnACraft` : `PhysicsService.raycast` rend-il la part, et à partir de combien de rayons par tick `approximate` devient-il vrai ?
  - P5 `probeFastCraftMeetsAMeteor` : un engin à 100 blocs par tick croise une météorite : choc publié ou non (défaut 2) ?
  - P6 `probeRespawnFromAFlightWorld` : mort dans un monde de vol : l'ordre `LivingDeathEvent`, `LivingDropsEvent`, `PlayerRespawnEvent`, et si une téléportation vers un autre monde dans le dernier tient.
  - P7 (sans jeu) : `javap` sur les derniers jars publiés, résolus dans une configuration Gradle jetable **hors du dépôt** : `AxionApi.damage()`, `DamageService`, `Assembly.touchingGround()`, `PhysicsService.sweep` présents ? Liste de ce que notre pont emploie et qui aurait disparu.
- [x] **Step 3: lancer** jeu `SpatialProbeGameTests,SpatialMeasureGameTests` avec `-Pmeasure=1` (`-Sensible` : une mesure passe seule), puis consigner chaque valeur. Une sonde qui contredit un choix : arrêter et corriger le plan avant la tâche 2.
- [x] **Step 4: décision L64**, écrite ici : si M1 à 1 000 astres dépasse 50 µs par appel (un millième de tick), la tâche 3 fait les deux corrections : astres triés **et** poses gardées par instant ; sinon le tri seul, qui ne garde aucun état.
- [x] **Step 5: commit** `test(spatial): sondes et mesures de départ du lot 5`.

---

### Task 2: Cœur — formes, balayage, occlusion, index, loi `linear`

**Files:**
- Create (public) : `core/spatial/{SpaceShape, SpaceShapes, Sweep, Occlusion, SpatialIndex, SpatialIndexFactory, package-info}.java`, `core/motion/OrbitFit.java`.
- Create (interne) : `core/spatialindex/{BoxTree, FrameIndex, LinearIndex}.java`.
- Modify: `core/motion/{Motion, MotionType}.java`, `core/universe/Motions.java` (loi `linear`), `build.gradle` (`publicCorePackages` + `'spatial'`).
- Test: `core-tests/spatial/{SweepTest, OcclusionTest}.java`, `core-tests/spatialindex/IndexTest.java`, `core-tests/motion/OrbitFitTest.java`, `core-tests/universe/MotionLawsTest.java`.

**Interfaces:**
- Consumes: `SpacePos`, `Pose`, `Vec3d`, `Quat`, `Ref`, `Motions.compile`.
- Produces:
  - `interface SpaceShape { double radius(); List<Part> parts(); record Part(Vec3d offset, Quat turn, Convex convex) {} interface Convex { Vec3d support(Vec3d direction); double margin(); } }` ; `radius()` = boule centrée qui contient tout. Un mod fournit sa forme en écrivant `support`.
  - `SpaceShapes.{sphere(double), capsule(Vec3d a, Vec3d b, double radius), box(Vec3d half), hull(List<Vec3d> points, double margin), compound(List<Part>)}`.
  - `Sweep.first(SpaceShape a, Pose a0, Pose a1, SpaceShape b, Pose b0, Pose b1, double tolerance) → Optional<Contact>` ; `record Contact(double fraction, SpacePos point, Vec3d normal, boolean converged)` ; la normale va de `b` vers `a`.
  - `Sweep.distance(SpaceShape a, Pose pa, SpaceShape b, Pose pb) → double` (0 si elles se touchent) ; `Sweep.ray(SpacePos from, Vec3d motion, double radius, SpaceShape shape, Pose at) → OptionalDouble` (fraction).
  - `Occlusion.blocked(SpacePos from, SpacePos to, SpacePos centre, double radius) → boolean`.
  - `interface SpatialIndex { void put(Entry entry); boolean remove(Ref ref); void clear(); void near(SpacePos centre, double radius, Frames frames, Consumer<Ref> found); void along(SpacePos from, Vec3d motion, double radius, Frames frames, Consumer<Ref> found); record Entry(Ref ref, Ref frame, Vec3d local, double radius) {} interface Frames { Optional<Pose> pose(Ref frame); } }`. Contrat : rendre **au moins** tout ce dont la boule touche la requête, chaque chose une fois ; en rendre trop est permis. `local` = décalage depuis le repère dans les **axes du système**, qui ne tournent pas.
  - `interface SpatialIndexFactory { Id id(); SpatialIndex create(); }` ; intégrés : `eriniumspace:frames` et `eriniumspace:linear`.
  - `Motion.linear(Vec3d offset, Vec3d velocity, double since)`, identifiant `Motion.LINEAR` ; `MotionType.maxSpeed(Motion) → double`, par défaut `+∞` (« inconnue ») ; `MotionType.distance(Motion) → DistanceRange(double min, double max)`, distances au repère entre lesquelles la chose reste toujours, par défaut `[0 ; +∞]` (`fixed` : la norme du décalage ; `kepler` : périapside et apoapside ; `hyperbolic` et `linear` : le minimum, `+∞`). La tâche 3 s'en sert pour L64.
  - `OrbitFit.of(Vec3d position, Vec3d velocity, double mu, double time) → Motion` : `kepler`, `hyperbolic`, ou `linear` si `mu ≤ 0` ou si la chute est radiale.

**Algorithme de `Sweep.first`** (non déterminé par sa signature) : se placer dans le repère de `b` (`a0.relativeTo(b0)`, `a1.relativeTo(b1)`), déplacement relatif `d` ; résoudre d'abord boule contre boule (équation du second degré) pour obtenir l'entrée `t₀`, ou conclure à l'absence de choc ; repartir de `t₀` pour que les distances restent petites, puis avancer de `(écart − but) / max(0, −d·n)`, le but étant juste sous `tolerance` (et non l'écart nul, comme écrit d'abord : voir « Écarts à l'exécution »), par GJK sur chaque couple de parties jusqu'à `tolerance`, 32 fois au plus (une surcharge publique prend ce nombre, `0` = sans limite, l'avancée s'arrêtant alors quand `t` ne change plus) ; au-delà, rendre le dernier `t` avec `converged = false`. Déjà en contact à `t = 0` : fraction 0. Les orientations sont celles de la fin du pas.

**Algorithme de `FrameIndex`** : un arbre de boîtes englobantes par repère. Un repère qui porte des choses est lui-même une entrée de l'arbre de **son** repère, avec un rayon qui contient tous ses enfants ; ce rayon ne fait que grandir jusqu'à la prochaine reconstruction. Une requête part des racines du système et ne descend que dans ce qu'elle touche ; la pose d'un repère n'est demandée qu'une fois par requête. Chaque boîte est élargie de 4 `ulp` de sa coordonnée.

- [x] **Step 1: essais rouges des formes** (coquilles qui rendent vide ou 0) :
  - `twoSpheresMeetAtTheExactFraction` : rayons 1 et 1, départ à 10 m, déplacement 16 m → fraction 0,5 (± 1e-6), normale (−1, 0, 0) pour une approche vers +x.
  - `aFastThinThingDoesNotTunnel` : boule de 0,5 m, 1e9 m en un pas, à travers une boîte d'épaisseur 1 m → choc ; décalée de 2 m → aucun.
  - `movingTogetherNeverCollides` : les deux font 3e4 m dans le même sens à 5 m d'écart → vide.
  - `farFromTheOriginNothingChanges` : le premier essai refait à (4e18, 4e18, −4e18) → même fraction (± 1e-6).
  - `capsuleBoxHullAndCompoundAgreeWithASampledReference` : 2 000 couples tirés d'une graine fixe, comparés à 10 000 pas échantillonnés → écart de fraction < 1e-3.
  - `aCustomConvexWorks`, `alreadyTouchingIsFractionZero`, `differentSystemsNeverMeet` (vide, pas d'exception), `badShapesAreRefused` (rayon négatif, `NaN`, forme sans partie : `IllegalArgumentException`).
- [x] **Step 2: essais rouges de l'occlusion** : `aBodyBetweenBlocks`, `aBodyBehindDoesNot`, `grazingIsNotBlocked` (distance = rayon), `anAntennaOnTheGroundSeesTheSkyNotThePlanet` (extrémité à la surface : visible au zénith, bloquée à 10° sous l'horizon).
- [x] **Step 3: essais rouges de l'index** : `framesAgreesWithLinear` (graine fixe, 3 systèmes, 2 000 entrées sur 4 niveaux de repères, 500 requêtes `near` et 500 `along`, rayons de 1 m à 1e13 m : l'ensemble rendu par `frames` contient tout ce qui touche exactement, et rien n'y est en double) ; `anInfiniteRadiusReturnsEverythingOfTheSystem` (rend la main en moins de 2 s) ; `movingAFrameNeedsNoWrite` (la pose du repère change entre deux requêtes, sans `put`) ; `removedEntriesNeverComeBack` ; `aFrameThatDisappearsHidesItsChildren`.
- [x] **Step 4: essais rouges des lois** : `linearMovesAtConstantSpeed` ; `linearRoundTripsThroughItsJson` ; `orbitFitGivesBackTheState` (elliptique, hyperbolique, équatoriale, circulaire : position et vitesse rendues à 1e-6 près en relatif au même instant) ; `aRadialFallBecomesLinear` ; `maxSpeedBoundsTheRealSpeed` et `distanceHoldsTheRealDistance` (kepler et hyperbolic : 1 000 instants, jamais dépassé).
- [x] **Step 5: voir échouer** : cœur `SweepTest`, `OcclusionTest`, `IndexTest`, `OrbitFitTest`, `MotionLawsTest` → échecs d'assertion, aucun « cannot find symbol ».
- [x] **Step 6: implémenter**, relancer, puis `build` (`compilePublicCore`).
- [x] **Step 7: commit** `feat(spatial): formes, balayage, occlusion et index du cœur, loi linear`.

---

### Task 3: `SpatialService`, profil physique, astres et lois sans calcul refait (L09, L64)

**Files:**
- Create: `api/spatial/{SpatialQuery, PhysicalProfile, PhysicalProfileRule}.java`, `server/SpatialServiceImpl.java`, `server/IndexFeeder.java`, `core/universe/MotionCache.java`, `gametest/SpatialGameTests.java`, `space-mod/src/alonetest/java/fr/eriniumgroup/space/alonetest/DormantSpatialGameTests.java`.
- Modify: `api/spatial/{SpatialService, package-info}.java`, `api/SpaceService.java`, `api/RegisterSpaceEvent.java`, `api/vessels/VesselType.java`, `api/regions/RegionType.java`, `api/objects/SpaceObjectType.java`, `api/zones/ZoneType.java`, `core/motion/Ref.java`, `core/universe/{SpaceContext, Universes}.java`, `core/objects/ObjectRegistry.java` (grille et groupes retirés), `server/{ApiImpl, Registrations, SpaceServer, Places, Visibility, ObjectServiceImpl, ZoneServiceImpl, VesselServiceImpl, RegionServiceImpl}.java`, `config/SpaceConfig.java`, `docs/CONFIGURATION.md`, `docs/api/README.md`.

**Interfaces:**
- Consumes: tâche 2 ; `Places.context(time)`, `Motions.compile`.
- Produces:
  - `SpaceService.spatial() → SpatialService`. `raycast` et `within` gardent leur signature ; s'ajoutent `find(SpatialQuery) → List<Hit>` (du plus proche au plus loin), `nearest(SpacePos, double max, Predicate<Ref>) → Optional<Hit>`, `distance(Ref, Ref) → OptionalDouble` (de surface à surface ; vide entre deux systèmes), `blocked(SpacePos from, SpacePos to, Predicate<Ref> blockers) → boolean`, `profile(Ref) → PhysicalProfile`, `refresh(Ref)`.
  - `SpatialQuery` : `sphere(SpacePos, double)`, `box(Pose, Vec3d half)`, `segment(SpacePos from, SpacePos to, double radius)`, puis `.kinds(Set<Id>)`, `.types(Predicate<Id>)`, `.filter(Predicate<Ref>)`, `.except(Ref)`, `.limit(int)`. `Hit.distance()` : du centre, ou du départ du segment, à la surface ; 0 à l'intérieur.
  - `PhysicalProfile` (constructeur `builder()`, constante `NONE`) : `.shape(SpaceShape)`, `.mass(double kg)`, `.layers(Id…)`, `.hits(Id…)`, `.proximity(double radius, Set<Id> kinds)` ; les tâches 6 et 8 ajoutent `.integrity(…)` et `.signature(…)`.
  - Sur les quatre types : `default PhysicalProfile physics(X thing) { return PhysicalProfile.NONE; }`. Sans forme, un objet se cherche avec `SpaceObjectType.radius`, une zone avec son rayon, le reste comme un point.
  - `PhysicalProfileRule { Id id(); int priority(); PhysicalProfile profile(Ref ref, PhysicalProfile current); }` : change le profil de n'importe quelle chose, d'un autre mod compris. Pour un astre, une forme autre qu'une boule centrée est ignorée et signalée une fois.
  - `RegisterSpaceEvent.{physicalProfile(PhysicalProfileRule), spatialIndex(SpatialIndexFactory)}` ; `Ref.ZONE`, `Ref.zone(UUID)`.
  - `MotionCache.of(Ref ref, Anchor anchor) → Function<MotionContext, Pose>` (même objet `Anchor` = même loi), `forget(Ref)`, `clear()`.

**Réglages :**

| Clé | Défaut | Rôle |
|---|---|---|
| `spatial.index` | `eriniumspace:frames` | le rangement employé, lu au démarrage ; inconnu : `eriniumspace:linear`, signalé |
| `spatial.refreshTicks` | 20 | durée pendant laquelle une place rangée reste valable ; la marge suit la vitesse et l'accélération du temps |

**Un mod remplace :** l'index entier, le profil de toute chose, la vitesse maximale de ses lois.

**Nourrir l'index :** une entrée vaut `refreshTicks`, avec une marge `maxSpeed × durée d'univers`. `fixed` autour d'un astre : marge `ω × décalage` ; autour d'un véhicule : boule centrée sur lui, car il pivote sans prévenir. Vitesse inconnue, `Flying`, `Driven`, `Travelling`, `Custom` : remis à chaque tick. Les autres sont remis par tranches, un vingtième par tick. Un saut d'heure, un changement de vitesse du temps, un univers changé ou un lot abandonné : l'index est reconstruit à la prochaine requête.

- [x] **Step 1: essais rouges du cœur** (`UniverseTest`, `ObjectRegistryTest`) : `dominantBodyStopsAtTheFirstOneInside` (compteur de poses : 1 quand le point est dans la première candidate), `otherSystemsCostNothing` (0 pose), `aBodyThatCannotReachThePointCostsNoLaw` (point au centre de l'étoile, 1 000 planètes : une seule loi), `aLawWithoutARangeIsStillAsked`, `dominanceIsUnchanged` (graine fixe, 300 astres, 1 000 points : même réponse que l'ancien parcours, gardé dans l'essai), `aPoseIsComputedOncePerInstant` (si la tâche 1 a décidé de garder les poses), `aCachedLawFollowsItsAnchor`.
- [x] **Step 2: essais rouges en jeu** (`SpatialGameTests`) :
  - `everyKindIsFound` : un astre, un véhicule, un objet, une région ancrée et une zone de l'espace dans une boule → les cinq `Ref`, triées par distance.
  - `aRayStopsAtTheFirstShape` ; `filtersKindsTypesAndLimit` ; `aBoxQueryFollowsItsOrientation` ; `nearestIgnoresTheOneAsked`.
  - `anOrbitingThingIsFoundWhereItIsNow` : requête refaite à +1 h d'univers, temps ×1000, sans écriture entre les deux.
  - `aRolledBackSpawnIsNotFound` et `aRolledBackMoveIsFoundAtItsOldPlace` : lot abandonné.
  - `aMissingModKeepsItsThingsAsPoints` ; `aRuleThatThrowsKeepsTheProfile` ; `anIndexThatThrowsFallsBackToLinear`.
  - `anInfiniteRadiusDoesNotFreeze` : `ObjectService.within` à rayon infini rend tous les objets du système (défaut 1).
  - `objectsWithinAndZonesAtAreUnchanged` : mêmes réponses qu'avant sur le jeu d'essai de `ObjectGameTests` et `ZoneGameTests`.
  - `DormantSpatialGameTests.nothingDeclaredNothingIndexed` (`-Palone`) : `size() == 0` après 100 ticks.
- [x] **Step 3: voir échouer**, puis implémenter. L64, en deux temps, chacun mesuré : (1) astres triés par système, par rang puis par sphère d'influence, donc le premier qui contient le point gagne ; et, avant de calculer une place, comparer la distance du point au **parent** à `MotionType.distance` élargie de la sphère d'influence : hors de cette bande, l'astre ne peut pas contenir le point et sa loi n'est pas calculée (aucun état gardé, vrai dès la première question d'un instant ; la place d'un parent n'est calculée qu'une fois par appel) ; (2) les poses gardées pour le dernier instant demandé, dans un objet remplacé d'un bloc (`Snapshot` se lit de tout fil), **seulement si** la première question d'un instant dépasse encore 50 µs à 1 000 astres. Une loi de mod sans bande connue se calcule toujours.
- [x] **Step 4: vert** : cœur `UniverseTest`, `ObjectRegistryTest`, `IndexTest` ; jeu `SpatialGameTests,ObjectGameTests,ZoneGameTests,UniverseGameTests,SkyGameTests` ; refaire M1 à M3 et les écrire à côté des premières.
- [x] **Step 5: commit** `feat(spatial): SpatialService fourni, profil physique, astres et lois sans calcul refait`.

---

### Task 4: Secteurs — activité, priorités, remplissage (M28)

**Files:**
- Create: `core/spatial/SectorKey.java`, `core/sectors/{SectorRegistry, SectorRecord, WorkBudget}.java`, `api/sectors/{SectorService, SectorView, SectorState, SectorPriority, SectorFiller, SectorContext, SectorHold, SectorStateEvent, package-info}.java`, `server/SectorServiceImpl.java`, `gametest/SectorGameTests.java`, `core-tests/sectors/{SectorRegistryTest, WorkBudgetTest}.java`.
- Modify: `api/{SpaceService, RegisterSpaceEvent}.java`, `core/objects/FreeObject.java` (secteur d'origine facultatif, FORMAT 2, relit le 1), `server/{SpaceServer, Registrations, ApiImpl, SpaceCommands}.java`, `config/SpaceConfig.java`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: `SpatialService`, `Viewpoints.positionOf`, `CachedStore.{batch, onRollback, afterCommit}`, `CommitHook`.
- Produces:
  - `SectorKey(Ref frame, long x, long y, long z)`, `SectorKey.of(Ref frame, Vec3d local, int size)` ; taille `objects.sectorSize` (existant, 1 024 m).
  - `enum SectorState { ABSENT, KNOWN, GENERATED, LOADED, ACTIVE, IDLE, TO_COMPACT, REMOVABLE }`, les huit états du cahier §6. `LOADED` = son contenu est en mémoire (toujours vrai pour un secteur non vide dans ce lot) ; `ACTIVE` = un regard ou une prise à portée ; `TO_COMPACT` = contenu supprimé, fichier pas encore réécrit.
  - `enum SectorPriority { PLAYERS, INTERACTIONS, EVENTS, PHYSICS, BACKGROUND }` (ordre du cahier) ; `WorkBudget.submit(SectorPriority, Runnable)`, `run(long nanos)` : ce qui n'a pas pu passer attend le tick suivant, n'est jamais perdu, et monte d'un rang toutes les `sectors.climbAfterTicks` attentes.
  - `SectorService` : `at(SpacePos) → SectorKey`, `view(SectorKey) → SectorView`, `active() → Collection<SectorView>`, `hold(Ref around, double radius, SectorPriority) → SectorHold` (`close()`).
  - `SectorFiller { Id id(); boolean fills(SectorKey, MinecraftServer); void fill(SectorContext); default boolean mayReclaim(SectorView) }`, enregistré par `RegisterSpaceEvent.sectorFiller` ; `SectorContext.spawn(Id type, Anchor at, CompoundTag data)`.
  - Table `sectors`, FORMAT 1 : seulement les secteurs remplis (qui les a remplis, dernière activité, touché ou non).

**Réglages :**

| Clé | Défaut | Rôle |
|---|---|---|
| `sectors.activeRadius` | 8 192 (m) | un joueur ou un véhicule habité rend actifs les secteurs à cette distance |
| `sectors.idleSeconds` | 30 | délai avant qu'un secteur quitté soit inactif |
| `sectors.nanosPerTick` | 2 000 000 | budget du travail abstrait du lot (chocs, capteurs, remplissage) |
| `sectors.climbAfterTicks` | 20 | attentes après lesquelles un travail monte d'un rang ; 0 = jamais |
| `sectors.fillPerTick` | 2 | secteurs remplis par tick au plus |
| `sectors.reclaimUntouchedHours` | 0 (jamais) | heures d'univers sans activité après lesquelles le contenu engendré et intact est retiré |

**Un mod remplace :** ce qui remplit un secteur, ce qui le garde actif, s'il peut être repris.

**Avant de reprendre un secteur**, dans le même lot : aucun de ses objets n'a changé, rien n'est ancré à l'un d'eux (objet, véhicule, région, zone, relais), aucun événement en cours ne s'y tient, aucune prise ne le garde, et `mayReclaim` dit oui. Un seul « non » : rien n'est retiré.

- [x] **Step 1: essais rouges du cœur** : `prioritiesRunInOrder`, `nothingIsEverDropped` (1 000 travaux, budget d'un seul par tick : tous faits), `waitingWorkClimbs`, `sectorsRoundTrip`, `aNewerFormatIsKept`, `aRolledBackFillLeavesNoMark`, `anObjectOfFormatOneStillReads`.
- [x] **Step 2: essais rouges du passage et du compactage** (`SectorRegistryTest`, avec `CommitHook` qui coupe à `journal`, `shard:0`, `shard:1` et `cleanup`) : `crossingASectorSurvivesACutAtEveryStep` (rouvert, l'objet est à une seule place, l'ancienne ou la nouvelle) ; `fillingIsAllOrNothing` (les objets **et** la marque du secteur, ou rien) ; `deletedObjectsFreeTheirFiles` (10 000 créés puis retirés : plus aucun fichier `s_*` dans la table).
- [x] **Step 3: essais rouges en jeu** : `aSectorWakesNearAPlayerAndSleepsAfter` ; `aHoldKeepsItActiveWithNobody` ; `aSectorIsFilledOnce` (approché, quitté, service relancé par `restartSectors()`, réapproché : même nombre d'objets) ; `aTouchedSectorIsNeverReclaimed` (un objet déplacé, retiré ou dont les données ont changé) ; `somethingAnchoredPreventsReclaim` ; `reclaimAsksTheMod` ; `aFillerThatThrowsLeavesTheSectorKnown` ; `unloadingNeverDeletes`.
- [x] **Step 4: voir échouer, implémenter, vert** : cœur `sectors`, `ObjectRegistryTest` ; jeu `SectorGameTests,ObjectGameTests`. `/space stats` dit les secteurs par état et le travail en attente ; `/space sector info` (niveau 0).
- [x] **Step 5: commit** `feat(secteurs): activité, priorités et remplissage des secteurs`.

---

### Task 5: Proximité et collisions (M08)

**Files:**
- Create: `core/collisions/{PairWatch, StepPlan}.java`, `api/spatial/{CollisionRule, CollisionResponse, ProximityWatch}.java`, `server/Collisions.java`, `bridge/AxionContacts.java`, `gametest/CollisionGameTests.java`, `core-tests/collisions/{PairWatchTest, StepPlanTest}.java`.
- Modify: `api/event/{CollisionEvent, ProximityEvent}.java`, `api/spatial/SpatialService.java`, `api/RegisterSpaceEvent.java`, `api/vessels/PilotableBody.java`, `bridge/{AxionBridge, AxionBody}.java`, `server/{SpaceServer, Flights, VesselServiceImpl, Registrations}.java`, `config/SpaceConfig.java`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: `Sweep.first`, `SpatialService.find`, `PhysicalProfile.{shape, mass, layers, hits, proximity}`, `WorkBudget`, `OrbitFit`, sonde P2 et P3.
- Produces:
  - Une paire est observée si le profil de l'une a une forme et des `hits` qui rencontrent les `layers` de l'autre. Couches implicites : le genre (`Ref.BODY`, `Ref.VESSEL`, `Ref.OBJECT`, `Ref.REGION`, `Ref.ZONE`) ; toute autre `Id` est au mod.
  - `CollisionEvent` : `first()`, `second()`, `speed()` gardés ; s'ajoutent `position()`, `normal()`, `relativeVelocity()`, `time()`, `energy() → OptionalDouble` (J ; `½ μ v²` si les masses sont connues), `source() → Source { ENGINE, AXION }`. Annulé : aucune réponse ; un choc `AXION` a déjà eu lieu, l'annuler n'arrête que ses suites.
  - `ProximityEvent` : `entering()` vrai à l'entrée, faux à la sortie (rayon + `proximity.exitMargin`).
  - `CollisionRule { Id id(); int priority(); Optional<CollisionResponse> respond(CollisionEvent event); }`, la première réponse gagne. `CollisionResponse` : `pass()`, `bounce(double restitution)`, ou `builder()` avec `.velocity(Ref, Vec3d)`, `.attach(Ref, Ref to)`, `.interrupt(Ref)` (un voyage s'arrête là), `.remove(Ref)` ; la tâche 6 ajoute `.damage(DamageRequest)`.
  - `SpatialService.setVelocity(Ref, Vec3d) → boolean` : `Free` et objet reçoivent l'orbite de `OrbitFit` ou une loi `linear` ; `Flying` incarné, une impulsion ; faux pour ce qui ne peut pas bouger (posé, garé, région, astre).
  - `SpatialService.watch(Ref, double radius, Set<Id> kinds) → ProximityWatch` (`close()`), en mémoire seulement.
  - `PilotableBody.mass() → OptionalDouble` (AxionEngine : `massProperties()`).
  - `Collisions.physical(Ref a, Ref b) → boolean` : les deux incarnés, même monde et, en monde de vol, même `FlightGrid.Cell`.

**Réglages :**

| Clé | Défaut | Rôle |
|---|---|---|
| `collisions.enabled` | `true` | coupe toute la recherche de chocs |
| `collisions.idleTicks` | 20 | dans un secteur inactif, un pas couvre ce nombre de ticks |
| `collisions.maxStepSeconds` / `.maxPieces` | 60 / 64 | un pas plus long est coupé en morceaux, au plus ce nombre |
| `collisions.maxPairsPerTick` | 4 096 | au-delà, le reste attend son tour |
| `collisions.maxBounces` | 20 | réponses de suite qui font repartir une même chose du passé ; au-delà, elle repart de maintenant |
| `collisions.pathTolerance` | 2 | quand un mod déplace lui-même un engin sans dire si c'est un trajet : de combien il peut s'écarter d'où ses vitesses le mènent, en part de ce chemin ; `0` = tout est un saut |
| `collisions.axion.minSpeed` | 0,5 (m/s) | vitesse d'approche à partir de laquelle un choc d'AxionEngine est publié ; P2 : 0 au repos, 0,42 au plus après un choc à 5 m/s |
| `collisions.axion.minImpulse` | 0 | impulsion en plus, donnée à `ContactListener.minimumImpulse()` ; aucune valeur ne sépare seule un engin posé d'un vrai choc (P2) |
| `collisions.axion.rearmTicks` | 10 | ticks sans contact avant qu'une même paire d'engins puisse être annoncée de nouveau |
| `proximity.exitMargin` | 0,05 | part du rayon ajoutée pour sortir |

**Un mod remplace :** la forme, ce qui se heurte, la réponse, chaque choc par l'événement. **Rien ne se heurte** entre deux choses accrochées l'une à l'autre (`fixed`, `Parked`, `Landed`, amarrage). Un choc est dit une fois, puis réarmé quand les deux se séparent ; ce qui naît en se touchant n'en déclenche pas.

**Chocs d'AxionEngine (sondes P2 et P3).** L'événement arrive par paire de **formes**, jusqu'à quatre par tick et par côté, et chaque côté le reçoit : le pont regroupe par paire d'**engins** et garde le plus fort du tick. Il arrive après notre tick : il est mis de côté et jugé au tick suivant, avec l'instant et la place du choc ; un engin disparu entre-temps ne fait pas d'exception. `approachSpeed` est déjà en mètres réels par seconde : aucune conversion.

**Impulsion d'un engin incarné contre une chose sans corps** (objet, station vue de l'espace, astre) : calculée d'après la réponse et donnée par `applyImpulse`, `@Temporary(until = "AxionEngine CAP-115 (forme de collision sans assembly)", reason = "un engin ne bute pas sur une forme déclarée par un mod")`.

- [x] **Step 1: essais rouges du cœur** : `aPairIsAnnouncedOnceUntilItSeparates`, `bornTouchingIsSilent`, `aHugeStepIsCutInPieces` (3 600 s → 60 morceaux ; 1e6 s → 64, `coarse` vrai), `exitNeedsTheMargin`.
- [x] **Step 2: essais rouges en jeu** :
  - `nothingDeclaredNothingWatched` : 200 objets superposés sans profil : 0 paire, 0 événement.
  - `aFastObjectHitsAStation` : 1e6 m/s contre une région de 20 m : un événement, `speed` à 1 % près.
  - `aCraftHitsAPlanetFromSpace`, `aTravellingVesselIsInterrupted` (le voyage finit à moins de 1 km du choc), `aCancelledCollisionPassesThrough`, `bounceKeepsMomentum` (deux masses connues, restitution 1 : quantité de mouvement à 1e-6 près), `aThingWithoutMassDoesNotBounce`.
  - `aTimeJumpInventsNoCollision` : `setTime` de +10 h, puis `teleport` d'un véhicule de l'autre côté d'un astre : 0 événement.
  - `aRuleThatRemovesTheOtherSideIsSafe` : la règle retire l'autre ; une troisième paire du même tick est quand même jugée.
  - `aPairChangingHandsHitsOnce` : deux engins qui se touchent pendant que leurs cases se réunissent : un seul événement.
  - `twoCraftInOneCellAreLeftToAxionEngine` : `source() == AXION`, un seul événement par choc.
  - `dockedAndParkedNeverCollide`, `proximityEntersAndLeavesOnce`, `aRolledBackMoveIsNotAPath`.
- [x] **Step 3: voir échouer, implémenter, vert** : cœur `collisions` ; jeu `CollisionGameTests,SpatialGameTests,FlightGameTests,OrbitGameTests`, puis `CollisionGameTests` avec `-PaxionOff`.
- [x] **Step 4: commit** `feat(collisions): proximité et chocs abstraits, réponse au mod`.

---

### Task 6: Intégrité, dégâts, réparation, destruction et débris (M09)

**Files:**
- Create: `core/integrity/{IntegrityRegistry, IntegrityRecord, IntegrityMath}.java`, `api/damage/{IntegrityService, Integrity, IntegrityLayout, DamageRequest, DamageReport, DamageContext, DamageRule, DestructionRule, Destruction, Debris, SpaceDamageEvent, ComponentBrokenEvent, SpaceDestructionEvent, package-info}.java`, `server/IntegrityServiceImpl.java`, `gametest/IntegrityGameTests.java`, `core-tests/integrity/IntegrityRegistryTest.java`.
- Modify: `api/spatial/{PhysicalProfile, CollisionResponse}.java`, `api/{SpaceService, RegisterSpaceEvent, VisibilityFilter}.java`, `api/client/{VesselView, ObjectView, RegionView}.java`, `core/view/{ViewCodec, ViewData, ViewSync}.java`, `network/SpaceNetwork.java` (protocole `11`), `client/ClientView.java`, `server/{SpaceServer, Visibility, VesselServiceImpl, ObjectServiceImpl, RegionServiceImpl, SpaceCommands, Registrations, ApiImpl}.java`, `config/SpaceConfig.java`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: `PhysicalProfile`, `VesselService.{wreck, repair}`, `ObjectService.{spawn, remove}`, `CachedStore.batch`.
- Produces:
  - `PhysicalProfile.builder().integrity(IntegrityLayout)` ; `IntegrityLayout.builder().component(String name, double max)` suivi de `.vital()`, `.regenerates(double perSecond, double delaySeconds)`, `.absorbsFirst(Id… kinds)`, `.axionPart(String)`. Un bouclier est un composant qui absorbe d'abord et se recharge ; le moteur ne le nomme pas.
  - `IntegrityService` : `of(Ref) → Optional<Integrity>` (composants, points, brisés), `damage(DamageRequest) → DamageReport`, `repair(Ref, String component, double points)`, `set(Ref, String, double)`, `reset(Ref)`.
  - `DamageRequest` (builder) : cible, points **ou** joules, `Id kind`, composant facultatif, source `Ref` facultative, entité auteur facultative, point d'impact facultatif, données. `DamageReport` : `Status { APPLIED, CANCELLED, NO_INTEGRITY, UNKNOWN_TARGET, DESTROYED }`, points demandés, retenus, restants, par composant.
  - Ordre : `DamageRule` par priorité (`id()`, `priority()`, `adjust(DamageContext)` : réduire, augmenter, détourner vers un autre composant) → `SpaceDamageEvent` annulable → composants → `ComponentBrokenEvent` → `DestructionRule.decide(DestructionContext) → Optional<Destruction>` → `SpaceDestructionEvent` annulable.
  - `Destruction` : `KEEP`, `WRECK`, `REMOVE`, avec `List<Debris>` ; `Debris(Id objectType, Vec3d offset, Vec3d velocity, CompoundTag data, double lifetime)`, posé avec la loi de `OrbitFit`. Par défaut, détruit = tous les composants `vital` à 0 ; véhicule → `WRECK`, objet → `REMOVE`, région → `KEEP` ; aucun débris.
  - Table `integrity`, FORMAT 1 : écrite seulement pour ce qui n'est pas intact ; points, maximum d'alors, instant d'univers du dernier coup. La recharge se **calcule** à la lecture, rien n'est réécrit. Maximum changé par le mod : la proportion est gardée. Composant disparu : gardé, sans effet.
  - `VisibilityFilter.INTEGRITY` (champ) et `default boolean thing(ServerPlayer, Ref) → true`, qui cache un véhicule, un objet, une région ou une zone.

**Réglages :**

| Clé | Défaut | Rôle |
|---|---|---|
| `damage.enabled` | `true` | coupe tous les dégâts du moteur (par monde ou par astre) |
| `damage.pointsPerMegajoule` | 1 | conversion d'une énergie en points |
| `damage.multiplier` | 1 | facteur général (par monde ou par astre) |
| `damage.maxDebris` | 32 | débris d'une destruction au plus |

**Un mod remplace :** les composants, chaque réduction, la destruction, les débris ; il annule chaque étape.

- [x] **Step 1: essais rouges du cœur** : `anIntactThingStoresNothing`, `regenerationIsComputedFromTime` (10 points par seconde après 5 s : 0 à t+5, 50 à t+10, plafonné), `aClockSetBackNeverHurts`, `absorbersTakeFirst`, `aNewMaximumKeepsTheShare`, `aVanishedComponentIsKept`, `aNewerFormatIsKept`, `aRolledBackHitIsForgotten`.
- [x] **Step 2: essais rouges en jeu** : `anUndeclaredVesselCannotBeHurt` (`NO_INTEGRITY`), `rulesRunInPriorityOrder`, `aCancelledHitChangesNothing`, `aRuleReturningNaNIsIgnored`, `aBrokenVitalComponentWrecksTheVessel`, `aDestroyedObjectLeavesItsDebris` (3 débris, vitesse de l'objet + la leur), `aRuleThatDestroysTwiceDestroysOnce`, `destructionAndDebrisAreOneBatch` (lot abandonné par un écouteur qui lève : l'objet est là, aucun débris ; puis `CommitHook` coupé : jamais les deux), `aRegionKeepsItsBlocks`, `removingAThingRemovesItsRecord`, `damageSurvivesARestart` (`restartIntegrity()`), `aMissingModKeepsTheRecord`, `aCollisionRuleCanHurt`.
- [x] **Step 3: essais rouges de l'envoi** : `theOwnerSeesTheIntegrity`, `aHiddenThingNeverReachesTheClient` (champ `INTEGRITY` refusé, puis `thing` refusé : ni valeur ni identifiant dans les octets envoyés, relevés sur la connexion simulée), `onlyChangesAreSent`.
- [x] **Step 4: voir échouer, implémenter, vert** : cœur `integrity`, `ViewCodecTest`, `ViewSyncTest` ; jeu `IntegrityGameTests,CollisionGameTests,SyncGameTests,VehicleGameTests`. `/space integrity <ref> [damage|repair|reset]` (niveau 3).
- [x] **Step 5: commit** `feat(degats): intégrité par composant, règles de mod, destruction et débris`.

---

### Task 7: Pont vers les dégâts d'AxionEngine, météorites sur un engin

**Files:**
- Create: `bridge/AxionDamage.java`, `api/vessels/{BodyImpact, BodyPart, BodyHit}.java`, `gametest/AxionDamageGameTests.java`.
- Modify: `gradle.properties` (épingle), `api/vessels/{PilotableBody, ForwardingPilotableBody}.java`, `api/meteors/MeteorVehicleHitEvent.java`, `bridge/{AxionBridge, AxionBody}.java`, `server/{MeteorFlight, IntegrityServiceImpl}.java`, `config/SpaceConfig.java`, `example/skiff/*` (entrées, si P7 le confirme), `docs/{BESOINS-AXIONENGINE, CONFIGURATION}.md`.

**Interfaces:**
- Consumes: sonde P7 ; tâches 5 et 6 ; à la nouvelle épingle `AxionApi.damage()`, `DamageService.{apply, parts, setPartHealth}`, `DamageListener.heavyDamage`, `Assembly.touchingGround()`.
- Produces, signatures définitives, avec un défaut qui dit « non » :
  - `PilotableBody.impact(BodyImpact) → boolean` ; `BodyImpact(Vec3d point, Vec3d normal, double joules, double areaSquareMetres, double massKg, Set<Kind> kinds, Optional<Entity> author)`, `Kind { SHARP, BLUNT, THERMAL, CONTINUOUS }`.
  - `PilotableBody.parts() → List<BodyPart>` (`BodyPart(String name, double health)`, de 0 à 1), `setPart(String name, double health) → boolean`.
  - `PilotableBody.raycast(Vec3d from, Vec3d to) → Optional<BodyHit>` (`BodyHit(Vec3d point, Vec3d normal, double distance, Optional<String> part, Optional<String> node, boolean approximate)` ; `part` est vide pour une definition sans pièces), déjà possible à l'épingle actuelle (A5).
  - `MeteorVehicleHitEvent.{energy(), damagePoints(), setDamagePoints(double)}`.

**Réglages :** `meteors.craftDamage` (`true`, par monde ou par astre) ; `damage.axion.link` (`AUTO` : relie les composants qui nomment une pièce ; `OFF`) ; `damage.axion.sampleTicks` (10 : relecture de la santé des pièces). **Un mod remplace :** les points d'une météorite par l'événement, le lien composant-pièce par le profil, tout le corps par `PilotableBodyDecorator`.

**Qui compte :** composant relié et engin incarné → la santé de la pièce est la vérité, recopiée chez nous toutes les `sampleTicks` et à la perte du corps, puis reposée par `setPart` quand un corps neuf apparaît. Un choc donné par `impact` ne retire **pas** aussi des points aux composants reliés. Composants non reliés : nos points seuls.

- [x] **Step 0: version validée par AxionEngine le 31/12** : api `1.0.0-20261230.203504-285` et mod `1.0.0-20261230.203504-277`, à prendre **ensemble** (master `1c1da249`). Elle contient `53bc2211`, qui cassait la prédiction des clients distants, **et** sa correction, rejouée chez eux à deux processus ; `AxionApi.damage()`, `ContentRegistrar.registerDamageListener` et `Assembly.touchingGround()` y sont (dit par AxionEngine, à confirmer par P7). Les touches de conduite sont à fournir par le mod : `InputProvider`, enregistré par `ContentRegistrar.registerInputProvider`, guide `docs/guides/addons/entrees.fr.md` de leur dépôt ; sans fournisseur, un siège garde les touches de déplacement mais perd tangage, roulis, lacet, commandes 1 à 16 et vitesses (P7) : l'exemple fournit tangage, roulis et lacet, côté client seulement. Le dépôt Maven ne garde que la dernière copie : les jars sont mis en cache dans le Gradle du mini PC. Si AxionEngine annonce plus récent d'ici là, prendre ce numéro.
- [x] **Step 1: changer l'épingle, seul, dans un commit à part.** (fait le 02/01 : api `-293`, mod `-285`, `26c86d6`) Lire les deux `maven-metadata.xml` le jour même (le dépôt ne garde que la dernière copie), garder les anciens jars du cache, puis passer : `build`, moteur, moteur `-PaxionOff`, exemple. Écarts connus d'après ADR-243 : plus aucune touche de conduite dans AxionEngine (`InputProvider` à fournir, donc à l'**exemple**), ABI et protocole changés. **Si une régression ne se corrige pas chez nous : revenir à l'épingle actuelle**, garder les signatures ci-dessus avec `@Temporary(until = "AxionEngine M6 à notre épingle", reason = "rien n'applique un impact")`, l'écrire dans « Écarts », et finir la tâche avec nos points.
- [x] **Step 2: remplacer le provisoire D5** (D20 et D22 avec) : `AxionBody.grounded()` lit `touchingGround()`, l'annotation tombe ; `aCraftThatIsNotAVehicleTakesOffAndLands` reste vert.
- [x] **Step 3: essais rouges** (`AxionDamageGameTests`) : `anImpactHurtsAPart`, `aLinkedComponentFollowsItsPart`, `aHitIsNotCountedTwice` (composant relié : perte égale à celle de la pièce, à 1 % près), `healthCrossesAWorldChange` (même santé après un passage, à 1 % près), `aDefinitionWithoutDamageUsesOurPoints`, `withoutAxionEngineOurPointsRemain` (`-PaxionOff`).
- [x] **Step 4: essais rouges des météorites** (`MeteorGameTests`) : `theNearestCraftIsHitFirst`, `aFastCraftIsNotMissed` (sonde P5 devenue essai ; trajet **relatif** entre l'ancienne et la nouvelle place de l'engin), `aMeteorHurtsByItsEnergy` (points = `½ m v² / 1e6 × pointsPerMegajoule`), `theEventChangesTheDamage`, `aCancelledHitHurtsNothing`, `aMeteorHurtsADeclaredStation`.
- [x] **Step 5: voir échouer, implémenter, vert** : jeu `AxionDamageGameTests,MeteorGameTests,IntegrityGameTests,AxionBodyGameTests,PassageGameTests`. La remarque « No damage is ever done » du réglage `meteors.impulseEfficiency` est réécrite.
- [x] **Step 6: commit** `feat(degats): impacts et santé des pièces par AxionEngine, météorites qui abîment`. Relecture indépendante avant la tâche 8.

---

### Task 8: Capteurs (M23, première moitié)

**Files:**
- Create: `core/sensors/{InverseSquareLaw, ContactBook}.java`, `api/sensors/{SensorService, SensorRequest, SensorWatch, SensorContact, SensorLaw, SensorSample, OcclusionRule, ContactGainedEvent, ContactLostEvent, package-info}.java`, `api/client/ContactView.java`, `server/SensorServiceImpl.java`, `gametest/SensorGameTests.java`, `core-tests/sensors/ContactBookTest.java`.
- Modify: `api/spatial/PhysicalProfile.java`, `api/{SpaceService, RegisterSpaceEvent}.java`, `api/client/ClientSpace.java`, `server/{SpaceServer, Visibility, Registrations, ApiImpl}.java`, `network/SpaceNetwork.java` (protocole `12`), `client/ClientView.java`, `config/SpaceConfig.java`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: `SpatialService.{find, blocked}`, `WorkBudget`, `Visibility.Sight.sees(Ref)`, `poseOf(Ref, time)`.
- Produces:
  - `PhysicalProfile.builder().signature(Id channel, double strength)`. Canaux et unités au mod ; la documentation propose W et W/m².
  - `SensorRequest` (builder) : observateur `Ref`, canal, sensibilité, portée maximale, cône facultatif (`Vec3d axis`, demi-angle), genres, `occluded(boolean)`, `delayed(boolean)`, intervalle en ticks, `sharedWith(Predicate<ServerPlayer>)`.
  - `SensorService` : `scan(SensorRequest) → List<SensorContact>`, `watch(SensorRequest) → SensorWatch` (`contacts()`, `close()`), `lineOfSight(SpacePos, SpacePos) → boolean`, `knownTo(ServerPlayer, Ref) → boolean` (vrai si un guet partagé avec ce joueur la tient : à appeler depuis `visibleTo` ou un `VisibilityFilter`).
  - `SensorContact(Ref ref, double level, SpacePos seenAt, double seenTime, boolean live)` ; `level` ∈ [0 ; 1].
  - `SensorLaw { Id id(); double level(SensorSample sample); }` ; par défaut `eriniumspace:inverse_square` : reçu = `force / d²`, niveau = `min(1, reçu / sensibilité)`, 0 au-delà de la portée. Il y a contact à partir de `sensors.minLevel`.
  - `OcclusionRule { Id id(); boolean blocks(SpacePos from, SpacePos to, Ref observer, Ref target); }` s'ajoute aux astres, toujours des boules.
  - `ClientSpace.contacts() → Collection<ContactView>`.

**Réglages :**

| Clé | Défaut | Rôle |
|---|---|---|
| `sensors.law` | `eriniumspace:inverse_square` | par monde ou par astre |
| `sensors.minLevel` | 1 | niveau à partir duquel il y a contact |
| `sensors.minIntervalTicks` | 10 | aucun guet n'est refait plus souvent |
| `sensors.memorySeconds` | 30 | un contact perdu reste, `live = false`, pendant ce temps d'univers |
| `sensors.maxContacts` | 256 | par guet ; les plus forts d'abord |

**Un mod remplace :** la loi, l'occlusion, les signatures (furtivité = signature réduite par une `PhysicalProfileRule`), ce qui se voit.

- [ ] **Step 1: essais rouges du cœur** : `twiceTheDistanceQuartersTheSignal`, `beyondTheRangeIsNothing`, `aLostContactIsRememberedThenForgotten`, `theStrongestAreKept`.
- [ ] **Step 2: essais rouges en jeu** : `aPlanetHidesAShip` puis `itComesBackOnTheOtherSide` (orbite, temps accéléré : un `ContactLostEvent`, un `ContactGainedEvent`) ; `aGroundStationSeesTheSkyOnly` ; `theConeLimitsTheView` ; `aStealthRuleHidesAShip` ; `aDelayedContactShowsTheOldPlace` (objet à 3e8 m : place d'il y a 1 s, à 1 % près) ; `aLawThatThrowsSeesNothing` ; `anObserverThatDisappearsClosesItsWatch` ; `nothingAcrossSystems` ; `aWatchWaitsItsBudget` (200 guets, budget de 0,1 ms : tous servis, aucun perdu).
- [ ] **Step 3: essais rouges de l'envoi** : `aHiddenThingNeverReachesTheClient` (guet partagé avec un joueur à qui `thing` cache la cible) ; `aPlayerOutsideThePredicateGetsNothing` ; `aContactGivesNoIdentityByItself` (le client reçoit un numéro de contact, sa place et son niveau ; la `Ref` seulement si `Sight.sees` l'accepte).
- [ ] **Step 4: voir échouer, implémenter, vert** : cœur `sensors` ; jeu `SensorGameTests,SyncGameTests`.
- [ ] **Step 5: commit** `feat(capteurs): signatures, portée, occlusion et guets, filtrés par le serveur`.

---

### Task 9: Communication — balises, réseaux, délai (M23, seconde moitié)

**Files:**
- Create: `core/comms/{Mailbox, RelayRegistry, ShortestDelayRouter}.java`, `api/comms/{CommsService, Transmission, TransmissionRequest, Relay, RelayRequest, Router, Route, TransmissionSendEvent, TransmissionReceivedEvent, TransmissionLostEvent, package-info}.java`, `server/CommsServiceImpl.java`, `gametest/CommsGameTests.java`, `core-tests/comms/{MailboxTest, RouterTest}.java`.
- Modify: `api/{SpaceService, RegisterSpaceEvent}.java`, `server/{SpaceServer, Registrations, ApiImpl, SpaceCommands}.java`, `config/SpaceConfig.java`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: `SensorService.lineOfSight`, `SpatialService.distance`, `CachedStore.batch`.
- Produces:
  - `RelayRequest` : `Ref at`, `Id network`, portée, canaux, propriétaire facultatif, données. `CommsService.{addRelay(RelayRequest) → Relay, removeRelay(UUID), relays(Id network)}`. Une balise est un relais qui émet : `RelayRequest.beacon(double everySeconds, CompoundTag payload)`.
  - `TransmissionRequest` : source `Ref`, destination `Ref` **ou** `Id network` **ou** toutes choses à moins de N mètres, canal, contenu `CompoundTag`, puissance. `CommsService.send(TransmissionRequest) → Status { SENT, NO_ROUTE, CANCELLED, TOO_LARGE, TOO_MANY }`.
  - `Router { Id id(); Optional<Route> route(TransmissionRequest, Collection<Relay>, CommsContext) }` ; par défaut `eriniumspace:shortest_delay` (Dijkstra sur la distance, sauts limités à la portée et à la ligne de vue).
  - `TransmissionReceivedEvent(Ref receiver, Transmission)`, `TransmissionLostEvent(Transmission, Reason { RECEIVER_GONE, OUT_OF_REACH, EXPIRED })` ; livrés aux mods du **serveur** : aucun contenu n'est envoyé à un client par le moteur.
  - Tables `relays` et `transmissions`, FORMAT 1 ; à l'échéance, un destinataire qui s'est éloigné reçoit plus tard (`comms.maxRetries` reports au plus). Un relais dont le support disparaît est retiré dans le même lot.

**Réglages :**

| Clé | Défaut | Rôle |
|---|---|---|
| `comms.signalSpeed` | 299 792 458 (m/s) | 0 : instantané |
| `comms.router` | `eriniumspace:shortest_delay` | la règle de chemin |
| `comms.maxHops` / `comms.maxRelays` | 16 / 1 024 | par message / par réseau |
| `comms.maxPending` / `comms.maxBytes` | 10 000 / 8 192 | messages en route / taille d'un contenu |
| `comms.maxRetries` | 8 | reports d'un message dont le destinataire s'est éloigné ; 0 = sans limite |
| `comms.deliveriesPerTick` | 64 | au-delà, le tick suivant |
| `comms.crossSystemDelay` | `true` | entre deux systèmes : délai d'après `Universe.lightYears`, sans ligne de vue |

**Un mod remplace :** le chemin, chaque départ et chaque arrivée, les relais.

- [ ] **Step 1: essais rouges du cœur** : `messagesComeInArrivalOrder`, `aRestartKeepsTheMessages`, `aRolledBackSendIsForgotten`, `theFastestPathWins`, `hopsAreBounded`, `aLoopOfRelaysEnds`.
- [ ] **Step 2: essais rouges en jeu** : `lightTakesItsTime` (3e8 m : reçu après 1 s d'univers ± un tick, temps ×1 puis ×100) ; `aPlanetCutsTheLink` puis `aRelayGoesAround` ; `anInstantSettingArrivesNextTick` ; `aReceiverRemovedOnTheWayIsLostOnce` ; `aJumpInTimeDeliversPaced` (200 messages échus : 64 par tick) ; `aBeaconRepeatsWithoutPilingUp` (une heure sautée : une émission, pas 3 600) ; `tooLargeOrTooManyIsRefused` ; `aRelayDiesWithItsVessel` ; `aRouterThatThrowsLosesNothing` (repli sur la règle du moteur).
- [ ] **Step 3: voir échouer, implémenter, vert** : cœur `comms` ; jeu `CommsGameTests`. `/space comms relays|pending` (niveau 3).
- [ ] **Step 4: commit** `feat(communication): messages retardés, relais et balises persistants`.

---

### Task 10: Combat (logique seule), mort et réapparition (M10)

**Files:**
- Create: `core/combat/Intercept.java`, `api/combat/{CombatService, WeaponType, ShotRequest, Shot, ShotHit, ShotOutcome, LockRequest, TargetLock, LockRule, ShotEvent, LockEvent, package-info}.java`, `api/respawn/{RespawnRule, RespawnPlace, SpaceDeathEvent, package-info}.java`, `api/client/ShotView.java`, `server/{CombatServiceImpl, Respawns}.java`, `gametest/{CombatGameTests, RespawnGameTests}.java`, `core-tests/combat/InterceptTest.java`.
- Modify: `api/{SpaceService, RegisterSpaceEvent}.java`, `api/client/ClientSpace.java`, `server/{SpaceServer, Registrations, ApiImpl, Transits}.java`, `network/SpaceNetwork.java` (protocole `13`), `client/ClientView.java`, `config/SpaceConfig.java`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: `Sweep.first`, `SpatialService.find`, `IntegrityService.damage`, `PilotableBody.{raycast, impact}`, `SensorService`, sonde P6.
- Produces:
  - `WeaponType` : `id()`, `mayFire(ShotRequest) → boolean`, `hit(ShotHit) → ShotOutcome { STOP, PIERCE, IGNORE }`, `motion(Shot) → Optional<Anchor>` (guidage), `visibleTo(ServerPlayer, Shot)`. Enregistré par `RegisterSpaceEvent.weapon`. Le moteur n'en a aucun.
  - `ShotRequest` (builder) : tireur `Ref`, départ, direction, vitesse (absente : rayon instantané), portée, rayon, durée, `DamageRequest` modèle, joules et masse facultatifs, données. La vitesse du tireur s'ajoute.
  - `CombatService` : `fire(Id weapon, ShotRequest) → Optional<Shot>`, `shots()`, `cancel(UUID)`, `aim(SpacePos from, Vec3d ownVelocity, Ref target, double shotSpeed) → Optional<Vec3d>`, `lock(LockRequest) → TargetLock` (`progress()`, `held()`, `close()`), `locksOn(Ref)`.
  - `LockRule { Id id(); double progress(TargetLock lock, double seconds); }` ; par défaut `eriniumspace:sensor_lock` : avance tant qu'un guet tient la cible, retombe à 0 quand il la perd.
  - `Intercept.direction(Vec3d relativePosition, Vec3d relativeVelocity, double speed) → Optional<Vec3d>` : plus petite racine positive ; vide si la cible est trop rapide.
  - Ordre d'un coup : balayage **relatif** (déplacement du tir moins celui de la cible) → sur un engin incarné, `raycast` d'AxionEngine pour la pièce exacte (une réponse `approximate` ne juge que la boîte et donne de faux coups au but, P4 : elle vaut « inconnu », notre forme simple tranche) → `ShotEvent` annulable → `WeaponType.hit` → dégât. Un tir qui perce ne touche pas deux fois la même chose ; le tireur est épargné tant que le tir n'est pas sorti de sa forme.
  - `SpaceDeathEvent(ServerPlayer, Optional<UUID> vessel, Optional<Pose> place, DamageSource)` à la mort dans un monde de vol, à bord d'un véhicule ou dans une région ancrée. Le véhicule et la place se lisent **avant** que `SpaceServer.died` ne fasse descendre le mort (P6).
  - `RespawnRule { Id id(); int priority(); Optional<RespawnPlace> place(ServerPlayer, SpaceDeathEvent death); }` ; `RespawnPlace` : `world(WorldPos, float yaw)`, `region(UUID)`, `vessel(UUID)` (à bord). Demandée seulement après un `SpaceDeathEvent`. Un lieu devenu impossible au clic : règle suivante, puis lit, puis point d'apparition.
  - `ClientSpace.shots() → Collection<ShotView>` : départ, vitesse et instant ; le client calcule la place.

**Réglages :**

| Clé | Défaut | Rôle |
|---|---|---|
| `combat.enabled` | `true` | par monde ou par astre |
| `combat.maxShots` / `combat.maxShotsPerShooter` | 4 096 / 256 | tirs en vol |
| `combat.maxShotSeconds` | 120 | durée d'un tir, au plus |
| `combat.lockRule` | `eriniumspace:sensor_lock` | verrouillage |
| `respawn.rules` | `true` | coupe les règles de réapparition des mods |

**Un mod remplace :** l'arme, le vol du projectile, l'effet, le verrouillage, le bouclier (composant ou `DamageRule`), le lieu de réapparition.

- [ ] **Step 1: essais rouges du cœur** : `aStillTargetIsAimedStraight`, `aCrossingTargetIsLed` (rencontre à 1e-6 près), `aFasterTargetCannotBeReached`, `badNumbersGiveNothing`.
- [ ] **Step 2: essais rouges du combat** : `aBeamHurtsTheFirstThing`, `aProjectileCrossesNothing` (2e5 m/s, cible de 2 m), `twoThingsOrbitingTogetherAreHitRight` (tireur et cible à 30 km/s dans le même sens : touche), `aPiercingShotHitsEachOnce`, `theShooterIsSpared`, `aShieldTakesItFirst`, `aCraftInAWorldIsHitOnItsPart` (`-PaxionOff` : sur la forme simple), `aLockNeedsTheSensor` (perdu derrière un astre), `aCancelledShotDoesNothing`, `tooManyShotsAreRefused`, `aWeaponThatThrowsLosesItsShotOnly`, `shotsDoNotSurviveARestart`, `aTimeJumpEndsTheShots`.
- [ ] **Step 3: essais rouges de la réapparition** : `withoutRulesTheBedWins`, `aRuleSendsBackToAStation`, `aLostVesselFallsBackToTheNextRule`, `theDeathEventKnowsTheVessel`, `twoRulesFollowTheirPriority`, `respawnInAnUnloadedWorldReopensIt`.
- [ ] **Step 4: essais rouges de l'envoi** : `aHiddenThingNeverReachesTheClient` (tir d'un véhicule caché : ni tireur ni cible dans les octets), `shotsAreSentOnce` (un envoi au départ, un à la fin).
- [ ] **Step 5: voir échouer, implémenter, vert** : cœur `combat` ; jeu `CombatGameTests,RespawnGameTests,IntegrityGameTests,SensorGameTests`.
- [ ] **Step 6: commit** `feat(combat): tirs, visée, verrouillage et réapparition, sans aucune arme`. Relecture indépendante avant la tâche 11.

---

### Task 11: Exemple, mesures, passes complètes, documentation et film

**Files:**
- Create: `example/common/Hulls.java` (profils), `example/server/{Radars, Beacons, Guns, Crashes}.java`, `space-example/src/film/java/fr/eriniumgroup/space/example/film/PhysiqueAbstraite.java`, `space-example/src/gametest/java/fr/eriniumgroup/space/example/gametest/AbstractPhysicsExampleGameTests.java`.
- Modify: `example/{ShapeCheck, common/Declarations, server/Commands}.java`, `space-example/src/film/…/Scenarios.java`, `docs/{MODDING, CONFIGURATION, CHOIX-A-VALIDER, BESOINS-AXIONENGINE}.md`, `docs/api/README.md`, `docs/AUDIT-API-LIMITES.md`, `docs/superpowers/plans/2026-12-17-feuille-de-route.md`, `tasks/{todo, lessons}.md`.

**Interfaces:**
- Consumes: uniquement l'API publique des tâches 3 à 10 (`ShapeCheck` compile chaque type au moins une fois).
- Produces: la preuve que l'API suffit, sans rien ajouter au moteur.

- [ ] **Step 1: exemple**, deux ou trois variantes par fonction : formes (boule, capsule, coque composée) ; réponses à un choc (rebond, arrêt du voyage, destruction en débris) ; intégrité (coque seule, coque et bouclier qui se recharge, station qui ne casse pas) ; capteurs (radar à cône, infrarouge tout autour, vaisseau furtif) ; messages (direct retardé, par relais derrière une lune, balise) ; tirs (rayon, obus avec visée, missile guidé) ; réapparition (station, vaisseau). Un essai par variante.
- [ ] **Step 2: mesures** (`-Pmeasure=1`, `-Sensible`, seules sur la machine), chacune avec le nombre de fois où le travail a eu lieu, la médiane et le 99ᵉ centile : M1 à M3 refaites ; requête de 10 km et rayon de 1e12 m avec 1 000, 10 000 et 50 000 choses ; tick complet avec 1 000 choses à forme dont 100 paires proches ; 100 guets ; 1 000 tirs ; 10 000 messages en route ; octets par seconde et par joueur ; démarrage et taille sur le disque avec 50 000 objets et 10 000 enregistrements d'intégrité. Corriger les défauts des réglages d'après ces chiffres et le dire. **Ce qui dépasse 2 ms par tick** : corrigé ici, ou consigné avec son chiffre pour le lot 7.
- [ ] **Step 3: passes complètes**, dans cet ordre, une à la fois : `build listTemporary --rerun-tasks` ; moteur ; moteur `-PaxionOff` ; `-Palone` ; exemple ; exemple `-PaxionOff`. Lire chaque `All N required tests passed`. Un essai hors périmètre qui tombe se rejoue seul (`-Prepeat=10`) sur la base avant d'être imputé au lot.
- [ ] **Step 4: documentation** : `MODDING.md` (une section par service, en anglais, et « Limits »), `CONFIGURATION.md` relu contre `SpaceConfig`, choix 71 à 87 recopiés, lignes L09, L64, M08, M09, M10, M23 et M28 de l'audit mises à jour, compte des `@Temporary` (`listTemporary`) dans `todo.md`.
- [ ] **Step 5: film** `Lot 5 - Physique abstraite.mp4` (scénario `-PfilmScenario=physique`, passage seul) : chaque fonction avec ses 2 ou 3 variantes et la mention « il y en a d'autres ». La conduite du skiff avec les nouvelles entrées s'y vérifie sur un vrai client. Copié dans `C:\Users\killi\Videos\Erinium Space\` : le dossier a **déjà 10 vidéos** au 31/12, la plus ancienne part après vérification de la nouvelle. Images brutes, brouillons et plan de montage supprimés, place libérée dite.
- [ ] **Step 6: commit** `feat(exemple): physique abstraite, mesures et documentation du lot 5` ; relecture indépendante de tout le lot.

---

## Ordre et dépendances

`1 → 2 → 3 → 4 → 5 → 6 → 7 → 8 → 9 → 10 → 11`. Le dépôt reste vert à chaque étape. 3 ne change aucun comportement (mêmes réponses, plus vite). 4 passe avant 5 parce que les chocs suivent le budget des secteurs. 7 change l'épingle **après** la logique, pour qu'un échec ne bloque rien. 8 passe avant 10 (le verrouillage lit les capteurs) ; 9 ne sert à aucune autre et peut glisser après 10. Relectures indépendantes après 3, 7, 10 et 11.

## Ce qui attend AxionEngine

**`@Temporary`** : 8 aujourd'hui (D5, D6, M11, CAP-66, D17, D20, D22, cabine de l'exemple). Ce lot en retire un (D5, tâche 7) et en ajoute un (CAP-115, tâche 5) : **8 à la fin**. Si l'épingle ne peut pas bouger : 10 (D5 reste, « M6 à notre épingle » s'ajoute). D6 reste provisoire dans les deux cas : la nouvelle API dit qui attache et laisse juger une détache, mais pas qu'une attache est rétablie (ADR-243, D9).

**Questions**, à ajouter à `docs/BESOINS-AXIONENGINE.md` à la tâche 7, après les réponses des sondes :

| n° | Question |
|---|---|
| **D23** | retirée : P3 a tranché, `approachSpeed` est en mètres réels par seconde |
| **D24** | Est-il possible de donner la santé des pièces d'un engin **à son apparition** (dans `Launch`, par exemple), pour qu'un véhicule abîmé pendant qu'il n'existait dans aucun monde n'apparaisse pas intact un instant ? |
| **D25** | Est-il possible qu'un `DamageListener` déclare son propre seuil pour `heavyDamage`, comme `ContactListener.minimumImpulse()`, au lieu du seul `damage.log_threshold_energy` du serveur ? |
| Rappel S8 / CAP-115 | Est-il possible, avant M13, qu'un engin bute sur une forme simple posée par un mod (boule, capsule, boîte), sans blocs ni assembly ? |

## Ce que le lot laisse

| Lot | Reste |
|---|---|
| 6 | planificateur général (`Scheduler`) : la boîte aux messages de la tâche 9 pourra s'y poser sans changer l'API ; pilotes non joueurs qui évitent les obstacles et combattent avec ces services ; masse calculée d'après la cargaison (`PhysicalProfile.mass` est dite par le mod) ; énergie et munitions |
| 7 | contacts, tirs et intégrité dans le réseau différentiel par distance ; index et chocs sur plusieurs cœurs ; objets lus du disque à la demande si la mesure à 50 000 le réclame ; compteurs par système |
| 8 | bords d'une surface (`BorderCrossEvent`, toujours jamais publié) ; ligne de vue au sol qui suit la courbure et le relief |
| 9 | arrêt physique d'un engin sur un objet ou une station vue de l'espace (CAP-115) ; pièces détachées devenues débris (leur M7) ; capture d'un engin (leur M10) |

## Écarts à l'exécution

### Sondes de la tâche 1

Jouées le 31/12 sur le mini PC, seules (`-Sensible`), avec l'épingle actuelle (api `-263`, mod `-256`) : `SpatialProbeGameTests,SpatialMeasureGameTests -Pmeasure=1`, 11 essais, `All 11 required tests passed`. La dernière colonne propose ; rien du plan n'a été réécrit.

| Sonde | Ce qui a été vu | Pour la suite |
|---|---|---|
| P1 | déjà réglée avant ce lot (`96bf91a`) : un rayon infini rend tous les objets sans geler | défaut 1 clos |
| P2 | Deux caisses de 30 kg : 1 événement par côté, impulsion 72,4 N·s à 4,64 m/s et 781 N·s à 49,0 m/s. Deux voitures de 355 kg : 722 N·s à 4,65 m/s puis des contacts pendant 6 ticks de plus ; 9 077 N·s à 48,7 m/s, puis 8 ticks de plus, jusqu'à **4 événements par côté dans un même tick**. Fil du serveur, après le tick de l'espace. **Au repos** : 1 événement par tick sans fin (200 en 200 ticks), impulsion = masse × g ÷ 60 (4,9 N·s pour 30 kg, 55,6 N·s pour 340 kg), vitesse d'approche 0,0000 m/s ; aucun pour un engin sur roues | un seuil d'**impulsion** ne sépare pas un engin lourd posé (55,6) d'une caisse lancée à 5 m/s (72,4) : proposer un seuil de vitesse d'approche. Le choc du tick N se traite au tick N+1 |
| P3 | `approachSpeed` est en **mètres réels par seconde** : à l'échelle 20, 231,94 pour un engin à 231,94 m/s qui ne parcourait que 0,58 bloc par tick deux ticks plus tôt. L'échelle retombe à 1 avant le contact, vu dans les trois chocs à l'échelle 20 et conforme aux sources de l'épingle ; avec les distances d'une zone de vol (2 000 et 4 000), le choc est identique à celui de l'échelle 1 | aucune conversion dans le pont ; D23 n'a plus lieu d'être |
| P4 | Le rayon rend la pièce (`chassis`, `caisse`) et le node ; une definition sans pièces ne rend que le node. Réponse approchée après 23 à 100 rayons par tick sur la voiture (médiane 43), 181 à 544 sur la coque seule (332), 159 à 694 sur la caisse (310). Approchée, elle n'a ni pièce ni node et ne juge que la boîte : **un rayon qui manque la voiture en traversant sa boîte est dit touché, 200 ticks sur 200** | une réponse approchée ne vaut pas un coup au but ; le budget (1 ms par tick) est commun à tous les mods |
| P5 | Défaut 2 confirmé : à 100 blocs par tick, 90 météorites à moins de 4 blocs du trajet, **9 chocs publiés**, ceux des places de fin de tick ; pareil pour un engin d'AxionEngine et pour un corps fourni par un mod | tâche 7 comme prévu |
| P6 | Ordre : `LivingDeathEvent`, `LivingDropsEvent`, puis au clic `Clone`, `EntityJoinLevelEvent`, `PlayerRespawnEvent`. Une téléportation vers un autre monde dans le dernier tient (relu 1 et 60 ticks après), et l'on peut s'y asseoir dans un engin. Le client reçoit deux mondes de suite. Forge 47.4.23 n'a pas d'événement qui choisisse la place avant. Joueurs simulés : aucun vrai client | F1 confirmé. Notre `died` descend le mort de son véhicule **pendant** `LivingDeathEvent` : lire le véhicule avant |
| P7 | api `-285` et mod `-277` : `AxionApi.damage()`, `DamageService`, `DamageListener`, `Assembly.touchingGround()`, `PhysicsService.{sweep, overlap}`, `InputProvider` et `registerInputProvider` présents. Rien de ce que nous employons n'a disparu (66 types, 245 membres) et aucune interface n'a reçu de méthode abstraite. Sans fournisseur, un siège reçoit toujours les touches de déplacement ; manquent les commandes 1 à 16, les vitesses, tangage, roulis, lacet, regard libre | la tâche 7 peut déplacer l'épingle ; l'exemple fournit tangage, roulis et lacet |

### Mesures de départ

Médianes en microsecondes, premier passage puis second (200 relevés chacun, après 2 000 appels de chauffe, ou 15 s de chauffe quand c'est plus long). Un tick dure 50 000 µs.

| M1, astres d'un même système | 10 | 100 | 1 000 | 10 000 (chauffe de 237 à 265 appels) |
|---|---|---|---|---|
| `dominantBodyAt` au centre de l'étoile | 73,5 / 19,0 | 470 / 476 | **6 206 / 6 138** | 57 871 / 57 679 |
| hors de toute influence | 40,1 / 40,2 | 472 / 469 | 6 394 / 6 181 | 57 871 / 58 183 |
| sur une lune, même instant redemandé | 44,9 / 38,5 | 441 / 440 | 5 764 / 5 786 | 54 488 / 54 140 |
| lois calculées par appel (centre) | 27 | 288 | 2 898 | 28 998 |
| `poseOf` d'une lune (3 lois) | 4,46 / 4,54 | 4,87 / 4,84 | 5,20 / 5,25 | 5,28 / 5,15 |

| M2 | `Motions.at` | loi rendue par `Motions.compile` |
|---|---|---|
| `fixed` | 4,60 / 4,32 | 0,47 / 0,67 |
| `kepler` | 9,03 / 9,00 | 1,17 / 1,14 |
| `hyperbolic` | 21,6 / 10,6 | 1,14 / 2,33 |

| M3 | 1 000 | 10 000 |
|---|---|---|
| objets fixes, 10 km (10 puis 100 trouvés) | 165 / 99,8 | 1 053 / 1 053 |
| objets fixes, tout le système | 7 898 / 7 962 | 83 925 / 83 810 |
| objets en orbite, 10 km (10 puis 100 trouvés) | 13 102 / 13 116 | 136 164 / 136 624 |
| objets en orbite, tout le système | 13 155 / 13 332 | 137 071 / 137 692 |
| `ZoneService.at`, zones fixes, dedans puis dehors | 277 / 207 puis 215 / 214 | non demandé |
| `ZoneService.at`, zones en orbite, dedans puis dehors | 1 099 / 1 240 puis 1 225 / 895 | non demandé |

Chauffe plus courte que 2 000 appels, faute de temps : à 1 000 objets, environ 1 800 appels (fixes, tout le système) et 1 080 (en orbite) ; à 10 000 objets, 200 appels pour ces trois mêmes lignes.

### Mesures après la tâche 3

Même protocole, même machine, seules (`-Sensible`), code du commit. Avant → après, médianes en microsecondes, premier passage puis second.

| M1, astres d'un même système | 10 | 100 | 1 000 | 10 000 |
|---|---|---|---|---|
| `dominantBodyAt` au centre de l'étoile | 73,5 / 19,0 → 1,73 / 2,04 | 470 / 476 → 4,83 / 2,62 | 6 206 / 6 138 → **13,1 / 7,83** | 57 871 / 57 679 → 119 / 119 |
| hors de toute influence | 40,1 / 40,2 → 0,13 / 0,48 | 472 / 469 → 0,18 / 0,38 | 6 394 / 6 181 → 3,75 / 3,78 | 57 871 / 58 183 → 85,7 / 77,7 |
| sur une lune | 44,9 / 38,5 → 27,5 / 27,9 | 441 / 440 → 21,7 / 24,0 | 5 764 / 5 786 → 17,0 / 17,2 | 54 488 / 54 140 → 215 / 173 |
| lois calculées : centre, dehors, sur une lune | 27 au centre → 1, 0, 3 | 288 → 1, 0, 5 | 2 898 → 1, 0, 3 | 28 998 → 1, 0, 9 |
| `poseOf` d'une lune (code inchangé) | 4,46 / 4,54 → 10,1 / 6,53 | 4,87 / 4,84 → 5,18 / 5,25 | 5,20 / 5,25 → 5,67 / 5,63 | 5,28 / 5,15 → 5,85 / 5,85 |

| M2 | `Motions.at` | loi rendue par `Motions.compile` |
|---|---|---|
| `fixed` | 4,60 / 4,32 → 2,38 / 4,57 | 0,47 / 0,67 → 0,31 / 0,68 |
| `kepler` | 9,03 / 9,00 → 10,5 / 5,25 | 1,17 / 1,14 → 1,81 / 1,68 |
| `hyperbolic` | 21,6 / 10,6 → 28,7 / 11,3 | 1,14 / 2,33 → **3,33 / 3,26** |

La tâche 3 ne change pas ces lois : l'écart de `hyperbolic` vient du solveur affiné par la tâche 2, repris depuis (voir « Écarts à l'exécution ») ; le reste est l'écart d'un lancement à l'autre.

| M3 | 1 000 | 10 000 |
|---|---|---|
| objets fixes, 10 km (10 puis 100 trouvés) | 165 / 99,8 → 59,4 / 33,6 | 1 053 / 1 053 → 98,0 / 93,9 |
| objets fixes, tout le système | 7 898 / 7 962 → 941 / 908 | 83 925 / 83 810 → 14 418 / 22 204 |
| objets en orbite, 10 km (10 puis 100 trouvés) | 13 102 / 13 116 → **21,1 / 20,8** | 136 164 / 136 624 → **285 / 253** |
| objets en orbite, tout le système | 13 155 / 13 332 → 1 590 / 1 591 | 137 071 / 137 692 → 22 808 / 21 465 |
| `ZoneService.at`, zones fixes, dedans puis dehors | 277 / 207 puis 215 / 214 → 22,6 / 18,0 puis 6,10 / 2,76 | non demandé |
| `ZoneService.at`, zones en orbite, dedans puis dehors | 1 099 / 1 240 puis 1 225 / 895 → 21,2 / 11,3 puis 5,75 / 4,53 | non demandé |

| M4 (nouvelle), 10 000 choses, 200 ticks | fixes | en orbite |
|---|---|---|
| entretien de l'index par tick | 28,5 | **2 922** (5,8 % d'un tick, 500 choses rangées de nouveau par tick) |
| première recherche d'un tick, 10 km, rien à cet endroit | 29,3 | 10,4 |
| toute première recherche, qui range tout (une fois) | 236 500 | 336 900 |

L'entretien n'existe qu'après la première recherche et se divise par `spatial.refreshTicks` (déduit du code, non mesuré). La toute première recherche coûte 42 et 33 ms à 1 000 choses.

### Décision L64

À 1 000 astres, `dominantBodyAt` coûte **6 206 µs** par appel pour un seuil de 50 µs : la tâche 3 fait **les deux** corrections, astres triés et poses gardées par instant. Le tri seul ne changerait rien au centre de l'étoile ni dehors : aucun astre plus proche ne contient le point, donc toutes les places sont calculées. Pour refaire M1, séparer la première question d'un instant (lignes « centre » et « hors de toute influence », où le temps avance) de la question reposée (ligne « sur une lune ») : les poses gardées n'accélèrent pleinement que la seconde. La première calculerait encore une loi par astre, 1 000 au lieu de 2 898 (déduit du code, à mesurer).

**Après la tâche 3** : le premier temps suffit. À 1 000 astres, la première question d'un instant coûte 13,1 µs (7,8 µs au second passage), sous le seuil de 50 µs : les poses ne sont pas gardées d'un appel à l'autre, et `aPoseIsComputedOncePerInstant` n'a pas lieu d'être.

### Décisions prises après la tâche 1

- **Chocs d'AxionEngine** : seuil de vitesse (`collisions.axion.minSpeed`) et non d'impulsion ; regroupés par paire d'engins ; jugés au tick suivant ; réarmés après `rearmTicks`.
- **L64** : plutôt que de garder d'abord les poses, écarter sans calcul les astres dont l'orbite ne peut pas passer par le point (`MotionType.distance`). Cela vaut aussi pour la première question d'un instant, que les poses gardées laisseraient à environ 2 ms. Les poses gardées ne viennent qu'après, si la mesure le demande.
- **D23** retirée. **`approximate`** d'un rayon vaut « inconnu ». **`BodyHit`** gagne `node`.
- Trois nombres écrits en dur deviennent réglables : `sectors.climbAfterTicks`, `comms.maxRetries`, nombre d'avancées de `Sweep.first`.

### Tâche 2

Aucune signature de l'énoncé n'a changé. Ce qui s'y ajoute ou s'en écarte :

- **Ajouts publics** : `Motion.hyperbolic(…)` (`OrbitFit` en a besoin, et seules `fixed` et `kepler` avaient leur fabrique), `Sweep.between(from, to)` (l'écart de deux places sans débordement ; un index écrit par un mod en a besoin), `Sweep.STEPS` (32, le défaut), `SpaceShapes.FARTHEST` (1e75 m, ce qu'un `double` sait élever à la puissance quatre), `SpatialIndexFactory.{FRAMES, LINEAR}`, `DistanceRange.ANY`. `Sweep.distance` rend `+∞` entre deux systèmes.
- **Fichiers internes en plus** : `core/spatial/{Vectors, Gjk}`, `core/spatialindex/{Search, BuiltInFactory}`. `Search` porte la comparaison commune aux deux index : ils rendent le même ensemble, pas seulement un ensemble suffisant.
- **« 4 `ulp` par boîte » ne suffit pas** : l'arrondi vient aussi de la distance entre la recherche et le repère, que la boîte ne connaît pas. La marge est prise au moment de la question, sur tous les nombres qui y entrent (2⁻⁴⁸ pour une chose, 2⁻⁴⁵ pour ce qui en contient d'autres). Mise à zéro, `framesAgreesWithLinear` échoue.
- **Rayon d'un repère** : au lieu de seulement grandir jusqu'à une reconstruction, il est refait quand ce qu'il porte dépasse le rayon annoncé ou n'en remplit plus la moitié. Il n'y a pas de reconstruction.
- **`Sweep.first` sans limite de pas** s'arrête quand le produit de l'écart et de la vitesse d'approche n'est plus divisé par deux (la théorie donne quatre), et non quand `t` ne change plus : la fin est garantie, même avec une forme de mod qui se contredit.
- **Loi `hyperbolic`** : son équation était résolue à 1e-12 près en valeur absolue, ce qui décalait la place d'un cent-millième près de la vitesse de libération. Elle l'est maintenant jusqu'au dernier chiffre. Une place déjà enregistrée peut changer d'un arrondi, et de cet écart près de la vitesse de libération.
- **`OrbitFit` à la vitesse de libération** : aucune des deux lois ne sait écrire une parabole. À moins d'un millionième (en énergie), la vitesse est poussée vers l'hyperbole, d'un demi-millionième au plus (jusqu'à 1e9 m de l'astre ; plus loin, voir ci-dessous).

Après la relecture indépendante (tour 1) :

- **La formule d'avancée de l'énoncé était fausse** : elle visait l'écart nul et sautait la zone où les formes « se touchent » dès que la tolérance n'était plus minuscule (un passage sur quatre oublié à 100 m), et un pas qui finissait à moins de la tolérance n'annonçait rien. Le but est maintenant à un millième sous la tolérance, et la fin du pas est regardée elle-même. Garanti : tout pas pendant lequel l'écart descend à 99,9 % de la tolérance a un contact ; entre 99,9 et 100 %, l'un ou l'autre.
- **`Gjk` cherche ses faces par axes perpendiculaires** et non plus par produits vectoriels, dont l'erreur se multipliait par la longueur d'une forme sur sa largeur. Avec une finesse d'un millième, une poutre de 20 km sur 2 m effleurée donnait presque toujours un contact « non convergé » ; déjà avant, une de 2 000 km sur 10 m pouvait se dire à 1,50 m de ce qu'elle traverse. Il reste au pire 0,4 mm, pour 2 millions de kilomètres. Un balayage ordinaire coûte environ 1,9 µs au lieu de 1,3 (mini PC occupé par d'autres lancements).
- **`OrbitFit` loin de l'astre** : à la vitesse de libération, au-delà de 1e9 m, il rendait `linear`, donc plus de pesanteur. La vitesse est poussée d'au plus `r / 2e15` d'elle-même (75 millionièmes à 1,5e11 m), un vingtième au plus au-delà de 1e14 m, pour que le demi-grand axe reste sous `OrbitElements.MAX` : plus long, l'arrondi de la place se verrait (des dizaines de mètres). Au-delà de 1e14 m il vaut dix fois la distance, et la loi `hyperbolic` n'a donc plus de plafond de demi-grand axe : il protégeait la somme des orbites fermées, et une trajectoire ouverte part de toute façon à l'infini.
- **`linear` garde deux cas de plus que l'énoncé** (`mu ≤ 0`, chute radiale), parce qu'aucune orbite fermée ne s'écrit et que l'ouvrir changerait trop la vitesse : un tour de moins d'une seconde ou de plus de 1e15 s, et, à plus de 1e14 m de l'astre seulement, un demi-grand axe au-delà de 1e15 m. Les lever demanderait d'élargir `OrbitElements`, donc ce qu'un data pack peut écrire.
- **Solveur de `hyperbolic`** : parti d'un meilleur majorant (racine cubique) et arrêté à l'arrondi, il finit en sept tours au plus au lieu d'une quinzaine en moyenne. Les trois versions comparées à chaud dans la même machine virtuelle (médianes, excentricités de 1,000001 à 5) : 1,5 à 1,6 µs avant la tâche 2, 4,1 à 6,9 µs après elle, 1,6 à 1,7 µs maintenant. M2 rejouée seule : `hyperbolic` compilée à 4,31 puis 2,33 µs (3,33 puis 3,26 après la tâche 2, 1,14 puis 2,33 au départ) ; son premier passage n'est pas encore chaud et varie d'un lancement à l'autre, le second est revenu au départ.
- **`Vec3d.dot` et `Vec3d.cross`**, publics, remplacent les copies de `Vectors`, `OrbitFit`, `Motions` (deux) et `Search`.

Après la seconde relecture (passage 2) :

- **`Gjk` au bout des très longues formes** : la recherche s'arrêtait dès que la distance ne baissait plus. Quand un sommet proche et un autre à un million de mètres portent l'écart, elle baisse de moins que l'arrondi : une petite boîte à 1 m du bout d'une poutre de 2 000 km était dite à 6,08 m. Trois corrections : la distance peut remonter du grain des nombres, un sommet dont le poids est nul à l'arrondi près compte quand même, et entre deux faces à égale distance on garde celle dont la direction laisse tous les sommets connus devant elle (sinon la recherche tourne en rond). La finesse ne dépend plus de la minceur ni de l'endroit : environ 1e-14 de la plus grande longueur (10 µm pour un million de kilomètres, 1 cm à 1e12 m, 1 m à 1e14 m). Les 0,4 mm écrits ci-dessus ne valent plus. Prix : 3 à 10 % par recherche.
- **`OrbitFit`, tours de plus de 1e15 s** : l'orbite fermée la plus longue qui s'écrit est bornée par son demi-grand axe (1e15 m) ou, sous `mu` = 4e16, par la durée de son tour (2,2e14 m autour de la Terre). Les deux s'ouvrent maintenant, tant que la vitesse change d'un vingtième au plus. Restent en `linear` les orbites trop longues que l'ouvrir changerait davantage (à plus d'un dixième de cette longueur, et à plus de 2,5 % sous la vitesse de libération) et les tours de moins d'une seconde.
- **`SpatialIndex.size()` retirée** du contrat public : le moteur compte lui-même depuis le tour 1 de la tâche 3, un mod n'a pas à l'écrire.

**Ce que la tâche 3 doit tenir** : tant qu'une chose rangée porte d'autres choses, la position rendue par `Frames.pose` reste dans la boule de son entrée (contrat écrit sur `SpatialIndex`). La marge de rafraîchissement doit donc entrer dans `Entry.radius`, et la chose être rangée de nouveau avant d'en sortir.

### Tâche 3

Les signatures de l'énoncé sont tenues. Ce qui s'y ajoute ou s'en écarte :

- **`LiveIndex`** (`core/spatialindex`, interne) porte la règle « juste à l'instant où l'on cherche », en Java pur et éprouvée sans le jeu ; `IndexFeeder` ne fait que lui dire où sont les choses. Au lieu d'une reconstruction à un saut du temps ou à un changement de vitesse, l'index sait jusqu'à quelle heure vaut chaque place et redemande celles qui ont passé.
- **Contrat de la tâche 2 sur les repères qui bougent** : une loi connue a sa marge dans le rayon de l'entrée ; un vol, une pose écrite ou un lot abandonné sont dits par les registres (`onChange`) et rangés de nouveau avant la recherche suivante, dans le même tick ; ce qui bouge sans le dire (corps fourni par un mod, loi sans vitesse connue) est redemandé avant chaque recherche ou à chaque instant. Prouvé par `whatAFlyingCraftCarriesIsFoundWhereItJustWent` et `whatMovesWithoutTellingIsFoundWhereItIs`.
- **`fixed` autour d'un repère qui peut tourner** : la boule est centrée sur le repère, avec le décalage pour rayon, au lieu d'une vitesse tirée de sa rotation : un repère peut tourner d'un coup, sans vitesse.
- **Univers changé** : seuls les astres touchés, les arrêts en orbite et ce qui suit la loi d'un mod sont redemandés ; tout l'est si un astre se met à tourner, ou cesse, et quand l'univers est rétabli ou les data packs relus.
- **`Ref.ZONE`** et `Ref.zone(UUID)` : une zone n'avait pas de référence. `SpaceService.poseOf` place donc aussi une zone de l'espace.
- **`SpaceContext.remembering()`** : pendant une recherche, un repère commun à mille choses n'est placé qu'une fois.
- **Interdit** : chercher depuis `physics`, une règle de profil, une loi ou un index (`IllegalStateException`, choix 88). `ObjectService.within` et `ZoneService.at`, qui le permettaient, le permettent encore : ils regardent alors tout.
- **`objects.sectorSize`** n'est plus lu depuis que la grille des objets a disparu ; la clé reste, avec un texte qui le dit, pour les secteurs de la tâche 4.
- **Points de la relecture de la tâche 2** : `Sweep.java`, `Occlusion.java`, `OrbitFit.java` et le solveur de `hyperbolic` ne sont pas touchés ; `Sweep.first` n'est pas employé.
- **À savoir** : la toute première recherche range tout d'un coup, environ un quart de seconde à 10 000 choses ; une seule recherche suffit à lancer l'entretien pour toute la partie.

### Tâche 4

Les signatures de l'énoncé sont tenues. Ce qui s'y ajoute ou s'en écarte :

- **`WorkBudget` est générique** (`WorkBudget<P extends Enum<P>>`) : le cœur ne voit pas l'énumération de l'API. Il sait aussi
  faire un travail par étapes (`submitSteps`, qui rend `DONE`, `MORE` ou `LATER`) : remplir une boule de deux mille secteurs est
  un seul travail, coupé entre deux secteurs. `run` prend le temps et les tours avant de monter. Il est unique et partagé
  (`SpaceServer.work()`) : les tâches 5 et 8 y déposent le leur, elles ne créent pas le leur.
- **`SectorContext.seed()`** (note du contrôleur), `spawn` avec une durée, `SectorService.size()`.
- **Un monde garde l'arête de son premier secteur rempli** : changer `objects.sectorSize` déplacerait tout ce qui l'est déjà. Le
  journal le dit si le réglage diffère.
- **Autour d'un astre ou d'un système, une prise suit sa propre grille**, autour du reste celle de qui domine à cet endroit.
- **Personne n'est guetté tant que rien ne s'en sert** (ni remplisseur, ni secteur rempli, ni prise). Un mod qui demande seulement
  `view` ou `active` fait guetter pendant une minute, pour que la réponse soit juste.
- **Les événements** (`SectorStateEvent`) ne parlent que des secteurs remplis, à la fin du tick.
- **« Touché »** compte aussi la durée changée par un mod et un déplacement sur place ; pas la fin de la durée prévue.
- **Reprise** : ce qui retient compte aussi les événements prévus, les enchaînements et les scénarios en attente, les passages
  interrompus, les points de vue choisis, les surveillances d'approche (`ProximityWatch`) et un objet parti près de quelqu'un.
  Des objets du même secteur accrochés entre eux ne se retiennent pas. Dans le doute, rien n'est retiré : remplisseur, type
  d'objet ou de destination dont le mod est absent, clé de destination illisible, chose ou événement sans place connue ; et tant
  qu'un enregistrement de la sauvegarde ne se lit pas, ou qu'un fichier abîmé mis de côté (`*.corrupt-*`) est encore là, aucun
  secteur n'est repris. Un événement dont le repère n'existe plus ne retient rien ; un repère d'un genre inconnu ou dont la clé ne
  se lit pas retient tout.
- **Table `sectors_touched`** : un changement dans un secteur dont l'enregistrement ne se lit pas, ou s'est perdu, y est noté sous
  la même clé, puis rendu au secteur (« touché ») dès qu'il se relit ou qu'on le remplit de nouveau.
- **Secteur perdu, objets restés** : au démarrage, un secteur sans enregistrement dont il reste des objets est noté rempli par ceux
  qui les ont mis, et touché. Si tous les enregistrements sont perdus, l'arête est celle du réglage : rien d'autre ne la dit.
- **Une seule question par secteur** (`SectorReclaimEvent`), après `mayReclaim`, puis `ObjectRemovedEvent` par objet, une fois
  le lot acquis. `ObjectRemovedEvent` part pour tout retrait d'objet libre, d'un seul endroit (`ObjectServiceImpl.gone`).
- **`SectorService.dominates`** et `sectors.reclaimCheckSeconds` viennent de la relecture.
- **Les relais** n'existent pas encore : la tâche 9 ajoute à `SectorSurvey` ce à quoi ils tiennent, et leur table à
  `SectorReclaim.unreadable`.
- **À savoir** : un objet autour d'un astre procédural le garde matérialisé, une prise seule non.

### Tâche 5

Les signatures de l'énoncé sont tenues. Ce qui s'y ajoute ou s'en écarte :

- **Ajouts publics** : `CollisionEvent.{involves, other, coarse}`, `ProximityEvent.{time, distance, radius, watch}`,
  `ProximityWatch.{around, radius, kinds, isOpen}`. Les couches d'un mod valent aussi pour une proximité, pas seulement les genres.
- **Fichiers en plus** : `core/collisions/{Course, Rebound}` (la route d'une chose, écrits et chemins ; le rebond), et côté serveur
  `Paths` (où était chacun depuis le dernier regard), `CollisionAnswers` (dire, puis obéir, dans l'ordre des heures) et `Launches`
  (donner une vitesse). `bridge/axion/AxionContacts` et non `bridge/AxionContacts`, avec les autres.
- **Une route plutôt que deux places** : le moteur garde les places de chacun depuis le dernier regard, et sait lesquelles sont
  un saut (écrit d'un mod, heure posée, lot abandonné) et lesquelles un chemin (loi, vol, pose dont la vitesse explique le
  déplacement). C'est ce qui permet de remettre un regard sans rien perdre, et de ne rien inventer sur un trajet sauté.
- **Une réponse vaut depuis l'instant du choc** : la chose repart de là où elle a touché, et sa nouvelle route est regardée dans le
  même tick. Sans cela, un rebond appris un tick plus tard serait compté de l'autre côté du mur. Réglage en plus :
  `collisions.maxBounces` (20, 0 = sans limite), les réponses de suite avant qu'une chose reparte de maintenant.
- **`setVelocity` d'un engin en vol pose la vitesse** (`setMotion`) au lieu d'une impulsion : exacte, et sans masse à connaître. Le
  rebond, lui, passe bien par `applyImpulse` (provisoire, CAP-115).
- **Choix 91** : un véhicule en voyage ne heurte ni ce qu'il quitte ni ce où il va. **Choix 92** : `collisions.idleTicks`.
- **`WorkBudget`** (relecture de la tâche 4) : un travail qui lève est dit une fois par minute et par rang ; un travail permanent
  rend `NEXT` (une fois par tick) et retrouve son rang une fois servi ; les chocs n'ont qu'un seul travail, jamais redéposé.
- **Relecture, tour 1** (5 points importants, 14 mineurs, essais manquants) :
  - une réponse ne touche plus à une chose qui a changé de route entre le choc et le moment où il est dit
    (`CollisionEvent.late()`) ; `bounce` est alors abandonné pour les deux, `remove` reste fait ;
  - ce qui concerne la chose dont le regard est coupé par le budget attend la fin de ce regard, avec ce qui en découle ;
  - un engin qui touche deux choses au même instant n'est poussé qu'une fois ;
  - `Displacement` (`WAY`, `JUMP`), avec `VesselService.drive` et `ObjectService.move`, et `collisions.pathTolerance` : le
    chemin attendu se mesure vu de l'astre qui domine, sur le temps écoulé depuis la dernière place de **cette** chose
    (**choix 93**) ;
  - une forme creuse est touchée par chacune de ses parois : au plus 16 rencontres par paire et par morceau, `coarse` au-delà ;
  - les univers traversés sont gardés avec leur heure : un astre déplacé ne fait plus tout juger d'un coup ;
  - `setTime` est refusé pendant une question du moteur (choix 88) ; un objet qui expire est jugé jusqu'à sa fin ; ce qui ne
    bougera pas compte comme immobile dans un rebond ; `ProximityWatch.close()` suit un lot abandonné ; loin de l'origine, la
    séparation tient compte des arrondis.
- **Relecture, tour 2** (1 point important, 6 mineurs) :
  - un engin en vol retient l'heure où une réponse, ou `setVelocity`, lui a donné une vitesse : un choc d'avant, appris après,
    est tardif, et ne le pousse plus une seconde fois ; ce qu'il a touché ensuite jusqu'à maintenant se dit aussi, tardif ;
  - un lot abandonné rend à une chose sa route, l'heure où on l'avait placée et le trajet que le prochain relevé devait lire ;
  - une région qui expire est jugée jusqu'à sa fin, comme un objet (`regions::tick` passe après `collisions.tick()`) ; seule
    `collisions.maxBounces` borne les rebonds d'une chose qui finit ;
  - ce qui avait changé avant que quelqu'un ne guette est mesuré de nouveau au réveil.
- **Relecture, tour 3** (mineurs) :
  - ce que renvoie une chose qui finit est suivi comme elle : une station creuse à durée limitée dit tous les rebonds ;
  - « du choc ou de maintenant » ne dépend plus de l'action : `collisions.maxBounces` tient quand une réponse agit deux
    fois sur la même chose ; et une paire qui se retrouve à l'heure exacte d'où elle est repartie repart de maintenant, ce
    qui borne aussi `maxBounces` = 0 ;
  - ce que porte un engin à qui l'on a donné une vitesse est tardif comme lui.
- **`Collisions` découpé en trois** : `Collisions` (quand regarder chacun, et qui il a pu approcher), `Seekers` (qui heurte ou
  guette quoi : profils et surveillances) et `PairJudge` (ce que deux choses se sont fait). Les tâches 7 et 10 peuvent appeler
  `PairJudge.along` sans passer par un regard.
- **À savoir** : une chose dont la forme change repart de cet instant ; ce qui se pose après un rebond est à accrocher par le mod ;
  avant un saut du temps, et avant la fin d'un objet ou d'une région, ce qui attendait est jugé d'un coup, hors budget ; un
  véhicule garé ou posé n'est pas déplacé par un choc ; dès qu'un mod déclare une règle de profil, le profil de chaque chose
  est lu une fois.

### Tâche 6

Les signatures et les noms d'essais de l'énoncé sont tenus. Ce qui s'y ajoute ou s'en écarte :

- **Ajouts publics** : `DamageContext.{scaled, towards, anywhere, pastAbsorbers, split}`, `DestructionContext.usual` (ce que le
  moteur ferait sans règle), `Destruction.leaving`, `CollisionResponse.Builder.damage`, `VisibilityFilter.thingField` (à côté de
  `thing`) et `integrity()` sur les trois vues du client.
- **Réglage en plus** : `damage.maxChain` (64, 0 = sans limite ; 256 avant la relecture), les frappes qu'une frappe peut
  entraîner. Sans lui, deux mods qui ripostent l'un à l'autre arrêtent le serveur.
- **Où vont les points** : d'abord ceux qui absorbent cette sorte, puis le composant visé (le surplus est perdu), ou sans composant
  visé le premier non brisé, puis le suivant. Un composant qui n'absorbe que d'autres sortes n'est touché que s'il est visé.
- **Un véhicule sans corps qui dure devient aussi une épave** : `VesselService.wreck` n'avait d'effet que sur un corps durable, et un
  véhicule sans corps n'aurait donc jamais été détruit. Le lien `eriniumspace:none` le dit dans la sauvegarde, sans nouveau format.
  Un véhicule détruit en route voit son trajet interrompu, et un mod peut encore conduire une épave (`drive`).
- **Dans un lot**, `wreck` et `repair` ne disent rien avant que le lot soit acquis : l'équipage, le corps et les événements suivent.
- **`KEEP`** se dit par `SpaceDestructionEvent` et le rapport reste `APPLIED`, avec `destruction` rempli ; répondu alors que rien
  n'était à détruire, il ne dit rien.
- **Les points voyagent à part** de la chose (`ViewSync.Kind.INTEGRITY`) : un coup ne renvoie pas tout le véhicule. Ceux d'une zone
  ou d'un astre restent au serveur.
- **`Ranked`** remplace les deux copies du tri des règles (profils, chocs) ; `ModCalls.postOften` celle de la publication gardée.
- **Coupure** : l'essai `destructionAndDebrisAreOneBatch` abandonne le lot en jeu ; les coupures d'écriture (`CommitHook`) sont dans
  `IntegrityRegistryTest.aCutDestructionIsAllOrNothing`, une par étape.

Relecture, tour 1 :

- **Un plan qui change compte à partir de là** : la part écrite garde sa vitesse et son délai de recharge (format 1, non publié).
  Elle est réécrite avec le nouveau plan à la fin du tick où le profil est à relire, à la première lecture par le serveur si elle
  vient avant, et juste avant un saut de l'heure. Montrer les points à un joueur n'écrit jamais.
- **Une épave en route s'arrête dans `wreck` même** : elle dérive, n'arrive pas, et son engin reste dans le monde, libre.
- **Rien du monde ne bouge avant que le lot soit acquis** : équipage, engin et fournisseur de corps de `remove` et `repair`
  attendent sa sortie. Un débris dont le type lève est sauté.
- **`SpaceDestroyedEvent`**, après la destruction : le coup, la place, et les débris vraiment posés. Le combat (tâche 10) s'en sert.
- **`damage.maxChain` compte aussi ce qui part à la sortie d'un lot**, et vaut 64 : 177 destructions emboîtées tiennent dans la
  pile du serveur, 193 non (mesuré le 01/01 sur le mini PC). Le tour 2 en fait deux réglages.

Relecture, tour 2 :

- **Une épave garde le lien vers son engin** sans le tenir ni le mener : il est libre, le reste après un rechargement, et `repair` le
  reprend, chargé ou non. Un corps neuf seulement s'il n'en reste pas. Ni l'un ni l'autre ne retire l'engin : retirer la fiche
  d'une épave le laisse là. Le lien `eriniumspace:none` ne dit plus que « il n'en reste rien ».
- **Ajout public** : `VesselService.bodyDestroyed` (véhicule et clé du corps depuis le tour 3), pour le fournisseur de corps d'un
  mod dont le corps est détruit. `wreck` ne dit
  plus que « perdu » : sans cette différence, `repair` chercherait pendant quelques secondes un corps qui n'est plus.
- **Le véhicule réparé est là où est son engin**, que quelqu'un a pu mener ailleurs : posé, ou à la dérive dans la zone de vol. Qui y
  est assis est jugé comme s'il y montait.
- **Un engin d'épave pris par un autre véhicule est à celui-ci** : l'épave n'a plus rien à reprendre.
- **Une épave amarrée ne suit personne** dans un autre monde, et sa case de la zone de vol est comptée.
- **Une place de trajet ne vaut que pour son trajet**, et compte parmi les cases prises : un véhicule pouvait être mis au même point
  qu'un autre, en route avec un corps qui ne dure pas (défaut d'avant ce lot, trouvé en corrigeant N8).
- **Les événements d'après se donnent l'un après l'autre** : `ComponentBrokenEvent` et `SpaceDestroyedEvent` passent par une file. Un
  coup donné par l'un de leurs écouteurs voit donc sa destruction décidée avant que sa casse soit dite.
- **Deux réglages** : `damage.maxChain` (10 000) compte tous les coups entraînés, `damage.maxDepth` (64) ceux qui sont l'un dans
  l'autre. Mesuré le 01/01 sur le mini PC : 10 000 coups qui se répondent en 0,16 à 0,65 s, 1 000 destructions à la suite en 0,05 à
  0,11 s.
- **Un composant absent du plan ne se recharge pas**, et les plans des choses abîmées sont relus une fois au démarrage.

Relecture, tour 3 :

- **Les engins que plus aucune fiche ne tient sont notés** (`Fleet.strays`, clé → place et ce qui les retient) : ceux d'une épave
  dont la fiche est retirée, libres ; les remplacés et les douteux, immobilisés. Leur place compte parmi les cases prises de la zone
  de vol. Ils sortent du registre repris par un véhicule, détruits, ou partis avec leur monde.
- **Le moteur n'efface plus qu'un engin** : celui d'un véhicule sain dont la fiche est retirée (`abandoned`). Tout autre doute le
  retient. « Un second engin du même véhicule » n'est donc plus retiré.
- **`bodyDestroyed(véhicule, clé)`** ne touche que le véhicule à qui ce corps est encore.
- **La réparation en attente est écrite avec le lien.** Un monde ou un fournisseur disparu vaut « il n'en reste aucun », au bout de
  `vessels.bodySearchTicks` (100, réglage neuf) ; un monde créé par le moteur et fermé, ou le fournisseur d'AxionEngine, s'attend
  sans fin.
- **La file des événements d'après se vide à la sortie du premier coup** : `ComponentBrokenEvent` d'un coup donné au milieu d'un autre
  vient donc après sa destruction.
- **Un engin d'AxionEngine laissé par une épave n'est plus cherché** : il se signale en revenant. Celui d'un mod l'est toujours, rien
  ne dit son retour.

### Tâche 7

- **Épingle** : api `-293`, mod `-285` (20270101.220813) au lieu de `-285`/`-277`, prises ensemble. Le pont n'a rien eu à changer pour
  compiler. Un engin sorti des chunks chargés dit maintenant une vitesse nulle, au lieu de sa dernière vitesse.
- **`BodyPart.health` et `setPart` sont des parts de 0 à 1**, comme chez AxionEngine ; un composant a des points. Ce qu'une pièce perd
  d'elle-même est ôté au composant en proportion.
- **Ce qu'une pièce perd seule ne passe ni par `DamageRule` ni par `SpaceDamageEvent`** : c'est déjà fait. Genre
  `DamageRequest.PARTS`, dit au tick suivant par `ComponentBrokenEvent` et par la destruction qui peut suivre.
- **Une santé demandée se relit à chaque tick jusqu'à ce qu'on l'ait vue**, quel que soit `damage.axion.sampleTicks` : sinon une pièce
  réparée puis cassée de nouveau avant la relecture suivante passait pour pas encore réparée, et l'était une seconde fois (vu en
  essai, selon la phase de la relecture).
- **Un `setPart` au tick d'un choc efface ce choc** chez AxionEngine : le moteur attend le tick d'après pour ses propres chocs ; ceux
  des autres sont perdus. Demande **D27**, ajoutée.
- **Météorite et véhicule** : l'énergie et l'impulsion sont celles de la vitesse vue du véhicule. Un véhicule dont aucun mod ne dit la
  forme reste une boule de `meteors.craftHitRadius` et la météorite un point, comme le disait ce réglage ; avec une forme, elle a sa
  taille. Le moteur demande ensuite au corps (`raycast`) le point, la normale et la pièce.
- **Un véhicule sans points, mais dont l'engin a des pièces, reçoit quand même le choc** : il se cabosse, rien n'est compté.
- **Une station** perd ses points quand un de ses blocs est touché ; sans points déclarés, rien ne change.
- **Trouvé en chemin, d'avant ce lot** : après un saut d'heure sans personne pour guetter un choc, ce qui partait (débris, chose lancée)
  ne connaissait pas les astres venus depuis (`ad3884c`). Et le dossier d'essai gardait les réglages d'AxionEngine de décembre
  (`d2db9a3`).
