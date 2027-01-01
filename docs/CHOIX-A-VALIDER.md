# Choix à valider : moteur et API

Les choix faits sans toi sur le **moteur et son API**, et que tu peux vouloir changer. Le mod d'exemple n'y figure pas :
il ne sert qu'à vérifier que le moteur fonctionne. Pour changer un choix, dis simplement « change le 65 ».

## En attente

| # | Choix fait | Autre possibilité |
|---|---|---|
| 65 | Pour qu’une orbite ne monte pas à chaque tour, la pesanteur d’un astre est visée un peu en avant de l’engin (`environment.axion.radialLeadTicks`, 11/24 de tick, réglé sur la physique d’AxionEngine par défaut) et recalculée à chaque tick | la viser là où est l’engin, comme avant (`radialLeadTicks = 0`) : environ 80 m de plus à chaque tour à 3 km d’altitude |
| 66 | Le moteur ne corrige pas l’amortissement qu’un fichier d’engin déclare (`physics.linear_damping`) : dans le vide il freine quand même, et un engin fait pour glisser déclare `0` | que le moteur le compense par une force quand AxionEngine lui dira cette valeur |
| 67 | Après un arrêt devant un chunk pas prêt, l'engin tiré vers un astre reçoit la vitesse que l'arrêt lui a prise (avec la pesanteur radiale, sans réglage à part) | ne rien rendre : l'orbite se déforme à chaque arrêt |
| 68 | Un engin en vol que personne ne pilote fait préparer le monde sur sa route : il attend au bord d’un morceau pas prêt et repart avec toute sa vitesse, au lieu de disparaître un instant (`flight.trajectoryLoading`, un mod peut décider engin par engin) | ne pas le faire (`OFF`) : moins de monde chargé, mais l’engin disparaît le temps de l’arrêt et perd un peu de vitesse ; ou le faire aussi pour les engins pilotés (`ALL`) |
| 69 | Un engin qui s’éloigne trop du milieu de sa case y est ramené sans que ça se voie. Le moteur attend maintenant que le monde devant son arrivée soit prêt (5 s au plus), et prépare ce monde un peu plus loin : il ne s’arrête plus net à 1000 et 2000 m/s | le ramener tout de suite : jusqu’à 4,6 s d’arrêt à chaque retour |
| 70 | Un engin qui rentre dans une atmosphère arrive à la hauteur écrite pour l’astre (`entry_y`), même si une montagne la dépasse : il apparaît alors dans la roche. C’est au moddeur d’écrire une hauteur au-dessus du relief | que le moteur relève l’arrivée au-dessus du sol quand il le faut, avec un réglage pour le couper |
| 71 | Pour trouver vite ce qui est proche, le moteur range les choses par ce autour de quoi elles tournent : une lune qui avance n'oblige à rien réécrire. Un mod peut fournir son propre rangement | une grille unique de taille fixe : simple, mais inefficace entre un caillou d'un mètre et une orbite d'un milliard de kilomètres |
| 72 | Sur le disque, un objet reste rangé par son identifiant, pas par son secteur : changer de secteur ne peut donc ni le perdre ni le dédoubler | un fichier par secteur : un fichier par caillou quand l'espace est presque vide |
| 73 | Rien n'entre en collision tant qu'un mod n'a pas dit que cette sorte de chose a une forme et ce qu'elle heurte | tout se heurte par défaut : les mods existants changeraient de comportement |
| 74 | Deux véhicules présents au même endroit d'un monde se heurtent par la physique d'AxionEngine ; tout le reste est jugé par le moteur, jamais les deux à la fois. Un frôlement à moins de 0,5 m/s n'est pas annoncé (réglable) | tout juger nous-mêmes : chaque choc compterait double |
| 75 | Un choc sans règle de mod prévient les mods et ne change rien : les deux choses se traversent | un rebond par défaut, qu'il faudrait désactiver |
| 76 | Un astre se heurte et cache toujours comme une boule parfaite | laisser un mod lui donner une autre forme |
| 77 | Une chose sans masse déclarée ne reçoit pas de rebond calculé ; un astre et une construction comptent comme immobiles | supposer une masse d'après la taille |
| 78 | Aucune chose n'a de points de vie tant qu'un mod n'en déclare pas. À zéro : un véhicule devient une épave, un objet disparaît, une construction reste debout et n'est que signalée | casser les blocs d'une station détruite |
| 87 | Ce qu'un mod fait naître en approchant d'un coin d'espace n'est retiré que si le réglage l'autorise (`sectors.reclaimUntouchedHours`, coupé au départ) et que personne n'y a touché | tout retirer après un délai |
| 88 | Quand le moteur demande à un mod de quoi une chose est faite, ou où elle est, ce mod ne peut pas chercher dans l'espace en répondant : il reçoit une erreur claire. Il ne peut pas non plus changer l'heure de l'univers à ce moment-là. Partout ailleurs il le peut, même au milieu d'une recherche | le laisser faire, avec une réponse à laquelle il manquerait peut-être des choses |
| 89 | Dès qu'un mod a rempli un premier secteur dans un monde, la taille des secteurs de ce monde ne bouge plus, même si on change le réglage (`objects.sectorSize`) ; le journal le dit | recouper tout ce qui est déjà rempli : du contenu apparaîtrait deux fois ou manquerait |
| 90 | Avant de retirer le contenu d'un secteur, le moteur pose une seule question pour tout le secteur ; un mod qui refuse garde tout | demander objet par objet, et n'en retirer qu'une partie |
| 91 | Un véhicule en voyage ne heurte jamais ce d'où il part ni ce où il va ; il heurte tout le reste de sa route, si un mod l'a demandé | qu'il les heurte aussi : chaque arrivée et chaque départ seraient un choc |
| 92 | Quand personne ne peut voir une chose, le moteur ne la regarde qu'une fois par seconde (réglable) : un choc y est dit un peu plus tard, mais avec sa vraie heure, et rien n'est oublié | la regarder à chaque tick, partout |
| 93 | Quand un mod déplace lui-même une chose, le moteur devine d'après sa vitesse si c'est un trajet ou un saut ; le mod peut le dire lui-même | tout déplacement écrit par un mod est un saut |
| 94 | Un fichier de données abîmé est mis de côté et signalé au journal, puis dans `/space check` tant que sa copie `.corrupt-*` n'a pas été retirée | garder l'avertissement jusqu'à ce qu'un administrateur le coche |
| 95 | Un véhicule sans corps dans un monde, ou en voyage, peut être détruit : il devient une épave, son trajet s'arrête là où il est, et un mod peut encore la déplacer | qu'il reste intouchable tant qu'il n'a pas de corps dans un monde |
| 96 | Un coup peut en entraîner d'autres, 64 au plus (`damage.maxChain`, `0` = sans limite) : au-delà ils sont refusés et le journal le dit | aucune limite au départ : deux mods qui se ripostent sans fin arrêteraient le serveur |
| 97 | Une protection qui n'arrête que certaines sortes de dégâts est ignorée par les autres, sauf si on la vise | qu'elle encaisse aussi les autres, à son tour |
| 98 | Une parcelle rendue dont les entités sont illisibles sur le disque est mise de côté et signalée (journal et `/space check`) : elle n'est redonnée à personne tant qu'un administrateur n'a pas réparé le fichier. Les autres parcelles ne sont pas gênées | que le moteur efface lui-même ce qu'il n'arrive pas à lire, puisque la parcelle devait être vidée |
| 99 | Quand un mod change la vitesse de recharge ou le maximum d'une chose abîmée, ce qu'elle avait déjà repris est gardé, et la suite va au nouveau rythme | tout recalculer depuis le dernier coup avec le nouveau rythme |
