package fr.eriniumgroup.space.api.surfaces;

import java.util.Objects;

/**
 * Ce que le moteur sait d'une surface à un instant : copié, il ne suit pas la surface.
 *
 * @param lifecycle où elle en est
 * @param loaded    vrai si son monde est chargé en ce moment
 * @param unloadable vrai si {@link SurfaceService#unload} la déchargerait maintenant : le monde a été créé par le moteur, la
 *                  surface n'a pas {@code keep_loaded}, et rien ne le retient (joueur, prise de chunks, engin
 *                  d'AxionEngine, travail de pose, véhicule posé sur elle ou en route vers elle, passage). Le repos
 *                  ({@code dimensions.unloadIdleSeconds}) n'y compte pas : il ne regarde que le déchargement automatique
 */
public record SurfaceState(SurfaceLifecycle lifecycle, boolean loaded, boolean unloadable) {

    /**
     * Refuse un état absent.
     *
     * @param lifecycle où elle en est
     * @param loaded    son monde est chargé
     * @param unloadable elle peut être déchargée
     * @throws NullPointerException si {@code lifecycle} manque
     */
    public SurfaceState {
        Objects.requireNonNull(lifecycle, "lifecycle");
    }
}
