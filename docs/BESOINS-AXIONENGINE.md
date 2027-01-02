# Ce qu'Erinium Space demande à AxionEngine

AxionEngine est une dépendance obligatoire d'Erinium Space et possède le vol des véhicules. Ces demandes sont
génériques : elles ne nomment ni planète ni navette, et serviraient à tout mod qui change un assembly de milieu, de
gravité ou de monde. AxionEngine n'est jamais modifié depuis ce dépôt.

**Relevé du 17/12/2026**, dépôt au commit `6db09de6`, puis épingle déplacée le soir aux instantanés `axion-api`
`1.0.0-20261217.203940-238` et mod `1.0.0-20261217.203940-231`, et le 18/12 à `axion-api` `1.0.0-20261218.051325-242`, mod
`-235` (D4 livrée ; `maven.eriniumlab.com`, pas en version). Le tableau des demandes ouvertes garde l'état du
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
| Échelle de distance, deux engins à 500 blocs | 20 pour les deux avec la première épingle (demande D1) ; 1 depuis sa livraison |
| `teleportTo` vers un autre monde | même identifiant par `byId`, données, batterie, carburant et variable conservés ; les passagers descendent |
| Siège après reconnexion | même siège ; l'engin reste dans le monde pendant l'absence |

Les engins d'exemple ne sont chargés que si la propriété `axion.content.examples` vaut vrai.

## Essayé en jeu le 24/12 : un monde créé après le démarrage (`DimensionProbeGameTests.probeAxionInCreatedWorld`)

| Hypothèse | Résultat |
|---|---|
| Un engin d'exemple (`axion:example/buggy`) apparaît, est trouvé par `byId`, et avance dans un monde créé en jeu (`new ServerLevel` + `LevelEvent.Load`, comme `createLevels`) | oui : 19,98 blocs en 40 ticks à 10 m/s, l'engin est dans le monde créé |
| Fermer ce monde (`save`, `LevelEvent.Unload`, `close`) | `removed(UNLOADED)` est dit, `byId` ne rend plus l'engin |

**Fuite constatée puis corrigée** (essai du 24/12, `DimensionProbeGameTests.probeAxionInCreatedWorld`, chemin de rétention relevé par `Retention`) : après la fermeture, le monde restait en mémoire, retenu par `EventBus de Forge → listeners → dev.axion.forge.AssemblyRuntime → ledger (BodyLedger) → bodies (HashMap) → AxionEntity (le moteur) → level (ServerLevel)` ; vingt secondes de ramasse-miettes n'y changeaient rien. Un monde sans engin est ramassé en 0,3 s (`probeUnloadReload`). Voir la demande **D8**, **livrée par AxionEngine le 25/12** (voir plus bas) : la fuite n'existe plus avec les instantanés du 25/12.

Pas de demande **D7** : AxionEngine suit un monde créé ou rouvert après le démarrage sans réglage préalable (essai sans
`setEnvironment` ni `setDistanceScale` sur ce monde : gravité et échelle par défaut). Non essayé : l'échelle de distance et
l'environnement posés à la création du monde (c'est au moteur de les appliquer, tâche 4), un monde rouvert avec un engin
déjà dedans, et la fermeture pendant que l'engin est en mouvement avec plusieurs passagers.

## Demandes nées des essais

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D1** | L'échelle de distance doit voir tout voisin à moins de `near`, quelle que soit la grappe de simulation | le jugement de `near`/`far` sur toute la dimension | **livrée** (`dbbff3ae`) |
| **D2** | Une échelle de distance par assembly (ou par ensemble attaché), en plus de celle de la dimension | `Assembly.setDistanceScale(scale, cause)` | **livrée** (`90f98ea4`, 18/12) : `Assembly.setDistanceScale(DistanceScale, String cause)`, `@Experimental`, qui remplace pour l'assembly l'échelle de sa dimension. **Employée à la tâche 6b du lot 4** (28/12) pour l'échelle verticale des engins sur la surface d'un astre à loi d'altitude (`Stretches`, `AxionBody.stretch`) ; les vols entre astres se tiennent toujours dans des cases distinctes d'un même monde de vol |
| **D3** | Un changement de siège dans la même assembly passe par les écouteurs des sièges | `allowSwitch`, `switched` | **livrée** (`dbbff3ae`) |
| **D4** | Toute sortie d'une assembly d'un monde est signalée, déchargement ordinaire compris | `AssemblyListener.removed(UNLOADED)` au déchargement d'un chunk, à la fermeture d'un monde et à l'arrêt du serveur | **livrée** (`eee84441`, ADR-187 A180) : `removed` dit chaque sortie, une fois ; `DESTROYED`, `UNLOADED` ou `LEFT_DIMENSION`. Reste non dit : le monde d'arrivée d'un `LEFT_DIMENSION`, que le pont relit par `byId` |

