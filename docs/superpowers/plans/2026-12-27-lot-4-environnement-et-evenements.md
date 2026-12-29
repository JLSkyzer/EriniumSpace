# Erinium Space moteur — plan du lot 4 (environnement et événements)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, **one task at a time** (elles se suivent : chacune lit ce que la précédente a posé). Steps use checkbox (`- [ ]`) syntax for tracking. Ne pas commencer avant la fin de la relecture du lot 3 (tâches 10 et 11 relues ; défauts dans `tasks/todo.md`). Plan rédigé le 27/12 en l'absence de Killian : chaque choix marqué **[décision prise en l'absence de Killian]** est le plus prudent des choix possibles, à corriger s'il n'est pas d'accord ; les vraies questions sont à part.

**Goal:** le moteur sait dire, pour n'importe quel lieu (monde, bloc, pose dans l'espace), quelle est la gravité, la pression, l'air, la température et la radiation, par une chaîne de fournisseurs que les mods remplacent ; des zones (forme, type, entrée et sortie d'un joueur ou d'un engin) portent des effets ; des volumes étanches ont leur air ; la météo spatiale et planétaire, les événements à conditions et les météorites sont des mécanismes réglables ; cet environnement est fourni à AxionEngine pour ses engins (M5b), sans que le moteur seul change quoi que ce soit.

