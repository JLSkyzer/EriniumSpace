package fr.eriniumgroup.space.core.structures;

import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.ArrayList;
import java.util.List;

/** Ce qu'une zone a de découvert quand d'autres pavés la couvrent en partie. Java pur. */
public final class Coverage {
    private Coverage() {
    }

    /**
     * {@return les pavés, disjoints, qui font ce que la zone a de découvert} Vide si elle est couverte en entier. Chaque bloc
     * de la zone qu'aucun pavé ne contient est dans exactement un des pavés rendus.
     *
     * @param zone   la zone
     * @param covers ce qui la couvre, dans le désordre, avec des recouvrements permis
     */
    public static List<Box> uncovered(Box zone, List<Box> covers) {
        List<Box> remains = new ArrayList<>();
        remains.add(zone);
        for (Box cover : covers) {
            if (remains.isEmpty()) {
                break;
            }
            List<Box> next = new ArrayList<>(remains.size() + 6);
            for (Box box : remains) {
                subtract(box, cover, next);
            }
            remains = next;
        }
        return List.copyOf(remains);
    }

    /** Ajoute à {@code out} ce qui reste de {@code box} une fois {@code cover} retiré, en au plus six pavés. */
    private static void subtract(Box box, Box cover, List<Box> out) {
        if (!box.intersects(cover)) {
            out.add(box);
            return;
        }
        int minX = box.minX();
        int maxX = box.maxX();
        int minY = box.minY();
        int maxY = box.maxY();
        if (cover.minZ() > box.minZ()) {
            out.add(new Box(minX, minY, box.minZ(), maxX, maxY, cover.minZ() - 1));
        }
        int minZ = Math.max(box.minZ(), cover.minZ());
        int maxZ = Math.min(box.maxZ(), cover.maxZ());
        if (cover.maxZ() < box.maxZ()) {
            out.add(new Box(minX, minY, cover.maxZ() + 1, maxX, maxY, box.maxZ()));
        }
        // Sur la tranche de z que la couverture touche : ce qui est sous ou au-dessus en y, puis à côté en x.
        if (cover.minY() > minY) {
            out.add(new Box(minX, minY, minZ, maxX, cover.minY() - 1, maxZ));
        }
        int middleMinY = Math.max(minY, cover.minY());
        int middleMaxY = Math.min(maxY, cover.maxY());
        if (cover.maxY() < maxY) {
            out.add(new Box(minX, cover.maxY() + 1, minZ, maxX, maxY, maxZ));
        }
        if (cover.minX() > minX) {
            out.add(new Box(minX, middleMinY, minZ, cover.minX() - 1, middleMaxY, maxZ));
        }
        if (cover.maxX() < maxX) {
            out.add(new Box(cover.maxX() + 1, middleMinY, minZ, maxX, middleMaxY, maxZ));
        }
    }
}
