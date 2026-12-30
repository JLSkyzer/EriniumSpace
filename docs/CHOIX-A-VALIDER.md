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
| 31 | Une météorite traverse joueurs et créatures sans les blesser ; un mod est prévenu et peut l'arrêter, un réglage (coupé) l'arrête d'office sur le premier venu | elle s'arrête d'office |
| 32 | Devant un chunk non chargé, une météorite est perdue comme avant ; le serveur ou le mod peut choisir d'attendre ou de charger | elle charge d'office |
| 33 | Un cratère d'un mod peut passer outre les régions protégées, les blocs incassables et les coffres s'il le demande explicitement | les protections restent infranchissables même pour un mod |
| 34 | La place et les données données au démarrage d'un scénario valent pour toutes ses étapes ; sinon chaque étape prend celles de son type, sauf si elle dit garder celles de la précédente | seule la première étape les reçoit |
| 35 | Un orage solaire ou une loi d'un mod peut dépasser 1 (le rayonnement monte en proportion) | l'activité reste plafonnée à 1 |
| 36 | La pluie et l'orage d'un monde ont la force exacte de sa loi, et les règles de Minecraft s'appliquent (pluie active au-delà de 0,2, foudre au-delà de 0,9) | tout ou rien à partir de 0,5, comme avant |
| 37 | La revérification d'un volume demandée par un mod se fait tout de suite, hors du budget de blocs du tick | elle attend son tour dans le budget |
| 38 | Les opérateurs passent les protections comme avant ; le serveur peut les soumettre aux droits (`permissions.operator_bypass`), et un type de région ou de véhicule aussi | les opérateurs soumis aux droits d'office |
| 39 | Un type de région peut refuser tout dégât à une entité vivante, `/kill` et vide compris s'il le veut ; rien n'est refusé par défaut | le moteur laisse toujours passer `/kill` et le vide |
| 40 | La règle de chevauchement d'un mod tranche avant les deux types ; la première qui répond l'emporte | chaque type garde un veto |
| 41 | Les `setBlock` directs d'un mod ne sont jugés que dans les régions dont le type le demande, et dans les zones en travaux ; coupable par `protection.guardDirectChanges` | jugés dans toutes les régions d'office |
| 42 | Un changement dont on ne sait pas qui l'a fait (paquet réseau mis en file, tâche programmée) est jugé comme un mécanisme venu de dehors : refusé par défaut | laissé passer quand on ne sait pas |
| 43 | Plafonds : la règle d'un mod passe avant le grade Rank, la permission Forge et le réglage ; la première qui répond gagne | la plus basse, ou la plus haute, de toutes |
| 44 | Parcelles : par défaut une région les vide à sa disparition et ne peut pas être redessinée hors d'elles ; chaque type ouvre ce qu'il veut | hors des parcelles permis d'office, ou parcelles laissées pleines d'office |
| 45 | Déplacement : ce que le traitement d'un mod refuse reste à la source | le détruire avec le reste de la source |
| 46 | Voisins mis à jour et chunks chargés seulement si la demande le dit | l'un ou l'autre d'office |
| 47 | Les pistons et les explosions sont surveillés d'office autour des volumes étanches (`environment.volume.watchPistonsAndExplosions`) | revus seulement quand un mod le demande (`recheck`) |
| 48 | Une demande d'un client plus grosse qu'un paquet est reconstituée jusqu'à 1 Mio (`clients.maxRequestBytes`) | aucune limite (un client pourrait saturer la mémoire) |
| 49 | Un mod remplace la déclaration d'un autre en le disant (`replacing`) ; de deux remplacements, le dernier l'emporte | le premier l'emporte, ou démarrage refusé |
| 50 | Le moteur dort tant que rien n'est déclaré, sauf `keepAwake` (mod ou réglage) | toujours éveillé |
| 51 | Les commandes `/space` se masquent une à une ou toutes (`permissions.disabled_commands`) | seulement par les droits |
| 52 | Les messages des commandes sont des clés de traduction, anglais de secours dans le moteur, français dans le mod d'exemple | traductions françaises dans le jar du moteur |
| 53 | Changer la graine d'un monde déjà généré demande de le dire (`setSeed(…, true)`) ; la commande ne le fait pas | la commande le permet avec un mot de plus |
| 54 | La brûlure des météorites se compte sur le travail réel de la traînée : une météorite très rapide et lourde arrive maintenant au sol au lieu de disparaître en un tick | l'ancien calcul, qui brûlait plus que l'énergie disponible |
| 55 | Un véhicule amarré emmène les autres (et ses charges) quand il se pose, vole ou change de monde ; réglable (`vessels.dockedMoveTogether`) et véhicule par véhicule (`VesselTowEvent`) | refuser tant qu'on n'a pas désamarré (avant) |
| 56 | Un type de région peut aussi arrêter ce que Minecraft fait tout seul depuis l'extérieur (arbre qui pousse par-dessus la limite, bulles, neige) : `guardsNaturalChanges`, non par défaut | toujours laisser faire |
| 57 | Les régions gardent aussi cadres, bateaux, wagonnets et objets à terre quand leur type refuse les dégâts (`mayHarm`) | seulement les êtres vivants |
| 58 | Les données d'un coffre ou d'une machine emportées par un plan vont jusqu'à 16 Mio (`structures.maxDataBytes`, réglable sans plafond) au lieu de 1 Mio fixe | 1 Mio comme avant |
| 59 | Un monde créé peut changer de type de dimension en gardant ses blocs (`setStem`) ; un type qui couvre moins de hauteur demande un accord explicite | retirer le monde et le refaire |
| 60 | Une pièce rebouchée retrouve son air aussitôt et sans rien coûter par défaut ; un mod fixe débit, coût ou refus (`environment.laws.refill`) | un débit lent d'office |
| 61 | Un véhicule dans un état d'un mod est traité comme abandonné à un ancrage : le moteur ne l'en sort jamais seul, mais `park`, `release` et les trajets restent permis | tout refuser tant que le mod ne l'a pas libéré |
| 62 | Une section de chunk remplacée par un mod est vue à la fin du tick, auteur « unknown », et les blocs refusés sont remis ; seulement si un type de région surveille les changements des mods | la laisser passer |
| 63 | Avant d'effacer un journal, les chunks changés du monde sont écrits à la fin du tick de la sauvegarde et le disque est attendu | effacer à l'annonce de la sauvegarde, comme avant |
| 64 | Plans de construction et cratères limités par ce qu'un tableau Java contient (environ 2 milliards de places) ; les réglages `structures.maxVolume` et `meteors.maxCraterRadius` (défauts inchangés) restent la vraie borne | un plafond fixe de 2^26 comme avant |
