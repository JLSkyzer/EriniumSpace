package fr.eriniumgroup.space.api.surfaces;

import fr.eriniumgroup.space.core.Id;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;

/**
 * Les mondes des surfaces d'astres : créés à la demande, déchargés quand personne n'y est, rechargés quand on y retourne.
 * Fil du serveur.
 *
 * <p>Une surface qui nomme un {@code template} (ou un {@code provider}) n'a pas de monde au démarrage. Le moteur le crée par
 * {@link fr.eriniumgroup.space.api.dimensions.DimensionService#create} la première fois qu'un véhicule s'approche d'elle
 * ({@code surfaces.prepareFactor} rayons de l'astre), qu'un trajet est demandé vers un de ses points, ou qu'un mod appelle
 * {@link #prepare}. Une surface dont le monde existe déjà (un monde de data pack) garde le comportement d'avant : elle n'a
 * ni création ni déchargement, mais ses changements se comptent ({@link SurfaceLifecycle#MODIFIED}).
 *
 * <p>Le monde se décharge de lui-même {@code dimensions.unloadIdleSeconds} secondes après la dernière fois qu'il a été
 * retenu par un joueur, une prise de chunks, un engin, un travail de pose, un véhicule posé sur lui ou en route vers lui, ou un
 * véhicule en vol à moins de {@code surfaces.prepareFactor} rayons de son astre ; ses fichiers restent, ses régions et ses
 * véhicules posés restent à leur place, et {@link #prepare} le rouvre tel qu'il était. Jamais décharger ne perd un bloc. Le
 * déchargement automatique ne vaut que pour les mondes que le moteur a fait naître de ces surfaces (un {@code template} ou un
 * {@code provider}) : le monde qu'un mod a créé lui-même pour une surface reste chargé tant que ce mod ne le décharge pas.
 *
 * <p>Sous la pression des plafonds, quand il faut un monde de plus, le moteur décharge d'abord le monde de surface oisif
 * depuis le plus longtemps ({@code surfaces.evictWhenFull}) et, si {@code surfaces.reclaimUnvisited} est vrai, retire le monde
 * d'une surface que personne n'a jamais visitée ni changée (son dossier est mis de côté, jamais effacé ; il se refait à
 * l'identique). Un monde {@code MODIFIED}, visité, retenu ou {@code keep_loaded} n'est ni évincé ni retiré par le moteur.
 */
public interface SurfaceService {

    /**
     * {@return où en est cette surface}
     *
     * @param body    l'astre
     * @param surface sa surface
     * @throws IllegalArgumentException si l'astre ou la surface n'existent pas
     * @throws IllegalStateException    hors du fil du serveur
     */
    SurfaceState state(Id body, Id surface);

    /**
     * Crée le monde de la surface, ou le recharge s'il a été déchargé ; le monde chargé est rendu tel quel. Un corps engendré
     * (univers procédural) est matérialisé d'abord : il ne change plus avec son générateur. Le futur s'achève à la fin du tick
     * qui crée le monde (comme {@code DimensionService.create}) ; deux demandes pour la même surface rendent le même futur.
     *
     * <p>Un {@code prepare} demandé dans le tick où un déchargement du même monde est en attente (celui du repos, ou un
     * {@link #unload} explicite) <b>l'emporte</b> : le déchargement est annulé (son futur rend {@code false}) et le monde reste
     * chargé, comme le futur le dit.
     *
     * <p>Il échoue avec {@link fr.eriniumgroup.space.api.SpaceRefusedException} : {@code UNREACHABLE} si la surface n'a ni
     * {@code template} ni {@code provider} et que son monde n'existe pas, si son fournisseur n'est déclaré par aucun mod, s'il
     * lève, ou si le modèle n'existe pas ; {@code LIMIT_REACHED} au plafond de {@code dimensions.maxCreated} ou
     * {@code dimensions.maxLoaded} ; {@code IN_USE}, {@code CANCELLED} comme {@code DimensionService.create}. Une demande qui
     * échoue n'est pas répétée par le moteur avant {@code surfaces.retrySeconds} secondes (une demi-minute par défaut).
     *
     * @param body    l'astre
     * @param surface sa surface
     * @return un futur qui rend le monde ; ne se {@code join()} jamais sur le fil du serveur
     * @throws IllegalArgumentException si l'astre ou la surface n'existent pas
     * @throws IllegalStateException    hors du fil du serveur
     */
    CompletableFuture<ServerLevel> prepare(Id body, Id surface);

    /**
     * Décharge le monde de la surface s'il le peut ({@link SurfaceState#unloadable}) : sauvegardé, fermé, ses fichiers gardés.
     * Le futur rend {@code true} si le monde est déchargé après l'appel (y compris s'il l'était), {@code false} sans rien
     * changer s'il ne le peut pas, ou s'il est de data pack. Ce qui retient le monde est jugé deux fois : à l'appel, et de
     * nouveau à la fin du tick, au moment de décharger (un véhicule qui s'est posé entre-temps, un {@link #prepare} demandé
     * dans le même tick le retiennent).
     *
     * @param body    l'astre
     * @param surface sa surface
     * @return un futur qui s'achève à la fin du tick
     * @throws IllegalArgumentException si l'astre ou la surface n'existent pas
     * @throws IllegalStateException    hors du fil du serveur
     */
    CompletableFuture<Boolean> unload(Id body, Id surface);

    /**
     * Déclare la surface modifiée : le moteur ne la régénère ni ne la retire plus. Pour un mod qui change le monde sans qu'un
     * joueur pose un bloc (terraformation, machine). Un bloc posé ou cassé par un joueur le fait de lui-même. Un corps engendré
     * est matérialisé en même temps.
     *
     * @param body    l'astre
     * @param surface sa surface
     * @throws IllegalArgumentException si l'astre ou la surface n'existent pas
     * @throws IllegalStateException    hors du fil du serveur
     */
    void markModified(Id body, Id surface);
}
