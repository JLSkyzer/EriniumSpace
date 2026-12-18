package fr.eriniumgroup.space.core.flight;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Optional;

/**
 * Les calculs du vol. Un « offset » est la place d'un véhicule en mètres depuis le centre de l'astre autour duquel il
 * vole ; les places dans la zone de vol sont en blocs.
 */
public final class FlightMath {

    private FlightMath() {
    }

    /**
     * {@return l'offset après le chemin fait d'un tick à l'autre} Un saut plus long que {@code maxStep} est un
     * recentrage ou une téléportation, pas du chemin : il n'ajoute rien. Une valeur qui n'est pas finie non plus,
     * pour qu'elle n'entre jamais dans un état sauvegardé.
     *
     * @param offset  la place connue, en mètres
     * @param before  la place dans la zone au tick précédent, en blocs
     * @param now     la place dans la zone maintenant, en blocs
     * @param factor  les mètres d'un bloc parcouru au dernier tick
     * @param maxStep le plus long chemin d'un tick, en blocs
     */
    public static Vec3d advance(Vec3d offset, Vec3d before, Vec3d now, double factor, double maxStep) {
        Vec3d path = now.minus(before);
        if (!(path.length() <= maxStep)) {
            return offset;
        }
        Vec3d advanced = offset.plus(path.scale(factor));
        return advanced.isFinite() ? advanced : offset;
    }

    /**
     * {@return la place à montrer entre deux états reçus} On va de l'avant-dernier au dernier le temps qu'ils ont mis
     * à se suivre, puis on attend : jamais au-delà du dernier reçu.
     *
     * @param before   la place de l'avant-dernier état
     * @param last     la place du dernier
     * @param since    le temps écoulé depuis la réception du dernier
     * @param interval le temps entre les deux réceptions, dans la même unité
     */
    public static Vec3d between(Vec3d before, Vec3d last, double since, double interval) {
        if (!(interval > 0) || since >= interval) {
            return last;
        }
        return before.plus(last.minus(before).scale(Math.max(0, since) / interval));
    }

    /**
     * {@return le déplacement à appliquer à tout le groupe d'une case pour le ramener à son origine, vide tant qu'il
     * n'en est pas à plus de {@code radius}}
     *
     * @param fromOrigin la place du groupe depuis l'origine de sa case, en blocs
     * @param radius     le plus loin qu'il s'en écarte, en blocs, hauteur comprise
     */
    public static Optional<Vec3d> recentre(Vec3d fromOrigin, double radius) {
        return fromOrigin.length() > radius ? Optional.of(Vec3d.ZERO.minus(fromOrigin)) : Optional.empty();
    }

    /**
     * {@return {@code true} si deux véhicules sont assez près pour passer dans la même case} La distance de
     * rapprochement est sous celle de séparation : entre les deux, rien ne change.
     *
     * @param metres       leur écart
     * @param joinDistance la distance de rapprochement
     */
    public static boolean join(double metres, double joinDistance) {
        return metres < joinDistance;
    }

    /**
     * {@return {@code true} si deux véhicules d'une même case sont assez loin pour la quitter l'un l'autre}
     *
     * @param metres        leur écart
     * @param splitDistance la distance de séparation
     */
    public static boolean split(double metres, double splitDistance) {
        return metres > splitDistance;
    }

    /**
     * {@return le même endroit, compté depuis un autre centre} Les deux centres sont en mètres dans un même repère.
     *
     * @param offset    la place depuis l'ancien centre
     * @param oldCentre l'ancien centre
     * @param newCentre le nouveau
     */
    public static Vec3d reanchor(Vec3d offset, Vec3d oldCentre, Vec3d newCentre) {
        // L'écart des centres d'abord : ils sont grands devant ce qu'on veut garder.
        return offset.plus(oldCentre.minus(newCentre));
    }
}
