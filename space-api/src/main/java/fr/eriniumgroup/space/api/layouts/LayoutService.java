package fr.eriniumgroup.space.api.layouts;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.regions.CellSpace;
import java.util.Map;

/**
 * Les zones de vol et les espaces à parcelles. Chacun a un nom, et vient d'un fichier de data pack
 * ({@code data/<ns>/eriniumspace/flight/<nom>.json}, {@code .../spaces/<nom>.json}), du code
 * ({@code RegisterSpaceEvent.flightZone} et {@code cellSpace}) ou d'ici, en cours de partie. Au même nom, le jeu
 * l'emporte sur le data pack, qui l'emporte sur le code. Ce qui est fait ici n'est pas sauvegardé : le redire à chaque
 * démarrage du serveur.
 *
 * <p>Fil du serveur uniquement.
 */
public interface LayoutService {

    /**
     * {@return les zones de vol déclarées, par nom} Celles que le serveur ou les réglages refusent y sont aussi ; le
     * journal et {@code /space} disent pourquoi.
     */
    Map<Id, FlightZone> flightZones();

    /**
     * Ajoute ou remplace une zone de vol. La dimension doit exister sur ce serveur, et une dimension comme un système
     * n'ont qu'une zone : la première par ordre de nom.
     *
     * @param name son nom
     * @param zone la zone
     */
    void putFlightZone(Id name, FlightZone zone);

    /**
     * {@return si une zone portait ce nom} Elle est retirée, d'où qu'elle vienne ; ses véhicules ne sont plus menés.
     *
     * @param name son nom
     */
    boolean removeFlightZone(Id name);

    /**
     * {@return si un changement fait en jeu a été annulé} Revient ce que le data pack ou le code déclarent.
     *
     * @param name son nom
     */
    boolean resetFlightZone(Id name);

    /** {@return les espaces à parcelles déclarés, par nom} */
    Map<Id, CellSpace> cellSpaces();

    /**
     * Ajoute ou remplace un espace à parcelles. Un espace où une région a déjà été prise garde sa géométrie.
     *
     * @param name  son nom
     * @param space l'espace ; jamais dans un monde de Minecraft
     * @throws IllegalArgumentException si sa dimension est de Minecraft
     */
    void putCellSpace(Id name, CellSpace space);

    /**
     * {@return si un espace portait ce nom} Les régions déjà prises restent.
     *
     * @param name son nom
     */
    boolean removeCellSpace(Id name);

    /**
     * {@return si un changement fait en jeu a été annulé}
     *
     * @param name son nom
     */
    boolean resetCellSpace(Id name);
}
