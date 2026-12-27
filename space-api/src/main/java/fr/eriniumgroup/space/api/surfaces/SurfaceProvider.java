package fr.eriniumgroup.space.api.surfaces;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import net.minecraft.server.MinecraftServer;

/**
 * Ce qui fabrique le monde d'une surface quand le modèle de data pack ne suffit pas : un mod en déclare par
 * {@code RegisterSpaceEvent.surfaceProvider} et une surface le choisit par son champ {@code provider}. Sans lui, le moteur
 * copie le monde de data pack que le champ {@code template} nomme ({@code eriniumspace:template}).
 *
 * <p>Fil du serveur. {@link #plan} est appelé <b>tout de suite</b>, dans la pile de l'appel qui demande le monde
 * ({@code SurfaceService.prepare}, la surveillance d'approche d'un engin ou le départ d'un trajet), pas à la fin d'un tick ;
 * c'est la création du monde qui est différée (elle s'achève à la fin du tick, comme {@code DimensionService.create}). Le
 * fournisseur rend un <b>plan</b> : il ne crée rien lui-même, le moteur crée le monde
 * ({@code DimensionService.create}, avec ses limites et ses événements) et ne le crée qu'une fois. Pour un même astre,
 * une même surface et une même graine, le plan doit être le même : un monde rouvert après un redémarrage garde le stem qu'il a
 * reçu (le moteur ne rappelle pas le fournisseur pour un monde qui existe déjà). Un fournisseur qui lève fait refuser la
 * préparation ({@code unreachable}), sans rien laisser ; son mod absent aussi, jusqu'à son retour.
 *
 * <p>{@link #id()} est le nom que les définitions de surface lui donnent ; {@link #dataVersion()} ne sert qu'aux données
 * qu'un mod garde pour lui.
 */
public interface SurfaceProvider extends DataType {

    /**
     * {@return le plan du monde de cette surface}
     *
     * @param server  le serveur, pour lire les registres (stems, types de dimension, réglages de bruit)
     * @param body    l'astre, tel que l'univers le connaît
     * @param surface sa surface, avec ses champs {@code template}, {@code seed}, {@code clock}, {@code weather}
     * @param seed    la graine du terrain : celle de la surface si elle en donne une, sinon dérivée de celle de l'univers
     *                ({@code Seeds.derive(univers, astre, surface)}) ; le moteur la pose sur le monde, le fournisseur la lit
     *                s'il en fait dépendre son générateur
     */
    SurfacePlan plan(MinecraftServer server, Body body, Surface surface, long seed);
}
