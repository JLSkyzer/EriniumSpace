# Choix à valider : moteur et API

Les choix faits sans toi sur le **moteur et son API**, et que tu peux vouloir changer. Le mod d'exemple n'y figure pas :
il ne sert qu'à vérifier que le moteur fonctionne. Pour changer un choix, dis simplement « change le 1 ».

## En attente

| # | Choix fait | Autre possibilité |
|---|---|---|
| 1 | Un mod peut choisir, vaisseau par vaisseau, avec quelle force l'astre proche l'attire (rien du tout : il reste en l'air). Cela se fait par le code du mod, pas par une commande, et ne change pas le poids des joueurs | ajouter aussi une commande pour les opérateurs |
| 2 | Dans l'espace, l'air d'une planète freine les vaisseaux sans rien avoir à activer ; un réglage du serveur le coupe | frein éteint au départ, à activer par le serveur |
| 3 | Un mod peut rendre ce frein plus fort ou plus faible vaisseau par vaisseau (coque lisse, parachute), par le code seulement | ajouter aussi une commande pour les opérateurs |
| 4 | La règle d'un mod change le frein, pas la portance des ailes | qu'elle change les deux ensemble |
| 5 | Quand on donne une horloge ou une météo à l'Overworld, les mondes qui n'en ont pas à eux la suivent aussi | leur laisser l'heure du jeu, comme avant |
| 6 | Une surface posée sur l'Overworld qui écrit son jour ou sa météo dans un data pack les applique maintenant (avant : refusé, avec un avertissement) | continuer à refuser, et n'accepter que la demande par le code ou la commande |
| 7 | Un opérateur peut toujours envoyer un véhicule où il veut : les règles d'un mod ne lui sont pas demandées | laisser un mod refuser aussi un opérateur |
| 8 | Un engin venu du vol descend sur la surface que l'astre nomme, sinon « main », sinon la première qui existe | choisir autrement la surface quand l'astre ne dit rien |
| 9 | Ce qu'un mod change en cours de partie aux zones de vol et aux espaces à parcelles n'est pas sauvegardé : il le redit à chaque démarrage | le moteur le sauvegarde avec le monde |
| 10 | Un mod qui range lui-même les vaisseaux d'une zone de vol n'est plus tenu aux règles de distance du moteur (seules les places impossibles sont ignorées) | garder les mêmes vérifications pour lui aussi |
| 11 | Un corps d'engin qui ne dure pas n'emmène son équipage en trajet que si le mod le demande ; sinon il est retiré au départ, comme avant | l'emmener pour tout le monde |
| 12 | Quand plusieurs mods proposent un corps pour le même véhicule, le rang le plus haut gagne ; à rang égal les mods passent avant le moteur (AxionEngine, rang 0) | laisser le moteur passer d'abord à rang égal |
| 13 | Plusieurs inventeurs d'étoiles (générateurs) peuvent remplir la même case de la galaxie, chacun avec ses étoiles ; un mod peut même en mettre un en route sans réglage, et on peut l'écarter | un seul à la fois, choisi par le serveur |
| 14 | Ajouter un générateur à une partie (en gardant les anciens) remplit aussi les cases déjà explorées ; en remplacer un par un autre laisse les cases faites telles quelles | ne remplir que les cases jamais explorées |
| 15 | Quand deux zones d'influence d'astres se recouvrent, le rang donné à l'astre passe avant la taille de la zone | la plus petite zone gagne toujours, sauf règle écrite par un mod |
| 16 | Un astre à pesanteur négative repousse vraiment : même les joueurs et objets posés au sol décollent | qu'elle ne pousse que ce qui est déjà en l'air |
| 17 | L'axe penché d'un astre est une information pour les mods (dessin, calculs) : le moteur n'en tire ni jours ni saisons | que le moteur calcule lui-même les saisons avec |
