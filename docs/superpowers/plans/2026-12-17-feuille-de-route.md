# Erinium Space — feuille de route avant toute publication

17/12/2026. Sources : la conception `specs/2026-12-17-planetes-pilotage-api-design.md`, l'audit
`../../AUDIT-API-LIMITES.md` (L01 à L68, M01 à M35), `../../BESOINS-AXIONENGINE.md`.

**Règle :** rien n'est publié avant que tout soit fait. Les lots se suivent ; chacun reçoit son plan détaillé quand il
commence. Seul le lot 1 en a un (`2026-12-17-api-et-reglages.md`). Puisque rien n'est publié, un lot peut encore
changer une signature d'un lot précédent ; l'API n'est gelée qu'au lot 10.

Chaque identifiant de l'audit est rangé **une fois**, dans le lot qui le termine. Aucune durée n'est donnée : rien n'a
été mesuré.

## Les lots

| Lot | Contenu | Identifiants |
|---|---|---|
| **1. Découpage, forme de l'API, socle** | moteur sans contenu ni interface, mod d'exemple, dépendances AxionEngine et Rank, forme de toute l'API, stockage, univers à deux étages, véhicules et équipage, entrée et sortie d'atmosphère en altitude (hauteurs par astre, à partir du prototype), propriété et permissions, objets libres, régions, synchronisation filtrée | L01 L04 L05 L06 L08 L10 L12 L13 L14 L15 L16 L17 L18 L19 L22 L25 L26 L27 L30 L31 L33 L35 L36 L37 L38 L39 L40 L41 L42 L43 L45 L46 L47 L48 L50 L51 L54 L56 L62 L66 M16 M26 M27 |
| **2. Pont AxionEngine** | ce que l'API d'aujourd'hui permet : véhicule incarné par une assembly, pose et vitesses lues, recentrage (`teleport`) et échelle de distance dans l'espace, sièges et équipage, amarrage par attaches, énergie lue ; changement de monde : solution provisoire marquée `@Temporary` jusqu'au M11 d'AxionEngine | M11 M13 |
| **3. Mondes et constructions** (plan : `2026-12-24-lot-3-mondes-et-constructions.md`) | dimensions créées en jeu avec graine, jour et météo propres (transformateurs d'accès, puis mixins), univers procédural, états des surfaces, capture et pose de constructions, chunks tenus, protection contre les machines | L02 L03 L20 L21 L28 L29 L58 L59 L63 M21 M22 M29 |
| **4. Environnement et événements** (fait le 29/12) | gravité, air, température, radiations, zones et effets, météo spatiale et planétaire, événements à conditions, météorites ; fournisseur d'environnement prêt pour AxionEngine | L07 L23 L24 L34 M01 M02 M04 M05 M06 M07 M19 M20 |
| **5. Physique abstraite** | index spatial, requêtes, collisions par formes simples, dégâts, combat (logique), capteurs et communication, secteurs | L09 L64 M08 M09 M10 M23 M28 |
| **6. Temps long et économie** | planificateur persistant, simulation hors ligne, PNJ et trafic, navigation et manœuvres, masse, cargaison, énergie, carburant, gisements et minage, hangars et flottes, horloges par système | L11 L32 M12 M14 M15 M17 M18 M24 M25 |
| **7. Exploitation** | réseau différentiel et interpolation, performances et mesures, commandes d'administration, sauvegarde et restauration, migration, activation par système, utilitaires d'essai | L44 L49 L52 L53 L55 L65 L67 L68 M30 M31 M32 M33 M34 M35 |
| **8. Planètes finies** | prototype du raccord (`NoiseRouter`, non vérifié), tailles, passage des bords et des pôles, carte du globe, repli pour les générateurs propres | L57 L61 |
| **9. Ce qui attend AxionEngine** | voir plus bas : sortie en apesanteur, gravité et air sur les véhicules, grands vaisseaux où l'on marche, étages, atmosphère ↔ espace | M03 |
| **10. Finition et publication** | wiki français et anglais vérifié contre le code, mod d'exemple complet (recettes, textures, visuels, films), gel de l'API (`apiCompat`), publication sur `maven.eriniumlab.com` | L60 |

**Envoi aux clients, ce que le lot 7 doit encore faire.** Depuis le 17/12 les joueurs sont répartis sur l'intervalle
(chacun un tick sur `clients.syncIntervalTicks`). Il reste que chaque envoi reconstruit tout ce que le joueur voit :
écrire une seule fois la part commune à tous (véhicules, objets, régions, par masque de champs cachés), et tenir des
révisions pour ne pas refaire ce qui n'a pas changé. La première tient dans le moteur ; la seconde peut demander aux
mods de signaler un changement, par une méthode à défaut ou un appel en plus : l'API actuelle n'a pas à changer pour le
permettre, à condition que `visibleTo` et `clientData` restent sans effet de bord et sans nombre d'appels promis (écrit
dans leur javadoc).

