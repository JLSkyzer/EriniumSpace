package fr.eriniumgroup.space.core.environment;

/** Which faces of the cells of an abstract grid stop the air. */
@FunctionalInterface
public interface AirtightRule {

    /**
     * {@return whether the air cannot go through this face of this cell} Air passes from a cell to its neighbour only
     * when neither of the two faces it crosses stops it.
     *
     * @param x    the cell
     * @param y    the cell
     * @param z    the cell
     * @param face the face of that cell
     */
    boolean isAirtight(int x, int y, int z, VolumeScan.Face face);
}
