# Ce qu'Erinium Space demande à AxionEngine

AxionEngine est une dépendance obligatoire d'Erinium Space et possède le vol des véhicules. Ces demandes sont
génériques : elles ne nomment ni planète ni navette, et serviraient à tout mod qui change un assembly de milieu, de
gravité ou de monde. AxionEngine n'est jamais modifié depuis ce dépôt.

**Relevé du 17/12/2026**, dépôt au commit `6db09de6`, instantanés `axion-api` `1.0.0-20261217.164308-236` et mod
`1.0.0-20261217.164308-229` (`maven.eriniumlab.com`, pas en version). Le tableau des demandes ouvertes garde l'état du
premier relevé (`6f59601c`) pour mémoire ; ce qui a été **essayé en jeu** depuis est dit ci-dessous.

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

## Essayé en jeu le 17/12 (`AxionProbeGameTests`)

| Hypothèse | Résultat |
|---|---|
| Vitesse imposée (`setLinearVelocity`) | 10 m/s pendant 40 ticks : 19,98 blocs |
| Au-dessus de la hauteur de construction | montée jusqu'à y = 400 dans un monde bâti jusqu'à 320 |
| Pesanteur et air nuls (`setEnvironment`) | 0 bloc de dérive en 100 ticks |
| Échelle de distance, engin seul | échelle 20 : 200 m/s pendant 40 ticks font 19,98 blocs |
| Échelle de distance, deux engins à 200 blocs | 1 pour les deux, comme attendu avec `near` 2000 |
| Échelle de distance, deux engins à 500 blocs | **20 pour les deux** : `near` n'est pas honoré (demande D1) |
| `teleportTo` vers un autre monde | même identifiant par `byId`, données, batterie, carburant et variable conservés ; les passagers descendent |
| Siège après reconnexion | même siège ; l'engin reste dans le monde pendant l'absence |

Les engins d'exemple ne sont chargés que si la propriété `axion.content.examples` vaut vrai.

## Demandes nées des essais

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D1** | L'échelle de distance doit voir tout voisin à moins de `near`, quelle que soit la grappe de simulation | le jugement de `near`/`far` sur toute la dimension, ou des grappes qui se rejoignent à `far` blocs | chaque grappe est un monde physique ; sa portée est `2 × sim.simulation_radius + 64` (320 blocs par défaut, 1 088 au réglage maximal) : au-delà, deux assemblies éveillées ne se voient pas et gardent l'échelle pleine |
| **D2** | Une échelle de distance par assembly (ou par ensemble attaché), en plus de celle de la dimension | `Assembly.setDistanceScale(scale, cause)` | par dimension seulement : deux engins éloignés doivent se tenir dans des cases distinctes d'un même monde de vol |
| **D3** | Un changement de siège dans la même assembly passe par les écouteurs des sièges, comme une montée (jugeable et signalé) | `allowEnter` puis `entered` (ou un `moved(assembly, de, vers, passager)` refusable) | lu dans le code, non essayé en jeu : `AxionEntity.place` change le siège d'un passager déjà à bord sans appeler aucun écouteur ; un mod ne peut ni réserver un siège à un poste ni suivre qui l'occupe |
| **D4** | Toute sortie d'une assembly d'un monde est signalée, déchargement ordinaire compris | `AssemblyListener.removed(UNLOADED)` au déchargement d'un chunk ; pour `LEFT_DIMENSION`, le monde et la place d'arrivée | lu dans le code, non essayé en jeu : au déchargement ordinaire le suivi cesse avant que la raison de retrait soit posée, et `removed` n'est pas appelé ; `LEFT_DIMENSION` ne dit pas où l'engin arrive |

**D1 et D3 : corrigées dans AxionEngine au commit `dbbff3ae` (17/12, 21 h 20), pas encore publiées** (dernier instantané
à 20 h 17 : `axion-api` `1.0.0-20261217.191752-237`, mod `-230`). À la publication : déplacer l'épingle ; suivre
`SeatListener.allowSwitch`/`switched` au lieu de regarder les sièges à chaque tick ; rendre obligatoire la sonde à 500
blocs et, si elle passe, revenir à 1 000 m pour se rejoindre et 1 500 m pour se séparer. Le pont supporte déjà ce moteur
plus récent : une descente de cause `switched` ne fait sortir personne.

En attendant D3, Erinium Space regarde à chaque tick qui occupe quel siège et défait un changement refusé ; en
attendant D4, il relit la place d'un corps avant de le lâcher.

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

> **17/12, confirmé par AxionEngine (ADR-221) :** l'espace est son M13 et la 1.0 son M14 ; l'espace sort donc avant la 1.0.

## Réponse d'AxionEngine (17/12/2026)

Acceptée par Killian : ADR-220, commit `f5f25fa2`. Rien n'est encore codé, hormis ce qui est « déjà couvert ».

| Demande | Jalon AxionEngine |
|---|---|
| S5/S6 environnement fourni par un mod, gravité comprise (CAP-95) | M5b ; gravité centrée sur un astre : M13 |
| N1, S4, N2 retrouver par UUID, énumérer, imposer les vitesses, masse et inertie (CAP-114) | M5b |
| N4 entrée très haut et descente en volant (CAP-112) | M5b |
| S9 impact venu de l'extérieur | M6 |
| S1, S2 capture et restauration, sans perte ni doublon (CAP-41) | M10 |
| S3 changement de monde avec occupants et attaches (CAP-35) | M11 |
| S11 coût d'un transfert, fil, étalement | mesuré et documenté avec S1 et S3 |
| S8 collisions statiques sans assembly (CAP-115) | M13 ; d'ici là des blocs ou une assembly immobilisée |
| N3 versions numérotées d'`axion-api` | dès M5b ; stable à la 1.0 (M14) |

## Attendu du jalon M13 d'AxionEngine (déjà à sa feuille de route)

Six degrés de liberté pour les vaisseaux, gravité par zone et apesanteur, marcher dans un grand vaisseau en mouvement,
étages qui se séparent, amarrage, passage de l'atmosphère à l'espace, très grandes distances et vitesses. M13 vient
avant la 1.0 d'AxionEngine ; Erinium Space ne sera pas publié avant M13.

## Fait de notre côté

Positions astronomiques, repères locaux et recentrage, orbites, zones, événements, calcul de l'environnement d'un
lieu : dans Erinium Space. Rien n'est demandé au moteur pour eux.

## En attendant : le code provisoire

Ce qui attend AxionEngine reçoit une implémentation provisoire derrière la signature définitive de l'API, marquée
`@Temporary(until = "…", reason = "…")` (`space-core`, visible de tous les modules). `gradlew listTemporary` en donne
la liste ; `gradlew release` et toute publication vers un dépôt Maven échouent tant qu'il en reste. Le build et les
essais ordinaires ne sont pas concernés.
