# Leçons propres à ce dépôt

Format : [date] | ce qui a mal tourné | cause | règle.

- [17/12] | Aire d'atterrissage protégée contre la casse mais pas contre la pose ; pas de tir retrouvé en balayant la
  colonne, qu'un joueur pouvait tromper ; astéroïde rebâti (et ses minerais) quand le bloc manquait | protections
  écrites au fil des cas, et état du lieu déduit du monde que les joueurs modifient | pour toute zone protégée,
  passer la liste : casser, poser, seaux, pistons, explosions, projectiles, clic sur bloc ; ce qui a été bâti par le
  mod s'enregistre, on ne le redéduit pas des blocs.
- [17/12] | Un joueur renvoyé sur le pont d'observation n'avait aucune sortie | repli « sûr » jamais essayé comme un
  joueur | toute téléportation de repli doit avoir son essai « et de là, comment on rentre ? ».

- [2026-12-17] | Livré 7 lots sans API Java, avec peu de réglages et un rayon de planète purement décoratif ; Killian l'a découvert en posant la question. | Le cahier disait « un moddeur l'utilise » et « rayon (variable) » ; je n'ai posé aucune question là-dessus et ma conception promettait « toutes les valeurs configurables » sans le vérifier à la fin. | Pour un mod destiné à des moddeurs : demander au départ ce qu'un moddeur et un admin doivent pouvoir lire, régler, intercepter et remplacer ; à la fin de chaque lot, confronter chaque promesse de la conception au code.

- [2026-12-17] | Un essai en jeu existant a échoué dès la deuxième passe (« built in someone else's cell ») et semblait lié à AxionEngine éteint. | Le monde des GameTests (`run/gametest/world`) restait d'une passe à l'autre : la parcelle voisine appartenait déjà à un joueur factice d'une passe précédente. | Un essai en jeu part d'un monde neuf (`prepareRunGameTestServer` l'efface) ; avant d'imputer un échec à la variable qu'on essaie, le rejouer sans elle sur le même état.

- [17/12] | La forme de l'API 0.2 avait 19 défauts à la relecture : trajets incalculables côté client, véhicule dans un
  monde sans place, règle de protection sans les informations pour décider, horloge en lambda impossible à sauvegarder,
  données sans version, jar de l'API embarquant le cœur interne | types écrits depuis le serveur et pour la première
  session seulement | avant de figer une signature, passer chaque pièce remplaçable par la liste : le client peut-il la
  calculer avec ce qu'il reçoit ; que retrouve-t-on après redémarrage (jamais de lambda dans un état) ; quelle version
  est écrite et que fait-on d'une plus récente ; la règle reçoit-elle de quoi décider ; deux mods peuvent-ils s'y
  brancher sans s'écraser.

- [17/12] | Un essai en jeu a levé « Object cannot be cast to Event » à l'abonnement | `addListener` devine la classe
  d'après le type du lambda ; d'une référence de méthode (`liste::add`) il ne la trouve pas | abonner un `Consumer` gardé
  en variable avec la forme qui dit la classe : `addListener(EventPriority.NORMAL, false, Evenement.class, consumer)`.

- [17/12] | Une parcelle rendue, pas encore vidée, a été donnée à une nouvelle station, que l'effacement détruisait |
  seul l'allocateur de cases consultait les effacements en attente, pas l'autre chemin qui distribue la même place |
  quand un nettoyage différé libère un espace, tout chemin qui peut y poser quelque chose consulte la file, et le
  nettoyage laisse ce qui est vivant.

- [17/12] | Les blocs d'une station effacée réapparaissaient dans la parcelle donnée ensuite (épave sans coffre
  accessible) | le vidage ne voyait que les morceaux chargés ou déjà écrits : un morceau déchargé mais en attente
  d'écriture (serveur occupé) n'est ni l'un ni l'autre | pour savoir si un morceau peut porter des blocs, regarder
  aussi ce que `ChunkMap` tient en attente (`pendingUnloads`) ; un essai de nettoyage attend le déchargement avant de
  nettoyer, et ne relit pas le morceau avant la fin.
- [17/12] | Voile blanc figé 35 s en rembarquant depuis une station ou une épave ; films « ok » et essais verts | le client ne tenait un passage pour arrivé qu'au changement de monde ; départ et arrivée étaient tous deux dans l'espace | le serveur annonce l'arrivée quand le monde ne change pas ; un film « ok » ne prouve rien avant d'avoir regardé les planches de tous ses plans

- [17/12] | Un lot abandonné laissait les registres en mémoire changés (parcelle détruite, véhicule gratuit) alors que
  la javadoc de `StorageBatch` promettait le retour arrière | seul l'univers enregistrait un `onRollback` ; chaque
  registre ajouté ensuite gardait sa copie en mémoire sans rien défaire | tout état gardé en mémoire à côté d'une
  table enregistre son retour arrière, ce qui est hors du lot (fichiers, monde) attend `afterCommit`, et chaque registre
  a son essai « lot abandonné ».
