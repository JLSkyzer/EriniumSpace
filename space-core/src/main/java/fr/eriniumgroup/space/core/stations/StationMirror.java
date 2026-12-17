package fr.eriniumgroup.space.core.stations;

import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * La copie des blocs de chaque station, par cellule, regroupée par carré de 4×4 colonnes. Elle sert à dessiner de
 * loin, aux sauvegardes et à la remise en état ; les blocs du jeu font autorité. Utilisable de plusieurs fils.
 */
public final class StationMirror {
    private static final String TABLE = "mirror";

    /** Position d'une cellule, en cellules de 16 blocs. */
    public record CellPos(int x, int y, int z) {
    }

    private final RecordStore store;

    public StationMirror(RecordStore store) {
        this.store = store;
    }

    /** Écrit les cellules en une fois ; une cellule vide est effacée. */
    public void save(UUID station, Map<CellPos, MirrorCell> cells) {
        Transaction transaction = new Transaction();
        Map<String, Map<String, byte[]>> present = new HashMap<>();
        cells.forEach((pos, cell) -> {
            Key key = new Key(TABLE, shard(station, pos), pos.x() + "," + pos.y() + "," + pos.z());
            byte[] old = present.computeIfAbsent(key.shard(), shard -> store.readShard(TABLE, shard)).get(key.id());
            // Ne rien écrire quand rien ne change : chaque écriture force le disque.
            if (cell.isEmpty()) {
                if (old != null) {
                    transaction.remove(key);
                }
            } else {
                byte[] bytes = cell.encode();
                if (!Arrays.equals(old, bytes)) {
                    transaction.put(key, bytes);
                }
            }
        });
        store.commit(transaction);
    }

    public Map<CellPos, MirrorCell> load(UUID station, List<String> problems) {
        Map<CellPos, MirrorCell> cells = new LinkedHashMap<>();
        for (String shard : shards(station)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    String[] parts = id.split(",");
                    cells.put(new CellPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                            Integer.parseInt(parts[2])), MirrorCell.decode(bytes));
                } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
                    problems.add("mirror cell " + id + " of station " + station + ": " + e.getMessage());
                }
            });
        }
        return cells;
    }

    public void delete(UUID station) {
        Transaction transaction = new Transaction();
        for (String shard : shards(station)) {
            store.readShard(TABLE, shard).keySet().forEach(id -> transaction.remove(new Key(TABLE, shard, id)));
        }
        store.commit(transaction);
    }

    private List<String> shards(UUID station) {
        String prefix = station + "_";
        return new ArrayList<>(store.shards(TABLE).stream().filter(shard -> shard.startsWith(prefix)).toList());
    }

    private static String shard(UUID station, CellPos pos) {
        return station + "_" + (pos.x() >> 2) + "_" + (pos.z() >> 2);
    }
}
