# Lot 1 — Cœur de l'univers : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (exécution dans la session, sous-agent
> relecteur en fin de lot). Cases `- [ ]` pour le suivi.

**Goal:** un module Java pur qui charge un univers depuis des JSON et donne la position de tout astre à toute date.

**Architecture:** `space-core` (java-library, aucun Minecraft) et `space-mod` (ForgeGradle 6, embarque les classes du
cœur dans son jar). Le cœur ne lit pas de fichiers lui-même pour les définitions : on lui donne des textes JSON.

**Tech Stack:** Java 17, Gradle 8.8, ForgeGradle 6, Forge 47.4.23, Gson (fourni par Minecraft), JUnit 5.10.2.

**Spec:** `docs/superpowers/specs/2026-12-17-erinium-space-design.md`

## Global Constraints

- Paquet `fr.eriniumgroup.space` ; cœur sous `fr.eriniumgroup.space.core` ; `mod_id` `eriniumspace`.
- `space-core` ne dépend ni de Minecraft ni de Forge ; seule bibliothèque permise : Gson.
- Java pur, aucun natif. Apache-2.0.
- Positions `long`, 1 unité = 1 bloc ; physique en `double` ; angles en degrés dans les JSON, radians en mémoire.
- Temps universel en secondes de jeu (`double`).
- Build et tests sur le mini PC seulement, par `lancer-minecraft.ps1 -Build -Machine minipc` ; commit depuis `M:`.

## Review Focus

1. Orbite impossible (excentricité < 0 ou ≥ 1, période ≤ 0, demi-grand axe ≤ 0) : fichier refusé, message clair.
2. Parent absent, cycle de parents, deux racines : les astres fautifs sont écartés, le reste charge.
3. Horloge système reculée, ou arrêt de plusieurs années : rattrapage nul dans le premier cas, fini dans le second.
4. Nombre non fini dans un JSON (`1e999`) : refusé.
5. Excentricité 0,99 et date très lointaine (1e12 s) : Kepler converge, pas de NaN.

---

### Task 1 : squelette du dépôt

**Files:** `settings.gradle`, `build.gradle`, `gradle.properties`, `gradle/wrapper/*`, `gradlew(.bat)`,
`space-core/build.gradle`, `space-mod/build.gradle`, `space-mod/src/main/java/fr/eriniumgroup/space/EriniumSpace.java`,
`space-mod/src/main/resources/{META-INF/mods.toml,pack.mcmeta}`, `LICENSE`, `README.md`, `CLAUDE.md`.

**Produces:** `./gradlew build` vert ; jar `space-mod/build/libs/eriniumspace-forge-1.20.1-0.1.0.jar` contenant les
classes du cœur ; tâche `:space-core:test`.

- [ ] Écrire le build (les lancements dépendent de `:space-core:classes`, piège noté dans la BDC).
- [ ] `lancer-minecraft.ps1 -Build -Machine minipc … ".\gradlew.bat build"` → `BUILD SUCCESSFUL`.
- [ ] Commit, `gh repo create JLSkyzer/EriniumSpace --public`, push.

### Task 2 : coordonnées

**Files:** `space-core/src/main/java/fr/eriniumgroup/space/core/coordinates/{SpacePos,Vec3d}.java`,
test `…/coordinates/SpacePosTest.java`.

**Produces:** `record Vec3d(double x, double y, double z)` avec `ZERO`, `plus`, `minus`, `scale(double)`, `length()`,
`isFinite()` ; `record SpacePos(long x, long y, long z)` avec `ORIGIN`, `plus(Vec3d)` (arrondi au plus proche,
`ArithmeticException` au débordement), `Vec3d relativeTo(SpacePos origin)`, `double distanceTo(SpacePos)`.

- [ ] Test d'abord :

```java
@Test void relativeToKeepsPrecisionFarFromOrigin() {
    SpacePos a = new SpacePos(9_000_000_000_000L, -5, 7), b = a.plus(new Vec3d(3, 0, -4));
    assertEquals(new Vec3d(3, 0, -4), b.relativeTo(a));
    assertEquals(5.0, a.distanceTo(b));
}
@Test void overflowIsReportedNotWrapped() {
    assertThrows(ArithmeticException.class,
        () -> new SpacePos(Long.MAX_VALUE, 0, 0).plus(new Vec3d(1, 0, 0)));
}
```

- [ ] Voir l'échec, écrire, voir passer, commit.

### Task 3 : horloge

**Files:** `…/core/time/UniverseClock.java`, test `…/time/UniverseClockTest.java`.

**Produces:** `new UniverseClock(double time, double rate)` ; `double time()`, `double rate()`,
`void setRate(double)` (refuse négatif, non fini ; maximum 100 000), `void advance(double realSeconds)`
(`time += realSeconds * rate`, ignore ≤ 0), `void catchUp(long savedAtEpochMillis, long nowEpochMillis)`.

- [ ] Tests : `advance` à vitesse 10 ; `catchUp(1_000, 61_000)` à vitesse 2 → +120 ; recul → inchangé ;
  dix ans d'arrêt → fini et exact ; `setRate(-1)` et `setRate(NaN)` → `IllegalArgumentException`.
