package fr.eriniumgroup.space.core.flight;

import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Set;

/** Les cases d'une zone de vol : une grille sans bord, un groupe de véhicules par case. */
public final class FlightGrid {

    /**
     * Une case, par son rang dans la grille.
     *
     * @param x rang vers l'est
     * @param z rang vers le sud
     */
    public record Cell(int x, int z) {
    }

    private FlightGrid() {
    }

    /**
     * {@return la case de cette place de la zone : celle dont l'origine est la plus proche}
     *
     * @param zone     la zone de vol
     * @param position la place, en blocs
     */
    public static Cell at(FlightZone zone, Vec3d position) {
        double spacing = zone.cellSpacing();
        return new Cell((int) Math.round(position.x() / spacing), (int) Math.round(position.z() / spacing));
    }

    /**
     * {@return la première case libre en tournant en spirale depuis l'origine} Rien n'est réservé : c'est à
     * l'appelant de tenir la case pour prise.
     *
     * @param used les cases prises
     */
    public static Cell free(Set<Cell> used) {
        int x = 0;
        int z = 0;
        int stepX = 1;
        int stepZ = 0;
        // Les côtés de la spirale valent 1, 1, 2, 2, 3, 3… : la longueur monte un tournant sur deux.
        int side = 1;
        int walked = 0;
        boolean grow = false;
        Cell cell = new Cell(x, z);
        while (used.contains(cell)) {
            x += stepX;
            z += stepZ;
            if (++walked == side) {
                walked = 0;
                int turned = -stepZ;
                stepZ = stepX;
                stepX = turned;
                if (grow) {
                    side++;
                }
                grow = !grow;
            }
            cell = new Cell(x, z);
        }
        return cell;
    }

    /**
     * {@return l'origine de cette case dans la dimension de la zone, sans rotation}
     *
     * @param zone la zone de vol
     * @param cell la case
     */
    public static WorldPos origin(FlightZone zone, Cell cell) {
        double spacing = zone.cellSpacing();
        return new WorldPos(zone.dimension(), new Vec3d(cell.x() * spacing, zone.height(), cell.z() * spacing),
                Quat.IDENTITY);
    }
}