- [17/12] | La parcelle vidée gardait ses entités | en 1.20.1 elles sont lues après leur morceau, par un autre fil :
  `getEntities` au tick du chargement n'en voit aucune | pour agir sur les entités d'un morceau qu'on vient de charger,
  le tenir par un ticket et attendre `ServerLevel.areEntitiesLoaded`.
- [17/12] | Protections contournées par un distributeur, du sable qui tombe, une explosion sur les entités, et un
  confinement qui défaisait les téléportations du moteur | la liste des chemins qui changent une région ou déplacent un
  joueur n'était pas passée en entier | à la liste des zones protégées ajouter distributeur, dropper, bloc tombant et
  entités des explosions ; tout déplacement fait par le moteur oublie la région quittée.
- [17/12] | Un commit du cœur, essais tous verts, ne compilait pas : une classe publique (`Transaction`) appelait une
  classe interne (`Names`) | `:space-core:test` ne passe pas `compilePublicCore`, qui compile les paquets publics seuls |
  un changement du cœur se vérifie par `build` avant le commit, pas par ses seuls essais.

- [17/12] | Verrou de lancement resté posé, jeu d'essai coupé en route | le lanceur était suivi d'un
  `Select-Object -First N` : PowerShell arrête tout le pipeline à la N-ième ligne, lanceur compris | écrire la sortie du
  lanceur dans un fichier, puis le filtrer.
- [17/12] | Un joueur ne pouvait pas descendre d'un engin d'essai (« aucune place libre ») | le monde des GameTests a du
  relief : l'engin posé à la hauteur de la structure, loin d'elle, était dans la roche | un essai qui travaille hors de
  sa structure construit son sol, en hauteur.

- [17/12] | Équipage de créatures vidé à chaque déchargement, engin déclaré détruit puis effacé par la réparation,
  passager aux commandes | une descente, un corps introuvable et un « premier siège libre » pris pour ce qu'ils
  semblaient dire ; les essais ne passaient que par le chemin droit | avec un moteur tiers, chaque signal
  (descente, disparition, apparition) s'essaie aussi au déchargement d'un chunk, au changement de monde et au
  redémarrage ; ne rien déclarer détruit ni retirer sans un signal explicite : « introuvable » est un état à part,
  réversible.
- [17/12] | Des essais en jeu tombaient « pour le bon motif » sans rien prouver : leur definition d'engin n'était jamais
  enregistrée | le nom du message `InterModComms` d'AxionEngine tapé à la main (`register` au lieu de
  `register_content`) : un message inconnu est ignoré sans un mot | les noms d'un moteur tiers se prennent à ses
  constantes (`AxionContent.MOD_ID`, `AxionContent.REGISTER`) ; devant un essai rouge, lire le message avant de le
  compter comme preuve.
- [18/12] | Des essais de vol en jeu tombaient par intermittence, à des endroits différents d'un passage à l'autre | le
  serveur d'essais enchaîne les ticks sans pause : les chunks demandés arrivent des dizaines de ticks plus tard, et un
  engin dans un chunk qui ne tourne pas est figé | un essai attend une condition (`thenWaitUntil`), jamais un nombre de
  ticks, dès qu'un chunk peut devoir se charger ; son message d'échec dit la vitesse, l'échelle et si le chunk tourne.

- [18/12] | Un réglage changé par un essai puis remis restait à la valeur d'essai : joinDistance à 1501 refusait la zone de
  vol pour tous les essais suivants, recenterRadius revenait à sa valeur d'avant | Forge écrit chaque `set` dans le
  fichier de réglages, puis relit le fichier quand il change : la relecture d'une écriture intermédiaire écrase la
  valeur posée depuis dans le même tick | un essai ne pose pas un réglage par `set` : il passe par `Settings.hold` et
  `Settings.release` (`space-mod/src/gametest`), qui reposent la valeur voulue à chaque tick, et tout essai qui dépend
  d'un réglage commence par `Settings.reset()`.
- [18/12] | Un décollage mettait cent ticks à être vu au lieu de dix | la surveillance du sol tourne tous les dix ticks et
  comptait ses appels comme des ticks | un délai réglé en ticks se compte avec `getTickCount()`, pas avec le nombre
  de passages d'une boucle qui ne tourne pas à chaque tick.

- [18/12] | Un monde fermé (dimension déchargée par un mod, arrêt du serveur) laissait au véhicule un corps mort : AxionEngine
  ne retire pas ses entités à la fermeture, donc « corps valide » (ni retiré ni invalide) restait vrai | « sorti du monde »
  pris pour « entité retirée » ; le signal `removed(UNLOADED)` arrivait mais `gone` l'ignorait tant que l'entité n'était pas
  retirée | un signal de sortie d'un moteur tiers se juge par l'entité qui sort (`holds`), pas par l'état de retrait de
  l'entité ; l'essai du signal part d'un événement réel (`LevelEvent.Unload`), tombé avant la correction.