**D1 et D3 : livrées.** Commit `dbbff3ae` d'AxionEngine, dans les instantanés publiés le 17/12 à 21 h 39 (`axion-api`
`1.0.0-20261217.203940-238`, mod `-231`), épinglés ici. Essayées en jeu : deux engins à 500 blocs sont à l'échelle 1
(`probeDistanceScaleBeyondACluster`, devenue obligatoire) ; un changement de siège est jugé par `allowSwitch` et dit par
`switched`.

**D5 : ouverte (18/12, relevée à la revue du lot 2).** Un décollage ou un atterrissage d'une caisse, d'une fusée ou de
tout engin qui n'est pas du genre `vehicle` n'avait aucune lecture du sol (`AxionBody.grounded()` rendait toujours faux).
Le pont lit maintenant, pour ceux-là, une boîte de 0,3 bloc sous l'emprise de l'entité et les blocs qu'elle rencontre ;
essayé avec une caisse d'exemple (`aCraftThatIsNotAVehicleTakesOffAndLands`). Ni le contact avec une autre assembly ni un
sol en mouvement n'y sont lus. À remplacer par la lecture d'AxionEngine dès qu'elle existe.

**D5 : livrée.** `Assembly.touchingGround()`, épinglée le 02/01/2027 (`axion-api` `1.0.0-20270101.220813-293`, mod
`-285`). Le pont la lit pour tout engin ; la boîte sous l'emprise est retirée. Essayée avec la caisse d'exemple, posée sur
des blocs (`aCraftThatIsNotAVehicleTakesOffAndLands`). Posée sur une autre assembly : pas essayé chez nous.

