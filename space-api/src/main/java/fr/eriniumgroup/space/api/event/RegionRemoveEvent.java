package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.regions.CellRelease;
import fr.eriniumgroup.space.api.regions.Region;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;

/** Une région va être retirée. Arrivée au bout de sa durée, l'annuler est sans effet. */
@Cancelable
public class RegionRemoveEvent extends RegionEvent {

    private final boolean expired;
    private CellRelease cells = CellRelease.ERASE;

    /**
     * Construit par le moteur.
     *
     * @param region la région
     * @param expired si sa durée est écoulée
     */
    public RegionRemoveEvent(Region region, boolean expired) {
        super(region);
        this.expired = expired;
    }

    /** {@return si sa durée est écoulée} */
    public boolean expired() {
        return expired;
    }

    /** {@return ce que deviennent ses parcelles} Ce que dit son type, sauf changement par un écouteur. */
    public CellRelease cells() {
        return cells;
    }

    /**
     * Décide du sort de ses parcelles ; sans objet pour une région posée en boîtes.
     *
     * @param cells ce qu'elles deviennent
     */
    public void setCells(CellRelease cells) {
        this.cells = Objects.requireNonNull(cells, "cells");
    }
}