- [18/12] | Relecture lot 2 tâches 6 et 7 : un passage échoué laissait le voile blanc (35 s) et défaisait les attaches ;
  un corps de mod qui ne sait pas changer de monde éjectait l'équipage à chaque tentative ; après un arrêt brutal la
  flotte et le monde disaient deux choses | on faisait les effets (attaches défaites, sièges quittés, voile) puis on
  demandait si l'engin pouvait partir ; la note de passage s'effaçait dès l'écriture de la flotte alors que les chunks ne
  sont écrits qu'à la sauvegarde suivante | **sonder avant d'agir** : toute capacité d'un tiers (`canChangeWorld`) se
  demande avant le premier effet de bord, et un échec en cours de route rend tout ce qui a été pris (voile levé par
  ABORT, attaches refaites) ; une note qui sert à réparer un arrêt brutal reste jusqu'à ce que **les deux** mondes
  soient sauvegardés (`LevelEvent.Save`) et garde l'état de départ ; en cas de doublon on fige (`hold`), on ne supprime jamais.
- [18/12] | `onlyMembersBuildAndNeverOnTheDock` tombait par moments : « built in someone else's cell » | l'essai
  supposait que la parcelle voisine (`dock + 4096, 0, 10`) était fermée ; un événement spatial (épave, astéroïde) y pose
  un site où miner est permis | un essai ne suppose jamais vide ou fermé un lieu que le monde peuple tout seul : il crée
  lui-même l'autre parcelle (deux stations) ou balaie les cellules et exclut celles qui ont une région.
- [18/12] | `liquidsDoNotFlowIntoARegion` tombait par moments : « the water did not flow at all » | l'essai attendait un
  nombre de ticks fixe ; les ticks de fluide ne tournent que dans des chunks qui tournent, et le serveur d'essais en
  charge les siens des dizaines de ticks après (même cause que la leçon des essais de vol) | attendre que les chunks
  tournent (`isPositionEntityTicking`) et que le flux **soit observé** avant de juger qu'il ne passe pas la frontière.
- [18/12] | Écriture de l'état de vol de la flotte espacée de 5 ticks (`flight.writeTicks`) pour gagner du coût : treize
  essais de vol sont tombés | tout ce qui lit l'état de la flotte (reprise après redémarrage, passages, suivi des
  corps) suppose l'état du tick ; le gain mesuré (0,44 ms au lieu de 0,56 à 0,63 ms pour dix engins) ne valait pas
  une flotte en retard | ne pas espacer une écriture lue par d'autres sans avoir listé ses lecteurs ; le réglage a
  été retiré. Le coût de vol s'est réduit autrement (cache de `refresh`, zones par balayage).
- [18/12] | Un délai de reprise de passage ne s'écoulait pas : `ticks++` dans une boucle qui tourne tous les dix ticks |
  même cause que `takeoffTicks` | les délais se comptent avec `server.getTickCount()`.
- [18/12] | `twoVesselsPassAtOnce` tombait de temps en temps (« copies: 0 and 1 »), pris pour un possible doublon d'engin | `copies()`
  compte les entités que le monde montre (`getAllEntities`) : un engin arrivé dans un chunk dont les entités ne sont pas encore
  chargées (ou posé sur un bord de chunk : les cases de la zone sont à x = 0 et 16 384, une dérive de 4·10⁻¹⁰ le met dans le chunk
  voisin) n'est dans aucun monde pour quelques ticks, puis revient ; le serveur d'essais enchaîne les ticks sans pause, donc
  « vingt ticks plus tard » n'est qu'une fraction de seconde, et le premier essai d'un serveur froid est celui qui tombe | « zéro
  engin » se lit « pas encore montré », jamais « perdu » ni « doublé » : un décompte attend que l'engin se montre
  (`Trip.oneCopy`) et vérifie à part qu'il n'y en a jamais eu deux (`Trip.mostCopies` relevé à chaque comptage, `neverTwo`) ;
  pour rejouer un essai instable, `-Ptests=Classe.méthode -Prepeat=N` (essais de `space-mod`, voir `TestFilter`) : un lancement
  de 80 s joue l'essai N fois, et c'est le premier de chaque lancement qui tombe, pas les suivants.
- [18/12] | Cinq essais écrits après leur correction n'avaient jamais été vus tomber ; l'un (`twinCraftsAreFrozenNeverRemoved`) restait
  vert si l'on ne faisait plus rien du jumeau, et le refus immédiat d'un trajet par `passTo` n'avait aucun essai | un essai de
  « jamais retiré » ne dit pas « immobilisé » | pour chaque correction, défaire seulement elle, voir l'essai tomber, la rétablir ;
  asserter l'effet voulu (`freezeCauses` contient `eriniumspace:duplicate`), pas l'absence du pire.