**D4 : livrée.** Commit `eee84441` d'AxionEngine, dans les instantanés du 18/12 à 06 h 13 (`axion-api`
`1.0.0-20261218.051325-242`, mod `-235`), épinglés ici. Lu dans son code : `removed` se dit au rappel de retrait de
l'entité (donc au déchargement d'un tronçon, `UNLOADED`), à la fermeture d'un monde (`LevelEvent.Unload`, `UNLOADED`) et
à l'arrêt du serveur (avant la dernière sauvegarde, `UNLOADED`) ; tuée ou retirée, c'est `DESTROYED` ; par un changement
de monde, `LEFT_DIMENSION` vient avant le `CREATED` de l'autre monde. Aucune signature n'a changé : la garde de version
ne peut pas la distinguer, et un AxionEngine plus ancien se contente de ne rien dire (le pont relit alors la place d'un
corps avant de le lâcher, ce qu'il garde pour tout fournisseur de corps). Avec D4, un monde fermé dont l'engin n'est pas
retiré fait lâcher le corps (`aClosedWorldIsNotAWreck`) ; le lien et l'état restent.

## Demandes ouvertes, par priorité

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **S5/S6** (livrée en forme poussée) | **Fournisseur d'environnement** : gravité, densité et vitesse du milieu (air, vide, vent, fluide) | un mod enregistre `EnvironmentProvider`, interrogé par assembly (ou par volume) : `Environment at(Level, Vec3, Assembly)` ; à défaut, `setEnvironment(dimension, gravité, milieu)` à tout instant | **Livrée par `setEnvironment` et `environmentZones`** (commit `103f2def`, ADR-214 D3, ADR-220 D1) : le moteur échantillonne sa chaîne et pousse (lot 4, tâche 7, épingle `-263`/`-256`, essais `AxionEnvironmentGameTests`). Pas de fournisseur interrogé par point : voir D11 à D13 |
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
| **D5** (livrée, voir plus haut) | Savoir si une assembly touche le sol, quelle que soit sa définition | une lecture de contact au sol sur `Assembly` (ex. `Assembly.groundContact()` : vrai si un de ses corps repose sur un bloc ou une autre assembly), pas seulement pour le genre `vehicle` | `Assembly.vehicle()` est vide hors du genre `vehicle`, donc `BodyView.onGround()` aussi ; les `ContactListener` ne disent que les impacts au-dessus d'un seuil, pas un contact au repos. Provisoire chez nous : une boîte sous l'emprise de l'entité (`AxionBody.grounded`) |
| **D6** | Dire ce que fait l'écouteur d'attaches, et qui le fait | sur `AttachmentListener` : un signal « rétablie » quand une attache d'avant est relue après un rechargement ou un redémarrage (aujourd'hui aucun écouteur n'est appelé, ni pour elle ni pour une attache suspendue dont l'autre bout n'est pas chargé) ; le joueur dont le geste attache ou détache, passé à `allow`, `attached` et `detached` (aujourd'hui seulement dans `InteractionListener.allow`, avant le geste et sans lien avec l'attache qui en sort) ; un `allow` à la détache, pour que le moteur la juge comme l'attache | Provisoire chez nous : les amarrages sont relus tous les `vessels.linkWatchTicks` ticks et ce qui apparaît est dit rétabli (`VesselServiceImpl.watchLinks`) ; le joueur est retenu depuis `InteractionListener.allow` pour le tick du geste ; un geste de détache n'est jugé que sur le droit de commander, `VesselUndockEvent` n'est pas publié pour lui |
| **D8** (livrée le 25/12) | Libérer ce que le moteur retient d'un monde fermé | à la fermeture d'un monde (`LevelEvent.Unload`, au moment où `removed(UNLOADED)` est dit), `BodyLedger.bodies` (et tout autre registre par monde) lâche les `AxionEntity` de ce monde, pour que le `ServerLevel` fermé puisse être ramassé | constaté le 24/12 : un monde créé en jeu, où un engin d'exemple a volé puis qui est fermé, reste retenu par `AssemblyRuntime.ledger.bodies` après 20 s de ramasse-miettes. Chez nous : un monde qui a hébergé un engin ne se libère pas tant qu'AxionEngine ne le lâche pas ; les mondes sans engin se libèrent | **Livrée côté AxionEngine** (ADR-226, commit 1ecadc0e) : à `LevelEvent.Unload`, `AssemblyRuntime.levelClosed` lâche les corps, `BodyLedger`, `LoadQueue` et `AttachmentRuntime` du monde, `AssemblyIndex.onLevelUnload` et `CarrySupports.closed` l'oublient aussi. **Mesuré chez nous le 25/12 sur l'instantané `20261225.130226` (api -253, mod -246), engin dedans** (`DimensionGameTests.aWorldClosedWithACraftInsideIsCollectedAndReopensWithIt` et `aWorldWhereACraftFlewIsCollectedOnceUnloaded`, qui échouent si le monde est retenu plus de 20 s) : monde fermé avec l'engin dedans ramassé 978 ms après la fermeture au premier lancement (460, 337 puis 325 ms ensuite, dont deux passes complètes) ; monde où un engin a volé, déchargé par `DimensionService.unload`, ramassé 89 ms après (119 et 115 ms en passe complète) ; rouvert, l'engin retrouvé à 0,0 bloc d'où il était. AxionEngine annonce 127–157 ms ; nos chiffres sont des mesures, pas des seuils, et dépendent de la charge de la machine.
| **D9** | Dire quand une entité posée sur une assembly cesse d'être portée, et ne pas la lâcher quand elle n'a pas bougé sur son support | une règle écrite du support (`CarrySupports`) : une entité posée sur un corps portant, que le portage déplace de ce que le corps a bougé, reste dans `Assembly.carried()` tant que sa place sur le corps ne change pas, quelle que soit la vitesse du corps ; ou, si une vitesse limite existe, la dire (réglage et documentation) et la publier sur `Assembly` | **Régression constatée le 25/12** entre l'instantané `20261218.051325` (api -242, mod -235) et ceux du 25/12 (`085029` -252/-245 et `130226` -253/-246). Cas reproductible, sans notre code de passage : un engin d'exemple (`axion:example/buggy`) posé, un `ArmorStand` debout dessus ; `Assembly.teleport(transform à 510 m, reset = true)` (l'entité est téléportée de même avec `teleportTo` à la même place relative), puis `Assembly.carried()` relu à chaque fin de tick. **18/12 :** l'entité est dans `carried()` à chaque tick (`onGround` vrai), pendant les 44 ticks où l'engin retombe en chute libre (−0,49 m/s de plus à chaque tick, la vitesse imposée au tick de la téléportation étant remise à zéro par elle). **25/12 :** dans le même cas, `carried()` oscille entre 1 et 0 puis la lâche pour de bon vers le 19ᵉ tick (`onGround` faux, l'entité tombe seule) ; et quand l'engin reçoit 30 m/s vers le haut au tick suivant la téléportation, elle est perdue dès le 4ᵉ tick (cas mesuré le 25/12 seulement, non rejoué sur le 18/12). Nous : l'essai `PassageGameTests.climbingOutArrivesFlyingWithTheSameCrewAndState` (qui lisait `carried()` au moment d'un passage) tombait (« the one standing on it was left »). Nous n'avons pas trouvé d'alternative propre de notre côté : sans `carried()`, rien ne dit qui est debout sur un engin. **Corrigée par AxionEngine (CI verte sur 1a0bcc09), vérifiée chez nous le 26/12 sur l'instantané `20261226.065507` (api -255, mod -248) : `PassageGameTests.climbingOutArrivesFlyingWithTheSameCrewAndState`, rétabli en entier (l'engin monte à 30 m/s, plus de `hold`), passe 5 fois sur 5.** (Ce qui suit est l'état avant correction.) Notre essai tenait alors l'engin immobile en altitude (`hold`) avant le passage. Piste lue (non confirmée) : le support ne naît que d'une chute arrêtée sur une surface qu'on marche (`AssemblyCollision.compute`) et `AxionEntity.arrive`/`AssemblyRuntime.moves` appellent `releaseCarried()` à chaque téléportation ; une entité qui n'est plus reposée par sa propre chute au tick suivant perd son support |
| **D10** (livrée le 28/12) | Relire la bonne échelle après le retrait de la dernière échelle propre | `Assembly.distanceScale()` (et la valeur annoncée aux clients) revient à 1 quand plus aucune assembly du monde n’a d’échelle et que la dimension n’en a pas | **Livrée côté AxionEngine** (A392, master `f96f9acb`), **vérifiée chez nous le 28/12** sur l’instantané `20261228.073108` (api -263, mod -256) : `AltitudeGameTests` lit 1,0 après le retrait et l’exige désormais ; le même essai lisait 4,0 sur `20261228.055857` (api -262, mod -255). Limite dite par AxionEngine et non essayée ici : une assembly endormie dont l’échelle change sans devenir nulle garde son ancien jugement jusqu’à son réveil. La valeur annoncée aux clients n’est pas vérifiée chez un vrai client. (Ce qui suit est l’état avant correction.) Constaté le 28/12 (tâche 6b) : après `clearDistanceScale`, `ownDistanceScale()` est vide et l’engin parcourt bien 1 bloc par mètre, mais `distanceScale()` reste à 4. Lu dans `ax-physics` à l’épingle : `scale_start()` rend `None` dans ce cas, `apply_distance_scale` n’est plus appelé et `effective_scales` garde son dernier contenu. Le moteur ne le contourne pas ; `PilotableBody.distanceFactor()` peut alors lire une valeur périmée sur une surface |

**Demandes nées du fournisseur d'environnement (lot 4, tâche 7, 28/12)**

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D11** | Gravité centrée sur un astre (CAP-66) | un champ radial d'une dimension ou d'une zone : centre, gravité à un rayon, loi en 1/r² | absent : une gravité est un vecteur uniforme. Provisoire chez nous : `applyForce` vers l'astre à chaque tick, par engin et par chose qu'il traîne (`RadialGravity`) ; un contrôleur de véhicule lit une gravité nulle (`VehicleView.environment()`) alors que l'engin tombe. Même détour (29/12) pour la pesanteur locale (`environment.axion.localGravity` : régions, zones que AxionEngine ne prend pas, altitude), poussée engin par engin : un environnement fourni par point, lu aussi par les contrôleurs (S5/S6), le remplacerait |
| **D12** | Un air qui suit un profil de hauteur quelconque | densité donnée par quelques points (hauteur, densité), interpolés, à la place d'une seule exponentielle | `Air(densité, referenceY, hauteur d'échelle, température)`. Une loi d'altitude étirée (1 m par bloc au sol, 20 au loin) ne s'en approche qu'à 10,7 % de la densité au sol près (mesuré le 28/12, loi de l'exemple, 0 à 437 blocs) |
| **D13** | Plus de 64 zones par dimension, et une zone attachée à un assembly qui ne s'applique pas à lui | un plafond réglable ; `EnvironmentZone` accrochée à un assembly (repère local), avec « sauf lui » | plafond de 64 par dimension, zones fixes. Chez nous : au plus `environment.axion.maxZones` (48) les plus proches des engins ; la gravité artificielle d'une station en assembly n'est pas poussée |
| **D14** | Réveiller les assemblies quand leur gravité change | `setEnvironment`, `EnvironmentZones.put` et `remove` réveillent les corps dont la gravité change | constaté le 28/12 (`-263`/`-256`) : un buggy au repos sans gravité reste à 0 m/s après la pose d'une zone à 5 m/s², puis après `setEnvironment` à 5 m/s². Provisoire chez nous : `applyForce(Vec3.ZERO, null)` sur les engins concernés |
| **D15** | Régler un champ d'environnement sans remplacer les autres | un `setEnvironment` par champ, ou par mod, ou une lecture de ce que l'API a posé sous le fichier du serveur | `setEnvironment` remplace tout ce que l'API avait posé, tous mods confondus. Chez nous : relu par `environment(Level)` et reposé avec le nôtre ; une valeur de l'API cachée par le fichier du serveur à cet instant est perdue, et un autre mod qui repose son vent efface notre gravité jusqu'au passage suivant |

La tâche 11 (29/12) n'ajoute aucune demande : la nébuleuse de l'exemple, fixée au monde de vol, freine le skiff par ce
que la forme poussée donne déjà (densité de la zone lue par `view.environment()` dans son contrôleur).

**Demande née des limites levées (29/12)**

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D16** | Ne pas perdre une vitesse verticale imposée pendant l'attente d'un chunk (R-649) | `ImposedVelocity.linear` reprend ce qu'un mod a demandé dès que la demande bouge l'engin, vertical compris | `linear` ne garde la demande que si sa composante horizontale atteint `TerrainGuard.MIN_SPEED` : un engin qui arrive dans un monde et reçoit aussitôt `setLinearVelocity(0, -35, 0)` repart de 0 (mesuré le 29/12 : −1,99 m/s trois ticks plus tard, la seule pesanteur). Provisoire chez nous : une vitesse choisie par un mod est redite à chaque tick jusqu'à ce que l'engin la prenne (`Passages.repeatMotions`). **Réponse d'AxionEngine (29/12) :** pas voulu ; correction consignée dans son `tasks/todo.md` (`5f5d1582`), ni faite, ni datée, ni rattachée à un jalon |
| **D17** | Une zone dont les conditions varient selon le point | une loi d'environnement donnée par la zone (points interpolés, ou fonction du repère local) au lieu d'une valeur unique par champ | `EnvironmentZone` porte une pesanteur, un air et un vent uniques. Provisoire chez nous : une zone d'un type de mod est donnée avec ses conditions au centre (la pesanteur au point de l'engin reste possible par `environment.axion.localGravity`) |

**Réponse d'AxionEngine à D17 (30/12) : « peut-être plus tard ».** Même famille que D11 et D12 (gravité et air par
point), rangée pour l'audit d'ouverture de son M13, où la forme sera tranchée (points interpolés ou fonction du repère
local) avec CAP-63, 66 et 70. Aucun engagement, aucune date, aucun jalon avancé. D'ici là notre repli reste la voie :
conditions au centre de la zone, `environment.axion.localGravity` pour la pesanteur au point de l'engin.

**Demandes nées des mesures d'orbite (30/12, épingle `-263`/`-256`, voir `MESURES-VOL-SPATIAL.md`)**

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D18** | Un engin qui glisse dans le vide garde sa vitesse, quel que soit son fichier — est-ce possible sans que le fichier change ? | au choix d'AxionEngine : `physics.linear_damping` sans effet là où la densité d'air est nulle ; ou lisible et réglable par assembly (un paramètre `damping.linear`) ; ou la réponse « c'est voulu, la definition déclare 0 » | l'amortissement s'applique sans air : la luge `axion:example/jet_sled` (`linear_damping` 0,02) passe de 45 m/s à moins en volant au-dessus de toute atmosphère, le buggy (0,05) aussi. `Parameters` n'a rien pour l'amortissement et `DefinitionDescription` ne le donne pas : un mod ne peut ni le lire ni le corriger |
| **D19** | Viser juste une force qui dépend de la place (pesanteur d'un astre) | soit le champ radial de D11, intégré à chaque sous-pas ; soit, en attendant, lire `sim.fixed_dt` et `physics.velocity_iterations` par l'API | un mod donne sa force une fois par tick ; la physique avance en 3 sous-pas de 4 itérations. Visée de la place de l'engin, la force retarde : une orbite circulaire à 3 km d'altitude montait de 431 m par tour (pesanteur relue tous les 5 ticks) ; visée `(N − 1) / (2 N)` tick en avant (N = 12), elle tient. Ce N est supposé : rien dans l'API ne le dit |
| **D20** | Un engin arrêté par un chunk pas prêt, reparti, garde la vitesse qu'il avait | la vitesse de reprise égale à celle lue pendant l'arrêt, et les forces données au tick de reprise appliquées | mesuré sur un engin sans conducteur : reparti, sa vitesse lue vaut celle de l'arrêt **moins la poussée d'un tick** (0,28 m/s pour une poussée de 0,28), qu'une force lui ait été donnée ou non au tick de la reprise ; chaque arrêt change son orbite (+1 700 m sur un tour d'une orbite de 28 à 46 km, serveur d'essais). Provisoire chez nous : la différence est rendue au premier tick reparti (`AxionEnvironments.givenBack`) ; calculée d’après la vitesse lue, elle s’annule d’elle-même si AxionEngine la rend entière. Cause mesurée depuis : voir « Réponses d'AxionEngine à D18, D19 et D20 » |

**Réponses d'AxionEngine à D18, D19 et D20 (30/12)**

- **D18.** Confirmé : l'amortissement de rapier s'applique même sans air. Aucune décision ne dit que c'est voulu.
  Aujourd'hui, la definition d'un engin fait pour glisser déclare `0`. Les autres formes demandées sont notées pour
  l'audit de M13, sans engagement.
- **D19.** Confirmé. Un champ radial évalué à chaque sous-pas est noté comme exigence pour M13 (CAP-66) ; la lecture de
  `sim.fixed_dt` et de `velocity_iterations` est notée pour M13. Le nombre de sous-pas n'est pas fixe : notre `N = 12`
  reste une supposition.
- **D20.** Non reproduit chez lui. Son explication : sans bail de trajectoire, un engin sans conducteur tombe sous R-648,
  qui met sa vitesse à 0 par conception ; avec un bail (`Assembly.requestTrajectoryLoading`, CAP-97), R-649 le tient et
  lui garde sa vitesse. Il demandait quelle ligne le journal du serveur écrit à l'arrêt, et la vitesse et la force tick
  par tick autour d'un arrêt.

**D20 : nos mesures (30/12, épingle `-263`/`-256`).** Engin sans conducteur (un passager, corps `rigid_object`), lancé à
1500 m/s dans une dimension de vol vide (échelle 20), pesanteur coupée, poussée connue de 0,5 m/s par tick à angle droit
de la course. Serveur d'essais qui enchaîne ses ticks (les chunks arrivent toujours en retard) ; essais
`HoldProbeGameTests`, `-Pmeasure=1`.

*Sans bail, 800 ticks : 33 arrêts, et **aucune** des deux lignes au journal** : ni R-649, ni ADR-212, `follow_hold_ticks` et
`unready_stops` à 0. À chaque arrêt, l'entité quitte le monde (`EntityLeaveLevelEvent`, 33 fois) :

| Tick | Avance (blocs) | Vitesse lue : course / côté (m/s) | Poussée donnée | Entité suivie | Chunk où il est |
|---|---|---|---|---|---|
| −3 | 3,7622 | 1500 / 121,497 | 0,5 | oui | tourne |
| −2 | 3,7623 | 1500 / 121,997 | 0,5 | oui | tourne |
| −1 | 3,7624 | 1500 / 122,497 | 0,5 | **non : quitte le monde** | complet, entités pas chargées |
| 0 à +13 | 0 | 1500 / 122,497 (figée) | 0,5 au tick 0, puis impossible | non | complet, entités pas chargées |
| +14 | 3,7624 | 1500 / **121,997** | — | oui | tourne |
| +15 | 3,7624 | 1500 / 122,497 | 0,5 | oui | tourne |

*Avec un bail de 100 ticks renouvelé, mêmes conditions* : l'entité ne quitte jamais le monde (0 fois) et R-649 la tient
(`follow_hold_ticks` +614, `unready_stops` 0). Ligne du journal :
`R-649 : l'assembly 4ceecf3a-… est tenue en (-27, 24) de eriniumspace:test_zone : le chunk devant elle ne suit pas encore d'entité ; elle allait à 271.2 m/s`

| Tick | Avance (blocs) | Vitesse lue : course / côté (m/s) | Poussée donnée | Entité suivie | Chunk où il est |
|---|---|---|---|---|---|
| −2 | 3,7510 | 1500 / 35,447 | 0,5 | oui | tourne |
| −1 | 3,7511 | 1500 / 35,946 | 0,5 | oui | tourne |
| 0 à +15 | 0,0007 | 0 / 0,500 | 0,5 | oui | tourne |
| +16 | 3,7511 | 1500 / **36,446** | 0,5 | oui | tourne |

La vitesse de l'arrêt est rendue entière, poussée du tick de la reprise comprise ; celles données pendant l'arrêt sont
perdues, ce qui nous va.

*Cause, lue dans les sources à l'épingle et encore à `1c1da249` (la mesure lui correspond ; non prouvée par un essai chez
AxionEngine)* : dans `AssemblyRuntime.applyStates`, `entity.setPos` passe avant `entity.updateNetState`. Quand ce pas fait
entrer l'engin dans un chunk dont Minecraft ne suit pas encore les entités, l'entité quitte le monde pendant `setPos` :
`onLeave` puis `releaseBody` gardent l'état du corps (`keepStateForNextBody`) avec la vitesse du tick **d'avant**, et la
nouvelle, posée juste après, est perdue. R-648 ne voit rien : les sections d'une dimension de vol sont vides, pas pleines.
**Ce que nous demandons encore** : que l'état gardé soit celui du tick en cours, ou que R-649 tienne aussi une assembly
sans bail. Chez nous, le moteur demande désormais le bail pour les engins en vol dont rien ne charge la course
(`flight.trajectoryLoading`) ; `givenBack` reste pour ceux qui n'en ont pas (réglage coupé, `world.trajectory.allow_api`
à faux, choix d'un mod).

**Engin piloté à 1000 et 2000 m/s : la cause des arrêts était chez nous.** Vrai client solo, skiff conduit, échelle 20.
À l'arrêt, le journal écrit une ligne R-649, jamais ADR-212 (`unready_stops` 0) :
`R-649 : l'assembly 2154b132-… est tenue en (0, -3) de eriniumspace_example:flight : le chunk devant elle ne suit pas encore d'entité ; elle allait à 1000.0 m/s`

| Tick | Avance (blocs) | Vitesse lue (m/s) | Chunk où il est | Chunk 0,1 s devant | `follow_hold_ticks` |
|---|---|---|---|---|---|
| −3 | 2,5 | 1000 | tourne | tourne | 0 |
| −2 | 2,5 | 1000 | tourne | tourne | 0 |
| −1 | **1555** (retour au milieu de la case) | 1000 | tourne | **absent** | 1 |
| 0 à +37 | 0 | 0 | tourne | tourne (ceux entre les deux n'ont pas été relevés) | 2 à 39 |

Aucune force n'est donnée pendant ce relevé (contrôleur coupé, pas de pesanteur). Le moteur ramène un engin à plus de
1500 blocs du milieu de sa case ; il attendait le chunk d'arrivée, pas ceux que la garde regarde ensuite. R-649 fait donc
ce qu'il doit et rend la vitesse entière. Un bail n'y change rien (1 × 36 ticks à 1000 m/s, contre 1 × 37 sans) : un
véhicule conduit est déjà chargé. Le moteur attend maintenant toute la course depuis l'arrivée ; mesures dans
`MESURES-VOL-SPATIAL.md`, § 3. Rien à demander pour ce cas, sinon D22 qui ferait regarder 20 fois moins loin.

**Demande née de ces mesures (30/12)**

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D22** | Juger le terrain devant un engin à l'échelle de sa dimension | `TerrainGuard.blocking` et `leavesFollowed` (R-648, R-649) et la course de `TrajectoryRuntime` (R-646) divisent la vitesse par `distanceScale()` avant de la compter en blocs par seconde | lu à l'épingle et encore à `1c1da249` : ni l'un ni l'autre ne lit l'échelle. Sous une échelle de 20, un engin à 1500 m/s fait 7,5 blocs en 0,1 s et la garde en regarde 151 : mesuré, il est tenu alors que son chunk tourne et que celui 151 blocs plus loin, lui, n'est pas prêt. La course prévue sur 10 s vise de même 20 fois trop loin et prend tout le plafond de chunks de l'engin (64 tenus à 270 m/s, pour 135 blocs de vol en 10 s) |

**Demande née du film des orbites (30/12)**

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D21** | Éclairer les engins depuis une autre direction que le soleil du jeu | un réglage ou un point d'entrée côté client qui donne la direction (et la couleur) de la lumière directe, par monde ou par assembly | en monde de vol (heure fixée à midi), un engin vu par dessous est presque noir alors que la planète sous lui est éclairée par l'étoile de l'univers ; la vision nocturne n'y change rien. Lu dans ses sources : `WorldLight.direct(level.getTimeOfDay(…), …)`, la direction vient de l'heure du ciel (lien non vérifié par un essai). Nous ne le contournons pas dans le moteur |

**Demande née des essais instables (31/12)** (D23 à D25 sont réservés par le plan du lot 5)

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D26** | Qu'un engin que plus rien ne charge parte avec son chunk — est-ce possible ? | au choix d'AxionEngine : ne pas reposer l'entité quand sa position n'a pas changé ou que son corps est suspendu ; ou la reposer sans charger de chunk | mesuré à l'épingle `-256` : un engin posé, seul, dont on relâche les chunks 40 ou 100 ticks après son apparition, est encore chargé 1 500 ticks plus tard ; relâchés après 20 ticks, il part en 4 ticks (supposé : son terrain n'est pas encore lu). Cause suivie tick par tick : `AssemblyRuntime.applyStates` appelle `entity.setPos` pour tous les corps, endormis ou suspendus compris ; `Entity.setPosRaw` (Forge) appelle alors `Level.getChunk`, qui repose un billet `unknown` de niveau 33. Encore écrit ainsi à `c12f49ed`. En jeu, un engin que plus personne ne regarde garde son chunk en mémoire |

**Réponses d'AxionEngine à D20, D21, D22 et D26 (31/12)**

- **D20 et D22 : corrigés chez lui** (amendement A420, `0971ef32`, essai T-1647), pas encore dans une version à prendre : sa CI est
  rouge sur 4 autres essais, il donnera le numéro d'un instantané vert. D20 : le corps qui part rend l'orientation et la vitesse du
  tick en cours (elles étaient celles du tick d'avant). Un engin sans bail continue de quitter le monde devant un chunk qui ne le suit
  pas : c'est voulu, notre bail (`flight.trajectoryLoading`) reste donc utile. D22 : garde du terrain, attente et course comptent en
  blocs. À la prise de cette version : retirer `givenBack` (`@Temporary` D20) et la conversion de `@Temporary` D22, puis refaire les
  mesures de `MESURES-VOL-SPATIAL.md` § 3.
- **D21** : prévu à son jalon M9, pas avant.
- **D26 : cause confirmée**, correctif écrit, ni testé ni poussé au 31/12 (essai T-1715) : une entité déjà à sa place n'est plus
  reposée. Un engin qui bouge vraiment charge toujours son chunk d'arrivée.
- **À surveiller**, signalé par lui : une pièce détachée qui tombe sans fin entraîne l'origine flottante de sa grappe et dégrade la
  précision autour d'elle (hauteurs arrondies à 1/4096 de bloc). Correctif écrit, pas testé. Rien de tel vu chez nous, qui n'avons
  aucun essai de rupture avant le lot 5.

**D20, D22 et D26 : reçues le 02/01/2027** (`axion-api` `1.0.0-20270101.220813-293`, mod `-285`).

- **D20.** Le provisoire `givenBack` est retiré. Un engin sans bail, poussé de côté et arrêté par un chunk pas prêt, repart
  avec la poussée de ce tick (`aCraftStoppedByAChunkKeepsItsLastPush` : 19 arrêts, 0,00006 m/s d'écart au pire). Un engin
  parti avec son chunk dit maintenant une vitesse nulle, et non plus la dernière : le moteur la prenait pour un arrêt et
  écrasait celle qu'AxionEngine rend, ce qui est corrigé chez nous (`Flights.resume`).
- **D22.** La conversion provisoire est retirée : la course demandée est donnée en mètres par seconde à l'échelle de la
  dimension (`TrajectoryLoadingGameTests`).
- **D26.** L'essai qui l'avait montré ne contourne plus rien : un engin dont les chunks sont relâchés longtemps après son
  apparition part avec eux (`AxionBodyGameTests`, attente `Site.gone`).

**Demandes nées du lot 5 (02/01/2027)**

| n° | Besoin | Forme attendue | État constaté |
|---|---|---|---|
| **D24** | Est-il possible de donner la santé des pièces d'un engin **à son apparition** (dans `Launch`, par exemple), pour qu'un véhicule abîmé pendant qu'il n'existait dans aucun monde n'apparaisse pas intact un instant ? | au choix d'AxionEngine : une santé par pièce dans `Launch`, ou un `setPartHealth` qui s'applique avant le premier pas | `Launch` porte place, vitesse et lâcher, pas la santé ; `setPartHealth` part au tick suivant. Chez nous, un engin abîmé apparaît entier, puis reçoit sa santé |
| **D25** | Est-il possible qu'un `DamageListener` déclare son propre seuil pour `heavyDamage`, comme `ContactListener.minimumImpulse()`, au lieu du seul `damage.log_threshold_energy` du serveur ? | un seuil par écouteur, le réglage du serveur restant le défaut | un seul seuil pour tous, réglé par le serveur ; nous n'écoutons donc pas `heavyDamage` et relisons la santé des pièces (`damage.axion.sampleTicks`) |
| **D27** | Est-il possible qu'un `setPartHealth` s'applique **avant** les impacts demandés au même tick ? | l'ordre des demandes, ou la santé posée d'abord | il part après eux et les efface : un engin réparé au tick où il est touché ne garde pas le coup. Chez nous, la santé n'est pas reposée au tick d'un choc donné par le moteur ; les autres chocs du même tick sont perdus |

**Rappel de S8 (CAP-115), prévu à M13.** Est-il possible, avant M13, qu'un engin bute sur une forme simple posée par un mod
(boule, capsule, boîte), sans blocs ni assembly ? Nos astéroïdes et nos débris ont une forme connue du moteur, et un engin
les traverse encore.

Restent aussi sans effet sur les joueurs les zones de gravité d'AxionEngine : le moteur applique les siennes lui-même,
rien n'est demandé pour lui.

**Constat du 28/12 sur R-649, sans demande ferme** (épingle `-263`/`-256`, avec A391). Sur un serveur d'essais qui
enchaîne ses tics, un engin lancé à 600 m/s par `setLinearVelocity` (dit une seule fois) dans des chunks que personne
ne tient est arrêté devant un chunk pas encore prêt et se trouve encore à la vitesse 0 120 tics plus tard (2 à 3 s
réelles), comme à l'ancienne épingle. À 20 tics/s l'arrêt ne se produit pas. La reprise de la dernière vitesse demandée
n'a donc pas été observée chez nous. Détail : « Écarts à l'exécution » du plan du lot 4.

> **17/12, confirmé par AxionEngine (ADR-221) :** l'espace est son M13 et la 1.0 son M14 ; l'espace sort donc avant la 1.0.

## Réponse d'AxionEngine (29/12/2026)

Question posée sans demander d'avancer un jalon. Tout est faisable selon sa session ; rien n'est codé. En attendant, ce
qui est contournable chez nous l'est.

| Demande | Jalon AxionEngine |
|---|---|
| D11 gravité centrée, lue aussi par les contrôleurs | M13, avec CAP-66 |
| D12 profil d'air par points | M13 (CAP-63 et CAP-70, changement d'ABI) |
| D13 plafond de zones réglable ; zone attachée à une assembly | petit pour le plafond ; zone attachée à M13 |
| D14 réveil des assemblies quand leur gravité change | petit, mais à M13, pas avant |
| D15 un champ d'environnement sans effacer les autres mods | M13 (modèle « par cause ») |
| D5 contact au sol sur toute assembly | M6, livrée (`touchingGround`) |
| D6 signaux des attaches | M6 |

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
