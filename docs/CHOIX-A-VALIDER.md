# Choix à valider : moteur et API

Les choix faits sans toi sur le **moteur et son API**, et que tu peux vouloir changer. Le mod d'exemple n'y figure pas :
il ne sert qu'à vérifier que le moteur fonctionne. Pour changer un choix, dis simplement « change le 65 ».

## En attente

| # | Choix fait | Autre possibilité |
|---|---|---|
| 65 | Pour qu’une orbite ne monte pas à chaque tour, la pesanteur d’un astre est visée un peu en avant de l’engin (`environment.axion.radialLeadTicks`, 11/24 de tick, réglé sur la physique d’AxionEngine par défaut) et recalculée à chaque tick | la viser là où est l’engin, comme avant (`radialLeadTicks = 0`) : environ 80 m de plus à chaque tour à 3 km d’altitude |
| 66 | Le moteur ne corrige pas l’amortissement qu’un fichier d’engin déclare (`physics.linear_damping`) : dans le vide il freine quand même, et un engin fait pour glisser déclare `0` | que le moteur le compense par une force quand AxionEngine lui dira cette valeur |
| 67 | Après un arrêt devant un chunk pas prêt, l'engin tiré vers un astre reçoit la vitesse que l'arrêt lui a prise (avec la pesanteur radiale, sans réglage à part) | ne rien rendre : l'orbite se déforme à chaque arrêt |
