# Lot 2 — Stockage et secteurs : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans.

**Goal:** un stockage creux, transactionnel et récupérable après coupure, et les secteurs posés dessus.

**Architecture:** `RecordStore` (clés → octets, fichiers « shard » remplacés par renommage atomique, journal dès qu'une
transaction touche plusieurs fichiers), puis `SectorStore` (objets immobiles dans le repère d'un astre) et
`Backups`. Tout dans `space-core`.

**Spec:** `docs/superpowers/specs/2026-12-17-erinium-space-design.md` §7 et §10.

## Global Constraints

Celles du lot 1. En plus : Deflate du JDK, CRC32, aucune perte silencieuse, un fichier illisible est mis de côté et
jamais écrasé, un secteur vide ne laisse ni entrée ni fichier.

## Review Focus

1. Coupure à n'importe quel moment d'une écriture : ancien état ou nouvel état entier, jamais un mélange.
2. Fichier tronqué ou octet corrompu : les autres enregistrements sont sauvés, l'original est gardé de côté.
3. Disque plein ou fichier verrouillé pendant une transaction : l'opération suivante ne bâtit pas sur un demi-état.
4. Noms hostiles (`..`, `con`, `:`) : rien n'est écrit hors du dossier.
5. Taille de secteur changée sur un monde existant : refus avec message.

## Interfaces

```java
// fr.eriniumgroup.space.core.storage
record Key(String table, String shard, String id)
final class Transaction { Transaction put(Key, byte[]); Transaction remove(Key); boolean isEmpty(); }
interface CommitHook { void at(String step) throws IOException; }   // "journal", "shard:<n>", "cleanup"
final class RecordStore {
    static RecordStore open(Path root) throws IOException;           // rejoue le journal, efface les .tmp
    static RecordStore open(Path root, CommitHook hook) throws IOException;
    Optional<byte[]> get(Key) ; Map<String, byte[]> readShard(String table, String shard);
    List<String> shards(String table); void commit(Transaction); List<String> problems(); List<String> verify();
}
// fr.eriniumgroup.space.core.sectors
record SectorPos(Id frame, int x, int y, int z) { static SectorPos of(Id frame, Vec3d local, int size); }
record StaticObject(UUID id, Id type, Vec3d position, double expiresAt, byte[] data)  // NaN = n'expire jamais
enum SectorState { ABSENT, STORED, LOADED, ACTIVE }
final class SectorStore {
    SectorStore(RecordStore store, int sectorSize, double emptyGraceSeconds) throws IOException;
    void put(Id frame, StaticObject object); Optional<StaticObject> find(SectorPos, UUID);
    List<StaticObject> objects(SectorPos); List<StaticObject> near(Id frame, Vec3d center, double radius);
    void move(SectorPos from, UUID id, Id toFrame, Vec3d toPosition); void remove(SectorPos, UUID, double now);
    void hold(SectorPos, String reason); void release(SectorPos, String reason, double now);
    int sweep(double now); SectorState state(SectorPos); void unload(SectorPos); Set<SectorPos> known();
}
// fr.eriniumgroup.space.core.persistence
final class Backups { static Path snapshot(Path source, Path backupDir, int keep, long epochMillis) throws IOException; }
record UniverseState(double time, double rate, long savedAtEpochMillis) { byte[] encode(); static UniverseState decode(byte[]); }
```

`put` d'un objet dont l'identifiant est déjà dans le même secteur le remplace. Changer de secteur passe par `move`.

---

### Task 1 : `RecordStore`

- [ ] Tests (`storage/RecordStoreTest`) : relecture après réouverture ; rien n'est créé tant qu'on n'écrit rien ;
  retirer le dernier enregistrement supprime le fichier ; pour **chaque** étape de `CommitHook`, une coupure sur une
  transaction à deux fichiers donne après réouverture les deux anciennes valeurs ou les deux nouvelles ; après un
  `commit` qui échoue sans arrêt, la lecture suivante voit un état entier ; un octet abîmé laisse les autres
  enregistrements lisibles, garde une copie `.corrupt-*` et remplit `problems()` ; fichier tronqué et journal
  illisible : de même ; noms hostiles confinés ; 5 000 enregistrements.
- [ ] Voir l'échec, écrire, voir passer, commit.

### Task 2 : `SectorStore`

- [ ] Tests (`sectors/SectorStoreTest`) : `SectorPos.of` avec coordonnées négatives (−1 → secteur −1) et extrêmes ;
  `move` entre deux régions, coupé à chaque étape, laisse l'objet à exactement un endroit ; taille de secteur
  différente à la réouverture → `IllegalStateException` qui cite les deux valeurs ; `sweep` retire les objets
  expirés, jamais ceux à `NaN` ; un secteur vide n'est supprimé qu'après le délai et sans `hold` ; `near` ;
  2 000 secteurs relus.
- [ ] Voir l'échec, écrire, voir passer, commit.

### Task 3 : sauvegardes et état de l'univers

- [ ] Tests (`persistence/BackupsTest`, `UniverseStateTest`) : la copie est lisible par `RecordStore.open` ; seules
  les `keep` plus récentes restent ; les fichiers des autres dans le dossier de sauvegardes ne sont pas touchés ;
  aller-retour de `UniverseState`, octets illisibles → `IllegalArgumentException`.
- [ ] Voir l'échec, écrire, voir passer, commit, push.