- [ ] Voir l'échec, écrire, voir passer, commit.

### Task 4 : orbites

**Files:** `…/core/orbits/{OrbitElements,Orbits}.java`, test `…/orbits/OrbitsTest.java`.

**Produces:** `record OrbitElements(double semiMajorAxis, double eccentricity, double inclination,
double ascendingNode, double argumentOfPeriapsis, double meanAnomalyAtEpoch, double period)` (radians, validé au
constructeur : `IllegalArgumentException` qui nomme le champ) ; `static Vec3d Orbits.positionAt(OrbitElements, double t)`,
`static Vec3d velocityAt(OrbitElements, double t)`, relatives au parent. Plan de référence XZ, Y vers le haut (repère
Minecraft) ; anomalie excentrique par Newton (au plus 30 itérations, tolérance 1e-12, repli par bissection).

- [ ] Tests : cercle a=1000, T=100 → `positionAt(0)=(1000,0,0)`, `positionAt(25)` à 90° (±1e-6) ; e=0,5 →
  périapside 500 et apoapside 1500 à t=0 et t=T/2 ; périodicité `p(t) == p(t+T)` ; inclinaison 90° sort du plan XZ ;
  vitesse comparée à la différence finie (±1e-3 relatif) ; e=0,99 et t=1e12 → fini ; champs invalides refusés.
- [ ] Voir l'échec, écrire, voir passer, commit.

### Task 5 : astres et univers

**Files:** `…/core/Id.java`, `…/core/bodies/{Body,BodyType,Surface,Atmosphere,Universe}.java`,
test `…/bodies/UniverseTest.java`.

**Consumes:** `OrbitElements`, `Orbits.positionAt`, `SpacePos.plus`.

**Produces:** `record Id(String namespace, String path)` avec `static Id parse(String)` et `toString()` `ns:path` ;
`enum BodyType { STAR, PLANET, MOON }` ; `record Surface(Id dimension, int landingX, int landingY, int landingZ)` ;
`record Atmosphere(double height, int color)` ; `record Body(Id id, String name, BodyType type, Id parent,
OrbitElements orbit, double radius, double surfaceGravity, double sphereOfInfluence, double rotationPeriod,
Atmosphere atmosphere, Surface surface, int color)` (`parent`, `orbit`, `atmosphere`, `surface` peuvent être null) ;
`Universe.of(Collection<Body>)` → `record Built(Universe universe, List<String> problems)` ;
`Collection<Body> bodies()`, `Optional<Body> body(Id)`, `Optional<Body> bodyByDimension(Id)`,
`SpacePos positionOf(Id, double t)`, `Body dominantBodyAt(SpacePos, double t)` (la plus petite sphère d'influence qui
contient le point, sinon la racine).

- [ ] Tests : lune d'une planète d'une étoile → position = somme des deux orbites ; `dominantBodyAt` près de la lune
  rend la lune, loin de tout rend l'étoile ; parent absent, cycle A↔B, deux racines, doublon de dimension →
  `problems` non vide et les astres sains chargés ; `positionOf` d'un identifiant inconnu →
  `IllegalArgumentException`.
- [ ] Voir l'échec, écrire, voir passer, commit.

### Task 6 : chargement des définitions et univers d'exemple

**Files:** `…/core/world_generation/DefinitionLoader.java`, test `…/world_generation/DefinitionLoaderTest.java`,
`space-mod/src/main/resources/data/eriniumspace/eriniumspace/bodies/{sun,home,moon,cinder}.json`.

**Produces:** `static Universe.Built DefinitionLoader.loadBodies(Map<Id, String> jsonById)`. Format :

```json
{ "format": 1, "name": "Lune", "type": "moon", "parent": "eriniumspace:home",
  "radius": 2000, "surface_gravity": 1.62, "sphere_of_influence": 40000, "rotation_period": 2400,
  "color": "#9a9a9a",
  "orbit": { "semi_major_axis": 120000, "eccentricity": 0.02, "inclination": 5, "ascending_node": 0,
             "argument_of_periapsis": 0, "mean_anomaly_at_epoch": 40, "period": 2400 },
  "surface": { "dimension": "eriniumspace:moon", "landing": [0, 100, 0] },
  "atmosphere": { "height": 0, "color": "#000000" } }
```

`orbit` obligatoire sauf pour la racine (sans `parent`). Valeurs d'exemple : soleil rayon 40 000 ; `home`
(dimension `minecraft:overworld`) rayon 10 000, orbite 2 000 000, période 14 400 ; `moon` ci-dessus ; `cinder`
(dimension `eriniumspace:cinder`) rayon 6 000, orbite 3 500 000, période 25 200.

- [ ] Tests : les quatre fichiers d'exemple chargent sans problème ; `format` 2, champ manquant, texte non JSON,
  `1e999`, type inconnu → un problème qui contient l'identifiant et le champ, les autres astres chargent.
- [ ] Voir l'échec, écrire, voir passer, commit, push.

## Fin de lot

`.\gradlew.bat build` vert, relecture par un sous-agent neuf (conception + diff), corrections, push.