- [18/12] | Les premiers essais d'un serveur d'essais froid tombaient de temps en temps sur « chunk not loaded yet » (vu aussi une fois
  sur `enteringArrivesAtTheEntryHeight`), malgré des attentes par condition | `thenWaitUntil` compte en ticks, et le serveur d'essais
  enchaîne ses ticks sans pause alors que charger un chunk prend du temps réel (8,6 s mesurées pour le premier chunk d'un
  lancement à froid, 1,5 s ensuite, bien plus quand la machine est chargée) : quelques centaines de ticks peuvent ne durer qu'une
  seconde | une attente de chunks se compte en temps réel : `Chunks.Await.until` fait durer chaque tick d'attente qui échoue au
  moins 50 ms, passées à faire avancer le chargement (`ServerChunkCache.pollTask`), et dit dans son message le temps et les ticks
  écoulés ; l'essai `ChunkWaitGameTests` demande ses chunks après 1,5 s réelles et tombait trois fois sur trois avec l'attente en
  ticks. Une attente qui doit durer se mesure sur l'horloge, pas sur le compteur de ticks.
- [18/12] | Les essais d'amarrage tombaient tantôt sur « told of [] », tantôt sur « a reload was told as a break », sans cause dans le moteur | Les essais d'un même lot tournent en parallèle sur un seul bus d'événements : l'écouteur de l'un entendait les événements des autres (et un écouteur qui annule en aurait empêché d'autres) | Dans un essai, chaque écouteur de bus filtre sur les véhicules de l'essai (`DockingGameTests.own`) ; jamais d'écouteur global qui annule
- [18/12] | `-Prepeat=3` faisait tomber « still loaded » sur un essai qui tient sa parcelle | Les copies d'un essai tournent ensemble sur la même parcelle (mêmes coordonnées de `Site`) : l'une la force pendant que l'autre la décharge | `-Prepeat` pour les essais sans parcelle propre seulement ; pour les autres, des lancements l'un après l'autre (`cold.ps1`)
- [18/12] | « Rétabli » n'était jamais dit après un rechargement | L'état retenu (`known`) n'était vidé que par une relecture périodique : le corps pouvait être lâché puis revenir entre deux relectures | Un état qui dépend d'une disparition se vide sur le signal de la disparition (`gone`), la relecture n'est qu'un filet

- [23/12] | Le skiff d'exemple, mis en route sur un serveur d'essais chargé, resta cloué au sol : « contrôleur … désactivé pour la session : 20 faute(s) consécutives, appel de 62,7 µs, au-delà du budget de 50,0 µs » (E-1011) | AxionEngine juge un appel de contrôleur au temps mural (`vehicle.controller_budget_ns`, 50 µs) et coupe pour la session celui qui le dépasse vingt fois de suite ; à froid ou sur une machine occupée, un contrôleur sain le dépasse | les essais d'un mod qui livre un contrôleur lèvent ce budget (`-Daxion.vehicle.controller_budget_ns=50000000`, comme les siens, `space-example/build.gradle`) ; la coupure par le coût se prouve sur une horloge donnée, pas au temps mural d'un essai.
- [23/12] | Le skiff recevait le couple de tangage maximal (1 008 N·m dans les traces) et ne bougeait pas : `v` et l'orientation restaient à 1e-5 | cabré depuis le sol, sa queue s'enfonce : le poids (160 × 9,81 × ~1,5 m ≈ 2 350 N·m) vaut plus que le couple de l'assistance | un engin qui doit décoller ne compte pas sur un couple seul : porter son poids dès que le pilote demande poussée ou tangage (`SkiffFlight`) ; et lire d'abord ce que le contrôleur écrit (une trace de `control`) avant de soupçonner la physique d'AxionEngine.
- [23/12] | Poursuite de la Lune manquée : le skiff s'en approchait de 93 à 47 km puis s'en éloignait, vitesse tenue | la direction visait la position future de la cible, alors que la vitesse relative se mesurait par rapport à la cible telle qu'elle est maintenant : deux repères mêlés | dans le repère de la cible, elle est immobile : on vise sa position d'aujourd'hui et on ferme à une vitesse relative donnée ; pas d'avance à viser. Un essai de longue durée écrit son rapport (distance, vitesse) dans le journal toutes les 400 ticks, sans quoi un délai dépassé ne dit rien.
- [23/12] | Le carburant lu sur le corps remontait de lui-même en plein vol (18,3 puis 19,8 puis 19,2 puis 20,0…) | non élucidé : les remontées coïncident à peu près avec les recentrages de cellule, mais le pont ne remet aucune énergie ; AxionEngine ou le pont restitue peut-être un état plus ancien | un essai d'énergie sur un long trajet juge le niveau le plus bas lu (`Trip.lowest`), pas le niveau du moment ; à élucider avant de promettre qu'une réserve décroît.

