# Choix à valider : moteur et API

Les choix faits sans toi sur le **moteur et son API**, et que tu peux vouloir changer. Le mod d'exemple n'y figure pas :
il ne sert qu'à vérifier que le moteur fonctionne. Pour changer un choix, dis simplement « change le 13 ».

## En attente

| # | Choix fait | Autre possibilité |
|---|---|---|
| 13 | Plusieurs inventeurs d'étoiles (générateurs) peuvent remplir la même case de la galaxie, chacun avec ses étoiles ; un mod peut même en mettre un en route sans réglage, et on peut l'écarter | un seul à la fois, choisi par le serveur |
| 14 | Ajouter un générateur à une partie (en gardant les anciens) remplit aussi les cases déjà explorées ; en remplacer un par un autre laisse les cases faites telles quelles | ne remplir que les cases jamais explorées |
| 15 | Quand deux zones d'influence d'astres se recouvrent, le rang donné à l'astre passe avant la taille de la zone | la plus petite zone gagne toujours, sauf règle écrite par un mod |
| 16 | Un astre à pesanteur négative repousse vraiment : même les joueurs et objets posés au sol décollent | qu'elle ne pousse que ce qui est déjà en l'air |
| 17 | L'axe penché d'un astre est une information pour les mods (dessin, calculs) : le moteur n'en tire ni jours ni saisons | que le moteur calcule lui-même les saisons avec |
| 18 | Quand on fait sauter l'heure, les événements de l'espace « sautés » sont rangés comme passés sans rien annoncer ; en revenant en arrière, ceux déjà vécus ne sont pas rejoués | tous les jouer d'un coup, ou les rejouer |
| 19 | Si un data pack change le jour ou la météo d'une planète, le monde suit ; si un opérateur ou un mod avait réglé autre chose, son réglage reste | le data pack l'emporte toujours |
| 20 | La bordure, les règles de jeu et la difficulté par monde se règlent par le code d'un mod, pas encore par une commande | ajouter des commandes pour les opérateurs |
| 21 | Un réglage posé par un mod passe avant le fichier du serveur : l'administrateur ne peut pas le reprendre par ce fichier | le fichier de l'administrateur gagne quand il a été changé |
| 22 | Par monde ou par astre : pesanteur, air, température, radiations, vent, étoiles et météorites ; les limites et les réglages de performance valent pour tout le serveur | tous les réglages par monde |
| 23 | En mode automatique, une planète ou une lune sans environnement déclaré garde la pesanteur normale, même si sa voisine en déclare un ; l'espace entre les astres est concerné dès qu'un astre du système en déclare un | un seul astre déclaré active tous les autres, comme avant |
| 24 | Un mod peut rendre un danger plus fort qu'il n'est (une protection de facteur 5 le multiplie par 5), sans plafond | une protection ne peut que réduire un danger |
| 25 | Un mod qui se donne un quota de météorites ou d'événements ne prend pas sur la limite commune du serveur ; la limite commune des météorites à 0 arrête tout de même tout le monde | le serveur reste le seul maître des quotas |
| 26 | Les créatures autres que les joueurs ne sont exposées aux dangers, ni suivies par les zones, que si un mod ou un data pack les désigne | toutes les créatures sont exposées comme les joueurs |
| 27 | Les bateaux, les wagonnets et les objets de mods gardent la pesanteur de la Terre tant qu'un mod ou un data pack ne les désigne pas | ils pèsent tous comme le lieu le dit, d'office |
| 28 | La pesanteur exacte du lieu pour les engins (régions, zones de vaisseau, altitude) est à activer par le serveur, car le moteur doit la pousser lui-même | activée d'office |
| 29 | Entre zones qui se recouvrent, une priorité réglable passe avant la taille ; à priorité égale (0 par défaut), la plus petite gagne comme avant | la taille seule décide |
| 30 | Une zone de data pack changée en jeu garde sa version changée, même si le data pack change ensuite, jusqu'à ce qu'on la rétablisse | le fichier reprend la main à chaque rechargement |