**Architecture:** la logique pure (loi de gravité, profil d'atmosphère, bilan thermique, flux et dose de radiation, chaîne de fournisseurs, flood-fill des volumes, trajectoire et cratère d'une météorite, conditions d'événements) est en Java dans `space-core`. `space-api` gagne des interfaces, des événements et un petit enregistrement de données de corps (`BodyEnvironment`). Tout appel à Minecraft, Forge ou AxionEngine est dans `space-mod`. **Aucun contenu dans le jar** : les valeurs (atmosphères, ceintures, types de zone, orages solaires, pluies de météorites) vivent dans `space-example`, par l'API publique seule. Chaque règle a un réglage ou un remplacement par l'API ; sans déclaration ni réglage, le moteur seul ne change rien (essai `-Palone`).

**Tech Stack:** Java 17, Forge 1.20.1-47.4.23, JUnit 5.10.2, GameTest, AxionEngine (épingle `axion_api_version=1.0.0-20261226.092924-257`, `axion_version=1.0.0-20261226.092924-250`, ABI 79, protocole AXION-40).

**Spec:** `docs/superpowers/specs/2026-12-17-erinium-space-design.md` (« Météo et météorites », « applique la gravité et l'air à ses véhicules | calcule l'environnement et le lui fournit ») et `2026-12-17-planetes-pilotage-api-design.md` §5 (systèmes), §8 (modifications de Minecraft), §13 ; cahier `cahier-des-charges-espace-v2.md` ; besoin AxionEngine **M5b**. **Limites traitées** (`docs/AUDIT-API-LIMITES.md`) : L07 L23 L24 L34 M01 M02 M04 M05 M06 M07 M19 M20. Ordre des lots : `2026-12-17-feuille-de-route.md` (lot 4 : « gravité, air, température, radiations, zones et effets, météo spatiale et planétaire, événements à conditions, météorites ; fournisseur d'environnement prêt pour AxionEngine »).

Notation : `server/` = `space-mod/src/main/java/fr/eriniumgroup/space/server/`, `core/` = `space-core/src/main/java/fr/eriniumgroup/space/core/`, `api/` = `space-api/src/main/java/fr/eriniumgroup/space/api/`, `gametest/` = `space-mod/src/gametest/java/fr/eriniumgroup/space/gametest/`, `example/` = `space-example/src/main/java/fr/eriniumgroup/space/example/`, `example-tests/` = `space-example/src/gametest/java/fr/eriniumgroup/space/example/gametest/`. **[mon choix]** = à corriger si Killian n'est pas d'accord.

## Ce que les lots précédents ont déjà posé (ne pas refaire)

| Id | État au commit `3cd97d7` (27/12) | Ce que le lot 4 fait |
|---|---|---|
| L07 | **Forme seulement.** `api/environment/{Environment, EnvironmentProvider, EnvironmentService, BuiltEnvironment}` existent (gravité m/s², pression kPa, composition `Map<Id,Double>`, température K, radiation Sv/h, valeurs libres ; `EnvironmentProvider` : `id`, `priority`, `apply(ServerLevel, BlockPos, Environment)`, `apply(Pose, Environment)`). **Rien n'est fourni** : `SpaceService` n'a pas `environment()`, `RegisterSpaceEvent` n'a pas de méthode de fournisseur, aucun fournisseur, aucune application aux créatures | tâches 1, 3, 6 |
| L23 | **Forme seulement.** `api/zones/{Zone, ZoneService, ZoneShape(+Factory), ZoneType}` (créer, déplacer, changer la forme, données, `at(SpacePos)`) ; ni implémentation, ni registre, ni suivi d'entrée et de sortie | tâche 4 |
| L24 | **Partiel.** `EventService` (`EventServiceImpl`, `core/events/EventRegistry`), `SpaceEventType` (intervalle, durée, `place`, données, visibilité), `SpaceEventStartEvent` annulable, `SpaceEventEndEvent`, surcharge par data pack (`EventOverride`). **Manque** : conditions de départ, conséquences pendant l'événement, enchaînements et scénarios | tâche 8 |
| L34 | **Réglages déjà là** (`events.history` 200, `events.catchUp` 20 dans `config/SpaceConfig`). À **vérifier, pas à refaire** : rattrapage par type, dates réelles gardées dans l'historique, essai du rattrapage | tâche 8 |
| M01, M04, M05, M06 | **Absents** du moteur. L'exemple lit un composant `eriniumspace_example:radiation` et prévient le joueur (`Events.warnRadiation`) ; ses `atmosphere`/`colors` ne servent qu'au ciel (`Looks`) | tâches 2, 3, 6, 9 |
| M02 | Absent (une région a des boîtes, pas de gravité propre) | tâche 5 |
| M07 | Absent (zones d'effets) | tâche 4 (types de zone), exemple en tâche 11 |
| M19 | Absent. `StructureService.place/register` (lot 3) sait poser un plan fait par du code, paced, avec retour arrière : **sert au cratère** | tâche 10 |
| M20 | **Partiel** : lois de jour et de météo par monde (lot 3 : `LevelClock`/`LevelWeather`, lois `body_rotation`, `fixed`, `fixed_weather`, `seeded_cycle` dans `BuiltinLaws`, réglages `dimensions.clockTicks/weatherTicks`). Pas de météo spatiale, pas de météo liée à l'horloge de l'astre | tâches 8, 9 |
| « fournisseur prêt pour AxionEngine » (M5b) | Aujourd'hui : `bridge/axion/AxionZones.apply` écrit **en dur** `new DimensionEnvironment(Vector.ZERO, Vector.ZERO, new Air(0, 63, 8500, 288.15))` + `setDistanceScale` pour les mondes de vol, appelé par `Flights.apply()`, sans réglage ni fournisseur | tâche 7 |

Déjà là et réutilisé : `Universe.bodiesIn(dimension)`, `Universe.dominantBodyAt`, `Viewpoints.positionOf(ServerLevel, BlockPos) → Optional<Pose>` (lieu → pose dans l'espace), `Body` (gravité de surface, rayon, sphère d'influence, période de rotation, luminosité), `ComponentKey<T>(Id, Codec, version, upgrader)` + `RegisterSpaceEvent.component` (données d'un corps rangées par clé, versionnées), `Registrations` (un `Registry<>` par sorte, liste `registries()`), `Settings` + `SpaceConfig`, `ModCalls` (appels de code de mod protégés), `StructureService` et `Blueprint.builder` (cratères), `Levels`/`LevelClock`/`LevelWeather`, `Chunks.Await`, `FakeMachines`/`TestPlayers`/`Worlds` des essais, `AxionBridge.has(Class, String)` (garde par présence de méthode).

## Ce que Minecraft, Forge et AxionEngine permettent — relevé

Deux sources, à ne pas confondre. **Lu** = lu le 27/12 dans les sources d'AxionEngine **au commit de l'épingle** (`74260e14`, master du 26/12 09:49 ; l'arbre de travail d'AxionEngine est plus récent, `995bc4ac`, d'où `git show 74260e14:…`) **et** par `javap` sur le jar épinglé `axion-api-1.0.0-20261226.092924-257.jar` du dépôt Gradle du mini PC (aucun Gradle ni Minecraft lancé). **Non vérifié** = à prouver par les sondes de la tâche 1.

### AxionEngine : ce qui est là à l'épingle, ce qui manque

| # | Fait | Preuve | Conséquence pour le lot 4 |
|---|---|---|---|
| A1 | **M5b est livré, en forme « poussée »** (pas un fournisseur que le moteur interroge) : `PhysicsService.setEnvironment(ResourceKey<Level>, DimensionEnvironment)` (gravité `Vector`, vent `Vector`, `Air(density, referenceY, scaleHeight, temperature)`, `Gusts` ; un champ `null` = non dit ; priorité : fichier du serveur > API > contenu de mod), `environment(Level)`, `environmentAt(Level, Vec3) → EnvironmentSample` | sources `java/axion-api/src/main/java/dev/axion/api/physics/DimensionEnvironment.java`, `PhysicsService.java` ; `javap` du jar `-257` ; ajouté par le commit `103f2def` du 17/12 (ADR-214 D3, ADR-220 D1) | le « fournisseur prêt » = **échantillonner notre chaîne et pousser** ; tâche 7 |
| A2 | **Zones d'environnement poussées** : `PhysicsService.environmentZones(ResourceKey<Level>) → EnvironmentZones` (`put(EnvironmentZone)`, `remove(String id)`, `zones()`) ; `EnvironmentZone(id "<ns>:<chemin>", Shape BOX/SPHERE/DIMENSION, min, max, fade, priority, wind, gravity (VectorEffect : vecteur fixe, opération REPLACE/ADD/MULTIPLY), airDensity, airTemperature, grip, gusts, rain, wet)` ; constructeurs `EnvironmentZone.box/sphere/dimension` | `EnvironmentZone.java` lu en entier (validation : gravité ≤ `MAX_GRAVITY`, température dans ]0 ; `MAX_VALUE`, pluie et humidité dans [0 ; 1]) ; `javap` | nos zones de forme BOX/SPHERE sont traduites ; une forme autre (`cells`, personnalisée) est **approchée par sa boîte englobante ou sa sphère** et la perte est dite |
| A3 | **Plafond de zones** : `physics.environment_max_zones` = **64** par défaut ; au-delà, refus par `IllegalStateException` qui nomme le mod | `commit 103f2def` + sources (CAP-95) | le pont garde une **enveloppe** (`environment.axion.maxZones`, 48) et choisit les zones à pousser ; tâche 7 |
| A4 | **Les zones ne sont pas sauvées** par AxionEngine | sources ADR-214 D3 (« le mod repose au démarrage ») | repose au démarrage et à chaque ouverture de monde ; essai de redémarrage simulé (tâche 7). **Sonde P9 (27/12) : dans la même vie du serveur, les zones d'une dimension fermée puis rouverte sous la même clé sont TOUJOURS là (1 avant, 1 après) : le pont retire ses zones à la fermeture d'un monde (sinon elles comptent dans le plafond de 64), et reposer un identifiant déjà présent le remplace sans doublon ; « non sauvées sur disque » reste celui des sources, non sondé (pas de redémarrage dans un essai de jeu)** |
| A5 | **La gravité de zone est un vecteur fixe**, pas un champ centré sur un astre ; **les joueurs ne sont pas touchés** par la gravité de zone d'AxionEngine ; les contrôleurs d'engins lisent `view.environment()` (le skiff de l'exemple le fait : `SkiffController`) | sources (CAP-66, numérotée M13/M14 selon le document) ; `docs/BESOINS-AXIONENGINE.md` | **gravité radiale = absente** : code provisoire `@Temporary` qui applique `Assembly.applyForce` vers l'astre chaque tic (voir ci-dessous) ; gravité des joueurs = à nous (tâche 6) |
| A6 | `Assembly.applyForce(Vec3, Vec3)`, `applyImpulse`, `massProperties()` existent ; **`Assembly.applyImpact` n'existe pas** (`dev.axion.api.damage.ImpactSpec` existe, aucune méthode ne l'applique ; S9 = M6) | `javap` du jar `-257` | l'impact d'une météorite sur un engin = **événement + impulsion** au lot 4 ; les dégâts attendent M6 (lot 5) |
| A7 | **Absent** : un fournisseur « par point » interrogé par la physique ; la pression/composition/radiation (AxionEngine ne connaît que densité et température de l'air) | lecture de `DimensionEnvironment`/`EnvironmentZone` : aucun champ | pression, composition et radiation restent chez nous ; AxionEngine reçoit densité et température déduites (`ρ = P·M/(R·T)` n'est **pas** imposé : [mon choix] densité = pression/pression standard × 1,225 kg/m³, réglable `environment.axion.densityPerKpa`) |

**`@Temporary` : le lot 4 en ajoute un seul** (le compte passe de **4 à 5** ; le dire dans `tasks/todo.md` et au rapport) : `RadialGravity` (tâche 7), `@Temporary(until = "AxionEngine CAP-66 : gravité centrée sur un astre", reason = "applyForce vers l'astre à chaque tic, faute de champ radial")`, derrière la signature publique définitive (`EnvironmentService.at(Pose).gravity()` rend déjà le vecteur radial). Les quatre existants (Shuttles de l'exemple, `AxionBody.grounded`, `AxionBody.changeWorld`/M11, `VesselServiceImpl.watchLinks`/D6) ne bougent pas. **Rien d'autre du lot n'attend AxionEngine** : zones et monde (A1, A2) sont livrés ; M6 (dégâts) reste au lot 5 ; M03 (sortie en apesanteur) au lot 9.

### Minecraft et Forge (relevé de l'audit L07, **non relu au bytecode** : la tâche 1 le prouve)

| # | Fait annoncé | Conséquence | Sonde |
|---|---|---|---|
| M1 | `ForgeMod.ENTITY_GRAVITY` est un attribut des créatures vivantes, modifiable (`AttributeModifier`) et synchronisé au client du joueur | gravité des joueurs et créatures sans mixin | P1 |
| M2 | `LivingBreatheEvent` (Forge) laisse décider si la créature respire, consomme ou refait son air | air et vide sans mixin ; les dégâts d'étouffement restent ceux de Minecraft | P2 |
| M3 | objets au sol, flèches, blocs qui tombent ont une gravité **en dur** (−0,04 ; 0,05) et aucun événement de tic pour les entités non vivantes | compensation par balayage des entités du monde, borné (`environment.gravity.maxEntitiesPerTick`) | P3 |
| M4 | le joueur local calcule son mouvement lui-même : la gravité qu'on lui donne doit lui parvenir (attribut synchronisé) | **non vérifiable sans vrai client** : dit dans « Ce que le lot laisse » | P1 |
| M5 | pas d'entité de météorite en vanilla ; `FallingBlockEntity` sans gravité propre et sans dégâts de bloc, vitesse posée à chaque tic, est visible de tous les clients | météorite = entité vanilla pilotée par le serveur, **aucun type d'entité dans le jar** | P8 |
| M6 | le son se joue côté client (`PlaySoundEvent`) | « pas de son dans le vide » = **réglage client**, désactivé par défaut | tâche 6 |
| M7 | pas de méthode « température » ni « pression » en vanilla | tout vient de notre chaîne ; les effets (dégâts de froid) sont à la charge d'une règle de mod | — |

### Vraies impossibilités (à écrire dans `docs/MODDING.md`, section « Limits »)

1. **Pas de gravité orientée côté joueur** : Minecraft n'a que « vers le bas » ; M02 est une **intensité**, pas une orientation (le texte de l'audit le dit déjà).
2. **Pas de gravité de zone sur les joueurs par AxionEngine** (A5) : notre attribut s'en charge, sans l'effet de continuité d'une vraie physique.
3. **Pas de gravité centrée sur un astre pour les engins** avant CAP-66 : provisoire, composante par composante vérifiée par essai.
4. **Une zone poussée à AxionEngine est une boîte ou une sphère statique** : une zone mobile est reposée, une forme libre est approchée ; **64 zones au plus** par dimension chez AxionEngine pour tous les mods.
5. **Pas de dégât d'impact sur un engin** avant M6 (lot 5) ; impulsion seule.
6. **Un volume étanche se mesure par un parcours de blocs** : borné (`environment.volume.maxBlocks`), recontrôlé au rythme du réglage, pas à chaque bloc posé par un piston ou une explosion.
7. **Une météorite ne tombe que sur des chunks chargés** ; arrivée sur un chunk déchargé : abandonnée et comptée, jamais différée.

## Décisions **[mon choix]** — prises en l'absence de Killian (27/12)

| # | Décision | Pourquoi (le plus prudent) |
|---|---|---|
| D1 | **Application aux créatures désactivée tant que rien n'est déclaré** : réglage `environment.apply.<effet>` à `AUTO` (`OFF`/`AUTO`/`ON`). `AUTO` n'agit que si l'effet a une source (un corps porte `eriniumspace:environment`, ou un fournisseur/une zone est enregistré) | le moteur seul ne change rien (`-Palone`) ; conforme à l'audit L07 (« application facultative et désactivée tant que rien n'est déclaré ») |
| D2 | **Données d'un corps** : le composant du moteur `eriniumspace:environment` (`BodyEnvironment`, dans `api/environment`) range atmosphère (pression au sol, hauteur d'échelle, plafond, composition), albédo, effet de serre, radiation de fond, bouclier magnétique. Valeurs dans les JSON de l'exemple | un mécanisme sans contenu, versionné par `ComponentKey` ; le composant visuel `eriniumspace_example:atmosphere` de l'exemple reste à lui |
| D3 | **Pas de dégâts par défaut** pour le froid, la chaleur, le vide, la radiation : le moteur calcule, notifie (`EnvironmentExposureEvent`) et accumule la dose ; **une règle enregistrée** (`EnvironmentRule`) décide du dégât. Seul le souffle est géré en direct (`LivingBreatheEvent`), réglable | « toute règle a un réglage ou un remplacement » ; aucune valeur de dégât à mesurer |
| D4 | **Chaîne de fournisseurs** : astre (le moteur) → région → zone → mods, par priorité croissante ; un fournisseur se **désactive** par `environment.disabledProviders` (liste d'identifiants) ; le moteur n'ajoute que les fournisseurs « astre », « région » et « zone » (mécanismes), jamais de valeur | remplaçable de bout en bout |
| D5 | **Zones : registre persistant du cœur** (versionné, `onRollback`), zones de data pack dans `data/<ns>/eriniumspace/zones/*.json`, requêtes **linéaires** (l'index spatial est au lot 5, L64, dit dans « Ce que le lot laisse ») | proportionné ; mesuré à 1 000 zones |
| D6 | **Volumes étanches** : parcours de blocs borné, règle d'étanchéité **remplaçable** (`AirtightRule`, par défaut : bloc plein sans fuite), recontrôle périodique et sur casse/pose dans la boîte | pas d'écouteur de chaque `setBlock` (même limite documentée qu'au lot 3, question 3) |
| D7 | **Météorite = entité vanilla** pilotée par le serveur (`FallingBlockEntity` sans gravité) ; cratère posé par `StructureService.place` (paced, protégé, annulable) ; ressources = blocs déclarés dans la spécification ; **dégâts aux engins : non** (impulsion et événement) | pas de contenu ni d'entité propre dans le jar ; M6 absent |
| D8 | **Gravité radiale provisoire** `@Temporary` (compte 5) plutôt qu'un engin sans gravité près d'un astre | « on ne s'arrête jamais pour AxionEngine » |
| D9 | **Son dans le vide** : réglage **client** `environment.client.vacuumSound` (`false` par défaut), non vérifiable sans vrai client | pas de promesse non prouvée |
| D10 | **Météo spatiale** : une `SolarLaw` par étoile (`fixed`, `seeded_cycle` du moteur, remplaçable) donne l'activité dans [0 ; 1] ; elle module le flux de radiation, sert de condition d'événement, et est exposée dans `Environment` sous la clé libre `eriniumspace:solar_activity` | un seul nombre, une loi remplaçable |
| D11 | **L34** : les réglages existent ; le lot ajoute `catchUp` par type (surcharge de data pack) et vérifie par essai le rattrapage et la conservation de l'historique | pas de réglage en double |

## Questions pour Killian (vraies décisions, pas bloquantes : le plan suit le choix indiqué)

1. **Gravité radiale des engins par un `@Temporary` (compte 4 → 5)** ou attendre CAP-66 sans gravité près d'un astre ? **Choix du plan : provisoire** (D8). Accord ?
2. **Une météorite visible** demande un rendu : vanilla seul (un bloc qui tombe, des particules envoyées par le serveur) ou une entité propre avec un rendu côté client dans l'exemple ? **Choix du plan : vanilla** (aucune entité dans le jar). Veux-tu qu'on étudie l'entité propre dans l'exemple plus tard ?
3. **Dégâts de froid, de vide, de radiation** : aucune valeur par défaut dans le moteur (D3), l'exemple en donne une règle. L'exemple doit-il tuer le joueur sans combinaison, ou seulement l'avertir et le ralentir ? **Choix du plan : avertir et accumuler la dose, dégât léger réglable par la règle de l'exemple.**
4. **Impacts de météorites sur les engins** : impulsion seule jusqu'à M6 (lot 5). Accord ?

## Global Constraints

Celles des lots 1 à 3 restent : ni contenu ni interface dans le moteur ; tout réglable ou remplaçable par l'API ; interfaces et builders pour les types évolutifs ; javadoc sur tout type public (`:space-api:javadoc` en `-Werror`, `@param` sur les enregistrements) ; `space-core` sans Minecraft ni Forge ; services sur le fil serveur ; code de mod qui lève : journalisé (`ModCalls`) et refus, jamais d'exception dans le tic ; données d'un type absent gardées ; données versionnées (`Blob(version, bytes)`, format plus récent gardé et signalé) ; serveur faisant autorité (toute demande de client revérifiée) ; AxionEngine jamais modifié (`M:\srv\projet\AXIONENGINE`, lecture seule ; ce qui manque va dans `docs/BESOINS-AXIONENGINE.md`) ; provisoire `@Temporary(until = "jalon", reason = "…")` derrière la signature publique définitive ; Java pur, aucun natif.

- **Le moteur seul ne change rien** : sans composant, fournisseur, zone, loi ni réglage, `environment.apply.*` agit à vide, aucun attribut n'est touché, `setEnvironment` reçoit **exactement la valeur codée en dur d'aujourd'hui** pour les mondes de vol (essai de non-régression, tâche 7), aucune météorite, aucun événement ajouté. Un essai `-Palone` le prouve.
- **Zéro valeur de gameplay dans le jar** : aucune atmosphère, ceinture, type de zone, dégât ou événement ; seuls des **mécanismes** (lois `fixed`/`seeded_cycle`, forme `cells`, type de zone `eriniumspace:environment_override`, règle d'étanchéité par défaut) et leurs réglages.
- **Un état en mémoire à côté d'une table enregistre son retour arrière** (`onRollback`) ; ce qui est hors du lot (attributs, zones poussées à AxionEngine, entités, blocs) attend `afterCommit` ; **chaque registre a son essai « lot abandonné »** (leçon du 17/12).
- **Retirer un mod** (fournisseur, règle, type de zone, loi, forme) : données et réglages gardés, repli sur « rien » (la zone existe, ses effets sont suspendus et signalés), jamais d'exception dans le tic (essai par registre).
- **Tout ce qui s'applique à des entités est borné** : nombre par tic (`environment.maxSubjectsPerTick`), intervalle d'échantillonnage (`environment.sampleTicks`) ; un attribut posé est **retiré** quand l'effet cesse (zone quittée, mod retiré, joueur déconnecté, réglage coupé) : essai « rien ne reste ».
- **Rouge par assertion** : coquilles qui compilent (méthodes qui rendent la valeur neutre), l'essai échoue sur son `assertEquals`/`assertTrue` ; si aucun rouge d'assertion n'est possible, rouge par neutralisation, **dit** et message vérifié (leçon du 27/12). Le premier essai d'un lancement à froid est celui qui tombe.
- Les délais se comptent avec `server.getTickCount()` ; une attente de chunks se mesure sur l'horloge (`Chunks.Await`) ; un réglage d'essai se pose par `Settings.hold/release` et on n'agit qu'après deux tics de `Settings.settled()` ; un essai qui crée un engin le retire par son identifiant ; les essais qui comptent une ressource partagée (zones d'AxionEngine, entités du monde) ont leur lot à part ; chaque essai nettoie sa zone.
- Fichiers lourds (journaux, mondes d'essai, images de film) : dans un dossier ignoré par git, mesurés et nettoyés en fin de tâche.
- Build et essais sur le mini PC par le lanceur ; **lire** `All N required tests passed`. Commit et push depuis `M:`, un commit par tâche (français).

**Réglages ajoutés par le lot** (tous dans `docs/CONFIGURATION.md`, **en anglais**, au fil des tâches ; valeur = [mon choix], **non mesurée** tant que la tâche 11 ne l'a pas dit) :

| Clé | Défaut | Tâche |
|---|---|---|
| `environment.apply.gravity` / `.breathing` / `.temperature` / `.radiation` | `AUTO` (`OFF`/`AUTO`/`ON`) | 6 |
| `environment.sampleTicks` / `environment.maxSubjectsPerTick` | 10 / 256 | 3, 6 |
| `environment.disabledProviders` | vide | 3 |
| `environment.gravity.altitudeFalloff` / `.maxEntitiesPerTick` | `true` / 512 | 2, 6 |
| `environment.breath.minOxygenKpa` | 10 (pression partielle de l'oxygène) | 6 |
| `environment.radiation.decayPerHour` / `.maxDose` | 0 / 1 000 (Sv) | 6 |
| `environment.volume.maxBlocks` / `.recheckSeconds` | 20 000 / 5 | 5 |
| `environment.zones.maxPerOwner` / `.maxTotal` | 256 / 4 096 | 4 |
| `environment.axion.maxZones` / `.moveThreshold` / `.densityPerKpa` | 48 / 1 (bloc) / 1,225 / 101,325 kPa | 7 |
| `environment.client.vacuumSound` (client) | `false` | 6 |
| `events.<type>.catchUp` (surcharge de data pack, par type) | hérite de `events.catchUp` | 8 |
| `events.maxActive` | 16 | 8 |
| `weather.solar.<étoile>.law` / `.period` | `fixed` / 7 200 s | 9 |
| `meteors.maxActive` / `.maxPerChunkRadius` / `.craftHitRadius` | 8 / 3 / 4 | 10 |
| `meteors.craterBlocksPerTick` | hérite de `structures.blocksPerTick` | 10 |

**Preuve commune.** Essais du cœur : `.\gradlew.bat :space-core:test`. Essais en jeu ciblés : `.\gradlew.bat :space-mod:runGameTestServer -Ptests=<Classe>` (jamais la passe entière avant la tâche 11 ; une tâche **groupe sa vérification en un seul lancement** : `cmd /c "a & b & c"`, premier maillon = compilation). Toute tâche qui touche un paquet public du cœur ou l'API passe `.\gradlew.bat build` avant son commit (`:space-core:test` ne compile pas `compilePublicCore`) ; **ajouter `environment`, `zones`, `weather`, `meteors` à `publicCorePackages`** dans le `build.gradle` dès qu'un de leurs types est exposé par l'API. `:space-api:javadoc` avant les longues passes. Chaque essai qui touche un corps AxionEngine a sa branche « AxionEngine absent » (`-PaxionOff`), et ne s'y fait **ni sauter ni passer à vide** sans le dire.

## Review Focus

1. **Plusieurs fournisseurs ou zones qui se recouvrent** (région dans une zone dans le champ d'un astre) : ordre déterministe, aucune valeur qui saute d'un tic à l'autre à priorité égale, fournisseur de mod qui lève ou qui rend `NaN`/infini : ignoré, journalisé, valeur précédente gardée (tâches 3, 4).
2. **Attribut ou effet qui reste** : joueur qui quitte une zone, se déconnecte, change de monde, meurt, ou mod/réglage retiré pendant l'effet ; gravité de joueur restée à 0,01 après la zone (tâches 4, 6).
3. **Air d'un volume** : un trou fait par un joueur, un piston ou une explosion ; un volume qui contient un autre volume ; un volume énorme ou ouvert sur le vide (le parcours doit se borner et conclure « fuite ») ; une porte qui s'ouvre et se ferme à chaque tic (tâche 5).
4. **Arrêt brutal et redémarrage** : zones, doses de radiation, événements en cours, météorites en vol : registres relus, zones reposées chez AxionEngine, aucune dose perdue ni doublée, aucune zone orpheline chez AxionEngine (tâches 4, 6, 7, 8, 10).
5. **Plafond de 64 zones chez AxionEngine** et autres mods qui en posent : le pont n'en pose pas plus que son enveloppe, n'en retire que les siennes (préfixe `eriniumspace:`), et dit ce qu'il a laissé de côté (tâche 7).
6. **Événement dont la condition devient fausse en cours, ou qui s'enchaîne sur lui-même** : boucle d'enchaînement bornée, annulation propre, rattrapage après arrêt sans rafale de dizaines d'événements (tâche 8).
7. **Météorite sur un chunk déchargé, dans une région protégée, sur un engin, dans un monde qu'on décharge** : abandonnée et comptée, protégée, impulsion seule, jamais de bloc posé hors d'une pose annulable (tâche 10).
8. **Client modifié ou joueur sans droit** qui demande de créer une zone, une pose de volume ou une météorite : opérateur seul, le serveur revérifie (tâches 4, 5, 10).

---

### Task 1: Sondes (Minecraft, Forge, AxionEngine à l'épingle)

**But :** transformer chaque ligne « non vérifié » ci-dessus en fait mesuré, avant d'écrire la moindre règle. **Aucun code du moteur n'est écrit** : seulement des essais de sonde et les valeurs qu'ils donnent, consignées dans « Écarts à l'exécution ».

**Files:**
- Create: `gametest/EnvironmentProbeGameTests.java` (sondes P1 à P3, P8 ; Minecraft et Forge), `gametest/AxionEnvironmentProbeGameTests.java` (sondes P4 à P7 ; AxionEngine, avec garde `AxionBridge.has(PhysicsService.class, "environmentZones")` et branche « absent » qui passe en le disant).
- Modify: `docs/superpowers/plans/2026-12-27-lot-4-environnement-et-evenements.md` (« Écarts à l'exécution »).

**Interfaces:**
- Consumes: `Settings`, `TestPlayers`, `Chunks.Await`, `Worlds`, `AxionBridge`, probes du lot 2 (`AxionProbeGameTests`, `setEnvironment` : 0 dérive en 100 tics).
- Produces: pour chaque sonde, **la valeur lue** (tableau « Sondes de la tâche 1 ») qui fixe les noms et défauts des tâches 2 à 10.

- [ ] **Step 1: sondes Minecraft/Forge** (un essai chacune ; l'assertion juge un fait, pas un souhait) :
  - **P1** `probeEntityGravityAttributeChangesTheFall` : un zombie et un joueur simulé reçoivent un `AttributeModifier` sur `ForgeMod.ENTITY_GRAVITY` (valeur 0,01 au lieu de 0,08) ; l'essai mesure la chute sur 20 tics ; vérifie que l'attribut est **dans le paquet envoyé au client** (lecture de `ClientboundUpdateAttributesPacket` capturé ou de la liste d'attributs suivis) ; vérifie qu'il est retiré proprement (`removeModifier`).
  - **P2** `probeLivingBreatheEventFiresEveryTick` : l'événement est publié chaque tic pour un joueur et pour un zombie ; **quels champs il laisse régler** (respirer, consommer, refaire l'air) ; ce qui se passe avec `setCanBreathe(false)` sur 400 tics (compteur d'air, dégâts de noyade).
  - **P3** `probeNonLivingGravityIsHardcodedAndCompensable` : un objet au sol, une flèche, un bloc qui tombe ; mesurer la chute avec et sans compensation (`setDeltaMovement` ajusté par balayage) ; coût du balayage de 512 puis 2 000 entités (ns par tic, **mesuré**, pas deviné).
  - **P8** `probeFallingBlockCanBeAMeteor` : un `FallingBlockEntity` sans gravité propre (`setNoGravity(true)`), vitesse posée à chaque tic à 3 blocs/tic puis 10 ; reste-t-il suivi par les clients (`tracking range`, `updateInterval`) ; ne pose-t-il pas de bloc en touchant (`dropItem`, `cancelDrop`, `time`) ; traverse-t-il les chunks chargés sans les forcer.
- [ ] **Step 2: sondes AxionEngine** (épingle `-257`, un engin d'essai du lot 2) :
  - **P4** `probeZonePutRemoveAndSample` : `environmentZones(key).put(EnvironmentZone.box(...).gravity(new Vector(0,-1.6,0), REPLACE))` puis `environmentAt(level, point)` dans et hors de la boîte ; `remove(id)` ; **format de l'identifiant accepté** (`eriniumspace:zone/<uuid>` ?) et refusé.
  - **P5** `probeZoneGravityMovesAnAssembly` : chute d'un engin dans une zone à 1,6 m/s² : l'accélération mesurée (tolérance relevée) ; hors zone, retour à la valeur du monde.
  - **P6** `probeZoneCapAndRefusal` : poser 64 zones puis une 65e : exception, **message qui nomme le mod** ; le plafond est-il celui de la configuration du jeu d'essai (`physics.environment_max_zones`) ; une zone retirée libère-t-elle sa place.
  - **P7** `probeRadialGravityByApplyForce` : un engin à 1 000 blocs d'un « centre » reçoit `applyForce(masse × g(r) vers le centre)` chaque tic ; mesurer la chute sur 100 tics et la dérive (le lot 2 a mesuré 0 dérive avec `setEnvironment` seul) ; **pas de double comptage** avec la gravité du monde (poser `setEnvironment` à zéro d'abord).
  - **P9** `probeSetEnvironmentPrecedence` : `setEnvironment` d'API contre un fichier du serveur (priorité) : lequel gagne, le dit-il ; `environment(Level)` rend-il la valeur effective ; les zones survivent-elles à la fermeture d'un monde (A4 : zones non sauvées, les retrouve-t-on après `unload`/`load`).
- [ ] **Step 3: lancer** en un seul lancement `-Ptests=EnvironmentProbeGameTests,AxionEnvironmentProbeGameTests` ; **consigner chaque valeur** (et chaque sonde qui contredit le relevé : le plan se corrige **avant** la tâche 2). Une sonde qui montre qu'un choix de D1 à D11 est faux : arrêt et replanification, pas de forçage.
- [ ] **Step 4:** corriger ce tableau du plan (M1 à M5, A5 à A7) avec le fait mesuré ; garder les sondes comme essais de non-régression (elles protègent les pins futurs) ; **commit** `test(environnement): sondes Minecraft, Forge et AxionEngine du lot 4`.

---

### Task 2: Cœur — lois d'environnement, données de corps, chaîne

**Files:**
- Create: `core/environment/{GravityLaw, AtmosphereProfile, ThermalModel, RadiationModel, DoseLedger, EnvironmentField, EnvironmentQuery, EnvironmentLayer, EnvironmentChain}.java` ; `api/environment/BodyEnvironment.java` (enregistrement : `AtmosphereProfile` + `albedo`, `greenhouse`, `backgroundRadiation` (Sv/h), `magneticShield` ∈ [0 ; 1]) avec `BodyEnvironment.KEY` (`ComponentKey`, version 1).
- Test: `space-core/src/test/java/fr/eriniumgroup/space/core/environment/*Test.java`.
- Modify: `build.gradle` (`publicCorePackages` + `'environment'`).

**Interfaces:**
- Consumes: `core/bodies/Body` (gravité, rayon, luminosité, rotation), `core/coordinates`, `core/time` (heure de l'astre), `Id`.
- Produces :
  - `GravityLaw.at(double surfaceGravity, double radius, double altitude, boolean falloff) → double` (m/s² ; `g₀·(R/(R+h))²` si `falloff`, sinon `g₀` ; altitude négative bornée à 0 ; `radius ≤ 0` ou `NaN` → `g₀`).
  - `AtmosphereProfile(double surfacePressureKpa, double scaleHeight, double ceiling, Map<Id,Double> composition, double surfaceTemperatureK)` ; `pressureAt(double altitude)` (exponentielle, 0 au-delà du plafond) ; `partialKpa(Id gas, double altitude)` ; `breathable(Id oxygen, double minKpa, double altitude)`.
  - `ThermalModel.equilibrium(double luminosity, double distance, double albedo, double greenhouse) → double` (K) ; `ThermalModel.local(double base, double sunFactor, double pressureKpa) → double` (jour/nuit et ombre : `sunFactor` ∈ [0 ; 1] ; sans atmosphère l'écart est maximal) — **l'unité de `Body.luminosity` est à relire dans `Body` avant d'écrire la loi** (si elle n'est pas en watts, la loi prend un facteur d'échelle réglable `environment.thermal.luminosityScale`, dit dans la doc).
  - `RadiationModel.flux(double luminosity, double distance, double solarActivity, double shielding) → double` (Sv/h, `∝ luminosité/distance²`, blindé par `(1 − shielding)`).
  - `DoseLedger` : `add(UUID subject, double sieverts)`, `dose(UUID)`, `decay(double perHour, long seconds)`, `Blob` versionné (v1), `onRollback`.
  - `EnvironmentQuery(Id dimension, double x, double y, double z, Optional<Pose> pose, long universeSeconds)` (ce que sait demander le cœur, sans type Minecraft) ; `EnvironmentField` (valeurs neutres : `NaN` = non dit ; `merge(EnvironmentField over)` ; `finite()` pour jeter `NaN`/infini d'un fournisseur fautif) ; `EnvironmentLayer` : `interface { int priority(); Id id(); void apply(EnvironmentQuery q, EnvironmentField out); }` ; `EnvironmentChain.sample(EnvironmentQuery) → EnvironmentField` (ordre : priorité croissante, égalité : identifiant ; couche désactivée sautée ; couche qui lève : valeur précédente gardée, `onError` appelé).

- [ ] **Step 1: tests rouges** (JUnit, coquilles qui compilent et rendent `0`/`NaN`/`null`) : `gravityFallsWithTheSquareOfTheDistance` (`g(R) = g₀`, `g(R) = g₀/4` à `h = R`), `gravityIsConstantWithoutFalloff`, `gravityNeverNaNWhateverTheInput` (rayon 0, altitude négative, `NaN`) ; `pressureFollowsTheScaleHeight` (`P(H) = P₀/e`), `pressureIsZeroAboveTheCeiling`, `oxygenIsBreathableOnlyAboveTheThreshold` ; `aBodyWithoutAtmosphereHasTheExtremeDayNightGap` et `aThickAtmosphereLevelsTheGap` ; `equilibriumFallsWithTheSquareOfTheDistance`, `fluxFallsWithTheSquareOfTheDistance`, `shieldingOfOneBlocksEverything`, `solarActivityRaisesTheFlux` ; `doseAccumulatesPerSubject`, `doseDecays`, `doseRoundTripsThroughItsBlob`, `aNewerDoseFormatIsKeptAndFlagged`, `aRolledBackBatchRestoresTheLedger` ; `chainAppliesLayersInPriorityOrderThenId`, `aLayerThatThrowsKeepsThePreviousValue`, `aLayerReturningNaNIsIgnored`, `aDisabledLayerIsSkipped`, `anEmptyChainIsNeutral` ; `bodyEnvironmentRoundTripsThroughItsCodecAndUpgradesFromV0`.
- [ ] **Step 2: run rouge** : `.\gradlew.bat :space-core:test --tests "*environment*"` — attendu : échecs **d'assertion** (aucun « cannot find symbol »).
- [ ] **Step 3: implémenter** les types ci-dessus (Java pur, aucune dépendance Minecraft ni Forge, `final`, entrées vérifiées).
- [ ] **Step 4: vert** : mêmes essais, puis `.\gradlew.bat build` (`compilePublicCore`, javadoc d'API).
- [ ] **Step 5: commit** `feat(environnement): lois d'environnement du cœur, BodyEnvironment, chaîne de couches`.

**Ajout du 27/12 (demandé par Killian, voir « Espace lointain » plus bas) : la loi hauteur → altitude se livre avec cette tâche.**

- Créer `core/environment/{AltitudeLaw, BuiltinAltitudeLaws}.java`. `AltitudeLaw` : `altitude(double h) → double` (m), `height(double altitude) → double` (réciproque), `metresPerBlock(double h) → double` ; `h = y − zeroY`, en blocs.
- Loi intégrée `eriniumspace:exponential_fade`, paramètres `near`, `far` (blocs), `scale` = S ≥ 1 (m par bloc loin du sol), avec `t = (h − near) / (far − near)` :
  - `h ≤ near` : `A = h` (y compris `h < 0`) ;
  - `near < h < far` : `A = near + (far − near)/ln S · (S^t − 1)` ;
  - `h ≥ far` : `A = near + (far − near)·(S − 1)/ln S + S·(h − far)` ;
  - `S = 1` : `A = h`. `metresPerBlock` = 1, `S^t`, puis S : continu aux deux bornes.
- Données : dans `BodyEnvironment`, loi nommée par `Id` avec ses paramètres et `zeroY` (absent : niveau de la mer de la dimension). **Sans déclaration : identité**, le moteur seul ne change rien. Un mod peut enregistrer sa loi.
- Tests : `withoutDeclarationAltitudeEqualsHeight`, `altitudeAndScaleAreContinuousAtBothBounds`, `altitudeGrowsStrictly`, `heightIsTheInverseOfAltitude`, `scaleOfOneIsTheIdentity`, `badParametersFallBackToTheIdentity` (`far ≤ near`, S < 1, `NaN`, infini), `aNumericExample` (`near` 50, `far` 150, S 20 : `A(500) ≈ 7684 m`).
- **Une seule loi partout** : gravité, pression et tout ce qui dit « altitude » (tâches 2, 3, 6, 7) prennent `A(y − zeroY)`, jamais `y`. Le ciel et la montée la lisent aussi (tâche 6b).

---

### Task 3: `EnvironmentService` et fournisseurs (L07, M01, M04, M05, M06)

**Files:**
- Create: `server/EnvironmentServiceImpl.java`, `server/environment/{BodyLayer, RegionLayer, ProviderLayer, EnvironmentCache}.java` ; `api/environment/{EnvironmentExposureEvent}` ; `gametest/EnvironmentGameTests.java`.
- Modify: `api/SpaceService.java` (`environment()`), `api/RegisterSpaceEvent.java` (`environmentProvider(EnvironmentProvider)`), `server/Registrations.java` (registre des fournisseurs, dans `registries()`), `server/ApiImpl.java`, `server/SpaceCommands.java` (`/space environment [pos]` : niveau 0, affiche les couches et la valeur finale), `config/SpaceConfig.java`, `docs/CONFIGURATION.md`, `api/ShapeCheck`.

**Interfaces:**
- Consumes: tâche 2 ; `Viewpoints.positionOf`, `Universe.dominantBodyAt`, `RegionService` (région du lieu), `Registrations`.
- Produces :
  - `SpaceService.environment() → EnvironmentService` ; `EnvironmentService.at(ServerLevel, BlockPos) → Environment`, `at(Pose) → Environment` (déjà déclarés) + **`explain(ServerLevel, BlockPos) → List<Contribution>`** (nouveau : quelle couche a posé quelle valeur, pour la commande et pour déboguer).
  - `RegisterSpaceEvent.environmentProvider(EnvironmentProvider)` ; **couches intégrées** (mécanismes, jamais de valeur propre) : `eriniumspace:body` (priorité 0 : gravité par `GravityLaw` à partir du `Body` dominant, atmosphère, température (`ThermalModel` + heure de l'astre), radiation (`RadiationModel`), depuis `BodyEnvironment.KEY`), `eriniumspace:region` (valeurs d'une région portant une surcharge), puis les fournisseurs des mods.
  - Un lieu hors de tout astre (espace profond) : pression 0, gravité 0, température du fond (réglage `environment.deepSpaceKelvin`, 2,7), radiation de fond du `BodyEnvironment` de l'étoile la plus proche.
  - Cache par tic et par bloc, valable `environment.sampleTicks` ; invalidé par `Settings`, enregistrement d'un fournisseur, modification d'une région.

- [ ] **Step 1: essais rouges** (`EnvironmentGameTests`, coquille : `at` rend l'environnement neutre) : `aBodyWithoutDeclarationGivesNeutralValues` (le moteur seul : `-Palone`) ; `surfaceGravityOfTheBodyIsReturnedOnItsDimension` (gravité de Luna lue dans son monde) ; `gravityFallsWithAltitude` (même colonne, deux altitudes) ; `deepSpaceHasNoPressure` ; `daySideIsWarmerThanTheNightSide` (heure de l'astre avancée, deux lectures) ; `aProviderOverridesTheBodyAndLosesToAHigherPriority` ; `aProviderThatThrowsIsIgnoredAndLoggedOnce` ; `aProviderReturningNaNKeepsThePreviousValue` ; `aDisabledProviderIsSkipped` (`environment.disabledProviders`) ; `aRegionOverrideBeatsTheBody` ; `theCacheIsInvalidatedWhenAProviderIsRegistered` ; `explainNamesEveryContribution` ; `aRemovedModKeepsItsSettingAndDoesNotThrowInTheTick` (fournisseur retiré, valeur de repli) ; `aBatchAbandonedRestoresTheProviders` (retour arrière du registre) ; `theCommandPrintsTheLayers` (`/space environment`).
- [ ] **Step 2: run rouge** : `-Ptests=EnvironmentGameTests` — assertions seulement.
- [ ] **Step 3: implémenter** (`EnvironmentServiceImpl` : chaîne `EnvironmentChain` bâtie de `BodyLayer`, `RegionLayer`, `ProviderLayer` (chaque appel de mod passe par `ModCalls`), cache, `explain`).
- [ ] **Step 4: vert** + `build` (API publique changée) + javadoc.
- [ ] **Step 5: commit** `feat(environnement): EnvironmentService, fournisseurs, couche d'astre, /space environment`.

---

### Task 4: Zones (L23, M07)

**Files:**
- Create: `core/zones/{ZoneRegistry, ZoneRecord, ZoneShapes}.java` (registre persistant versionné, `onRollback` ; formes intégrées `eriniumspace:box` et `eriniumspace:sphere`) ; `server/{ZoneServiceImpl, ZoneTracker, ZoneDataPacks}.java` ; `api/zones/{ZoneEnterEvent, ZoneLeaveEvent}` ; `api/client/ZoneView` + `ClientSpace.zones()` ; `gametest/ZoneGameTests.java`.
- Modify: `api/SpaceService.java` (`zones()`), `RegisterSpaceEvent` (`zoneType(ZoneType)`, `zoneShape(ZoneShape.Factory)`), `Registrations`, `SpaceCommands` (`/space zone list|info|create|remove|move` : niveau 3 sauf `list`/`info`), `SpaceConfig`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: `api/zones/*` (forme **figée** : toute différence est un ajout compatible), `Anchor`/`SpacePos`, `Universe`, `Viewpoints`, `RegionService` (propriétaire, droits), `Registrations`.
- Produces :
  - `ZoneService.create/get/all/at(SpacePos)/move/setShape/setData/remove` **fournis** ; `ZoneService.at(ServerLevel, BlockPos) → List<Zone>` (nouveau : « quelles zones ici ») ; `ZoneService.occupants(Zone) → Set<UUID>` (joueurs et engins dedans).
  - Entrée et sortie : `ZoneEnterEvent/ZoneLeaveEvent(Zone zone, UUID subject, SubjectKind kind)` (`PLAYER`/`VESSEL`), publiés par `ZoneTracker` (joueurs : chaque `environment.sampleTicks` ; engins : positions de `VesselService`), **une seule fois par franchissement** même si la zone se déplace ; `ZoneType` appelé à travers `ModCalls` (`onEnter`, `onLeave`, `onTick` éventuels : relire `ZoneType` ; s'il ne les a pas, les ajouter en `default` vides).
  - Zone ancrée à un corps ou un engin : suit l'ancre (déplacement relu à chaque échantillon) ; forme `ZoneShape.contains(Vec3d offset)`, `boundingRadius()` ; zones de data pack `data/<ns>/eriniumspace/zones/*.json` (`type`, `shape`, `anchor`, `data`), rechargées sans perdre celles du jeu.
  - Contrôles : `environment.zones.maxPerOwner/maxTotal` ; un client ne crée rien (commande opérateur, API serveur).

- [ ] **Step 1: tests du cœur rouges** (`ZoneRegistryTest`) : `aZoneRoundTripsThroughItsBlob`, `anUnknownTypeIsKeptAndFlagged`, `aNewerFormatIsKeptAndFlagged`, `aRolledBackBatchRestoresTheRegistry`, `sphereAndBoxContainTheirInteriorOnly`, `aMovedZoneKeepsItsId`.
- [ ] **Step 2: essais en jeu rouges** (coquilles) : `aZoneIsFoundAtItsPosition` ; `zonesHereListsEveryOverlap` (deux zones, une troisième à côté) ; `aPlayerEnteringAndLeavingFiresEachEventOnce` ; `aVesselEnteringAZoneFiresItsEvent` (engin d'essai, **avec** et **sans** AxionEngine : sans, l'engin est un corps du lot 2 de repli — dire lequel) ; `aMovingZoneDoesNotFireTwice` ; `aZoneFollowsItsAnchor` ; `aZoneSurvivesARestart` (`restart` simulé comme au lot 3) ; `aDataPackZoneIsLoadedAndAGameZoneSurvivesAReload` ; `aTypeRemovedByAModKeepsTheZoneAndSuspendsItsEffects` ; `aTypeThatThrowsIsLoggedAndDoesNotBreakTheTick` ; `theLimitsAreEnforced` (`maxPerOwner`) ; `aClientCannotCreateAZone` (paquet forgé, ou appel d'un joueur sans droit : refusé) ; `aZoneWithAnAbandonedBatchIsRestored` ; `queryCostWithAThousandZonesIsMeasured` (mesure, pas un seuil).
- [ ] **Step 3: run rouge** : `:space-core:test --tests "*zones*"` puis `-Ptests=ZoneGameTests`.
- [ ] **Step 4: implémenter**, **vert**, `build`, javadoc.
- [ ] **Step 5: commit** `feat(zones): ZoneService, registre persistant, entrées et sorties des joueurs et des engins, zones de data pack`.

---

### Task 5: Volumes étanches et gravité artificielle (M02, M04)

**Files:**
- Create: `core/environment/{VolumeScan, AirtightRule}.java` (parcours de blocs sur une grille abstraite : pur) ; `server/{VolumeServiceImpl, MinecraftAirtight}.java` ; `api/environment/{Volume, VolumeService, AirtightRule, VolumeEvent}` ; zone intégrée `eriniumspace:environment_override` (type) + forme `eriniumspace:cells` (ensemble de blocs, borné par `environment.volume.maxBlocks`) ; `gametest/VolumeGameTests.java`.
- Modify: `SpaceService` (`volumes()`), `RegisterSpaceEvent` (`airtightRule(AirtightRule)`), `Registrations`, `EnvironmentServiceImpl` (couche `eriniumspace:zone` : une zone `environment_override` fournit sa gravité, sa pression, sa température), `SpaceConfig`, `docs`.

**Interfaces:**
- Consumes: tâches 3 et 4.
- Produces :
  - `VolumeService.detect(ServerLevel, BlockPos inside) → Volume` : `Volume(boolean sealed, int blocks, List<BlockPos> leaks, AABB bounds)` ; borné : au-delà de `maxBlocks` ou ouvert sur un lieu sans pression : `sealed = false`, `leaks` non vide. `VolumeService.pressurize(ServerLevel, BlockPos inside, Environment inside) → Zone` crée une zone `cells` + `environment_override` liée au volume ; `release(Zone)`.
  - `AirtightRule.isAirtight(ServerLevel, BlockPos, Direction) → boolean` (par défaut : face pleine ; remplaçable par un mod : portes, sas).
  - **Fuite** : recontrôle toutes les `recheckSeconds` et sur casse/pose **dans la boîte** (`BlockEvent`), la pression **retombe vers l'extérieur** à une vitesse réglable `environment.volume.leakPerSecond` ; `VolumeEvent(Zone, Kind SEALED|LEAKING|RESTORED)`.
  - Gravité artificielle (M02) : `environment_override` avec `gravity` ; **intensité seule** (limite 1 de « Limits »).

- [ ] **Step 1: essais du cœur rouges** : `aClosedBoxIsSealed`, `aSingleHoleIsALeakAndIsReported`, `aVolumeAboveTheLimitIsNotSealed` (**et le parcours s'arrête**, mesuré en nœuds visités), `anOpenVolumeToVacuumIsNotSealed`, `nestedVolumesAreIndependent`, `theScanIsDeterministic` (même grille : mêmes fuites, même ordre).
- [ ] **Step 2: essais en jeu rouges** : `aSealedRoomHoldsItsPressure` ; `breakingAWallStartsALeakAndPressureFalls` ; `repairingTheWallRestoresThePressure` ; `aPistonOrExplosionHoleIsFoundAtTheNextRecheck` (limite documentée : c'est **le** rouge qui prouve qu'on la connaît) ; `aDoorOpeningEveryTickDoesNotFlood` (recontrôles bornés, mesure) ; `anAirtightRuleFromAModIsUsed` et `aRuleThatThrowsFallsBackToTheDefault` ; `aVolumeWithItsOwnGravityOverridesTheBody` ; `anOpenGiantVolumeStopsTheScan` ; `volumesSurviveARestart` ; `aBatchAbandonedReleasesTheVolume` ; `aClientCannotPressurize`.
- [ ] **Step 3: run rouge** (`:space-core:test --tests "*Volume*"`, `-Ptests=VolumeGameTests`), **Step 4: implémenter, vert, `build`**, **Step 5: commit** `feat(environnement): volumes étanches, fuites, gravité propre d'un volume`.

---

### Task 6: Application aux êtres et aux objets (L07, M01, M04, M06)

**Files:**
- Create: `server/environment/{GravityApplier, BreathApplier, ThermalApplier, RadiationApplier, ExposureSampler, Protections}.java` ; `api/environment/{EnvironmentRule, EnvironmentProtection, Hazard, Subject}` ; `client/VacuumSound.java` (côté client, `PlaySoundEvent`) ; `gametest/EnvironmentApplyGameTests.java`.
- Modify: `RegisterSpaceEvent` (`environmentRule(EnvironmentRule)`, `environmentProtection(EnvironmentProtection)`), `Registrations`, `SpaceServer.tick()` (échantillonnage tous les `sampleTicks`, garde par service), `config/SpaceConfig`, `docs`.

**Interfaces:**
- Consumes: tâches 3, 4, 5 ; sondes P1 à P3 (valeurs réelles de l'attribut, de l'événement, du coût de balayage).
- Produces :
  - `GravityApplier` : modificateur sur `ForgeMod.ENTITY_GRAVITY` des créatures **vivantes**, valeur = `gravité du lieu / 9,81 × valeur de base` ; compensation des entités **non vivantes** (objets, flèches, blocs qui tombent) par balayage borné (`environment.gravity.maxEntitiesPerTick`) ; **tout modificateur est retiré** quand l'effet cesse.
  - `BreathApplier` : `LivingBreatheEvent` ; la créature ne respire pas si la pression partielle d'oxygène du lieu est sous `environment.breath.minOxygenKpa` ; air propre d'un volume étanche honoré.
  - `ThermalApplier`, `RadiationApplier` : calculent l'exposition ; **la dose** (`DoseLedger`) s'accumule par sujet (joueur ou engin : `UUID`) et se sauve ; ni l'un ni l'autre n'inflige de dégât (D3) : ils publient `EnvironmentExposureEvent(subject, Hazard, double value, double dose)` (annulable) et appellent les `EnvironmentRule` enregistrées.
  - `EnvironmentProtection.factor(Entity, Hazard) → double` ∈ [0 ; 1] (combinaison, blindage d'un engin ; plusieurs protections se multiplient ; la valeur est bornée) ; `Hazard` = `RADIATION`, `COLD`, `HEAT`, `VACUUM`.
  - `EnvironmentRule` : `interface { Id id(); void apply(Subject s, Environment env, double exposure); }` ; une règle est appelée par `ModCalls`.
  - Son dans le vide : écouteur client lisant `environment.client.vacuumSound` ; pas d'envoi réseau nouveau si le réglage est faux (la pression locale vient du `ClientSpace`, déjà synchronisé : l'ajout d'un champ de pression locale est un ajout compatible, chiffré en octets par joueur).

- [ ] **Step 1: essais rouges** (coquilles : aucun appliquer ne fait rien) : `lowGravityLetsAPlayerFallSlower` (distance de chute sur 20 tics **mesurée contre la valeur normale**) ; `theModifierIsRemovedWhenTheZoneIsLeft` ; `theModifierIsRemovedOnDisconnectDeathAndWorldChange` ; `noModifierRemainsWhenTheSettingIsTurnedOff` ; `aNonLivingEntityFallsWithTheLocalGravity` (objet, flèche, bloc) ; `theSweepNeverExceedsItsBudget` (`maxEntitiesPerTick`, 2 000 entités) ; `aPlayerWithoutOxygenStopsBreathing` et `aSealedRoomLetsThePlayerBreathe` ; `radiationAccumulatesTheDose` (dose = flux × temps, à la tolérance du tic) ; `aProtectionLowersTheDose` et `protectionFactorIsClamped` ; `theDoseSurvivesARestart` (registre relu) ; `aRuleThatThrowsIsLoggedAndDoesNotBreakTheTick` ; `exposureEventCanBeCancelled` ; `nothingAppliesWithoutDeclaration` (`-Palone` : aucun modificateur, aucune dose, aucun événement) ; `AUTO` bascule à `ON` quand un corps déclare `eriniumspace:environment` (et inversement quand il disparaît) ; `aRemovedRuleKeepsTheDose` ; `aVesselHasItsOwnDose` (par identifiant d'engin).
- [ ] **Step 2: run rouge**, **Step 3: implémenter**, **Step 4: vert + `build`**, mesurer le coût d'un échantillonnage à 100 joueurs simulés et du balayage (noté, pas un seuil), **Step 5: commit** `feat(environnement): gravité, souffle, température, radiation et doses appliqués aux êtres et aux objets`.
- [ ] **Step 6: relecture indépendante** (un agent frais, sur le diff de cette tâche seule ; consignes : attributs qui restent, boucles, bornes, `-Palone`) ; corriger ce qu'elle trouve avec un essai rouge chacun, **avant** la tâche 7.

---

### Task 7: Fournisseur d'environnement pour AxionEngine (M5b)

**Files:**
- Create: `bridge/axion/{EnvironmentBridge, EnvironmentPush, RadialGravity}.java` ; `gametest/AxionEnvironmentGameTests.java`.
- Modify: `bridge/axion/AxionZones.java` (le calcul en dur disparaît : la valeur par défaut des mondes de vol devient **la sortie de la chaîne** qui, sans rien de déclaré, redonne exactement `new DimensionEnvironment(Vector.ZERO, Vector.ZERO, new Air(0, 63, 8500, 288.15))`), `server/Flights.java` (`apply()` appelle le pont), `bridge/axion/AxionBridge.java` (**garde dédiée** `has(PhysicsService.class, "environmentZones")` en plus de `compatible()`), `config/SpaceConfig`, `docs/BESOINS-AXIONENGINE.md`, `docs/CONFIGURATION.md`.

**Interfaces:**
- Consumes: tâches 3 à 5 ; A1 à A7 ; sondes P4 à P9 ; `Flights`, `Atmospheres`, `AxionZones`, `Universe.dominantBodyAt`, `PilotableBody` (lot 2).
- Produces :
  - `EnvironmentBridge.sync(ServerLevel)` : (1) `setEnvironment(key, DimensionEnvironment)` depuis l'environnement **du centre du monde de vol** (gravité vecteur, densité `P × densityPerKpa`, température) ; (2) **zones poussées** : les zones de forme boîte ou sphère de ce monde (et celles de `environment_override`) traduites en `EnvironmentZone` d'identifiant `eriniumspace:zone/<uuid sans tirets>` (**format confirmé par la sonde P4**), priorité = priorité du fournisseur, gravité en `REPLACE`, densité et température de l'air ; (3) **enveloppe** : au plus `environment.axion.maxZones` zones, les plus proches des engins d'abord, le reste **dit** dans le journal et par `/space environment` ; (4) une zone qui bouge de plus de `environment.axion.moveThreshold` est reposée (retrait puis pose, au plus `N` par tic) ; (5) **reprise** : à l'ouverture de chaque monde et au démarrage, tout est reposé (A4) ; (6) un refus d'AxionEngine (`IllegalStateException`, plafond atteint) est attrapé, les zones refusées sont comptées, jamais d'exception dans le tic.
  - `RadialGravity` : **`@Temporary(until = "AxionEngine CAP-66 : gravité centrée sur un astre", reason = "applyForce vers l'astre à chaque tic, faute de champ radial")`** ; pour chaque engin d'un monde de vol à portée d'un astre, `applyForce(masse × g(r), direction vers le centre)` ; **ne double pas** la gravité poussée du monde (la valeur poussée à zéro tant qu'un astre domine, relu par la sonde P7).
  - **Nettoyage des siens** : seules les zones au préfixe `eriniumspace:zone/` sont retirées ; celles d'un autre mod ne sont jamais touchées.
  - `docs/BESOINS-AXIONENGINE.md` : S5/S6 notées **livrées en forme poussée** (commit `103f2def`), restent demandées : gravité centrée (CAP-66), gravité de zone sur les joueurs, fournisseur par point (si l'enveloppe de 64 gêne), plafond.

- [ ] **Step 1: essais rouges** (coquilles : `sync` ne fait rien) : `withNothingDeclaredTheFlightEnvironmentIsExactlyTodaysHardcodedOne` (**non-régression** : égalité de `DimensionEnvironment` avec la valeur d'avant) ; `aProviderGravityIsPushedToTheDimension` ; `aSphereZoneIsPushedAndAssemblyFallsAtItsGravity` (chute d'un engin, tolérance de la sonde P5) ; `aZoneRemovedHereIsRemovedThere` ; `onlyOurZonesAreRemoved` (une zone d'un autre préfixe reste) ; `theEnvelopeIsNeverExceeded` (100 zones déclarées : au plus 48 poussées, le reste dit) ; `aRefusedZoneIsCountedNotThrown` (plafond atteint par une zone « étrangère », sonde P6) ; `aMovingZoneIsRepushed` ; `zonesAreRepostedAfterAWorldReopens` et `…AfterARestart` ; `aFreeShapeIsApproximatedAndSaid` ; `radialGravityPullsAVesselToTheBody` (déplacement mesuré contre `½·g·t²` à la tolérance de la sonde P7, **aucun double comptage**) ; `radialGravityStopsOutsideTheInfluence` ; **`theTemporaryIsListed`** (`listTemporary` : 5, dont `RadialGravity`) ; `withoutAxionEngineNothingIsPushedAndNothingThrows` (`-PaxionOff`) ; `anOldPinWithoutEnvironmentZonesIsNotAnError` (garde par présence de méthode : méthode absente simulée par neutralisation, **dit**).
- [ ] **Step 2: run rouge** : `-Ptests=AxionEnvironmentGameTests`, **Step 3: implémenter**, **Step 4: vert**, `build listTemporary` (compte attendu **5**), `-PaxionOff` sur cette classe.
- [ ] **Step 5: commit** `feat(axionengine): environnement fourni aux engins (M5b), zones poussées, gravité radiale provisoire`.
- [ ] **Step 6: relecture indépendante** (diff de la tâche : plafond, nettoyage des zones d'autrui, redémarrage, double gravité) ; corrections avec un essai rouge chacune.

---

### Task 8: Événements à conditions et conséquences (L24, L34, M20)

**Files:**
- Create: `core/events/{EventCondition, EventConditions, EventChain, Scenario}.java` ; `api/spaceevents/{EventCondition, EventConditions, EventChain, Scenario}` (si le cœur ne les expose pas déjà : un seul jeu de types, public) ; `server/ScenarioLoader.java` (data pack `data/<ns>/eriniumspace/scenarios/*.json`) ; `gametest/EventConditionGameTests.java`.
- Modify: `api/spaceevents/SpaceEventType` (ajouts **`default`**, donc compatibles : `canStart(EventContext)`, `conditions() → List<EventCondition>`, `onTick(EventContext, SpaceEvent)`, `onEnd(EventContext, SpaceEvent, EndReason) → List<EventChain>`), `core/events/EventRegistry`, `server/EventServiceImpl` (garde de démarrage, tic, enchaînements, limites), `RegisterSpaceEvent` (`scenario(Scenario)`), `core/events/EventOverride` (`catchUp`), `SpaceConfig` (`events.maxActive`), `docs`.

**Interfaces:**
- Consumes: `EventService`, `EventRegistry`, `EventContext` (serveur, univers, heure, aléa, `catchUp()`), tâches 3 et 4 (conditions sur l'environnement et les zones).
- Produces :
  - `EventCondition.test(EventContext) → boolean` (pur) ; `EventConditions.allOf/anyOf/not`, `playersOnline(int)`, `bodyExists(Id)`, `afterEvent(Id type, long seconds)`, `notWhileActive(Id type)`, `inDimension(Id)`, `environmentAt(Predicate<Environment>)` (le seul qui demande Minecraft : dans `space-api`, évalué dans `space-mod`).
  - **Départ** : `canStart` et les conditions sont jugés **avant** `SpaceEventStartEvent` ; une condition fausse = l'instance est **reportée** (pas perdue : un nouvel essai à l'intervalle suivant, compté `skippedByCondition`) ; une condition qui lève = fausse, journalisée.
  - **Pendant** : `onTick` chaque `events.tickSeconds` (existant) ; si une condition `while` devient fausse, l'événement est terminé (`EndReason.CONDITION`), jamais laissé à moitié.
  - **Enchaînement et scénarios** : `EventChain(Id type, long delaySeconds, EventCondition condition)` ; profondeur bornée (`events.maxChainDepth` 8), nombre d'actifs borné par `events.maxActive` ; un scénario est une suite d'étapes (type, délai, condition) déclarée en data pack ou par l'API, sauvegardé avec sa progression.
  - **L34** : `catchUp` par type (`EventOverride.catchUp`), **vérifié** : `events.history` borne l'historique, les dates réelles (`Instant`) y sont gardées et relues après un redémarrage.

- [ ] **Step 1: relire** `EventRegistry`, `EventServiceImpl`, `SpaceEventImpl` : comment le temps d'univers avance quand le serveur est arrêté, ce que fait le rattrapage aujourd'hui ; **corriger la description de L34 dans « Écarts à l'exécution » avant d'aller plus loin** (c'est le seul point du lot dont la portée exacte n'a pas été relue au moment du plan).
- [ ] **Step 2: essais rouges** (coquilles : `canStart` vrai, conditions ignorées) : cœur `EventConditionTest` : `allOfIsFalseWhenOneIsFalse`, `anyOfNotAndNesting`, `aThrowingConditionIsFalse` ; en jeu : `anEventWaitsForItsCondition` ; `aSkippedInstanceIsCountedAndRetried` ; `anEventEndsWhenItsWhileConditionTurnsFalse` ; `aChainStartsTheNextEventAfterItsDelay` ; `aChainCannotLoopForever` (profondeur) ; `maxActiveIsEnforced` ; `aScenarioProgressesAndSurvivesARestart` ; `aScenarioFromADataPackIsLoaded` ; `catchUpIsPerType` et `aLongStopDoesNotFireADozenEvents` (rattrapage borné, mesuré) ; `realDatesSurviveInTheHistory` ; `aTypeRemovedByAModKeepsItsPendingChain` ; `existingEventTypesStillWork` (les trois types de l'exemple sans changement : non-régression) ; `anEventTypeThatThrowsInAHookIsLoggedAndEnded` ; `aClientCannotStartAnEvent` ; `aBatchAbandonedRestoresTheScenarios`.
- [ ] **Step 3: rouge, Step 4: implémenter, Step 5: vert + `build`, Step 6: commit** `feat(evenements): conditions de départ, conséquences, enchaînements et scénarios, rattrapage par type`.

---

### Task 9: Météo spatiale et planétaire (M20, M05, M06)

**Files:**
- Create: `core/weather/{SolarLaw, BuiltinSolarLaws, SeasonLaw}.java` ; `api/weather/{SolarLaw, SpaceWeatherService, WeatherState}` ; `server/{SpaceWeatherServiceImpl, SolarLayer}.java` ; `gametest/SpaceWeatherGameTests.java`.
- Modify: `SpaceService` (`weather()`), `RegisterSpaceEvent` (`solarLaw(Id, SolarLaw)`), `BuiltinLaws` (loi de météo `clock_linked` : probabilités liées à la phase du jour et de l'année de l'astre), `EnvironmentServiceImpl` (couche `SolarLayer` : le flux de radiation et la température reçoivent l'activité), `bridge/axion/EnvironmentBridge` (tâche 7 : pousse vent, pluie et humidité si des valeurs libres `eriniumspace:wind_x/y/z`, `eriniumspace:rain`, `eriniumspace:wet` sont posées), `EventConditions` (`solarActivityAtLeast(Id star, double)`), `SpaceConfig`, `docs`.

**Interfaces:**
- Consumes: tâches 2, 3, 7, 8 ; `LevelClock`/`LevelWeather` (lot 3), heure d'univers.
- Produces :
  - `SolarLaw.activity(Id star, long universeSeconds, long seed) → double` ∈ [0 ; 1] (D10) ; lois intégrées `fixed` et `seeded_cycle` (période `weather.solar.<étoile>.period`), remplaçables ; `SpaceWeatherService.solarActivity(Id star)`, `weatherAt(ServerLevel) → WeatherState(boolean raining, boolean thundering, double intensity, Map<Id,Double> custom)`.
  - Loi de météo `clock_linked` : une pluie plus probable à tel moment du jour ou de l'année de l'astre, **graine du monde**, déterministe ; l'exemple ne la choisit que par JSON.
  - La **température d'un lieu** suit le jour et l'ombre (M05) : `ThermalModel.local` reçoit l'heure du jour de l'astre (fourni en tâche 3, branché ici sur l'activité) ; les remplacements d'effets passent par `EnvironmentRule`.
  - Un orage solaire (événement de l'exemple) **monte l'activité** pendant sa durée par `SpaceWeatherService.boost(Id star, double, long seconds)` (borné [0 ; 1], se retire seul).

- [ ] **Step 1: essais du cœur rouges** : `fixedLawIsConstant`, `seededCycleIsDeterministicForASeed`, `activityIsAlwaysInUnitRange` (balayage de graines et de dates), `differentSeedsGiveDifferentCycles`, `seasonLawRepeatsEachYear` ; **en jeu** : `solarActivityRaisesTheRadiationFlux` (deux activités, deux lectures, rapport vérifié) ; `aBoostEndsByItself` ; `rainOnABodyFollowsItsClockLaw` ; `theWeatherIsTheSameAfterARestartForTheSameSeed` ; `windRainAndWetArePushedToAxionEngine` (AxionEngine présent ; `-PaxionOff` : rien, sans erreur) ; `aSolarLawFromAModIsUsedAndOneThatThrowsFallsBackToFixed` ; `aRemovedLawKeepsTheSetting` ; `nothingChangesWithoutDeclaration` (`-Palone`).
- [ ] **Step 2: rouge, Step 3: implémenter, Step 4: vert + `build`, Step 5: commit** `feat(meteo): météo spatiale et planétaire, activité solaire, loi liée à l'horloge`.

---

### Task 10: Météorites (M19)

> **Sonde P8 (27/12, voir « Écarts à l'exécution ») :** un `FallingBlockEntity` n'envoie sa position aux clients que toutes les 20 tics (intervalle de suivi 20) ; **poser `hurtMarked = true` à chaque tic** fait partir un paquet de vitesse par tic (39 tics sur 40) : `MeteorFlight` le fait, sinon la météorite saute. Une météorite poussée hors des chunks qui tiquent s'arrête (105 blocs sur 180 demandés dans la sonde) : limite 7 confirmée.

**Files:**
- Create: `core/meteors/{Trajectory, Ablation, CraterShape}.java` (pur) ; `api/meteors/{MeteorService, MeteorSpec, Meteor, MeteorImpactEvent, MeteorVehicleHitEvent}` ; `server/{MeteorServiceImpl, MeteorFlight, CraterPlan}.java` ; `gametest/MeteorGameTests.java`.
- Modify: `SpaceService` (`meteors()`), `api/vessels/PilotableBody` (méthode `default applyImpulse(Vec3d impulse, Vec3d at)` qui ne fait rien ; `AxionBody` la surcharge par `Assembly.applyImpulse`, **gardée par présence de méthode**, A6), `Registrations`, `SpaceCommands` (`/space meteor spawn|list|clear` : niveau 3), `SpaceConfig`, `docs`.

**Interfaces:**
- Consumes: `StructureService.place` et `Blueprint.builder` (lot 3), `RegionService` (protection : cause EXPLOSION), `VesselService`, tâches 3 (densité de l'air du lieu) et 8 (événement qui fait tomber).
- Produces :
  - `MeteorSpec(Id id, Vec3d entry, Vec3d velocity, double mass, double radius, ResourceSpec resources, BlockState-id visual, long seed)` ; `MeteorService.spawn(ServerLevel, MeteorSpec) → Meteor` ; `Meteor` : `position()`, `state()` (`ENTERING`, `FALLING`, `IMPACTED`, `ABANDONED`), `cancel()`.
  - **Pur** : `Trajectory.step(pos, vel, gravity, airDensity, dt)` (traînée par densité) ; `Ablation.massAfter(mass, speed, density, dt)` ; `CraterShape.of(energy, soilHardness, seed) → rayon, profondeur, éjectas` (déterministe).
  - **Serveur** : un `FallingBlockEntity` sans gravité propre, vitesse posée chaque tic (**sonde P8**), particules envoyées par le serveur ; **entrée atmosphérique** : la masse et la vitesse suivent `Ablation` à travers la densité de `environment.at(pos)` (**donc pas d'entrée dans le vide**) ; **impact** : `MeteorImpactEvent` annulable, puis cratère = `CraterPlan` (plan fait par du code) posé par `StructureService.place` (paced, protégé, annulable, **journal d'annulation du lot 3**), ressources = blocs déclarés dans `ResourceSpec`, au centre ; une région qui interdit l'`EXPLOSION` : cratère **refusé pour ses cases**, dit dans l'événement.
  - **Engins** : à chaque tic, distance du segment parcouru aux engins du monde (balayage linéaire ; l'index spatial est au lot 5) ; sous `meteors.craftHitRadius` : `MeteorVehicleHitEvent`, puis `PilotableBody.applyImpulse(m·v·efficacité)` ; **aucun dégât** (D7, A6).
  - **Bornes** : `meteors.maxActive`, `meteors.maxPerChunkRadius`, atterrissage choisi dans des chunks **chargés** (limite 7 de « Limits ») ; arrivée sur un chunk déchargé : `ABANDONED`, compté ; l'état en vol est **volatil** (une météorite en vol ne survit pas à un arrêt : documenté, le cratère déjà commencé, lui, est défait ou fini par le journal du lot 3).

- [ ] **Step 1: essais du cœur rouges** : `aBodyFallsAlongAParabolaWithoutAir`, `dragSlowsTheBodyInAThickAir`, `ablationNeverGoesNegative`, `aBiggerEnergyMakesABiggerCrater`, `theCraterIsDeterministicForASeed`, `trajectoryNeverNaN`.
- [ ] **Step 2: essais en jeu rouges** : `aMeteorFallsAndImpactsAtTheComputedPoint` ; `theMeteorBurnsUpInAThickAtmosphere` (masse à l'impact < masse d'entrée, mesurée) ; `noAblationInVacuum` ; `anImpactDigsAPacedCrater` (volume creusé, sans geler le tic : millisecondes par tic **mesurées**) ; `theCraterLeavesTheDeclaredResources` ; `aProtectedRegionKeepsItsBlocks` ; `aCancelledImpactLeavesTheWorldUntouched` ; `anImpactCanBeUndone` (journal) ; `aMeteorOnAnUnloadedChunkIsAbandonedAndCounted` ; `theLimitsAreEnforced` ; `aVesselHitReceivesAnImpulseNotDamage` (AxionEngine présent ; `-PaxionOff` : événement publié, rien d'appliqué, sans erreur) ; `unloadingTheWorldCancelsItsMeteors` ; `aMeteorEventFromTheScenarioFires` (tâche 8) ; `aClientCannotSpawnAMeteor` ; `nothingFallsWithoutDeclaration` (`-Palone`).
- [ ] **Step 3: rouge, Step 4: implémenter, Step 5: vert + `build`** (`:space-api:javadoc` : nouveau paquet public), **Step 6: commit** `feat(meteorites): trajectoire, entrée atmosphérique, impact, cratère posé par le service, impulsion sur les engins`.
- [ ] **Step 7: relecture indépendante** (cratère et protection, chunks déchargés, mondes déchargés en vol, engins) ; corrections avec un essai rouge chacune.

---

### Task 11: L'exemple, la documentation, les mesures, la passe complète, le film

**Files:**
- Modify (exemple : **tout le contenu vit ici**, par l'API publique seule : `checkPublicApiOnly`) : `space-example/src/main/resources/data/eriniumspace_example/eriniumspace/bodies/{moon,cinder,home}.json` (composant `eriniumspace:environment` : atmosphère de Home, rien sur Luna, Cinder chaude et irradiée, bouclier magnétique de Home), `…/zones/*.json` (une nébuleuse ralentissante, une ceinture de radiation, une zone à gravité réduite), `example/common/Declarations.java` (un fournisseur d'exemple, une règle `EnvironmentRule` de froid léger et d'avertissement, une `EnvironmentProtection` « combinaison » lue d'un objet, une loi solaire), `example/server/Events.java` (**l'orage solaire passe par `SpaceWeatherService.boost` et a des conditions** ; une pluie de météorites enchaînée à une alerte ; la comète existante inchangée), `example/server/{Sites,Commands}.java` (commande `habitat` : pose un volume étanche et le pressurise).
- Create: `example-tests/EnvironmentExampleGameTests.java`, `tools/film-environnement.cmd` (sur le modèle de `tools/film-mondes.cmd`).
- Modify (docs) : `docs/MODDING.md` (**en anglais** : sections « Environment and providers », « Zones », « Sealed volumes », « Applying environment to entities », « Space and planet weather », « Events with conditions, chains and scenarios », « Meteors », « Providing the environment to AxionEngine » ; section « Limits » avec les sept impossibilités ci-dessus), `docs/CONFIGURATION.md` (**en anglais**, tout le tableau des réglages), `docs/BESOINS-AXIONENGINE.md`, `docs/superpowers/plans/2026-12-17-feuille-de-route.md` (lot 4 : fait), `tasks/todo.md` (tableau du lot 4, « à voir à la main »), `tasks/lessons.md`, `docs/AUDIT-API-LIMITES.md` (rien : les identifiants restent rangés par la feuille de route).

**Interfaces:** consomme toutes les tâches 1 à 10 ; ne produit que de l'exemple, de la documentation, des mesures et le film.

**Laissés par la tâche 2c (28/12), à traiter avec les mesures :**

- **coût des dimensions de vol plus hautes** : 151 sections par chunk au lieu de 28 (mémoire, lumière, octets envoyés) ;
- **stabiliser `twoCraftShareACellWhenCloseAndSplitWhenTheyLeave`** (instable aussi sur la base) ;
- **distance parcourue (cause trouvée à la tâche 6b)** : les « 45 % du chemin » de la sonde 2c sont le plafond de vitesse
  par défaut d'AxionEngine, **300 m/s** par corps (R-180, `docs/guides/PHYSICS.en.md` « Top speed ») : l'engin d'essai
  `two_seats` n'a pas de `max_speed` (2 982,5 m en 200 tics = 298 m/s ; 884,3 m en 60 tics = 295 m/s, pour 650 demandés).
  Ce plafond borne la vitesse réelle, pas les blocs divisés par l'échelle. Il se relève par la définition
  (`"physics": {"max_speed": …}`, schéma 16), `axion-server-overrides.toml`, l'API ou une commande. **Choix recommandé
  pour l'exemple : garder `"max_speed": 680` dans ses définitions** (le skiff l'a déjà) ; toute nouvelle définition
  d'engin de l'exemple qui doit dépasser 300 m/s le déclare, et les chiffres de durée se **mesurent** (tâche 11).

**Laissés par la tâche 4 (28/12), à traiter avec les mesures :**

- **mesurer la recherche de zones à 4 096 zones et avec beaucoup de joueurs** : elle est linéaire (un index spatial si
  nécessaire) ; depuis la tâche 5, la couche `eriniumspace:zone` de l'environnement la parcourt aussi ;
- **jouer en jeu `/space zone create|move|remove`**.

**Laissé par la tâche 5 (28/12) :** mesurer le coût d'un balayage de `environment.volume.maxBlocks` blocs (un volume se
balaie d'un seul coup) et d'un grand nombre de volumes recontrôlés ; rien n'est mesuré.

- [ ] **Step 1: essais de l'exemple** (API publique seule) : `lunaHasLowGravityForThePlayer` (chute plus lente que sur Home, mesurée) ; `homeHasABreathableAirAndLunaHasNone` ; `theRadiationBeltAccumulatesDoseAndTheSuitProtects` ; `theHabitatHoldsAirAndLeaksWhenBroken` ; `theNebulaSlowsTheSkiff` (le skiff de l'exemple lit `view.environment()` : **vérifie le contrat de la tâche 7**) ; `theSolarStormRaisesTheRadiationOnlyWhenItsConditionHolds` ; `aMeteorShowerDigsACraterOnCinder` ; `theExampleStillWorksWithoutAxionEngine` (`-PaxionOff`).
- [ ] **Step 2: passe complète** (lanceur, `-Machine minipc`, aucune autre session ne lance ; **une seule fois, en fin de lot**) : `.\gradlew.bat build listTemporary --rerun-tasks` (**5 `@Temporary`** attendus, dont `RadialGravity`) ; GameTests du moteur avec AxionEngine ; avec `-PaxionOff` ; avec `-Palone` ; GameTests de l'exemple avec et sans AxionEngine. Lire chaque ligne `All N required tests passed`. Tout essai tombé hors périmètre se rejoue seul sur la base avant d'être imputé au lot. Un essai instable : `-Prepeat=20`, dit avec la cause (leçon : pas de relance jusqu'au vert).
- [ ] **Step 3: mesures** (`-Sensible`, une valeur chacune, **pas un objectif**) consignées dans « Écarts à l'exécution » : une requête de la chaîne (ns) à 1, 5 et 20 fournisseurs ; 1 000 zones en requête linéaire ; échantillonnage de 100 joueurs ; balayage de 512 et 2 000 entités non vivantes ; parcours de volume de 1 000 et 20 000 blocs ; pose de 64 zones chez AxionEngine ; pose d'un cratère (ms par tic) ; coût de la chaîne d'événements ; **valider ou corriger chaque valeur par défaut du tableau des réglages et le dire**.
- [ ] **Step 4: serveur dédié, jars construits** (comme aux lots 1 et 3) : démarrer, créer une zone et un volume, arrêt brutal (`taskkill`), redémarrage : zones, dose et volumes relus, zones reposées chez AxionEngine ; `/space check`.
- [ ] **Step 5: film** `environnement` (vrai client, scénario conduit par le film, `-Sensible`, **vidéo pour Killian** dans `C:\Users\killi\Videos\Erinium Space\Lot 4 - Environnement.mp4`, **10 vidéos au plus** : 7 aujourd'hui, la plus ancienne partirait à la 11e) : (1) saut sur Luna (gravité réduite) puis sur Home ; (2) entrée dans la ceinture de radiation, la dose monte, la combinaison protège ; (3) l'habitat étanche, un mur cassé, la pression qui tombe, réparé ; (4) l'orage solaire annoncé puis ses effets ; (5) une météorite : entrée, impact, cratère posé progressivement, ressources ; (6) le skiff dans la nébuleuse puis près d'un astre (gravité radiale provisoire). Puis **supprimer les images extraites** une fois la vidéo copiée et vérifiée, et **prévenir Killian** du chemin.
- [ ] **Step 6:** noter dans `tasks/todo.md` ce qu'aucun essai ne joue : gravité du joueur local sur un vrai client, son dans le vide, rendu de la météorite, ressenti d'une dose, saccades d'un bloc qui tombe à haute vitesse.
- [ ] **Step 7: ménage** (réflexe de fin de lot) : mesurer et nettoyer mondes d'essai, journaux, images ; dire ce qui est libéré. **Commit** `feat(exemple): environnement, zones, habitat étanche, orage solaire, pluie de météorites ; doc du lot 4`.

---

## Espace lointain (demandé par Killian le 27/12)

Étude : `docs/superpowers/specs/2026-12-27-analyse-espace-lointain.md` (on garde la méthode, on corrige ce qui empêche de
la voir ; pas d'empilement de dimensions). Killian : « Oui, ajoute-les ». Les six corrections et leur place :

| n° de l'étude | Correction | Tâche |
|---|---|---|
| 1 | Fond noir en vol : `ExampleEffects` vise aussi la dimension `flight` | **2b** |
| 2 | Planète sous le vaisseau à la sortie (`AtmosphereExitEvent.anchor`, environ 1,3 rayon), dans l'exemple ; en faire un réglage du moteur seulement si l'essai est bon | **2b** |
| 3 | Recentrage symétrique (environ 1500 blocs ; ne plus toucher x/z quand seul Y dépasse) ; `min_y` bas pour la dimension de vol ; lever au besoin le refus d'une case au-dessus du toit (`Flights.java:211-212`) | **2c**, après les sondes 2 à 4 |
| 4 | Montée qui s'étire : loi ci-dessus (**tâche 2**), puis échelle verticale posée par vaisseau (`Assembly.setDistanceScale`, axes `ALL`, valeur `metresPerBlock`) et ciel qui s'assombrit puis montre la courbure | **2** puis **6b** |
| 5 | Poussière qui défile selon la position dans l'univers, vaisseaux lointains dessinés | **11** |
| 6 | Un astre ou une ceinture très inclinés, une station au-dessus du plan (données de l'exemple) | **11** |

- **2b** (exemple seul, petit) : n° 1 et 2, et corriger `docs/BESOINS-AXIONENGINE.md` ligne D2 (l'échelle par vaisseau existe depuis le 18/12).
- **2c** (moteur et données) : sondes serveur d'abord : montée, plongée et trajet horizontal de même durée et vitesse (échelles 20 et 1) ; plongée à 650 m/s avec les chunks d'arrivée non prêts (perte sous `min_y − 64`, calculée, non observée) ; comportement d'AxionEngine à ±1500 blocs. Puis n° 3.
- **6b** (moteur et exemple) : n° 4. Sondes : atterrissage et portance avec l'échelle près du sol ; l'exemple déclare `near` 50, `far` 150, S 20 (**valeurs de départ, non mesurées** : environ 7,7 km à Y = 500, soit environ 12 s de montée à 650 m/s par le calcul). Relu avec la tâche 7.
- **Tâche 7** : l'air d'AxionEngine est une exponentielle en Y à une seule hauteur d'échelle ; il ne suivra pas la loi au-delà de `near`. Choisir la meilleure approximation et écrire l'écart mesuré dans la doc.
- **Tâche 11** : n° 5 et 6 ; la sonde 1 (le recentrage se voit-il ?) sur le vrai client du film ; coût d'une dimension de vol plus haute (mémoire, octets envoyés).
- Aucun `@Temporary` de plus.

---

## Le ciel des planètes (demandé par Killian le 27/12 : « Oui, ajoute-les »)

Aujourd'hui (mod d'exemple, lu dans le code, jamais vu sur un vrai client) : depuis un sol, les planètes et lunes
voisines sont dessinées (`ExampleSky.renderNeighbours`), avec la même force de jour et de nuit ; ni astéroïdes, comètes,
épaves, stations ni météorites lointaines ; le soleil et la lune de Minecraft restent dessinés (à vérifier en jeu).

**Tâche 6c, après 6b.** Le moteur donne les données, l'exemple dessine.

- **Visibilité du ciel** (cœur, pur) : `core/environment/{SkyVisibility, BuiltinSkyVisibility}.java`, loi nommée par `Id`,
  remplaçable par un mod comme `AltitudeLaw`. Entrées : hauteur de l'étoile sur l'horizon local, pression à l'altitude
  `A` (tâche 2), intensité de pluie, plancher de la classe d'objet. Sortie dans [0 ; 1] :
  `1 − air · jour · (1 − plancher)`, puis `× (1 − pluie)`, avec `air = min(1, P / 101,325 kPa)` et `jour` un fondu lisse
  de la hauteur de l'étoile entre −12° et +6°. Planchers de départ, réglables et non mesurés : 0,25 pour les planètes et
  les lunes (pâles de jour), 0 pour les étoiles, astéroïdes, comètes et stations.
- Essais : `noAirIsAlwaysFullyVisible`, `planetsArePaleByDayUnderThickAir`, `everythingIsFullAtNight`,
  `twilightIsMonotone`, `rainHidesTheSky`, `badInputsAreNeutral`. **Sans `BodyEnvironment` : 1 partout**, comme aujourd'hui.
- API client : la visibilité de la position du joueur, lisible par le mod qui dessine.
- **Exemple** : planètes et lunes modulées par la visibilité ; astéroïdes proches, comètes, épaves et stations dessinés
  aussi dans le ciel des planètes (mêmes directions, tournées avec l'astre) ; soleil et lune de Minecraft remplacés par
  notre étoile et nos lunes (`DimensionSpecialEffects` des dimensions de l'exemple).
- **Sonde avant de remplacer le soleil** : la direction de l'étoile dessinée doit suivre le même temps que la lumière du
  monde (`dayTime`) ; sinon il ferait jour sans soleil. Le jour propre à chaque planète est un sujet à part (mixins, à
  prototyper) : la tâche 6c ne le promet pas.
- **Tâche 10** (météorites) : en plus du bloc qui tombe, le serveur annonce aux joueurs de la dimension une météorite en
  vol (identifiant, départ, vitesse, tic) pour que l'exemple dessine sa **traînée de loin** ; octets envoyés mesurés,
  réglage pour couper.
- **Tâche 11** : le film montre le même ciel de jour et de nuit, avec et sans air.
- Aucun `@Temporary` de plus.

---

## Ordre et lancements

`1 → 2 → 2b → 2c → 3 → 4 → 5 → 6 → 6b → 6c → 7 → 8 → 9 → 10 → 11`, **une tâche à la fois**. Le dépôt reste vert à chaque étape : la tâche 1 n'ajoute que des sondes ; la tâche 2 est du cœur sans effet ; la tâche 3 fournit `environment()` mais n'applique rien (D1 : `AUTO` sans déclaration) ; 4 précède 5 (le volume est une zone) et 7 (le pont pousse les zones) ; 6 précède 7 (la relecture de 6 évite de bâtir le pont sur un défaut d'application) ; **7 est placé après 3, 4, 5** parce qu'il traduit leur sortie, et **avant 9 et 10** qui ajoutent vent, pluie et météorites à ce qu'il pousse ; 8 précède 9 (conditions de l'activité solaire) et 10 (un scénario déclenche la pluie) ; 11 clôt.

**Verrouillage** : par le lanceur commun (skill `lancer-minecraft`), mini PC, un lancement par tâche de vérification **groupée** (`cmd /c "compilation & essais du cœur & essais en jeu ciblés"`). Les passes complètes (`build listTemporary --rerun-tasks`, moteur, `-PaxionOff`, exemple, exemple `-PaxionOff`, `-Palone`) **seulement à la tâche 11** ; les tâches 1 à 10 ne lancent que leurs essais ciblés. Le film et les mesures passent seuls (`-Sensible`). **Relectures indépendantes** après les tâches 6, 7 et 10 (agent frais, diff de la tâche seule), chaque défaut corrigé avec un essai rouge mesuré par neutralisation et consigné.

## Ce que le lot 4 laisse

| Manque | Attend |
|---|---|
| Gravité **centrée sur un astre** pour les engins (provisoire `@Temporary`, compte 5) | AxionEngine CAP-66 (M13/M14 selon son numérotage) |
| Gravité de zone sur les **joueurs** par la physique d'AxionEngine ; notre attribut en tient lieu | AxionEngine (même demande) |
| **Dégâts** d'impact (météorites) sur un engin ; impulsion seule | AxionEngine M6 (`applyImpact`) ; lot 5 (M09) |
| Index spatial pour des milliers de zones et de corps (balayages linéaires, L64) | lot 5 |
| Sortie en apesanteur, gravité et air **sur les étages** et le passage atmosphère↔espace | lot 9 (M03 d'AxionEngine) |
| Gravité du joueur local, son dans le vide et rendu des météorites vérifiés sur un **vrai client** | à regarder à la main (todo) |
| Météorite **en vol** qui survit à un arrêt ; météorite sur chunk déchargé | volontairement non (limite 7) |
| Fournisseur « par point » interrogé par la physique, pression et composition vues d'AxionEngine | à demander à AxionEngine si l'enveloppe de 64 zones gêne |
| Orientation de la gravité d'une zone (côté Minecraft) | impossible (limite 1) |

## Écarts à l'exécution

### Tâche 1 : sondes (27/12, épingle `20261227.130226`, api -261 / mod -254, mini PC)

Valeurs **lues** par les sondes (`EnvironmentProbeGameTests`, `AxionEnvironmentProbeGameTests`, lignes `env probe P…` du journal). Sauf mention, une seule valeur par sonde (pas de répétition). Une sonde est restée **rouge** une première fois sur chaque point où le relevé était faux ou la sonde mal écrite ; les corrections de sonde sont dites.

| Sonde | Valeur lue | Verdict sur le relevé |
|---|---|---|
| P1 (M1, M4) | zombie en chute libre : 13,25 blocs en 20 tics ; avec `ENTITY_GRAVITY` 0,08 → 0,01 (modificateur −0,07 `ADDITION`) : 1,66 bloc (rapport 0,125 = 0,01/0,08) ; **un zombie sans IA ne tombe pas du tout (0,0 bloc)** ; le paquet d'attributs envoyé au joueur porte le modificateur (oui) ; `removeModifier` rend 0,08 et le client est prévenu (oui) ; le joueur simulé n'est pas déplacé par le serveur (0,0) : son client le fait | **confirmé** pour les créatures vivantes avec IA et pour la synchronisation ; ajout : une créature `noAi` ne tombe pas, la gravité ne la concerne pas ; le mouvement du joueur local reste **non vérifiable sans vrai client** (M4 tel que dit) |
| P2 (M2) | `LivingBreatheEvent` : 20 fois en 20 tics pour un zombie ; **0 fois pour un joueur simulé que personne ne tique** (la connexion simulée n'est pas dans la boucle du serveur) et 20 sur 20 quand la sonde appelle `doTick()` ; défauts `consume=1`, `refill=0`, `canBreathe`, `canRefillAir` vrais ; avec `setCanBreathe(false)` : air du zombie 300 → 200 en 100 tics, 0 à 300 tics, vie 20 → 14 à 360 tics (noyade vanille) ; joueur : air 200 à 100 tics, vie 14,8 à 100 tics (**cause non élucidée**, l'air n'était pas encore vide), 0,0 à 360 tics | **confirmé** : l'événement part à chaque tic, les dégâts d'étouffement restent ceux de Minecraft ; ne se vérifie pas pour un vrai joueur (non sondé) : le plan n'en dépend pas |
| P3 (M3) | objet au sol : 7,43 blocs en 20 tics, 1,49 avec une compensation de 80 % de sa gravité ; flèche : 8,95 et 1,06 ; bloc qui tombe : 7,43 et 1,49 ; coût d'un balayage de toutes les entités du monde qui écrit leur mouvement : **131 µs pour 649 entités et 303 µs pour 2 152** (premier lancement), **199 µs pour 611 et 410 µs pour 2 100** (second lancement, machine plus chargée), médiane de 40 balayages, sur le fil du serveur | **confirmé** : gravité en dur, compensable par balayage ; le coût est de l'ordre de 0,15 à 0,3 µs par entité et par tic, **il varie du simple au double d'un lancement à l'autre** : le plafond `environment.gravity.maxEntitiesPerTick` reste nécessaire, sa valeur de départ n'est pas déduite d'une seule mesure |
| P8a (M5) | `FallingBlockEntity` avec `setNoGravity(true)`, `disableDrop()` et `dropItem = false`, vitesse posée à chaque tic, de 60 blocs de haut : à 3 blocs/tic il disparaît au sol après 22 tics, à 10 blocs/tic après 8 tics, **sans poser de bloc de sable dans la colonne ni laisser d'objet** ; le témoin vanille (gravité normale, rien changé) pose du sable (au niveau du sol) après 68 tics : la sonde sait donc voir une pose | **confirmé** : météorite = bloc qui tombe sans gravité, sans pose ; le jet de l'impact (cratère, événement) reste à notre charge (tâche 10) ; le témoin a d'abord ne rien posé deux fois (relief naturel) : la sonde pose maintenant un sol de pierre sous chaque lieu d'arrivée |
| P8b (M5) | `FALLING_BLOCK` : portée de suivi 10 chunks, **intervalle de mise à jour 20 tics** ; vitesse posée seule : 1 ajout, 0 déplacement relatif, 2 téléportations, 2 vitesses sur 40 tics (paquets dans 2 tics sur 40) ; avec `hurtMarked = true` à chaque tic : 1 ajout, 41 paquets de vitesse (paquets dans 39 tics sur 40), toujours 2 téléportations ; 60 blocs parcourus des deux côtés | **corrige M5** : un client voit la météorite (ajout reçu) mais, vitesse seule, sa position n'est corrigée que toutes les 20 tics ; **`hurtMarked` à chaque tic est nécessaire** (tâche 10) ; la fluidité côté client reste à regarder à la main |
| P8c (M5, limite 7) | météorite poussée à 3 blocs/tic pendant 60 tics à travers des chunks non forcés : **105 blocs sur 180** (du chunk 3 au chunk 10), toujours là, position non tiquante à la fin, tiquante pendant 35 tics sur 60 | **confirmé** limite 7 : hors des chunks qui tiquent, une entité s'arrête ; le plan n'avait rien à changer |
| P4 (A2) | zone BOX (gravité −1,6 `REPLACE`, densité d'air 0,2, température 200 K) : **gravité lue −1,6 dès l'appel qui l'a posée** et deux tics après, −9,81 hors de la boîte, densité 0,2 dedans et 1,2125 dehors, 200 K et 288,15 K ; trois zones superposées (priorité 0, 5 et 1) : −3,0 (la plus haute gagne), ordre d'application rendu par `zones()` : par priorité croissante ; `remove` : `true` puis `false` ; sphère de rayon 10 : −1,0 au centre, −9,81 à 12,5 blocs ; identifiants **acceptés** `eriniumspace:zone/<32 hex>` et `eriniumspace:zone/a`, **refusés** (`IllegalArgumentException`, message « identifiant <ns>:<chemin> attendu ») `eriniumspace:Zone`, `zone`, `eriniumspace:`, `eriniumspace:with space`, `:zone`, `Eriniumspace:zone` | **confirmé** (A2) ; le format `eriniumspace:zone/<uuid sans tirets>` est celui du plan |
| P5 (A5) | engin libre sans air : dans une zone de gravité 1,6 sa vitesse verticale passe de −0,08 à −3,12 m/s en 40 tics (**accélération −1,52 m/s²**, 5 % sous les 1,6 attendus ; chute de 3,25 blocs pour 3,2 attendus) ; zone retirée : **−9,18 m/s²** (6 % sous 9,81) | **confirmé** : la zone commande bien la chute d'un engin ; écart systématique d'environ 5 % sous la valeur dite, **non expliqué** (tolérance de l'essai : [1,2 ; 2,2] et [8,5 ; 11]) |
| P6 (A3) | 64 zones acceptées, la 65e refusée par `IllegalStateException` : « zone … du mod eriniumspace refusée : eriniumspace:test_flight tient déjà 64 zones, le plafond de physics.environment_max_zones (64) » (le message nomme le mod, la zone, la dimension et le réglage, en français) ; remplacer une zone du même identifiant au plafond : accepté ; en retirer une libère une place ; une autre dimension accepte sa zone | **confirmé** (A3) ; le plafond observé est bien 64 sur ce jeu d'essai |
| P7 (A5, A6) | engin de 355 kg à 1 000 blocs d'un centre, gravité du monde nulle, sans air : **0,0 bloc de dérive en 40 tics sans force** ; `applyForce(masse × 1,62)` vers le centre à chaque tic pendant 100 tics : **18,73 blocs** (20,25 attendus depuis le repos, soit 92,5 %), vitesse −7,16 m/s (8,1 attendus), dérive latérale < 0,01 bloc | **confirmé** : la gravité radiale par `applyForce` marche, sans double comptage quand le monde est mis à zéro ; **le résultat est 7,5 % sous le calcul** (même sens que P5, ~5 à 8 % : le pas de la physique n'est pas pris en compte par notre calcul), à noter dans `RadialGravity` |
| P9 (A1, A4) | `setEnvironment(gravité 3, vent et air absents)` : `environment(level)` rend gravité source **API**, vent/air/rafales source **NONE** ; échantillon : gravité −3,0, vent 0, densité d'air **1,225** (le défaut de l'air n'est pas remis à zéro quand le champ est « non dit ») ; `setEnvironment(NONE)` : plus de source API ; zones d'un monde fermé (dossier effacé) puis rouvert sous la même clé : **1 avant, 1 pendant, 1 après** | A1 **confirmé** (champ absent = non dit) ; **A4 corrigé** (ligne A4 ci-dessus) : les zones d'une dimension survivent à sa fermeture dans la même vie du serveur ; **non sondé** : la priorité fichier du serveur > API > contenu (aucun fichier de serveur dans l'essai : on s'en tient aux sources) et la perte des zones à un vrai redémarrage |

Aucune sonde ne contredit D1 à D11 ; corrections faites au plan avant la tâche 2 : **A4** (zones conservées en mémoire, retrait à la fermeture), **tâche 10** (`hurtMarked` à chaque tic, P8b).

### Épingle du 27/12 (avant la tâche 1)

Voir `gradle.properties` et le commit `c1e1ee6`. `@Temporary` : **4** (Shuttles M13, `AxionBody` D5 et M11, `VesselServiceImpl` D6), aucune fonction nouvelle : `git diff --stat 74260e14 995bc4ac -- java/axion-api` ne donne rien (aucun changement de source publique), donc rien de ce qu'attendent D5, D6, M11 et M13 n'est apparu ; ABI 79 et protocole AXION-40 inchangés (annonce de l'autre session, aucun écart dans les sources).

### Tâche 2 : cœur des lois d'environnement (27/12)

| Écart | Raison |
|---|---|
| `DoseLedger` est dans `core/doses`, pas `core/environment` | il écrit avec `core.internal` (`Blob`, `Wire`), qu'un paquet public du cœur ne peut pas utiliser (`compilePublicCore`) ; `core/environment` est public, `core/doses` non |
| Essai du codec dans `space-api/src/test` (nouveau, JUnit ajouté à `space-api/build.gradle`) | `space-core` n'a pas de `Codec` : l'essai `bodyEnvironment…` ne pouvait pas y vivre |
| `BodyEnvironment` porte aussi `altitude` (`Optional<LawRef>`) et `zeroY`, avec un constructeur pas à pas (`Builder`) et un codec écrit à la main, strict | DFU 6 : `optionalFieldOf` avale en silence une valeur invalide ; un champ inconnu ou mal typé est refusé |
| `ThermalModel.equilibrium` prend une puissance en **watts** ; l'effet de serre est en **kelvins ajoutés** | `Body.luminosity` est relative : le réglage d'échelle (`environment.thermal.…`) est à poser à la tâche 3. Avec la vraie puissance du Soleil, les distances compressées de l'exemple donnent des températures absurdes : l'exemple devra déclarer ses températures de surface ou l'échelle |
| `RadiationModel.flux` prend pour source un débit de dose à 1 m, soleil calme ; son échelle reste à la tâche 3 | même raison |
| Constantes de départ **non mesurées** : écart jour/nuit 0,5, divisé par deux à 10 kPa, gain d'orage 1 | valeurs de départ, à régler en jeu |
| Sous la surface (altitude négative), la pression reste celle de la surface, comme la gravité | pas de pression qui monte sous terre sans déclaration |
| Décroissance des doses linéaire (Sv par heure) ; le plafond `maxDose` n'est pas dans le registre | tâche 6 |

**À faire aux tâches suivantes :** tâche 3, le moteur enregistre lui-même `BodyEnvironment.KEY` (cet enregistrement ne doit pas réveiller un moteur en sommeil), et ouvre aux mods l'enregistrement de leurs lois d'altitude (`RegisterSpaceEvent`) ; `EnvironmentQuery.dimension` est obligatoire comme dans la signature du plan : ce que `at(Pose)` y met reste à décider. La javadoc des nouveaux fichiers destinés aux mods est en anglais (consigne de la tâche) alors que celle du dépôt est très majoritairement en français : à harmoniser.

### Tâche 2b : fond noir et planète sous le vaisseau (27/12, mini PC)

Essai `SkiffGameTests.theSkiffReachesSpaceAndComesDownOnTheMoon` : rouge par assertion avant le code (« the planet is not
under the skiff », skiff à (17 380, 6 162, 16 881) m du centre, soit 2,5 rayons), vert après (skiff à (0, 13 000, 0) m,
rayon 10 000, puis posé sur la Lune sans avoir été repris par Terra). `SkiffGameTests` 5 sur 5, `build listTemporary` vert.

| Écart | Raison |
|---|---|
| Fond noir : la condition est « le monde porte les effets de l'espace » (`level.effects()`), pas une liste qui ajoute `flight` | la dimension de vol déclare déjà ces effets ; une dimension ajoutée plus tard est couverte sans code |
| « À l'aplomb de l'endroit quitté » : le skiff arrive au-dessus de l'astre selon +Y, quel que soit l'endroit du sol | le moteur n'a aucune correspondance entre un bloc d'une surface (plate) et un point du globe ; la position d'un véhicule posé est le centre de l'astre (`Flight.pose`) |
| Seul le skiff est déplacé (`vessel.type()`), pas les véhicules d'autres mods | c'est le seul engin de l'exemple qui monte ; un véhicule sans zone de vol resterait immobile à cette place au lieu d'orbiter |
| Aucun réglage du moteur | consigne ; à décider après avoir vu l'image |

### Tâche 2c : sondes et recentrage symétrique (28/12, mini PC)

Sondes `FlightReachProbeGameTests` (lignes `flight probe S2/S3/S4` du journal), jouées **avant** le correctif, une fois
chacune.

| Sonde | Valeur lue | Verdict |
|---|---|---|
| 2 : monter, plonger, avancer (650 m/s reposés à chaque tic) | échelle 20, 200 tics : **2 982,5 m** dans les trois directions ; échelle 1, 60 tics : **884,3 m** dans les trois | la distance dans l'univers est la même dans les trois sens. L'engin ne fait qu'environ 45 % du chemin de la vitesse demandée, aux deux échelles : cause trouvée à la tâche 6b (plafond de 300 m/s d'AxionEngine, l'engin d'essai n'a pas de `max_speed`) |
| 3 : plongée, chunks d'arrivée non prêts (marge tenue à 128, plancher −64) | à la verticale, échelle 20 : gardé, remonté **44 tics** après la limite ; échelle 1 : **perdu** (au tic 116). En biais, échelle 20 : gardé mais **jamais remonté** en 140 tics ; échelle 1 : **perdu au tic 16** (plus bas vu −118,4, retrait sous −128) | **oui, un engin pouvait être perdu** : observé, plus seulement calculé |
| 4 : AxionEngine hors de la hauteur de construction (`test_deep`, blocs de −2032 à −2017 ; y 1628, 128 et −1372) | assembly valide, pilote assis (0,07 bloc), porte-armure debout emporté (1,33 bloc), treuil attaché (4,00 puis 4,65 blocs), santé 20, chunk qui tique, aux trois hauteurs et après un déplacement | la marge de 1 500 blocs ne pose pas de problème côté serveur. **Sous le plancher non sondé** : les trois hauteurs sont au-dessus du toit de ce monde |

Correctif : marge par défaut de 1 500 blocs sur les côtés (`flight.recenterRadius` 4096 → 1500) et en hauteur
(`flight.recenterHeight` 128 → 1500) ; la hauteur se corrige **d'abord et seule** (ni x ni z, ni départ, ni
rapprochement ce tic-là) ; la zone de vol de l'exemple et celle des essais descendent à `min_y` −2032 (hauteur 2416,
toit inchangé à 384).

| Écart | Raison |
|---|---|
| La hauteur passe avant le départ d'un groupe et le rapprochement, et pas seulement « sans toucher x/z » | la sonde 3 montre que la perte vient de l'attente des chunks d'arrivée : un déplacement dans la même colonne n'attend rien |
| Une dimension trop peu profonde n'est plus refusée : la marge est ramenée à ce que le plancher laisse, dite une fois au journal ; seul un plancher à moins de 8 blocs des cases refuse | sans cela, le nouveau défaut de 1 500 aurait refusé toute zone existante à plancher −64 |
| Le refus d'une case au-dessus du toit **n'est pas levé** | inutile avec un plancher bas ; une dimension très mince mettrait tout hors de la hauteur de construction, ce qu'aucun vrai client n'a montré |
| Les fichiers de réglages déjà écrits gardent 4096 et 128 | comportement de Forge ; à remettre à la main pour profiter des nouveaux défauts |
| Un groupe qui contient un engin sans corps n'est toujours pas recentré | antérieur à la tâche |

**Rouges vus avant le code** : cœur 6 sur 465 ; en jeu 10 sur 13 (les deux nouveaux essais de `FlightGameTests` et les
deux plongées à l'échelle 1 ; les six autres venaient d'un seuil trop strict de la sonde 2). L'exigence « remonté en 5 tics
au plus » des essais de plongée a été ajoutée après le rouge : les valeurs d'avant (44 tics, jamais) la feraient tomber,
mais elle n'a pas été vue rouge par assertion.

**Vérification** : `space-core` 465 sur 465, `space-api` 4 sur 4 ; essais en jeu ciblés 125 sur 127 ; `FlightGameTests`
avec `-PaxionOff` 16 sur 16 ; `SkiffGameTests` 5 sur 5 ; `build listTemporary` vert, 4 `@Temporary`. Les 2 échecs, rejoués
seuls :

- `aCraftFliesInChunksNobodyForced` : passé 15 fois sur 15 avec le changement, 10 sur 10 sur la base `93cc09d` ;
- `twoCraftShareACellWhenCloseAndSplitWhenTheyLeave` : **instable aussi sur la base**. Échecs par répétition : base 3/10,
  5/30, 7/15 ; avec le changement 4/5, 5/10, 8/20, 3/15, et 8/20 avec le changement et un plancher à −64. Dans les mêmes
  lancements : base 10 sur 25, changement 8 sur 25. Mêmes messages des deux côtés. La hauteur de la dimension ne change
  pas le taux (8/20 avec les deux planchers).
  Réserve : les séries de 30 et de 15 sur la base ont tourné avec une configuration AxionEngine neuve, les autres avec
  celle du dossier d’essai.

### Passe complète de la tâche 1 et épingle (27/12, mini PC)

| Étape | Résultat |
|---|---|
| `build listTemporary --rerun-tasks` | vert, 4 `@Temporary`, JUnit 447 sur 447 |
| exemple / exemple `-PaxionOff` / `-Palone` | 32 sur 32 / 32 sur 32 / 3 sur 3 |
| moteur `-PaxionOff` | 360 essais, 1 échec : ma sonde P8a (témoin sans pose, corrigée depuis) |
| moteur (nouveau pin) | 360 essais, 3 échecs : P8a (idem), `PlacementGameTests.anAssemblyInTheWayRefuses` (« refused for eriniumspace:unreachable (the entities of the chunk -3, 0 are not loaded), not eriniumspace:in_use » ; ce texte vient de notre `StructureServiceImpl.checkLoaded`, l'essai n'attend pas les entités du chunk) et `FlightGameTests.aCraftFliesInChunksNobodyForced` |
| moteur (ancien pin `-257/-250`, 360 essais) | 1 échec : P8a ; `aCraftFliesInChunksNobodyForced` passe (1 511 m en 120 tics), `anAssemblyInTheWayRefuses` passe |
| moteur (nouveau pin, seconde fois) | 3 échecs : P8a, `aCraftFliesInChunksNobodyForced` (même message, 15 m, vitesse 0), `ChunkHoldGameTests.anExpiredHoldIsReleased` (« the hold is still there 2243 ms after being asked for 2500 ms », essai de durée sous charge) ; `anAssemblyInTheWayRefuses` passe |
| `FlightGameTests` seule, 64/256 puis 192/768 (nouveau pin) | `aCraftFliesInChunksNobodyForced` passe (1 544,7 m) dans les deux ; `twoCraftShareACellWhenCloseAndSplitWhenTheyLeave` échoue dans les deux (R-649 « tenue » à 14 m/s) |
| `aCraftFliesInChunksNobodyForced` + `twoCraftShare…`, 5 répétitions | ancien pin : 5/5 et 4/5 ; nouveau pin : 5/5 et 2/5 |
| skiff à froid, 3 lancements par pin | 3/3 sur chaque pin (en `-Prepeat=6` : 4 échecs sur 6 aux mêmes numéros sur les deux pins : artefact de répétition) |

**Lecture, sans conclure au-delà :** `aCraftFliesInChunksNobodyForced` tombe à chaque passe large (3 sur 3) sur le nouveau pin et n'a pas tombé sur l'ancien (1 passe large) ni seul sur aucun des deux ; AxionEngine journalise la même ligne R-649 aux deux pins (« tenue … le chunk devant elle ne suit pas encore d'entité », 299 m/s) mais sur l'ancien l'engin repart (1 511 m), sur le nouveau il reste à 0 m/s. Les budgets de chunks réellement en vigueur dans ces essais étaient 64/256 (le fichier `run/gametest/config/axion-server.toml` date du 24/12 et garde ses valeurs) ; 192/768 n'a été essayé que sur `FlightGameTests` seule (aucun changement). `twoCraftShare…` et `anExpiredHoldIsReleased` tombent aussi sur l'ancien pin ou à des passes différentes : essais sensibles à la charge, **pas imputés au pin**. Le pin ne peut pas être annulé : Maven ne garde que le dernier instantané.

### Tâche 3 : `EnvironmentService` et fournisseurs (28/12, PC fixe)

Livré : `SpaceService.environment()` (`at`, `explain`, `invalidate`), les couches `eriniumspace:body` et
`eriniumspace:region`, les fournisseurs des mods (`RegisterSpaceEvent.environmentProvider`), les lois d'altitude des mods
(`AltitudeLawType`, `RegisterSpaceEvent.altitudeLaw`), `RegionType.environment`, `/space environment [pos]`, six
réglages, l'enregistrement de `BodyEnvironment.KEY` par le moteur (le moteur seul reste endormi : `-Palone` 3 sur 3).

Écarts au texte de la tâche :

- **Priorités** : `body` à -1000 et `region` à -500 au lieu de `body` à 0. Un fournisseur de mod à la priorité par défaut
  (0) dont l'identifiant trie avant `eriniumspace` aurait été écrasé par l'astre.
- **`EnvironmentQuery.dimension` est devenu `Optional<Id>`** : un point de `at(Pose)` n'est dans aucun monde. Aucune
  version publiée n'est touchée. `pose` est rempli pour un point de l'espace et pour un bloc qui y est.
- **Où est un bloc dans l'espace** : région ancrée la plus intérieure, sinon véhicule le plus proche dans la même
  parcelle d'un monde de vol (un mètre par bloc), sinon surface d'un astre, sinon rien. Une parcelle de vol sans véhicule
  n'est nulle part.
- **Dans l'espace**, tout est dit : vide, sauf dans l'air que déclare l'astre qui domine (l'étoile domine presque tout
  son système). **Sur une surface** sans `eriniumspace:environment`, seule la gravité est dite.
- **Ce dont personne n'a rien dit vaut zéro dans `at`** ; la tâche 6 doit appliquer ce qui a été **dit** (`explain`), pas
  des zéros, sans quoi le Nether deviendrait le vide.
- **Surcharge par région** : `RegionType.environment(region, level, pos, current)`, par défaut rien.
- **`EnvironmentExposureEvent` reporté à la tâche 6** : il porte `Hazard` et `Subject`, qui y naissent, et rien ne le
  publierait ici.
- **« Invalidé à l'enregistrement d'un fournisseur »** : les enregistrements n'ont lieu qu'au chargement. Remplacé par
  `EnvironmentService.invalidate()`, pour un mod dont la réponse change ; essais renommés en conséquence
  (`theCacheIsForgottenWhenAModSaysItsAnswerChanged`, `theCacheExpiresAfterSampleTicks`,
  `aBatchAbandonedRestoresTheEnvironment`).
- **Réglages ajoutés au tableau** : `environment.deepSpaceKelvin` (2,7), `environment.thermal.luminosityScale` (1 : une
  luminosité de 1 vaut le Soleil réel ; aux distances comprimées les températures déduites sont énormes, déclarer
  `surface_temperature` ou baisser), `environment.radiation.starDoseAtOneMetre` (0 : les étoiles n'envoient rien).
  `maxSubjectsPerTick` et `maxEntitiesPerTick` restent à la tâche 6.
- **Un fournisseur qui redemande l'environnement** est arrêté à la huitième demande emboîtée (sinon la pile déborde).
- **`ShapeCheck`** : les nouvelles formes y sont compilées (`space-example`), il n'y a pas d'`api/ShapeCheck`.
- **Javadoc** : les nouveaux textes de `space-api` sont en français (convention dominante du module), ceux de
  `space-core` en anglais. `BodyEnvironment` (tâche 2, anglais) n'est pas réécrit.

Constaté en essayant :

- Un monde va de -2032 à 2031 (`Box.WORLD`) : les altitudes d'une surface au-delà ne s'obtiennent que par une loi.
- Changer un réglage et le relire dans le même tick peut lever « fichier utilisé par un autre processus » : les essais
  qui changent un réglage sont dans leur propre lot et attendent `Settings.settled`.

Vérification (PC fixe, copie locale, le mini PC étant pris par une mesure sensible d'une autre session) :
essais vus rouges d'abord (25 sur 25 des premiers, l'essai d'emboîtement ensuite, l'essai de la trace du cœur) ;
`space-core:test` vert ; `build listTemporary` vert, 4 `@Temporary` ; `GameTests `Environment`, `Service`, `Region` et `Sync` 52 sur 52, `-Palone` 3 sur 3`. Pas de passe complète
(tâche 11) ; `-PaxionOff` non joué ; rien vu sur un vrai client.


### Tâche 4 : zones (28/12, PC fixe)

Avant la tâche, commit séparé : `/space environment <pos>` demande le niveau opérateur (décision prise en l'absence de
Killian, voir `tasks/todo.md`), alors que le plan disait « niveau 0 ».

Livré : `SpaceService.zones()` (`create` avec ou sans propriétaire, `get`, `all`, `at(SpacePos)`, `at(ServerLevel,
BlockPos)`, `occupants`, `move`, `setShape`, `setData`, `remove`), `ZoneEnterEvent`/`ZoneLeaveEvent` et `SubjectKind`,
`onEnter`/`onLeave`/`onTick` sur `ZoneType` (`default` vides, pour un joueur et pour un véhicule),
`RegisterSpaceEvent.zoneType`/`zoneShape`, `ZoneShapes` (boîte et sphère), `ClientSpace.zones()` et `ZoneView`
(protocole réseau 4 → 5), zones de data pack, `/space zone list|info|create|remove|move`, deux réglages.

Écarts au texte de la tâche :

- **Formes intégrées dans `space-api`** (`api/zones/ZoneShapes`, essais `ZoneShapesTest`) et non `core/zones` : l'API
  publique ne peut pas référencer le cœur interne.
- **`Ref.level(dimension)`** (`eriniumspace:level`), ajout au cœur : une zone posée dans un monde a ses décalages en
  blocs. Sans lui, aucune zone ne pouvait désigner un endroit d'une surface (un bloc y est au centre de son astre).
- **Une zone autour d'un véhicule posé le suit dans son monde.** Sa pose dans l'univers est le centre de l'astre : la
  zone aurait couvert tout l'astre.
- **`maxPerOwner` ne compte que les zones qui ont un propriétaire** (surcharge `create(Owner, …)` ajoutée) ;
  `maxTotal` compte toutes celles créées en jeu, pas celles des data packs ; 0 = sans limite. Pas de clé Rank
  `eriniumspace.zone.max`.
- **Zones de data pack en lecture seule** (`NOT_ALLOWED`), identifiant tiré du nom du fichier, donc le même après un
  rechargement. Un type qui veut garder un état doit créer ses zones en jeu.
- **`list` et `info` au niveau opérateur** (le plan disait seulement « niveau 3 sauf list/info ») : la liste dit où sont
  les choses. `create` pose la zone là où est la source, dans son monde ; les zones de l'espace viennent des data packs
  et des mods.
- **Cadence** : `environment.sampleTicks` pour les joueurs **et** les véhicules (leur état est déjà tenu à jour par le
  moteur, `tickBodies` compris). Un joueur mort est dehors ; réapparition et déconnexion font sortir aussitôt. Rien n'est
  sauvegardé : après un redémarrage, qui est dedans entre à nouveau.
- **Type absent** : la zone est gardée, listée et trouvée par `at`, sans entrée ni sortie ; ses données ne sont pas
  remplaçables. **Forme absente ou illisible** : gardée, ne contient rien. Les deux sont dits par `/space check`.
- **Retirer un astre ou un véhicule n'est pas empêché par une zone autour de lui** (les régions, elles, l'empêchent) :
  la zone n'a plus de place et ne contient rien.
- **L'essai « avec et sans AxionEngine »** se joue avec `test_ship`, un véhicule sans corps (état posé, libre), la même
  suite étant rejouée sous `-PaxionOff`. Un engin d'AxionEngine conduit n'est pas essayé dans une zone : sa position
  vient de l'état que `tickBodies` recopie déjà.

Mesures (PC fixe, 1 001 zones, hors seuil, quatre passes) : une requête `at` 600 à 1 120 µs, un relevé 200 à 1 210 µs
avec 1 ou 2 joueurs. La recherche est linéaire : à 4 096 zones (le plafond par défaut), compter environ quatre fois
plus (estimation, non mesurée). Un index spatial reste à faire si la tâche 11 le juge trop cher.

Vérification (PC fixe, copie locale) : 6 essais de cœur et 1 essai d'API sur 3 vus rouges sur leurs assertions, 16 essais
en jeu vus rouges (14 sur une assertion, 2 sur une erreur : la coquille, et un essai qui nommait mal la surface) ;
`aZoneAroundALandedVesselStaysNearIt`, écrit après le code, vu rouge en neutralisant le code qu'il couvre ;
`space-core:test` et `space-api:test` verts ; `build listTemporary` vert, 4 `@Temporary` ; `GameTests` `Zone`, `Service`,
`Sync` et `Environment` 59 sur 59 ; `Zone` 17 sur 17 sous `-PaxionOff` ; `-Palone` 3 sur 3. Pas de passe complète
(tâche 11) ; rien vu sur un vrai client.

### Tâche 5 : volumes étanches, fuites, gravité d'un volume (28/12, PC fixe)

- **Ce qu'est le dehors.** Le balayage est géométrique : un bloc à ciel ouvert (carte des hauteurs `WORLD_SURFACE`), hors
  des hauteurs du monde ou dans un chunk non chargé est une fuite ; au-delà de `maxBlocks` aussi. La pression du lieu
  ne sert qu'à dire vers quoi celle du volume tombe. Dans une dimension à plafond, seule la limite arrête le balayage.
- **Règles d'étanchéité chaînées.** `AirtightRule` a un identifiant, une priorité et `applies` : la première qui juge un
  bloc décide, sinon (ou si elle lève) la face pleine. Une règle unique aurait fait se marcher dessus deux mods.
- **Noms.** Au cœur, `core.environment.{VolumeScan, AirtightRule, CellSet}` (grille abstraite). `Volume` est une interface,
  avec `cells()` en plus. L'identifiant et le format de la zone intégrée sont publics (`api.environment.EnvironmentOverride`),
  la forme `cells` aussi (`ZoneShapes.cells`, paramètres en suites `{"runs":[x,y,z,n,…]}`, au plus `maxBlocks` pour une
  zone créée en jeu, plafond dur d'un million).
- **Couche** `eriniumspace:zone` à -250, entre les régions et les mods ; coupable par `disabledProviders`.
- **Un volume suit ses blocs** : `ZoneService.move` et `setShape` le refusent (`NOT_ALLOWED`), `setData` garde son état.
  Il est sauvegardé avec les zones (l'état est dans les données), donc un lot abandonné et un redémarrage sont ceux des
  zones ; seuls les horaires de recontrôle sont en mémoire.
- **Fuite et réparation** : la pression va vers celle du dehors à `leakPerSecond` (10 kPa/s) ; composition et température
  tiennent tant qu'il reste un écart ; gravité et rayonnement restent. Réparé, tout revient aussitôt.
- **Coût borné** : deux réglages ajoutés aux deux du plan, `minRecheckTicks` (10, contre les casses et poses répétées) et
  `blocksPerTick` (20 000, partagé entre volumes ; un volume commencé est fini). Rien n'est chargé ; un volume dont un
  chunk manque garde son état.
- **Limites** : piston, explosion, fluide et porte vus au recontrôle suivant ; une partie de pièce coupée du bloc de
  départ sort du volume ; les volumes ne sont pas envoyés aux clients ; pas de commande pour pressuriser (mods seulement) ;
  la gravité n'a pas de direction.

Vérification (PC fixe, copie locale) : 12 essais de cœur vus rouges sur leurs assertions ; 16 essais en jeu, 15 vus
rouges sur la coquille (`aClientCannotPressurize` passait déjà : les refus venaient des permissions des commandes et du
service de zones) ; le refus du fil hors serveur et celui de déplacer un volume, ajoutés ensuite, vus rouges. Verts :
`Volume` 48 sur 48 avec `-Prepeat=3` ; `Zone`, `Environment`, `Service`, `Volume` 66 sur 66 ; `Zone` et `Volume`
33 sur 33 sous `-PaxionOff` ; `-Palone` 3 sur 3 ; `space-core:test` 484, `space-api:test` 7 ; `build listTemporary`
vert, 4 `@Temporary`. Pas de passe complète (tâche 11) ; rien vu sur un vrai client.

### Tâche 6 : application aux êtres et aux objets (28/12, mini PC)

- **`AUTO` est jugé par grandeur et par lieu**, pas pour tout le serveur : une grandeur s'applique là où une couche autre
  que `body` l'a dite (zone, région, fournisseur), et ce que disent les astres ne compte que si **un** corps porte
  `eriniumspace:environment`. `ON` applique tout ce qui est dit, `OFF` rien ; jamais le zéro d'une grandeur que personne
  n'a dite. Sans cela un fournisseur qui parle quelque part allumait la gravité des astres partout.
- **`EnvironmentRule.apply(Subject, Environment, Exposure)`** au lieu d'un `double` : la règle doit savoir de quel risque,
  quelle dose et sur quelle durée (`Exposure`).
- **Ajouts à l'API** : `EnvironmentService.dose/setDose` (un soin, un médicament), `RegisterSpaceEvent.breathableGas`,
  `ClientSpace.localPressure()`, tags `eriniumspace:does_not_breathe` et `eriniumspace:keeps_its_gravity`,
  `EnvironmentExposureEvent` (reporté de la tâche 3). Au cœur, `DoseLedger.set`.
- **Souffle** : le moteur ne refuse l'air que quand c'est certain (pression dite, gaz respirable sous
  `minOxygenKpa`) ; sans gaz déclaré ni composition dite, la pression totale compte. Morts-vivants, types étiquetés,
  joueurs en créatif ou spectateur et faux joueurs ne sont pas concernés. L'eau reste à Minecraft.
- **Entités non vivantes** : objets, flèches, blocs qui tombent, TNT, orbes et projectiles lancés **de Minecraft** (un
  projectile de mod peut peser autrement : le pousser le ferait monter). Transformateur d'accès ajouté
  (`AbstractArrow.inGround`). La position n'est renvoyée aux clients qu'un tick sur cinq.
- **Son dans le vide** : le client ne s'abonne que si son réglage est vrai (deux paquets nouveaux, protocole 6, 5 octets
  par changement) ; serveur sans abonné, rien n'est envoyé. Musique, disques et sons d'interface restent.
- **Joueurs factices** : ni pesés ni étouffés ni exposés ; documenté (décision de Killian du 26/12).
- **Trouvé en faisant les essais** : une flèche et un projectile bougent **puis** pèsent ; la poussée donnée avant leur
  premier tick, ou au tick qui libère une flèche plantée, les faisait tomber deux fois trop peu puis remonter. Corrigé
  (la pesanteur n'est rendue que pour les ticks qui l'ont retirée), essai `anArrowInTheGroundIsNotPushed` resserré.
- **Coût mesuré** (mini PC, serveur de GameTests à froid, charge machine non contrôlée, donc un ordre de grandeur et pas
  un seuil) : 100 joueurs dans une zone qui dit tout, 1,2 à 1,7 ms par tick en moyenne (pire 17 à 20 ms) ; 2 000 objets
  dans la zone, 512 par tick, 2,0 à 3,3 ms. Par joueur et par relevé, environ 80 µs sont le calcul de la chaîne (tâches 3
  à 5, cache manqué), 40 à 55 µs l'exposition. Rien n'est optimisé ; le tout est borné par `maxSubjectsPerTick` et
  `gravity.maxEntitiesPerTick`.
- **Limites** : les entités de mods qui tombent par leur propre code gardent la pesanteur de la Terre ; le client calcule
  la chute des objets avec celle de la Terre et il est recalé ; un habitacle demande une zone ou un volume ; une créature
  au-delà du budget est jugée plus rarement.

Vérification : rouge sur la coquille (mini PC), 24 essais sur 26 en échec sur leurs assertions ; les deux autres sont la
mesure de coût (sans assertion) et `anArrowInTheGroundIsNotPushed`, qui a ensuite pris un vrai défaut.
`aPlaceNobodySpeaksOfIsLeftAsItIs`, ajouté à la fin, a été vu rouge par neutralisation (`AUTO` appliquant tout : « weigh
0.0 0.0 ») : l'essai `-Palone` seul ne le voit pas, le moteur y dort. `DoseLedger.set` neutralisé : essai de cœur rouge.
Verts : `EnvironmentApplyGameTests` 27 sur 27 ; `Environment`, `Zone`, `Volume`, `Service`, `Event`, `Sync`,
`Dependency` 115 sur 115 (mini PC) ; `-PaxionOff` 26 sur 26 (avant l'ajout du 27e) et `-Palone` 4 sur 4 (PC fixe, copie
locale) ; `space-core:test` 485, `space-api:test` 7, `build listTemporary` vert, 4 `@Temporary`. Pas de passe complète
(tâche 11) ; **relecture indépendante à faire** ; rien vu sur un vrai client (marche en basse pesanteur, saccades des
objets, son du vide, abonnement à la pression côté client).

### Tâche 6b : montée étirée et ciel (28/12, mini PC)

- **Échelle posée par le moteur** : `Stretches` (chaque tic, après les vols) → `PilotableBody.stretch/unstretch` (nouveaux,
  sans effet par défaut), cause `eriniumspace:altitude`, axes `ALL`, `near`/`far` d'approche réglables (16/64),
  tolérance 0,01, redite toutes les 20 tics ; ce que l'engin traîne la reçoit et la perd une fois détaché.
- **Client** : entrée de vue `GROUND` (astre, Y d'altitude zéro) et `ClientSpace.localAltitude()`.
- **Exemple** : Terra déclare air et loi (`near` 50, `far` 150, 20) ; ciel, étoiles, astre sous l'horizon et brume dans
  `AltitudeSky`/`ExampleSky` (seuils de 1 000 à 6 000 m, non jugés à l'œil). Luna et Cinder : tâche 11.
- **Sondes** (serveur de GameTests) : sous une échelle 4, 5,0 blocs en 20 tics à 20 m/s ; loi retirée, 20,0 blocs. Chute
  de 110 blocs, loi 50/150/20 et zéro à y 150 : **251 tics, 122,6 m/s au plus** ; sans loi 95 tics, 46,6 m/s ; l'engin
  se pose aux deux (il arrive près de trois fois plus vite : à juger pour l'atterrissage). 650 m/s demandés, **300 m/s
  volés** (plafond par défaut d'AxionEngine, `two_seats` sans `max_speed`). Skiff de l'exemple jusqu'à Luna avec la loi :
  posé 8 038 tics après l'ordre.
- **Défaut d'AxionEngine trouvé** (`docs/BESOINS-AXIONENGINE.md`, D10) : la dernière échelle propre retirée dans un monde
  sans échelle, `distanceScale()` garde l'ancienne valeur ; le déplacement, lui, est juste. Non contourné.
- **Limites** : un engin dont le chunk est déchargé à l'arrêt du serveur garde son échelle dans la sauvegarde (retirée à
  son retour, tant que le moteur est là) ; vu ni sur un vrai client ni avec un vrai mod de shaders.
- **Réglages d'essai** : les quatre `environment.altitude.*` manquaient à `Settings.TOUCHED` (cinq échecs en cascade,
  voir `tasks/lessons.md`).

Vérification : rouge sur la coquille (6 essais sur 10 en échec sur leurs assertions, cœur 1 sur 486) ; la sonde de chute, ajoutée après, n'a pas été vue rouge, et le rendu du ciel n'a
aucun essai. Verts :
`AltitudeGameTests` 11 sur 11, `-PaxionOff` 11 sur 11, exemple 32 sur 32, `build listTemporary` (4 `@Temporary`). Passe
ciblée (`Altitude`, `Environment`, `Sync`, `Passage`, `Dock`, `ServiceGameTests`, `AxionBody`, `FlightGameTests`) : 3
échecs, dont l'essai d'altitude corrigé ensuite (il lisait `distanceScale`, voir D10) et deux essais connus instables ;
rejoués seuls, `aCraftFliesInChunksNobodyForced` passe, `twoCraftShareACell…` retombe (3 passes sur 4 en le répétant seul ; instable aussi sur la base). Pas de passe
complète (tâche 11) ; relecture avec la tâche 7.

### Épingle du 28/12 : `f96f9acb` (api -263, mod -256) et passe large

**Snapshot.** `20261228.073108`, publié par le job `publication-maven` de la CI verte de `f96f9acb` (07:30:51 à 07:32:44
UTC) ; SHA-1 des deux jars résolus égaux à ceux du dépôt. Depuis `995bc4ac`, la seule différence d'`axion-api` est une
javadoc (`Assembly.setLinearVelocity` et `setAngularVelocity` pendant l'attente R-649) ; depuis `9d3bd062`, seul
`ax-physics` (`distance.rs`) a changé. `build listTemporary --rerun-tasks --refresh-dependencies` vert, 4 `@Temporary`,
JUnit 486 + 7 + 29 sans échec. L'instantané intermédiaire `9d3bd062` (api -262, mod -255) a été joué puis abandonné
pour celui-ci (résultats ci-dessous).

**Ce qu'Erinium Space pousse pendant l'attente** (question ouverte d'AxionEngine) : le moteur n'appelle ni
`applyImpulse` ni `applyForce` (seul l'essai de sonde P7 emploie `applyForce`) ; il impose des vitesses
(`AxionBody.setMotion`) et des téléportations. **Le mod d'exemple, lui, pousse à chaque tick** par le contrôleur du
skiff (`SkiffController` : `ControllerOutput.force` et `torque`), et la définition du skiff porte un propulseur. Ce que
ces forces font à un engin tenu devant un chunk n'a pas été mesuré.

**Passes sur `-263`/`-256`** (mini PC pour la compilation et le moteur complet ; le reste sur le PC fixe, copie locale
retirée ensuite, le mini PC étant pris par des mesures sensibles d'autres sessions) :

| Passe | Résultat |
|---|---|
| moteur complet (mini PC) | 467 sur 469 : `anExpiredHoldIsReleased` et `aCraftFliesInChunksNobodyForced` |
| moteur `-PaxionOff` (PC fixe) | 468 sur 468 **sans** `theSweepNeverExceedsItsBudget`, joué à part (voir plus bas) |
| moteur `-Palone` | 4 sur 4 |
| exemple / exemple `-PaxionOff` | 32 sur 32 / 32 sur 32 |
| groupe de vol (`Flight`, `Passage`, `Docking`, `AxionBody`) | 75 sur 75 |
| le même groupe, serveur cadencé à 20 tics/s (mini PC) | 75 sur 75 |
| moteur complet cadencé (PC fixe) | **pas allé au bout** : interrompu après la chute du balayage ; aucun autre échec jusque-là |

**Sur `-262`/`-255`** (mini PC) : moteur 468 sur 469 (`aCraftFliesInChunksNobodyForced`), `-PaxionOff` arrêté à 302 sur
469 (le balayage, voir plus bas), `-Palone` 4 sur 4, exemple 32 et 32, groupe de vol 74 sur 75
(`twoVesselsPassAtOnce`).

**Échecs, avec leurs messages.**

- `aCraftFliesInChunksNobodyForced` : « 120 ticks at 600 m/s made only 14.987525939941406 m: craft at
  Vec3d[x=0.7493762969970703, y=128.0, z=0.0] speed 0.0 scale 20.0 ticking true state speed 0.0 », après « R-649 : …
  est tenue en (0, 0) … elle allait à 299.3 m/s ». **Il n'est pas corrigé sur un serveur d'essais qui enchaîne ses tics**
  (le même message en passe large à `-261`, `-262` et `-263`). **Comparaison, rejoué seul, en alternance, sur le mini
  PC** : `-261`/`-254` échoue 3 fois sur 3 (14,99 m) ; `-263`/`-256` échoue 3 fois sur 3 (14,99 m deux fois, 377,8 m une
  fois). Ce n'est donc pas une régression de l'épingle (le 27/12, rejoué seul, il passait). Dans ces six passes l'engin
  est encore à la vitesse 0 au bout des 120 tics (2 à 3 s réelles) ; ce qu'il ferait ensuite n'est pas observé. Sur un
  serveur **cadencé à 20 tics/s** il passe (1 544,7 m, 222 m/s), mais **R-649 ne s'y déclenche pas** pendant cet essai :
  la reprise de la vitesse annoncée par AxionEngine n'est donc éprouvée par aucune de nos passes.
- `anExpiredHoldIsReleased` : « the hold is still there 2227 ms after being asked for 2500 ms » ; seul, passe. Essai de
  durée, déjà tombé à l'ancienne épingle le 27/12.
- `twoVesselsPassAtOnce` (à `-262`) : « state Landed[body=eriniumspace:home, …, y=471.93, z=-5991.5] » ; passe seul à
  `-263` et dans les passes de `-263`. Déjà vu instable le 18/12, avec un autre message ; non comparé à l'ancienne épingle.
- `theSweepNeverExceedsItsBudget` : « the sweep looked at 128 (puis 151, puis 108) entities in one tick » dans les
  passes larges, `-PaxionOff` ou non ; seul, passe. **Défaut de l'essai** : `Settings.settled()` est vrai dès le `hold`,
  sa première lecture de `sweepVisits()` date du balayage précédent, fait avec le budget par défaut ; plus de 100 objets
  laissés par d'autres essais le font tomber, et il ne retire alors pas ses 2 000 épées (environ 300 ms par tick
  ensuite : une passe ne finit pas en un temps raisonnable). Non corrigé ici (hors tâche).

**D10** : corrigée à `-263` (`AltitudeGameTests` lit 1,0 après le retrait, contre 4,0 à `-262`) ; l'essai l'exige
désormais.

**Cadence à 20 tics/s** : un fichier d'essai temporaire (`ServerTickEvent` + `managedBlock`), posé le temps de la passe
puis retiré, jamais commité. Il borne la vitesse sans la garantir : 200 tics en 11,2 s en médiane sur le PC fixe (min
9,6 s), environ 14 s sur le mini PC, avec des blocs bien plus lents (jusqu'à 87 s).

**Charge pendant les passes** : mini PC, processeur 6 à 96 % (moyennes 9 à 28 %), 5,8 à 15,8 Go libres, une autre
session AxionEngine présente pendant la seconde passe complète (non relevée pour la comparaison et le groupe
cadencé) ; PC fixe partagé avec les builds et les films d'un
autre projet (processeur relevé jusqu'à 94 %, 7,8 à 16,3 Go libres). Configuration AxionEngine : 64/256 chunks sur le
mini PC (fichier du 24/12), 192/768 sur la copie neuve du PC fixe.

### Relecture indépendante des tâches 2 à 6 et défauts vus en filmant (28/12)

Les douze points de la relecture ont été reproduits par un essai tombé sur son assertion avant correction ; aucun
n'était faux.

- **1, surcharges** : `Environment.says`, `Builder.leaveUnsaid` et `composition(Map)` ; `EnvironmentOverride.data`
  n'écrit que le dit.
- **2, coût** : `core/zones/ZoneGrid` (monde, puis colonnes 16 × 16), index refait par révision, monde filtré avant la
  pose, pose d'une zone mobile calculée une fois par relevé. Mesure `theCostOfTheEnvironmentAmongAThousandZonesIsWritten`
  (768 environnements parmi 1 000 zones, `explain` compris pour l'échantillon seul) : avant 699 puis 449 ms
  (un échantillon 1 185 µs) sur le PC fixe et 1 193 puis 1 051 ms (1 974 µs) sur le mini PC ; après 11 puis 6 ms (2 µs)
  sur le PC fixe. Une mesure de chaque, charge des machines non relevée.
- **3, monde fermé** : purge sur `LevelEvent.Unload`.
- **4, état d'un volume** : toujours réimposé ; la fuite s'écrit par une voie à part (`ZoneServiceImpl.replace`).
- **5, fuite sans pression dehors** : l'air n'est plus dit dès la fuite.
- **6, retrait d'un monde** : refusé tant qu'une zone du jeu ou un volume y est fixé ; la reprise des mondes de planète
  le respecte.
- **7** : `environment.gravity.maxSpeed` (10). **8** : zone de surcharge envoyée seulement avec `visible`.
  **9** : entité d'identifiant déjà pris non suivie (un doublon d'un original rangé dans une section cachée, que
  `getEntity` ne rend pas, n'est pas couvert). **10** : tick du dernier envoi retenu. **11** : liste paginée et
  résumée. **12** : `environment.radiation.resetOnRespawn` (`false`).
- **Essais faibles** : le « vide » des volumes est maintenant déclaré (zone à pression 0 et composition vide) et la
  fuite doit rester dite ; les 2 000 objets du coût sont dispersés. `aClosedWorld…` et `aStaleCopy…` couvrent 3 et 4.
- **Essais fragiles** : `theSweepNeverExceedsItsBudget` attend un balayage fait avec le réglage et retire ses objets
  avant d'affirmer ; `anExpiredHoldIsReleased` comptait sa limite en tics sur un serveur qui les enchaîne, pour une
  échéance en temps réel (il se cadence).

Vus en jeu :

- **HUD « Terra : 0 m »** : le point de vue sur une surface est celui de l'astre. `SkiffReadout` lit
  `localAltitude()` sur la surface, la distance à la surface ailleurs.
- **Voile au changement de monde** : voulu (`AtmosphereVeil`, `WorldPassage` cache les écrans de chargement) ; l'à-coup
  de 0,3 s est attribué à l'échange des mondes, sans mesure de notre part. Rien changé.
- **Engin dessiné environ 9 blocs au-dessus de sa place à 112 blocs/s** : AxionEngine dessine avec
  `net.interpolation_delay_ms` (100 ms, soit 11 blocs à cette vitesse, en descendant au-dessus de la place serveur) et
  ne prédit pas sur une connexion en mémoire. Déduit de leur code, non mesuré ; notre client ne déplace pas l'engin.
  Rien changé.

**R-649, reprise de la vitesse observée** (`aCraftFliesInChunksNobodyForced`, mini PC) : l'essai enchaîne ses tics en vol
et se cadence à 20 tics/s seulement tant que l'engin est à l'arrêt. Cinq passes d'un même lancement : à froid,
« R-649 : … est tenue en (0, 0) … elle allait à 299.3 m/s », deux arrêts d'au plus **239 ms**, reprise à **280 m/s**, 502,9 m
en 40 tics (1 275 ms) ; les quatre passes suivantes ne sont pas tenues. Vitesse de pointe 299 m/s partout : aucun
dépassement à la reprise (engin d'essai `two_seats`, sans le contrôleur du skiff). Sans cadence, l'engin restait à 0
au bout de 120 tics (2 à 3 s réelles) : notre hypothèse, non mesurée, est qu'un serveur qui ne fait jamais de pause
laisse trop peu de temps aux tâches de chargement des chunks.

### Tâche 6c : ciel des planètes (28/12, PC fixe depuis une copie locale, mini PC plein)

Fait : loi `eriniumspace:daylight` dans le cœur (`SkyVisibility`, `SkyVisibilityType`, `BuiltinSkyVisibility`),
`BodyEnvironment.sky` (version 2 du composant), `RegisterSpaceEvent.skyVisibility`, `ClientSpace.localSky()` →
`LocalSky`, réglages client `environment.client.sky.worldFloor` (0,25) et `objectFloor` (0). Exemple : `SurfaceSky`
(ciel des surfaces sans le soleil ni la lune du jeu), `SkyFrame`, réglage `sky.replaceSunAndMoon`, astéroïdes, comètes
et stations dans le ciel des sols, scénario de film `ciel`.

Écarts :

- **Pluie pondérée par l'air** : `× (1 − pluie·air)`. La formule du plan cachait le ciel d'un monde sans air sous la
  pluie, contre `noAirIsAlwaysFullyVisible`.
- **La loi est nommée par l'astre** (champ `sky` du composant), comme la loi d'altitude.
- **Le ciel d'un sol tourne avec l'heure du monde**, plus avec `rotationPeriod` autour de Z (ancien dessin) : l'étoile
  est là où le jeu met son soleil, pour un observateur à l'équateur.
- **L'exemple enregistre `minecraft:overworld`** (Terra est l'Overworld) et rend le ciel du jeu ailleurs.

Sonde demandée : sur un jour entier, la lumière de l'Overworld suit `getTimeOfDay`
(`theLightOfAWorldFollowsTheTimeThatPlacesTheDrawnSun`) ; un joueur sur la Lune reçoit l'heure de la Lune.

Preuves : rouge contre coquilles (cœur 8 sur 8, API 1, `SkyFrameTest` 2 sur 3, `SkyGameTests` du moteur 2 sur 2,
sonde de lumière) ; les deux essais verts contre la coquille neutralisés (miroir refusé ; joueur laissé dans
l'Overworld : « sent 12037, the moon is at 23 »). Vert : `build listTemporary` (`@Temporary` 4), moteur `Sky`,
`Altitude`, `Sync`, `Environment` 47 sur 47, exemple entier 35 sur 35.

Vu sur un vrai client (captures du scénario `ciel`, pas un film) : Hélios à la place du soleil du jeu, le matin et
dans la lueur du couchant ; Luna pâle le jour ; comète absente le jour, visible la nuit ; étoiles la nuit. Sur Luna :
ciel noir, Hélios, étoiles, et Terra avec son halo et son croissant quand elle est levée. Depuis ce repère équatorial
Terra reste souvent sous l'horizon et bouge peu (hauteurs lues : −25°, −24°, −19°, +7°).

### Tâche 7 : fournisseur d'environnement pour AxionEngine (28/12, mini PC plein : PC fixe depuis une copie locale)

Fait : `EnvironmentPush` (valeurs poussées), `EnvironmentBridge` et `RadialGravity` dans `bridge/axion`,
`server/AxionEnvironments` (ce qui est calculé et quand), `AirFit` dans le cœur, section `environment.axion.*`
(`push`, `maxZones` 48, `moveThreshold` 1, `maxChangesPerRefresh` 16, `hiddenZones` faux, `densityPerKpa`,
`radialGravity`). `AxionZones` n'appelle plus `setEnvironment`.

Écarts au plan :

- **`EnvironmentBridge.sync(ServerLevel)` est coupé en deux** : le calcul vit dans `server/AxionEnvironments` (il lit la
  chaîne, les zones, l'univers), le paquet `bridge/axion` ne reçoit que des nombres. Le plan supposait la carte d'un seul
  tenant.
- **Les surfaces sont poussées aussi** (gravité au sol, air approché), pas seulement les mondes de vol : sans cela un
  engin posé sur la Lune pesait comme sur Terre. Un monde dont personne ne dit rien n'est pas touché ; deux surfaces d'un
  même monde qui ne s'accordent pas n'y font rien pousser.
- **Seules les zones fixées à un monde** partent : celles d'un engin tireraient sur sa propre coque (`D13`). Les régions
  ne sont pas poussées (elles n'entrent pas dans la chaîne « monde »).
- **Zones cachées aux joueurs non poussées par défaut** (`hiddenZones`) : AxionEngine envoie ses zones aux clients.
- **Priorité AxionEngine = −(étendue × 16)**, pas la priorité du fournisseur : les zones du moteur ont toutes la même
  couche, et la plus petite s'applique en dernier, comme dans la chaîne.
- Essais en plus de la liste : `aSurfaceWorldGetsTheGravityAndTheAirOfItsBody`, `theWorldsFollowTheSettings`,
  `theClosestZonesToACraftAreKept`. `theTemporaryIsListed` n'est pas un essai en jeu (`@Temporary` n'est pas lisible à
  l'exécution) : c'est `gradlew listTemporary` qui le prouve.
- **La gravité radiale** n'est posée que sur un engin dont le point ne porte aucune pesanteur poussée (> 0,01) : jamais
  de double compte.

Mesuré :

- **Air** (loi de l'exemple, 0 à 437 blocs au-dessus du zéro) : hauteur d'échelle poussée **794,3 blocs**, écart
  maximal **0,131 kg/m³**, soit 10,7 % de la densité au sol (table dans `docs/CONFIGURATION.md`). Pas mieux avec une
  seule exponentielle qui part de la densité du sol (`D12`).
- Zone sphère à 1,6 m/s² : un engin libre tombe à **1,44 m/s²** (10 % sous ; la sonde P5 lisait 5 %).
- Radiale à 3 000 m au-dessus de Terra (5,80 m/s² attendus) : **11,00 m/s** gagnés en 2 s (95 %), 11,81 m parcourus
  pour 12,77 (92,5 %, comme la sonde P7).

Défaut de l'essai trouvé au premier vert : l'engin d'essai volait à 12 000 m du centre de Terra, sous
`travel.entryFactor` (1,2 rayon) : il passait à la surface pendant la mesure. Porté à 13 000 m.

Preuves : rouge contre une coquille (17 sur 18 ; `withoutAxionEngine…` est verte dès la coquille) ; vert
`AxionEnvironmentGameTests` 18 sur 18 ; `-PaxionOff` 18 sur 18 ; `build listTemporary` vert, **`@Temporary` 5** ;
le source set `film` de l'exemple compile.
Régression ciblée : moteur 223 sur 223 (vol, passages, amarrage, corps AxionEngine, environnement, altitude, zones,
volumes, surfaces, ciel, sondes), exemple entier 35 sur 35.

#### Relecture indépendante de la tâche 7, corrigée (28/12, PC fixe depuis une copie locale)

Chaque point a été reproduit par un essai avant d'être corrigé ; aucun n'était faux.

- **Zones de cellules** (volumes compris) : plus jamais données, quel que soit `visible` et avec `hiddenZones`.
- **Plafond d'envois** : les nouvelles d'abord, puis les plus anciennes en attente ; un refus ne compte pas ;
  `/space environment` dit combien attendent.
- **Radiale et zones** : elle se tait où une zone de conditions propres ou une **région** dit la pesanteur (0 compris),
  sauf les zones de l'engin et de ce qui lui est amarré.
- **Ce que l'engin traîne** reçoit la force, avec sa masse.
- **Monde entier** : `EnvironmentProvider.applyToWorld` (par défaut sans effet) ; ce qu'un fournisseur dit d'un bloc
  n'est plus donné au monde.
- **Coût** : corps non AxionEngine et engins figés écartés d'abord, calcul tous les
  `environment.axion.radialSampleTicks` (5), force à chaque tick. Mesuré (PC fixe seul, 10 engins pilotés, 10 figés, 10
  corps d'un mod, 400 ticks, peu d'astres) : **671 et 949 µs/tick avant** (deux passes, 30 calculs par tick), **139
  µs/tick après** (2 calculs par tick).
- **Essais qui passaient avec un code cassé** : la décision et l'astre visé sont lus (`SpaceServer.axionRadialPull`),
  la garde contre la double pesanteur a son essai, la zone gardée est celle qu'un tri par identifiant laisserait.
- **Hauteur d'échelle** au moins 0,1 bloc.
- **Vent et rafales d'un autre mod** : relus (`environment(level)`) et reposés ; ce qu'il a effacé du nôtre est redit.
- **Engin endormi** : confirmé en jeu (0 m/s après une zone à 5 m/s² puis après un monde à 5 m/s²) ; réveillé par une
  force nulle (`D14`). Après : 9,2 et 7,9 m/s.
- **`overridesIn`** : les zones sont rangées par monde dans l'index.
- **Étape de scénario refusée** (tâche 8) : retentée après `events.scenarioRetrySeconds` (30 s), au lieu de chaque tour
  (10 et 11 essais en 10 s avant, 1 après).

Mesure demandée par AxionEngine (engin seul, une seule zone à 1,6 m/s² dans un monde sans pesanteur ni air, puis la
même pesanteur au monde entier sans zone ; relevé tick par tick, 20 ticks) : le `two_seats` d'essai accélère de
**1,6000 m/s² à chaque tick** ; le buggy d'exemple de 1,5736 à 1,5043, l'écart à 1,6 croissant avec la vitesse (0,026 à
0,55 m/s, 0,096 à 1,94 m/s). Zone et monde entier donnent les mêmes chiffres ; `environmentAt` rend −1,6000 et un air
nul. La cause de l'écart du buggy n'a pas été cherchée.

Preuves (PC fixe, copie locale) : rouge sur le code d'avant, 10 essais tombés sur 30, puis deux sur la copie d'avant
(plafond d'envois, région) ; cinq autres vus rouges par neutralisation (astre visé, double pesanteur, zone gardée, refus
compté, région ignorée). Vert : ciblés du moteur **155 sur 155** (environnement, AxionEngine, sondes, événements, zones,
volumes, altitude, vol) ; `-PaxionOff` **81 sur 81** ; `build listTemporary` et source set `film` verts, cœur 508, API 10,
exemple 32 essais JUnit, `@Temporary` 5. Non vu : un vrai client, un autre mod réel posant son vent, un vrai serveur ;
la passe complète reste à la tâche 11. Non couvert : une valeur d'environnement qu'un mod a posée par l'API et que le
fichier du serveur d'AxionEngine cache à cet instant est perdue (`D15`).

### Tâche 8 : événements à conditions et conséquences (28/12)

**L34, ce qui existait réellement** (étape 1, la description du plan corrigée) : l'historique était borné par
`events.history` ; le rattrapage, borné par le seul réglage global `events.catchUp` (occurrence en cours comprise), avec
des identifiants déterministes ; une occurrence finie avant le démarrage du moteur allait droit à l'historique sans
annonce ; l'heure d'univers pendant l'arrêt suit la politique de l'horloge. **Aucune date réelle n'était gardée**, et il
n'y avait pas de rattrapage par type.

Fait : `EventCondition`, `EventConditions`, `EventChain`, `Scenario`, `ScenarioProgress`, `EndReason` (dans
`space-api/spaceevents` seulement) ; `canStart`, `conditions`, `whileConditions`, `onTick`, `onEnd` sur
`SpaceEventType`, tous par défaut ; au cœur, format 3 des événements (rang d'enchaînement, sans conditions, dates
réelles ; le format 2 est lu), tables `event_chains`, `event_scenarios`, `event_last`, `catch_up` des data packs ;
`server/ScenarioLoader`, `/space scenario list|start|stop` ; réglages `events.maxActive` 16, `maxChainDepth` 8,
`maxPending` 256, `tickSeconds` 1, `restartGraceSeconds` 30.

Écarts au plan :

- **`events.tickSeconds` n'existait pas** (le plan le disait existant) : ajouté, 1 s, la cadence d'avant. Débuts et fins
  restent jugés toutes les 20 ticks.
- **Un seul jeu de types**, dans `space-api` (le paquet `events` du cœur n'est pas public) : pas de
  `core/events/{EventCondition, EventConditions, EventChain, Scenario}`, et les trois essais de conditions sont dans
  `space-api/src/test`.
- **`whileConditions()`** ajouté (le « while » du plan) ; `EventContext.anchor()` pour `environmentAt`.
- **La condition d'un enchaînement est jugée à la fin du premier**, pas au départ du suivant : on ne sauvegarde qu'un
  type et une heure, jamais de code. Les conditions du type suivant sont jugées à son heure.
- **Occurrence dont une condition est fausse** : abandonnée et comptée ; la période suivante réessaie. Demande immédiate :
  `SpaceRefusedException` de raison `CONDITION` (nouvelle) ; programmée : abandonnée.
- **Limite `maxActive`** : demande refusée (`LIMIT_REACHED`), occurrence abandonnée, enchaînement et étape de scénario en
  attente. `EventRequest.ignoreConditions()` n'en dispense pas.
- **Grâce au redémarrage** (`restartGraceSeconds`) : un événement commencé avant le démarrage n'est pas jugé sur ses
  conditions de durée tant que les joueurs n'ont pas pu revenir.
- La borne `maxChainDepth` porte sur les `EventChain` et sur les départs demandés les uns dans les autres depuis
  `onEnd` ; un départ qu'un mod programme lui-même n'est pas une chaîne.

Preuves (mini PC) : `build listTemporary` vert (javadoc comprise), cœur 508, API 10, exemple 32 essais JUnit,
`@Temporary` 5 ; GameTests ciblés du moteur 27 sur 27 (`EventConditionGameTests` 16, `EventGameTests`,
`SyncGameTests`), exemple entier 35 sur 35. **Le code a été écrit avant les essais** : le rouge a été obtenu après coup
par neutralisation, 13 essais sur 16 en neutralisant le service, les 3 autres (lot abandonné, long arrêt, dates
réelles) en neutralisant le cœur. `existingEventTypesStillWork` n'est pas un essai à part : `EventGameTests` et
l'exemple, inchangés, le jouent. Non vu : les tests JUnit du cœur ajoutés n'ont pas été vus rouges ; rien sur un vrai
serveur avec des joueurs ni après un vrai redémarrage (l'essai recrée le service).

### Tâche 9 : météo spatiale et planétaire (28/12, mini PC)

Livré : activité d'une étoile = sa loi (`eriniumspace:fixed`, `eriniumspace:seeded_cycle`, ou celle d'un mod par
`RegisterSpaceEvent.solarLaw`) plus le plus fort orage en cours (`boost`, table `solar_boosts`, 16 par étoile), bornée à
[0 ; 1] ; couche `eriniumspace:solar` (priorité -900) sur le rayonnement, la température et la valeur libre
`eriniumspace:solar_activity` ; `EventConditions.solarActivityAtLeast` ; `SpaceService.weather()` ; loi de météo
`eriniumspace:clock_linked` ; vent, pluie et mouillé des valeurs libres donnés à AxionEngine (mondes, zones, et une zone
de toute la dimension pour la pluie d'un monde) ; section `weather` des réglages.

Écarts au plan :

- **`SolarLaw` est dans `core/environment`** (déjà public), pas dans `core/weather` ni dans `api/weather` : un seul type, et
  `weather` reste interne. `publicCorePackages` inchangé (ajouter `weather` cassait `compilePublicCore`).
- **Réglages par étoile** : la liste `weather.solar.stars` (ForgeConfigSpec n'a pas de clés dynamiques), pas
  `weather.solar.<étoile>.law`.
- **M05, « l'ombre »** : seuls le jour et la nuit de la tâche 3 jouent ; aucune ombre portée (toit, relief, éclipse).
- **`ScenarioLoader`** (JSON) n'a pas de condition d'activité solaire : Java seulement.
- **`Rows`** est passé de `core/events` à `core/internal` pour servir aussi aux orages.
- Le journal d'une loi solaire qui échoue est dit une fois par le service, pas par `ModCalls`.
- Pas de demande à AxionEngine : la zone de dimension couvre la pluie, que `DimensionEnvironment` ne porte pas.

Preuves (mini PC) : essais du cœur vus rouges sur coquilles (13 sur 14, le 14e renforcé ensuite) ; essais en jeu rouges
**par neutralisation**, 7 sur 8 (`aCalmStarChangesNothing` passe par construction) ; verts : `SpaceWeatherGameTests`,
`EnvironmentGameTests`, `EnvironmentApplyGameTests`, `AxionEnvironmentGameTests`, `LevelLawGameTests` 110 sur 110 ;
`-PaxionOff` météo et AxionEngine 37 sur 37 ; `-Palone` 5 sur 5 (ces deux derniers avant le déplacement de `SolarLaw`) ;
`build listTemporary` vert, cœur 522, API 10, exemple 32, `@Temporary` 5. Non vu rouge : `nothingChangesWithoutDeclaration`.
Rien sur un vrai client ni après un vrai redémarrage (les essais recréent le service) ; l'effet du vent sur un engin en
vol n'est pas mesuré (on vérifie ce qu'AxionEngine a reçu) ; coût par tick non mesuré (tâche 11).

Incident : la première passe rouge a figé le serveur d'essai environ 80 minutes (boucle sans borne dans un essai), arrêté
par la session coordinatrice ; leçon dans `tasks/lessons.md`.

### Tâche 10 : météorites (28/12, mini PC)

Livré : `SpaceService.meteors()` (`MeteorService`, `MeteorSpec` à constructeur, `ResourceSpec`, `Meteor`) ; lois
remplaçables `RegisterSpaceEvent.meteorTrajectory` et `meteorCrater` (moteur : `eriniumspace:ballistic`,
`eriniumspace:crater`, `eriniumspace:no_crater`) ; événements `MeteorSpawnEvent`, `MeteorImpactEvent`,
`MeteorVehicleHitEvent`, `MeteorEndEvent` ; `PilotableBody.applyImpulse` (rien par défaut ; `AxionBody` par
`Assembly.applyImpulse`, gardé par présence de méthode) ; cratère posé comme une construction (rythmé, protégé,
annulable) ; annonce aux joueurs de la dimension et `ClientSpace.meteors()` / `MeteorView` (protocole 7) ;
`/space meteor spawn|list|clear` (niveau 3, clé Rank `eriniumspace.command.meteor`) ; section `meteors` des réglages
(20 clés).

Écarts au plan :

- **`MeteorSpec`** : un record à constructeur (`builder(kind, entry, velocity, mass, radius)`), `kind` à la place de
  `id`, avec particule, trajectoire, loi de cratère, données et annonce en plus. Aucun bloc ni particule par défaut.
- **États** : `BURNED` et `CANCELLED` en plus de `ENTERING`, `FALLING`, `IMPACTED`, `ABANDONED`. `ENTERING` = sans air
  au-dessus du monde.
- **Cratère** : `StructureServiceImpl.place(Blueprint)` interne (pas de plan enregistré sur disque) ; le moteur trie le
  plan de toute loi (protection `EXPLOSION`, incassables, blocs à données) avant de le poser. Une place pas libre
  (chunk, engin, autre construction) est réessayée `meteors.craterRetrySeconds`.
- **`maxPerChunkRadius`** compte les météorites à `meteors.areaChunks` (réglage ajouté) les unes des autres.
- **Bloc affiché** : un `FallingBlockEntity` marqué, qui n'existe que dans un chunk chargé ; relu du disque, il est
  refusé. Au serveur il a un pas d'avance entre son propre tick et celui du moteur (le client reçoit la bonne place).
- **Chunks** : jamais chargés par une météorite ; abandonnée quand son trajet demande les blocs d'un chunk absent (au-
  dessus du haut du monde, aucun n'est demandé). Une météorite ne part pas sous ce haut d'un chunk absent
  (`UNREACHABLE`).
- **Impulsion sur un engin AxionEngine** : sans effet sur un engin qu'AxionEngine ne simule pas (suspendu loin de tout
  joueur, son R-612) ; l'essai met un joueur à côté. Aucune demande nouvelle à AxionEngine, aucun `@Temporary`.
- Réglages ajoutés au-delà du plan (densité de l'air par kPa, pesanteur et pression là où rien n'est dit, ablation,
  cratère, annonce) : `docs/CONFIGURATION.md`, « Meteors ».

Mesures (mini PC, serveur de GameTests, peu de valeurs chacune) :

- **Cratère** de 246 blocs à `craterBlocksPerTick` 16 : 19 à 23 tics ; plus long pas de pose 0,3 à 0,5 ms (22 ms dans
  un passage sur cinq), plus long tic du serveur pendant le creusement 4 à 16 ms (63 ms dans ce même passage).
- **Tic du choc** : 16 à 121 ms au premier choc d'une JVM, 22 à 26 ms au second. Sur ce second (un passage
  instrumenté, retiré ensuite) : soumission de la construction par le lot 3 environ 19 ms, loi de cratère 2 ms, tri
  1,7 ms fait deux fois. C'est la soumission synchrone de toute construction qui domine ; rien n'est changé au lot 3.
- **Annonce** : 123 octets à l'apparition, 61 octets par position toutes les 20 tics, par joueur (données du paquet
  seules, données de météorite d'une entrée).
- **Engin AxionEngine** frappé (500 kg à 30 m/s) : 41,7 m/s.
- **Entrée** : 1 000 kg à 80 m/s dans 5 000 kPa arrivent avec 944 kg à 42 m/s ; 50 kg à 500 m/s sont consumés au
  premier tic.

Preuves : cœur rouge **par neutralisation** (6 sur 7 ; `trajectoryNeverNaN` passe par construction) ; jeu rouge **par
neutralisation** du tic de vol (14 sur 17 ; les limites, le scénario et la commande passent par construction).
Verts : `MeteorGameTests` 17 sur 17, et 17 sur 17 avec `-PaxionOff` ; `-Palone` 6 sur 6 ; passe `MeteorGameTests`,
`PlacementGameTests`, `ServiceGameTests` (67 essais) : quatre échecs, dont trois défauts des essais météorite
corrigés (engin sans joueur à côté, pas d'avance du bloc affiché, état attendu au-dessus du monde) et
`anAssemblyInTheWayRefuses` (`UNREACHABLE`, entités d'un chunk pas encore chargées), qui passe rejoué seul ;
`build :space-api:javadoc listTemporary` vert, cœur 529, API 10, exemple 32, `@Temporary` 5. Non vu rouge :
`nothingFallsWithoutDeclaration`. Rien sur un vrai client (ni la traînée, dessinée à la tâche 11) ; aucune charge à
plusieurs météorites mesurée ; relecture indépendante (step 7) à faire.

### Relecture indépendante des tâches 8, 9 et 10 (28/12, mini PC)

Relu : `fb29d5f`, `02f8ca2`, `df82720`. Chaque défaut retenu a été vu rouge sur le code relu (assertion), corrigé, puis vu
vert.

- **Annuler une météorite depuis un écouteur ne l'arrêtait pas** (grave) : dans `MeteorImpactEvent`, le cratère était quand
  même posé ; sur un engin, l'impulsion était quand même donnée ; la fin était annoncée et comptée deux fois, et le bloc
  affiché d'une météorite non consommée pouvait rester. Elle ne finit plus qu'une fois, et l'état est relu après chaque appel
  à du code de mod (loi de vol, loi de cratère, les deux événements, l'impulsion).
- **Le premier choc coûtait surtout une écriture forcée** (moyen) : la prise de chunks d'une construction était écrite et
  forcée sur le disque pendant le tick, à chaque pose et à chaque cratère (8,0 ms en moyenne, 10,8 au pire, 85 à froid). Le
  lot 3 ne forçait déjà plus son relâchement ; la prise ne l'est plus non plus : un arrêt entre-temps laisse au pire un billet
  sans entrée, que le validateur de Forge retire. Après : 0,07 ms ; tic du choc 6,3 puis 4,9 ms (`-PaxionOff` 8,6 et 6,1),
  contre 22 à 26 ms à chaud à la tâche 10. La comparaison du premier choc n'est pas à charge égale (essai seul avant, au
  milieu de 126 après).
- **Cratères en attente** (faible) : leur nombre n'est borné par aucun réglage et tous se retentaient dans le même tick (11
  dans l'essai), chacun en retriant son plan. Un seul par tick ; au-delà de 20 en attente, chacun revient moins souvent.
- **Monde fermé gardé en mémoire** (faible) : les 64 météorites finies consultables retenaient leur `ServerLevel`. Lâché dès
  que plus rien n'en a besoin.
- **`catch_up` d'un data pack sans borne haute** (moyen) : un grand nombre figeait le démarrage à préparer les occurrences.
  Même borne que le réglage, 10 000.
- **Étape de scénario qui lève** (faible) : type ou condition en panne étaient retentés, avec leur trace, à chaque tour des
  événements. Ils attendent `events.scenarioRetrySeconds`, comme une étape refusée.
- **`PlacementGameTests.anAssemblyInTheWayRefuses`** : essai instable, pas un défaut. Il soumettait après 5 ticks dans des
  chunks qu'il n'attendait pas (la cible lointaine n'était même pas forcée) ; `UNREACHABLE` est la réponse voulue tant que
  les entités d'un chunk ne sont pas là. Il les force et les attend.

Laissé : un cratère de mod plus grand que `structures.maxVolume` est trié avant d'être refusé ; une région créée pendant
qu'un cratère se pose ne l'arrête pas ; `boost` accepte un corps qui n'est pas une étoile.

Ajouts pour les essais : `CachedStore.hasPending()`, `SpaceServer.meteorRetriesInOneTick()` et `meteorsHolding(level)`.

Preuves : rouge, 5 essais de jeu sur 8 ciblés et 1 JUnit ; vert, `build listTemporary` (`@Temporary` 5), 126 essais de jeu sur
126 (`Meteor`, `Placement`, `Capture`, `ChunkHold`, `EventCondition`, `Event`, `SpaceWeather`, `Service`), `-PaxionOff`
`MeteorGameTests` 19 sur 19. Non rejoué : `-Palone`, l'exemple, la passe complète (tâche 11).

### Tâche 11 : exemple, documentation, mesures (29/12, mini PC ; le film est à un autre agent)

**Écarts au plan.**

- `…/bodies/{moon,cinder,home}.json` : `atmosphere.surface_pressure` est obligatoire, même nulle. Sans elle le composant est
  refusé et **l'astre entier est écarté** (une ligne ERROR « Invalid space definition », quatre essais tombés dessus).
- Terra a désormais une composition : à 15 000 m (altitude des stations) on n'y respire plus. Les lieux `station`, `cabin` et
  `deck` de l'exemple disent leur air et 9,81 m/s² par `RegionType.environment`.
- La « combinaison » est un casque (`ArmorItem`) : `EnvironmentProtection` et, pour le souffle, `LivingBreatheEvent` en
  priorité basse (le moteur refuse l'air en priorité haute). Aucun ajout au moteur.
- La nébuleuse est fixée au **monde de vol** (premier compartiment) : une zone ancrée à un point de l'espace n'est pas donnée
  à AxionEngine (D13), le skiff ne la sentirait pas. **Limite** : ses coordonnées sont celles de la case de vol, pas un lieu
  de l'univers (le recentrage ramène l'engin dans la même case) : c'est une démonstration.
- `linear_damping` du skiff : 0 (assistance sous pesanteur, traînée de gaz hors pesanteur, pilote qui laisse filer).
- Essais : huit comme prévu, dans `space-example/src/gametest` (et non `example-tests/`, qui n'existe pas). Celui de la
  nébuleuse assied un joueur dans chaque skiff : à 50 blocs, l'engin restait suspendu (R-612) et sa vitesse à 0.
- Étape 4 (serveur dédié) **non faite** : aucun dossier `ModSpatial-QA-*` sur le mini PC, donc aucune EULA déjà acceptée.

**Ajout demandé en cours de tâche (29/12) : la pesanteur radiale se décide engin par engin.** Elle ne se coupait que
pour tout le serveur (`environment.axion.radialGravity`) ou en disant une pesanteur nulle au lieu (joueurs compris).
`RegisterSpaceEvent.radialGravityRule(RadialGravityRule)` : un facteur par engin et par astre, les facteurs se
multiplient (0 retire, 1 laisse), négatif compté 0, non fini ou exception comptés 1 (dite une fois), demandé tous les
`radialSampleTicks`. Défaut inchangé. Essai `aModDecidesTheRadialPullOfItsOwnCraft` vu rouge (l'engin en vol
stationnaire gagnait 11,0 m/s en 2 s, comme l'autre) puis vert (0,0 contre 11,0) ; `AxionEnvironmentGameTests` 30 sur 30.

**Essais de l'exemple (29/12, `-Ptests=EnvironmentExampleGameTests`)** : `All 8 required tests passed`. Chute en 20 tics :
1,9 bloc sur Luna, 12,1 sur Terra. Ceinture : 0,010 Sv nu, 0,001 Sv casqué. Nébuleuse : 5,2 m/s perdus en 1 s à 99 m/s,
0 hors d'elle. Une météorite a frappé Cinder (alerte puis pluie). Pas de rouge par neutralisation pour ces huit-là ; quatre
sont tombés sur leurs assertions avant correction (astre refusé, essai mal posé).

**Skiff, même essai Terra → Luna** (`theSkiffReachesSpaceAndComesDownOnTheMoon`) : avant (0,02) 7 760 tics et 6,46 L de
carburant ; après 7 684 tics et 2,76 L.

**`twoCraftShareACellWhenCloseAndSplitWhenTheyLeave`** : `-Prepeat=20`, 20 sur 20 (29/12, épingle `-263`/`-256`), contre 3 à
8 échecs sur 10 à 20 le 27/12. Rien n'a été fait pour lui ; la cause de la disparition n'est pas établie (épingle et code
ont changé depuis), et la série est chaude (un seul lancement).

**Mesures** (mini PC, `-Sensible`, un lancement, une valeur chacune, médianes, serveur d'essais : des ordres de grandeur,
pas des objectifs ; fichier d'essai temporaire non commité) :

| Ce qui est mesuré | Valeur |
|---|---|
| Une requête de la chaîne : 0 / 1 / 5 / 20 fournisseurs qui changent une valeur | 0,54 / 2,6 / 11,2 / 44,6 µs (environ 2,2 µs par fournisseur) |
| Chaîne du moteur de ce serveur d'essai, bloc jamais demandé | 8,7 µs |
| 4 096 zones (1 000 : 2 µs, mesuré à la relecture des tâches 2 à 6) et 100 joueurs : une requête / un relevé des zones | 26 µs / 2,6 ms |
| Échantillonnage de 100 joueurs, tous hors mémoire, 4 096 zones | 2,4 ms (24 µs par joueur, étalés sur `sampleTicks`) |
| Balayage de 512 / 2 000 entités non vivantes | 0,23 / 0,47 ms |
| Parcours d'une boîte de pierre close de 1 000 / 20 000 blocs | 1,3 / 11 ms |
| 64 zones chez AxionEngine : première pose / passage suivant sans changement | 25 ms / 1,7 ms (tous les 10 tics) |
| Cratère, 246 blocs à 16 par tic | plus long pas 16 ms, plus long tic des météorites 46 ms (le premier), tic serveur le plus long pendant le creusement 14 ms |
| Fin d'un événement avec enchaînement / tic qui lance la suite | 66 / 259 µs |
| Chunk de vol vide, 151 sections contre 24 : paquet envoyé ; une section vide en mémoire | 3,8 Ko contre 1,1 Ko ; environ 544 octets, soit environ 82 Ko par chunk contre 13 |

**Valeurs par défaut du tableau des réglages : toutes gardées, aucune corrigée.** Au vu des coûts : `sampleTicks` 10,
`maxSubjectsPerTick` 256, `maxEntitiesPerTick` 512, `volume.maxBlocks` 20 000, `zones.maxTotal` 4 096, `axion.maxZones` 48,
`events.maxActive` 16, `meteors.*`. Les autres sont des choix de jeu qu'aucune mesure ne tranche (`apply.*` `AUTO`,
`altitudeFalloff`, `minOxygenKpa` 10, `decayPerHour` 0, `maxDose` 1 000, `vacuumSound`, météo `fixed`). Réserve : des
dizaines de volumes proches de 20 000 blocs revérifiés toutes les 5 s coûtent environ 11 ms chacun ; un tel serveur monte
`recheckSeconds` (par le calcul, non mesuré avec plusieurs volumes).

**Passes finales (29/12, code de `1c34462`)** :

| Passe | Machine | Résultat |
|---|---|---|
| `build listTemporary --rerun-tasks` | mini PC | BUILD SUCCESSFUL, 5 `@Temporary` (inchangés) |
| `:space-mod:runGameTestServer` | PC fixe | All 563 required tests passed |
| `:space-mod:runGameTestServer -PaxionOff` | PC fixe | All 563 required tests passed |
| `:space-mod:runGameTestServer -Palone` | mini PC | All 6 required tests passed |
| `:space-example:runGameTestServer` | mini PC | All 43 required tests passed |
| `:space-example:runGameTestServer -PaxionOff` | mini PC | All 43 required tests passed |

PC fixe : copie locale du dépôt (autorisé par Killian le 29/12), le mini PC étant pris par les mesures d'une autre
session ; copie retirée ensuite.

**Rouges rencontrés avant ces passes** :
- La ceinture de radiation de l'exemple (5,4 au lieu de 3,6) : un orage solaire demandé par `ExplorationGameTests` court
  encore (le sursaut ne s'arrête pas avec l'événement). Corrigé dans les essais : la ceinture compte l'orage, l'essai de
  l'orage attend le calme, l'exploration demande des événements de 5 s. Code du mod inchangé.
- `priorityIsConfigurable` (course de relecture du fichier de réglages, déjà vue le 26/12) : corrigé dans l'essai,
  30 répétitions sur 30.
- `aChunkAskedLateIsWaitedForOnTheWallClock` (une passe) et `placementIsPacedWithinTheBudget` (une passe `-PaxionOff`) :
  essais au temps, mini PC chargé par d'autres sessions ; 10 sur 10 rejoués seuls, verts dans les passes finales. Non
  modifiés.

**Ce qu'aucun essai ne joue** : la gravité du joueur local sur un vrai client, le son dans le vide, le rendu des météorites,
de la nébuleuse, de la poussière, des vaisseaux lointains et de la ceinture inclinée, le ressenti d'une dose, les saccades
d'un bloc qui tombe à haute vitesse, un joueur qui tape les commandes `/space zone` (jouées par le répartiteur de commandes
dans `aClientCannotCreateAZone`), le casque porté par un vrai joueur, un redémarrage de serveur dédié.

## Ajout après le lot : le frein de l'atmosphère en vol (29/12, demandé par Killian)

**Constat** : la dimension de vol recevait un air vide (`AxionEnvironments.flight`), même sous le plafond d'un astre ; un
engin n'y avait aucune traînée.

**Mécanisme** (`server/AtmosphereBrake`, `bridge/axion/ParameterDrag`, réglage `environment.axion.atmosphereDrag`, API
`AtmosphereDragRule`) : la densité est celle qu'AxionEngine applique lui-même à ses engins. Chaque case de vol qui porte un
engin dans un air reçoit une zone d'environnement (`eriniumspace:zone/air/<x>_<z>`, priorité juste après la pluie du
monde, sous toutes les zones déclarées), à la densité de l'engin le plus bas dans cet air. L'écart d'altitude des autres et
les règles de mods passent par un modificateur `eriniumspace:atmosphere` sur `aero.drag` et `surface.<n>.drag`. `applyForce`
écarté : la surface frontale et le coefficient ne se lisent pas tous, et il aurait doublé le calcul d'AxionEngine.

**Essais** (`AtmosphereDragGameTests`, 4) vus rouges avant le code (« below the ceiling lost 2,0 for 12,2 »), verts après
(12,80 pour 12,77 attendus ; facteur 3 : 25,9 pour 25,7).

**Régression trouvée dans l'exemple** : le contrôleur du skiff calcule sa propre traînée (4 m²) d'après la densité lue,
prévue pour la nébuleuse. Il lisait maintenant l'air de Terra à la sortie (3 000 m), plafonnait à 48 m/s et finissait sans
carburant avant la Lune. Corrigé dans l'exemple : `SkiffFlight.DRAG_LIMIT` = 10 m/s² (essai unitaire vu rouge). Voyage
refait : posé sur la Lune, 15,5 de carburant restant ; nébuleuse inchangée (5,2 m/s perdus).

**Limites** (détail dans `docs/CONFIGURATION.md`) : un engin sans bloc `aero` n'a pas de traînée ; la portance et les
`surfaces` anciennes suivent l'air de la case ; un contrôleur qui calcule sa traînée lit l'air quelle que soit la règle ;
une case nouvelle n'a son air qu'au relevé suivant ; les zones d'air comptent dans les 64 par monde.

**Passes (29/12, mini PC)** :

| Passe | Résultat |
|---|---|
| `build listTemporary` | BUILD SUCCESSFUL, 5 `@Temporary` (inchangés) |
| `:space-mod:runGameTestServer` | All 567 required tests passed |
| `:space-mod:runGameTestServer -PaxionOff` | All 567 required tests passed |
| `:space-mod:runGameTestServer -Palone` | All 6 required tests passed |
| `:space-example:test` et `:space-example:runGameTestServer` | BUILD SUCCESSFUL ; All 43 required tests passed |

Les premières passes complètes ont eu des rouges hors de ce code, rejoués ensuite : `placeReproducesTheCapture` et
`theDoseDecaysAndStopsAtItsMaximum` (verts 5 fois sur 5 seuls), `aRecoveryInterruptedThenReplayedIsUndone`
(`WritingException` à l'écriture des réglages : 1 échec sur 5 avec AxionEngine, 0 sur 10 sans ; **non rejoué sur la base
sans ce changement**), `maxCreatedIsEnforced` sous `-PaxionOff` (course de relecture des réglages, 10 sur 10 seul).