- [24/12] | Un essai « le service relit un corps qui lève » ne voyait jamais la lecture, et `vessels.linkWatchTicks = 10` donnait une lecture tous les 100 ticks (événements `Restored` à 91, 191, 291… ticks) | `watchLinks` comptait ses *appels* : `tickBodies` n'est appelé que tous les 10 ticks du serveur, le réglage « en ticks » était multiplié par dix | un réglage dit en ticks se compare au compteur de ticks du serveur (`getTickCount`), pas à un compteur d'appels d'une boucle dont on ne connaît pas la cadence ; l'essai qui attend l'effet d'un réglage mesure le délai
- [24/12] | Un écouteur d'événement du service qui défait un amarrage (`undock` dans `Restored`) faisait lever une `ConcurrentModificationException` hors de `ModCalls.tell` et coupait la relecture des autres corps | `watchLinks` rangeait dans `known` la carte même qu'il parcourait ; `unlinked`/`forgetLink` la modifiaient | ce qu'on parcourt en appelant du code de mod n'est jamais la structure que ce code peut modifier par une autre porte : parcourir une copie, retenir une autre
- [24/12] | Un essai de fuite d'état (`actor`) passait pour le cas simple et ne couvrait pas l'autre sens | le joueur du clic restait retenu pour tout le tick, même pour l'attache d'un autre engin et d'un autre mod | un état « prêté pour un geste » porte ce qui l'identifie (ici l'engin cliqué) et se rend à la fin du geste (`interacted`), pas à la fin du tick
- [24/12] | Un essai qui « devrait rester vert » est resté vert sans rien prouver (lecture du corps qui lève : 0 lecture comptée) | le comportement testé n'avait jamais lieu (cadence réelle de 100 ticks) | un essai d'absence (« rien n'est dit ») compte aussi que ce qui devait le provoquer a eu lieu (`failedReads > 0`), sinon il passe à vide

- [24/12] | Un transformateur d'accès (`META-INF/accesstransformer.cfg`) restait sans effet : la compilation disait « has private access » comme sans fichier, et un lancement de file y est passé | ForgeGradle 6 ne trouve pas le fichier tout seul, il faut `minecraft { accessTransformer = file('src/main/resources/META-INF/accesstransformer.cfg') }` (le plan le supposait automatique) | après avoir écrit un transformateur d'accès, vérifier qu'il prend (compiler un accès seul) avant de lancer des essais qui en dépendent ; `build.gradle` le déclare.
- [24/12] | La sonde de graine, écrite sur le stem de `cinder`, ne pouvait pas démontrer grand-chose : dix-huit colonnes sur deux chunks y ont toutes la même hauteur (65) pour la graine du monde | le relief de cinder a très peu de bruit (amplitude 0,4, échelle 1,5) ; je n'ai pas essayé d'autres graines sur lui, donc je ne sais pas si cette empreinte aurait varié | un essai qui dit « ceci dépend de X » commence par une empreinte qui a de quoi varier (ici un stem `seed_probe` à fort relief et l'empreinte des 512 hauteurs en plus de neuf colonnes) ; sinon le vert ne prouve rien.
- [24/12] | `ForgeChunkManager`: le validateur de billets et la remise en place des billets d'un monde créé en jeu n'ont jamais lieu | `reinstatePersistentChunks` et le validateur ne sont appelés que par `MinecraftServer.prepareLevels`, au démarrage ; un monde créé ou rouvert ensuite garde ses billets écrits sans les relire | tout code qui crée ou rouvre un monde appelle lui-même `ForgeChunkManager.reinstatePersistentChunks(level, level.getDataStorage().get(ForcedChunksSavedData::load, "chunks"))` ; la sonde `probeForgeChunkManager` le prouve (validateur non appelé tout seul, appelé une fois après l'appel explicite).
- [24/12] | `DerivedLevelData` ne retient rien (lu au bytecode, pas rejoué seul) : `setDayTime`, `setRaining`, `setSpawn`… sont vides, ses lecteurs rendent ceux de l'Overworld | un monde créé avec des données dérivées ne garderait ni jour ni pluie réglés ; les sondes de jour et de météo passent avec une sous-classe qui garde son état | toute donnée de monde qui doit avoir son jour ou sa météo est une sous-classe qui garde son état (`EngineLevelData`, tâche 3 ; `Worlds.Data` pour les sondes).
- [24/12] | Un monde fermé où un engin AxionEngine a volé reste en mémoire (20 s de ramasse-miettes n'y changent rien) | `AssemblyRuntime.ledger.bodies` d'AxionEngine garde l'`AxionEntity`, qui garde son `ServerLevel` (chemin relevé par `Retention`) ; un monde sans engin est ramassé en 0,3 s | ne jamais supposer qu'une fermeture libère la mémoire : la sonde `WeakReference` + `Retention.describe` le mesure, et dit ce qui retient ; demande D8 à AxionEngine.
- [24/12] | Un essai JUnit `assertEquals(long attendu, long trouvé, long tolérance)` appelait en réalité la surcharge `(float, float, float)` et aurait comparé des tick à la précision d'un flottant | Java choisit le `assertEquals` à trois arguments flottants avant de voir trois `long` pour un `delta` : les `long` s'élargissent en `float` sans erreur | une tolérance sur des entiers de grande taille s'écrit `assertTrue(Math.abs(a - b) <= tolérance, message)`.
- [24/12] | Lancer un build du mini PC par `Start-Process -ArgumentList @(tableau)` coupait la commande à son premier espace : seul `.\gradlew.bat` arrivait au lanceur | `-ArgumentList` d'un tableau ne protège pas les espaces des éléments, la valeur de `-Commande` devient plusieurs arguments | passer une seule chaîne `-ArgumentList '... -Commande \"...\"'` (ou appeler le lanceur directement) ; une file de plusieurs heures rend l'erreur chère, vérifier la ligne « Verrou pris » du journal avant d'attendre.
- [24/12] | `build` a échoué à la fin d'un lancement de plusieurs essais sur `:space-api:javadoc` (« no @param for key », `-Werror`), après le vert des essais | le constructeur compact d'un `record` public de l'API veut une javadoc avec un `@param` par composant ; la compilation des essais ne lance pas `javadoc` | tout type public ajouté à `space-api` se vérifie par `:space-api:javadoc` (ou `build`) avant de mettre une passe longue en file, sur le modèle de `TravelReply`.
- [24/12] | Un lanceur appelé par un script d'enveloppe (`lancer.ps1`) a été refusé la seconde fois par le crochet « Minecraft ne se lance que par le lanceur à verrou » alors qu'il avait passé la première | le crochet lit le texte de la commande et ne reconnaît que `lancer-minecraft.ps1` | écrire la boucle de reprise (code 75) dans la commande même, avec `lancer-minecraft.ps1` en toutes lettres, lancée en arrière-plan ; ne pas contourner le blocage.
- [24/12] | Un essai de région (`freedCellsLoseTheirEntitiesToo`) est tombé dans une passe `-PaxionOff` faite pendant que la machine « ne suivait plus » (271 ticks de retard), et est repassé dix fois de suite seul | les essais qui attendent le déchargement de chunks sont sensibles à la charge du PC partagé | un échec hors périmètre se rejoue seul (`-Ptests=Classe.méthode -Prepeat=10`) avant d'être imputé au lot, et la passe entière se refait ensuite.

- [24/12] | Le premier lancement « rouge » de `DimensionGameTests` (coquille qui échoue) a arrêté tout le serveur d'essai (« Exception in server tick loop », 0 essai rendu) au lieu de faire échouer 22 essais | une exception qui n'est pas une `GameTestAssertException` levée dans un `thenExecute` (ici `CompletableFuture.join()` d'une demande échouée, ou un `orElseThrow()`) remonte jusqu'à la boucle du serveur ; `GameTestSequence` ne rattrape que les assertions | tout pas d'essai qui lit un futur ou un `Optional` passe par une aide qui rend l'échec en `GameTestAssertException` (`guard` autour de chaque `thenExecute`/`thenWaitUntil`, `get(future)`, `need(optional)`) ; le rouge doit s'obtenir avec des échecs d'essais, pas un plantage.
- [24/12] | `unloadRefusedWithAPlayerInside` comptait les écouteurs de la bordure de l'Overworld (10 avant, 20 avec le monde, 11 après) et tombait | les essais d'un même lot tournent en parallèle : d'autres essais du lot créaient et fermaient leurs mondes pendant le comptage | un essai qui compte une ressource partagée (écouteurs, mondes chargés, tas) a son lot à lui (`batch = "dimBorder"`), comme ceux qui changent un réglage.
- [24/12] | Un message d'assertion construit en ligne (`check(h, ok, "…" + failure(h, future))`) levait « did not fail » quand tout allait bien | l'argument est évalué avant l'appel, même quand la condition est vraie | un message qui lit quelque chose de coûteux ou de fragile se construit seulement si la condition échoue (ternaire ou `if`), sinon l'aide d'essai fait échouer l'essai à tort.
- [24/12] | La première mesure de mémoire par monde (quatre mondes, tas avant/après `gc`) donnait −7,3 Mio par monde | le bruit du ramasse-miettes (quelques dizaines de Mio) dépasse ce que quatre mondes vides retiennent | une valeur de mémoire se prend sur assez d'objets pour dépasser le bruit (douze mondes), se redit comme « une mesure, pas une limite », et se complète par le tas une fois les objets retirés.
- [25/12] | Un essai qui attendait qu'une parcelle rendue soit vidée pour décharger son monde a échoué deux fois dans une passe `-PaxionOff` (« still being emptied, 2999 refusals ») après avoir passé seul et avec AxionEngine | le balayage ne vide qu'une parcelle à la fois, 2 morceaux par tic, et celles que d'autres essais ont rendues passent devant (diagnostic : `RegionServiceImpl.erasureReport()` montrait une parcelle d'un autre essai à « morceau 844, 32 attendus ») | un essai ne doit pas attendre le vidage d'une file partagée : il juge le refus et le monde ouvert, et ne redemande qu'un nombre borné de fois
- [25/12] | Un motif `-Ptests=^(?!…)` passé par le lanceur a perdu son `^` (cmd.exe le mange) : le filtre « tout sauf » a rejoué les 216 essais au lieu d'en exclure | `^` est le caractère d'échappement de cmd.exe | pour exclure des essais par motif, ne pas commencer par `^` (utiliser `\A`) ; et lire la ligne `filter '…': N test(s)` pour vérifier le nombre avant de conclure
- [25/12] | `freedCellsLoseTheirEntitiesToo` (`RegionGameTests`) tombait dans la plupart des passes `-PaxionOff` complètes (« the entity of the freed parcel survived »), passait seul et avec AxionEngine ; d'abord attribué à la charge, puis à « la cadence du balayage » | **vrai défaut de production dans `RegionServiceImpl.exists`/`held`** : `held` lisait `ChunkHolder.getChunkToSave().getNow(null)`, qui vaut `null` pendant une dizaine de tics quand un voisin fait remonter un morceau qui allait être déchargé (Minecraft rechaîne alors sa sauvegarde ; 15 à 28 tics mesurés), alors que le morceau, ses blocs et ses entités sont en mémoire, pas encore écrits (`getLastAvailable()` rend bien le `LevelChunk`). Le balayage de la parcelle rendue (dont les propres billets `ERASING` font remonter les voisins) jugeait alors « ce morceau n'existe pas », ne le chargeait jamais, et ses entités (stockées à part) survivaient. Mesuré : traces par tic du porteur (niveau 46 → 36/34, `saveDone false`, `last LevelChunk/full`, écriture seulement ~35 tics après) ; avec AxionEngine actif l'essai passe parce que son morceau est déjà sur le disque (`unsaved false` au chargement : un essai plus ancien de la passe l'a écrit), sans lui le morceau est neuf, non écrit, et la fenêtre l'attrape | pour savoir ce qu'un porteur de morceaux tient, lire `getLastAvailable()` (état des futurs de génération), jamais `getChunkToSave().getNow(null)` : un futur non terminé se lit `null` comme « rien » ; un essai d'un état transitoire attend cet état (échoue s'il n'y entre jamais) et vérifie **chaque** tic de la fenêtre, pas le premier (`aChunkBroughtBackByItsNeighbourIsStillSeenByTheErasure`, rouge 2 copies sur 3 avant, vert 3/3 après) ; un essai qui passe « avec » et échoue « sans » une autre partie du programme (ici AxionEngine) dépend de ce que cette partie a laissé dans le monde : lire l'état de départ (`unsaved`, présence sur le disque) avant de soupçonner la charge
- [25/12] | Le pin d'AxionEngine (`20261218.051325`, puis `20261225.085029`) a disparu du dépôt Maven en quelques heures (constaté par la coordination le 25/12 ; chez nous, seul le cache Gradle du mini PC gardait encore les jars) | le dépôt `maven.eriniumlab.com/snapshots` ne garde que la dernière copie de chaque instantané ; l'horodatage fixe un pin qui n'existe plus à la publication suivante | à chaque changement de pin : lire les horodatages dans les deux `maven-metadata.xml` (`snapshotVersions`), vérifier le téléchargement avec `build listTemporary --refresh-dependencies` (ou sur une machine sans cache), et garder en commentaire de `gradle.properties` le pin précédent avec sa date. Retour arrière possible tant que les jars sont dans `~/.gradle/caches/modules-2/files-2.1/dev.axion/` du mini PC : les copier dans un dépôt Maven de fichiers (`dev/axion/<artefact>/1.0.0-SNAPSHOT/<artefact>-<horodatage>.{jar,pom}`) et lancer `gradlew -I init.gradle` avec un `allprojects { repositories { maven { url = uri('file:///…') } } }` (sans `--offline`, qui ne résout pas les instantanés horodatés du cache)
- [25/12] | Une entité (`ArmorStand`) posée sur un engin qu'on téléporte (`moveTo`, `reset = true`) et qui retombe n'était plus dans `Assembly.carried()` : `climbingOutArrivesFlyingWithTheSameCrewAndState` (« the one standing on it was left: null ») passait au 18/12 et tombait aux instantanés du 25/12, seul et sans charge | le portage d'AxionEngine ne garde plus l'entité (elle oscille puis est lâchée en 19 ticks ; 4 ticks quand l'engin monte à 30 m/s) : mesuré en A/B avec les mêmes traces sur les deux jars, `carried=1` à chaque tick au 18/12 ; cause exacte côté moteur non trouvée (relu : `ServerCarry`, `CarrySupports`, `AssemblyCollision`, `releaseCarried` à chaque téléportation) | pour dater une régression d'un moteur : rejouer le même essai, avec les mêmes traces, sur l'ancien jar gardé en cache plutôt que d'en lire le code ; ne pas supposer qu'une vitesse imposée juste après `Assembly.teleport(reset = true)` est prise (le moteur envoie les vitesses avant les déplacements : elle est remise à zéro, l'engin tombe) ; la demande est D9 de `docs/BESOINS-AXIONENGINE.md`
- [25/12] | Un essai qui rouvre un monde créé en jeu n'a jamais vu ses chunks revenir (« chunk not loaded yet after 129541 ms ») | `ServerLevel.setChunkForced(x, z, true)` ne fait rien et ne pose aucun billet quand le chunk est déjà dans la liste enregistrée des chunks forcés, ce qui est le cas d'un monde rouvert | rouvrir un monde dans un essai : `setChunkForced(…, false)` puis `true` (la production le fait par `reinstatePersistentChunks`, `server/Worlds.java`)
- [25/12] | Tâche 5 : l'essai « un chunk tenu sans `ticking` ne tourne pas » a échoué, puis « les chunks relâchés sont encore chargés » | `ticking=false` d'un billet `ForgeChunkManager` ne retire pas les machines : le billet reste au niveau d'un chunk forcé, `isPositionEntityTicking` est vrai (mesuré), seuls les ticks de chunk complets (aléatoires, apparitions) dépendent de `ticking` ; et ce niveau garde aussi chargés les chunks voisins (deux anneaux) | ne pas documenter `ticking=false` comme « chargé seulement, rien ne tourne » ; dans un essai de relâche, espacer les chunks tenus d'au moins sept chunks ; mesurer avant d'écrire la phrase de la documentation
- [25/12] | Tâche 5 : le validateur de billets de Forge est appelé à l'ouverture du monde, avant que `SpaceServer` n'existe | `reinstatePersistentChunks` tourne avant `ServerStartedEvent` ; un validateur qui juge contre le registre du service ne peut pas s'appuyer sur lui | lire ce qu'il faut à `ServerAboutToStartEvent` (registre en avance), ne rien retirer si ce registre n'est pas lisible, effacer à l'arrêt ; un essai qui remplace le callback de Forge doit le rétablir (`SpaceServer.registerChunkValidation`)
- [25/12] | Tâche 5 : `ForgeChunkManager.forceChunk` charge le chunk de façon synchrone et rend `false` (sans rien faire) quand le billet existe déjà ou n'existe pas | poser 1 000 billets d'un coup bloque le serveur ; `TicketOwner` n'est pas constructible, donc pas d'énumération des billets d'un propriétaire | poser par petits lots par tick (`chunks.laidPerTick`), retirer en parcourant le rectangle de la prise
- [25/12] | Tâche 6 : `@Inject(method = "ejectItems")` sur `HopperBlockEntity` refusé à la compilation (« Unable to locate obfuscation mapping for @Inject target ejectItems »), alors que `output.tsrg` contient bien `ejectItems` | Forge a re-signé la méthode (dernier paramètre `HopperBlockEntity` au lieu de `Container`) : la table de remappage est indexée par le descripteur de Minecraft, qui ne correspond plus à la classe patchée | avant un mixin sur une méthode privée, comparer le descripteur du jar `forge-…_mapped_official` (`javap -p`) à celui de `space-mod/build/createMcpToSrg/output.tsrg` ; s'ils diffèrent, viser le nom Searge et l'officiel avec `remap = false` (`method = {"m_155562_", "ejectItems"}`) et laisser `require = 0` + `SpaceMixinPlugin.missing` dire si l'injection n'a pas pris
- [25/12] | Tâche 6 : première observation de rétention d'un monde fermé (« encore joignable après 3 s », chemin par `server.worldArray`) sans valeur | la boucle `System.gc()` + `spend` tournait d'un seul tenant sur le fil du serveur : aucun tick, donc le tableau des mondes du serveur n'était pas rafraîchi ; l'essai témoin (sans faux joueur) met lui-même 0,3 à 3,5 s à partir | attendre par `thenWaitUntil` (des ticks passent) et pour une durée au moins égale à celle de l'essai témoin ; ne jamais conclure d'une attente qui bloque les ticks
- [25/12] | Tâche 6 : un essai dont une étape lève avant d'avoir posé les données des étapes suivantes (`leak[0]` nul) finissait par un `NullPointerException` qui masquait le vrai échec | les étapes d'une séquence GameTest continuent après une exception levée plus tôt, et le dernier message gagne | dans une séquence, noter l'échec (`problem[0]`), faire le nettoyage, et ne lever qu'à la dernière étape
