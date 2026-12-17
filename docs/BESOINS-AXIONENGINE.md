# Ce qu'Erinium Space demandera à AxionEngine

Erinium Space 0.1 n'utilise pas AxionEngine. Ce document prépare le jour où des vaisseaux physiques y circuleront.
Les demandes sont génériques : elles ne nomment ni planète ni navette, et serviraient à tout mod qui change un
assembly de milieu, de gravité ou de monde.

Relevé du 17/12/2026 sur `axion-api` (dépôt au commit `63214be8`, `ApiVersion` 1.0.0, surfaces `@Experimental`) :
aucune méthode publique d'`axion-api` ne porte sur la gravité, les forces ou impulsions, la vitesse imposée, le
transfert entre dimensions, ou l'enregistrement et la restauration d'un assembly. Ce constat vient d'une recherche
sur les noms de méthodes, pas d'une lecture de toute l'API : à reconfirmer avant d'ouvrir une demande.

## Indispensables pour un vaisseau qui voyage

| n° | Besoin | Forme attendue | Pourquoi |
|---|---|---|---|
| S1 | Sortir un assembly du monde sans le détruire, puis le recréer | `capture()` qui rend un état opaque et versionné (définition, variables, données personnalisées, énergie, attaches, nodes, vitesses) ; `restore(level, état, position, rotation)` | Un voyage simulé ou un changement de dimension ne doit rien perdre |
| S2 | Aucune perte ni duplication si le serveur s'arrête au milieu | `capture()` rend un identifiant ; `restore` avec le même identifiant n'agit qu'une fois | Le mod qui voyage tient son journal, le moteur doit permettre de le rejouer sans risque |
| S3 | Déplacer avec ses occupants | les passagers des sièges et les entités portées suivent, ou sont rendus dans la liste de ce qu'il faut replacer | Éviter qu'un joueur reste dans l'ancienne dimension |
| S4 | Imposer les vitesses | `setLinearVelocity`, `setAngularVelocity` | Reprendre le mouvement à l'arrivée |
| S5 | Accélération de la pesanteur par assembly ou par volume | un vecteur, changeable à tout instant, zéro compris | Lune, orbite, apesanteur, transitions entre influences |
| S6 | Milieu environnant par volume | densité et vitesse du milieu (air, vide, vent) | Portance, traînée, rentrée atmosphérique |

## Utiles ensuite

| n° | Besoin | Forme attendue |
|---|---|---|
| S7 | Forces et couples appliqués depuis un mod | `applyForce(node, force, point)` à chaque pas de simulation, sur le fil autoritatif |
| S8 | Corps statiques d'un mod dans le monde physique | déclarer une géométrie de collision (stations, astéroïdes) sans assembly |
| S9 | Impacts venus de l'extérieur | point, direction, énergie, pour qu'un événement (météorite, débris) abîme un vaisseau |
| S10 | Mettre un assembly en sommeil et le réveiller | plus aucun coût tant que personne n'est là, avec reprise exacte |
| S11 | Budget et fils d'exécution | dire sur quel fil appeler, et ce que coûte un transfert, pour le répartir sur plusieurs ticks |

## Fait de notre côté

Les positions astronomiques, leur conversion en coordonnées locales, les orbites, les zones et les événements sont
dans `space-core` : rien n'est demandé au moteur pour eux.
