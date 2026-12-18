# Erinium Space — consignes du dépôt

Mod Forge 1.20.1 (Java 17) : moteur spatial au-dessus d'AxionEngine (dépendance obligatoire).
Source de vérité : `cahier-des-charges-espace-v2.md` puis la conception dans `docs/superpowers/specs/`.
Suivi : `tasks/todo.md` ; leçons : `tasks/lessons.md`.

## Règles

- **Erinium Space est un moteur** : aucun contenu ni interface dans son jar (tout va dans le mod d'exemple), et toute
  règle a un réglage ou un remplacement par l'API (conception 0.2 dans `docs/superpowers/specs/`).
- **Ne jamais modifier AxionEngine** (`M:\srv\projet\AXIONENGINE`, lecture seule). Ce qui lui manque va dans
  `docs/BESOINS-AXIONENGINE.md`, demandes génériques.
- **On ne s'arrête jamais pour AxionEngine** : ce qui attend une fonction qu'il n'a pas encore reçoit un code
  provisoire marqué `@Temporary(until = "jalon", reason = "…")`, derrière la signature publique définitive. On le
  remplace au fil de ses jalons ; aucune publication tant qu'il en reste.
- `space-core` n'importe ni Minecraft ni Forge. La logique métier y vit ; `space-mod` adapte.
- Le serveur fait autorité : toute demande d'un client est revérifiée.
- Notre code est en Java pur : aucun natif, aucun programme séparé (AxionEngine, obligatoire, apporte le sien).

## Construire et essayer

Toujours sur le mini PC (`C:\srv\projet\ModSpatial`), jamais depuis `M:` sur le PC fixe, et par le lanceur commun
(skill `lancer-minecraft`) :

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File "$HOME\.claude\outils\lancer-minecraft.ps1" -Build -Machine minipc -Projet ERINIUMSPACE -Dossier C:\srv\projet\ModSpatial -Commande ".\gradlew.bat build"
```

GameTests : même lanceur sans `-Build`, commande `.\gradlew.bat :space-mod:runGameTestServer`. Le code de retour ne
suffit pas : lire la ligne `All N required tests passed`.

Rejouer un seul essai (ou plusieurs, séparés par des virgules) ou le répéter dans un même lancement, pour un essai instable :
`.\gradlew.bat :space-mod:runGameTestServer -Ptests=PassageGameTests.twoVesselsPassAtOnce -Prepeat=20` (motifs sur
`Classe.méthode`, voir `TestFilter` ; le premier essai d'un lancement à froid est celui qui tombe, les suivants sont chauds).

Commit et push depuis le PC fixe, sur `M:`.
