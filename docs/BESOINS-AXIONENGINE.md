# Ce qu'Erinium Space demande à AxionEngine

AxionEngine est une dépendance obligatoire d'Erinium Space et possède le vol des véhicules. Ces demandes sont
génériques : elles ne nomment ni planète ni navette, et serviraient à tout mod qui change un assembly de milieu, de
gravité ou de monde. AxionEngine n'est jamais modifié depuis ce dépôt.

**Relevé du 17/12/2026**, dépôt au commit `6f59601c`, `ApiVersion` 1.0.0, mod `1.0.0-SNAPSHOT` (publié en instantané sur
`maven.eriniumlab.com`, pas en version). Déclarations et quelques sources lues ; **aucun comportement essayé**.

## Déjà couvert par `axion-api`

| Ancienne demande | Ce qui existe |
|---|---|
| S7 forces et couples | `Assembly.applyForce/applyImpulse/applyTorque`, par corps aussi ; `ControllerOutput.force/torque` |
| S10 sommeil | `freeze(cause)`, `unfreeze(cause)`, `freezeCauses()` |
| — lire le mouvement | `transform()`, `linearVelocity()`, `angularVelocity()` |
| — déplacer | `teleport(transform, reset)` (les attaches suivent), `setKinematicTransform` |
| — occupants | `seats()`, `seat/eject`, `occupant`, `carried()`, écouteurs de sièges et de port |
| — amarrage | `attachments()` (deux assemblies d'un même monde) |
| — grandes distances | `PhysicsService.setDistanceScale` par dimension |
| — énergie | `energy()` |

## Demandes ouvertes, par priorité

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **S5/S6** | **Fournisseur d'environnement** : gravité, densité et vitesse du milieu (air, vide, vent, fluide) | un mod enregistre `EnvironmentProvider`, interrogé par assembly (ou par volume) : `Environment at(Level, Vec3, Assembly)` ; à défaut, `setEnvironment(dimension, gravité, milieu)` à tout instant | la commande native `SET_DIMENSION_ENV` (gravité, vent, fluide) existe ; le code du mod ne l'envoie jamais (seuls ses essais) ; seul `physics.gravity`, global au serveur, se règle ; rien dans `axion-api` |
| **S1** | Sortir un assembly du monde sans le détruire, puis le recréer | `capture()` → état opaque versionné (définition, variables, données, énergie, attaches, nodes, vitesses) ; `restore(level, état, pose)` | absent. L'entité se sauvegarde en NBT et `teleportTo(ServerLevel, …)` passe par le changement de monde de Minecraft (`LEFT_DIMENSION`) : voie à essayer, sans garantie |
| **S2** | Ni perte ni duplication si le serveur s'arrête au milieu | un identifiant de capture ; `restore` avec lui n'agit qu'une fois | absent |
| **S3** | Changer de monde avec occupants et assemblies attachées | les occupants suivent, ou sont rendus dans la liste de ce qu'il faut replacer | non dit |
| **N1** | Retrouver une assembly | `AssemblyService.byId(UUID)` et l'énumération d'un monde | seuls `byEntity` et `inRange` |
| **S4** | Imposer les vitesses | `setLinearVelocity`, `setAngularVelocity` | absent ; `teleport(…, false)` les garde, impulsions possibles |
| **N2** | Connaître masse et inertie | sur `BodyView` ou `Assembly` | absent : une impulsion ne peut pas viser une vitesse |
| **S9** | Impacts venus de l'extérieur (météorite, tir) | `Assembly.applyImpact(ImpactSpec)` | le type `ImpactSpec` existe, aucune méthode ne l'applique |
| **S8** | Corps statiques d'un mod (station en blocs, astéroïde) | déclarer une géométrie de collision sans assembly | absent |
| **N3** | Une version stable et datée de `axion-api` | publication en `releases`, surfaces sorties de `@Experimental` | instantanés seulement |
| **N4** | Voler au-dessus de la hauteur de construction | un véhicule habité entre dans un monde très haut et descend | CAP-112 d’AxionEngine le prévoit ; non essayé |
| **S11** | Coût et étalement d'un transfert | dire le fil, le coût, ce qui peut se répartir sur plusieurs ticks | fils documentés ; transfert inexistant |

> **17/12, décision de Killian :** il a demandé à AxionEngine d'intervertir M13 et M14, pour que l'espace sorte
> **avant** la 1.0. Les numéros M13 et M14 ci-dessous sont ceux d'avant ; ils seront corrigés à sa réponse.

## Réponse d'AxionEngine (17/12/2026)

Acceptée par Killian : ADR-220, commit `f5f25fa2`. Rien n'est encore codé, hormis ce qui est « déjà couvert ».

| Demande | Jalon AxionEngine |
|---|---|
| S5/S6 environnement fourni par un mod, gravité comprise (CAP-95) | M5b ; gravité centrée sur un astre : M14 |
| N1, S4, N2 retrouver par UUID, énumérer, imposer les vitesses, masse et inertie (CAP-114) | M5b |
| N4 entrée très haut et descente en volant (CAP-112) | M5b |
| S9 impact venu de l'extérieur | M6 |
| S1, S2 capture et restauration, sans perte ni doublon (CAP-41) | M10 |
| S3 changement de monde avec occupants et attaches (CAP-35) | M11 |
| S11 coût d'un transfert, fil, étalement | mesuré et documenté avec S1 et S3 |
| S8 collisions statiques sans assembly (CAP-115) | M14 ; d'ici là des blocs ou une assembly immobilisée |
| N3 versions numérotées d'`axion-api` | dès M5b ; stable à la 1.0 (M13) |

## Attendu du jalon M14 d'AxionEngine (déjà à sa feuille de route)

Six degrés de liberté pour les vaisseaux, gravité par zone et apesanteur, marcher dans un grand vaisseau en mouvement,
étages qui se séparent, amarrage, passage de l'atmosphère à l'espace, très grandes distances et vitesses. M14 vient
après la 1.0 d'AxionEngine ; Erinium Space ne sera pas publié avant.

## Fait de notre côté

Positions astronomiques, repères locaux et recentrage, orbites, zones, événements, calcul de l'environnement d'un
lieu : dans Erinium Space. Rien n'est demandé au moteur pour eux.

## En attendant : le code provisoire

Ce qui attend AxionEngine reçoit une implémentation provisoire derrière la signature définitive de l'API, marquée
`@Temporary(until = "…", reason = "…")` (`space-core`, visible de tous les modules). `gradlew listTemporary` en donne
la liste ; `gradlew release` et toute publication vers un dépôt Maven échouent tant qu'il en reste. Le build et les
essais ordinaires ne sont pas concernés.