L53 (client sans le mod accepté) est sans objet tant qu'AxionEngine est exigé des deux côtés ; à revérifier au lot 7.
L51 (moteur plus ancien qui refuse les données) convient déjà : un essai le garde. L54 : le lot 1 rend le stockage
remplaçable ; le partage entre serveurs est « plus tard » (décision de Killian).

## Vraies impossibilités (Minecraft 1.20.1, Forge)

À écrire dans le wiki ; aucune n'est un identifiant L ou M.

| Impossible | Contournement |
|---|---|
| dimension de plus de 4064 blocs de haut ; au-delà de ±30 000 000 en horizontal | l'altitude astronomique est hors du monde ; rayon d'une planète raccordée ≤ environ 9 549 km |
| nouveau type de dimension, biome ou type de dégâts en cours de partie | les déclarer au chargement et les réutiliser |
| corps du joueur orienté librement, gravité vers un centre quelconque, marche sur une planète ronde (y compris l'orientation de M02) | intensité de gravité, roulis de caméra |
| blocs mobiles où l'on marche, sans moteur dédié | AxionEngine |
| deux mondes affichés à la fois | voile pendant le passage (au mod) |
| dessin plus loin que 4 fois la distance de rendu | dessin à l'échelle (au mod) |
| paquet de plus de 1 Mio vers le client, 32 767 octets vers le serveur | découpage |
| travail quand le serveur est éteint | rattrapage (lot 6) |

> **17/12, confirmé par AxionEngine (ADR-221) :** l'espace est son M13 et la 1.0 son M14 ; l'espace sort donc avant la 1.0.

## Ce qui attend AxionEngine

AxionEngine est obligatoire et possède le vol. Relevé du 17/12 (commit `6f59601c`) : publié en instantané sur
`maven.eriniumlab.com` (`dev.axion:axion-api`, `dev.axion:axion`), non publié en version ; son espace (M13) vient
**avant** sa 1.0 (M14). **La publication d'Erinium Space attend donc M13 et les demandes ci-dessous.**

Réponse d'AxionEngine du 17/12 (ADR-220, commit `f5f25fa2`) ; rien n'est encore codé.

| Attend | Jalon AxionEngine | Lot concerné |
|---|---|---|
| environnement fourni par un mod, gravité comprise, sur les véhicules | M5b | 4 |
| retrouver une assembly, imposer les vitesses, masse et inertie | M5b | 2 |
| entrée très au-dessus de la hauteur de construction, descente en volant | M5b | 2 |
| impacts venus de l'extérieur | M6 | 5 |
| capture et restauration, sans perte ni doublon | M10 | 9 |
| changer de monde avec occupants et attaches | M11 | 9 |
| gravité centrée sur un astre ; corps statiques ; marcher dans un vaisseau en mouvement, apesanteur, étages, atmosphère ↔ espace, très grandes vitesses | M13 | 9 |
| `axion-api` en versions numérotées (dès M5b), stable à la 1.0 | M14 | 10 |

Faisable maintenant, sans rien attendre : lecture de la pose et des vitesses, forces, impulsions et couples,
`teleport` avec les attaches, mode cinématique, gel, sièges, entités portées, attaches entre assemblies d'un même
monde, énergie, données personnalisées, contrôleurs, échelle de distance par dimension, écouteurs.

## Écarts avec le cahier des charges

- §14 (dessin dans l'espace) : sorti du moteur par décision de Killian ; il vit dans l'exemple.
- §5 (recentrage local) : redevient nécessaire avec le vol ; fait au lot 2 par `teleport` et un repère local.
- §6 et §7 (secteurs 3D comme support des constructions) : les constructions restent des **régions dans une
  dimension**, les secteurs servent aux objets libres et à l'index (lot 5). **[mon choix]**
