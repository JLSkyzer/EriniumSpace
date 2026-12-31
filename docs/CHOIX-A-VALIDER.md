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
| 76 | Un astre se heurte et cache toujours comme une boule parfaite | laisser un mod lui donner une autre forme |
| 87 | Ce qu'un mod fait naître en approchant d'un coin d'espace n'est retiré que si le réglage l'autorise (`sectors.reclaimUntouchedHours`, coupé au départ) et que personne n'y a touché | tout retirer après un délai |
| 88 | Quand le moteur demande à un mod de quoi une chose est faite, ou où elle est, ce mod ne peut pas chercher dans l'espace en répondant : il reçoit une erreur claire. Partout ailleurs il le peut, même au milieu d'une recherche | le laisser faire, avec une réponse à laquelle il manquerait peut-être des choses |
| 89 | Dès qu'un mod a rempli un premier secteur dans un monde, la taille des secteurs de ce monde ne bouge plus, même si on change le réglage (`objects.sectorSize`) ; le journal le dit | recouper tout ce qui est déjà rempli : du contenu apparaîtrait deux fois ou manquerait |
