package fr.eriniumgroup.space.core.spatialindex;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Des boules rangées dans un arbre binaire de boîtes, chacune contenant les deux d'en dessous. Une boule se range là où
 * elle agrandit le moins les boîtes, et l'arbre se rééquilibre en remontant : sa hauteur suit le logarithme du nombre
 * de choses, dans quelque ordre qu'elles arrivent.
 *
 * <p>Une boule infinie, ou si grande que des sommes de boîtes déborderaient, n'est pas dans l'arbre : elle est de
 * toutes les recherches.
 */
final class BoxTree {
    private static final double LARGEST = 1e100;

    private final Map<Ref, Node> leaves = new HashMap<>();
    private final Set<Ref> everywhere = new LinkedHashSet<>();
    private Node root;

    /** Une boîte, par ses deux coins. */
    static class Box {
        final double[] low = new double[3];
        final double[] high = new double[3];

        /** Sa plus grande coordonnée en valeur absolue. */
        final double largest() {
            double largest = 0;
            for (int axis = 0; axis < 3; axis++) {
                largest = Math.max(largest, Math.max(-low[axis], high[axis]));
            }
            return largest;
        }
    }

    private static final class Node extends Box {
        /** La chose d'une feuille ; {@code null} pour un nœud, qui a toujours ses deux enfants. */
        private final Ref ref;
        private Node parent;
        private Node left;
        private Node right;
        private int height;

        private Node(Ref ref) {
            this.ref = ref;
        }

        private void refit() {
            height = 1 + Math.max(left.height, right.height);
            for (int axis = 0; axis < 3; axis++) {
                low[axis] = Math.min(left.low[axis], right.low[axis]);
                high[axis] = Math.max(left.high[axis], right.high[axis]);
            }
        }

        private void replace(Node child, Node other) {
            if (left == child) {
                left = other;
            } else {
                right = other;
            }
            other.parent = this;
        }
    }

    boolean isEmpty() {
        return leaves.isEmpty() && everywhere.isEmpty();
    }

    /** Le rayon d'une boule centrée à l'origine qui contient toutes les autres, zéro s'il n'y en a pas. */
    double reach() {
        if (!everywhere.isEmpty()) {
            return Double.POSITIVE_INFINITY;
        }
        if (root == null) {
            return 0;
        }
        return new Vec3d(Math.max(-root.low[0], root.high[0]), Math.max(-root.low[1], root.high[1]),
                Math.max(-root.low[2], root.high[2])).length();
    }

    /** Range cette boule, ou la déplace. */
    void put(Ref ref, Vec3d centre, double radius) {
        remove(ref);
        Node leaf = new Node(ref);
        for (int axis = 0; axis < 3; axis++) {
            double middle = axis == 0 ? centre.x() : axis == 1 ? centre.y() : centre.z();
            leaf.low[axis] = middle - radius;
            leaf.high[axis] = middle + radius;
        }
        if (!(leaf.largest() <= LARGEST)) {
            everywhere.add(ref);
            return;
        }
        leaves.put(ref, leaf);
        if (root == null) {
            root = leaf;
            return;
        }
        Node beside = root;
        while (beside.ref == null) {
            beside = growth(beside.left, leaf) <= growth(beside.right, leaf) ? beside.left : beside.right;
        }
        Node above = beside.parent;
        Node joined = new Node(null);
        if (above == null) {
            root = joined;
        } else {
            above.replace(beside, joined);
        }
        joined.left = beside;
        joined.right = leaf;
        beside.parent = joined;
        leaf.parent = joined;
        settle(joined);
    }

    void remove(Ref ref) {
        if (everywhere.remove(ref)) {
            return;
        }
        Node leaf = leaves.remove(ref);
        if (leaf == null) {
            return;
        }
        Node gone = leaf.parent;
        if (gone == null) {
            root = null;
            return;
        }
        Node beside = gone.left == leaf ? gone.right : gone.left;
        if (gone.parent == null) {
            root = beside;
            beside.parent = null;
        } else {
            gone.parent.replace(gone, beside);
            settle(beside.parent);
        }
    }

    /** Donne chaque chose que la recherche peut toucher ; à l'appelant de regarder sa boule. */
    void search(Search.Probe probe, Consumer<Ref> found) {
        everywhere.forEach(found);
        if (root == null) {
            return;
        }
        Deque<Node> waiting = new ArrayDeque<>();
        waiting.push(root);
        while (!waiting.isEmpty()) {
            Node node = waiting.pop();
            if (!probe.crosses(node)) {
                continue;
            }
            if (node.ref != null) {
                found.accept(node.ref);
            } else {
                waiting.push(node.left);
                waiting.push(node.right);
            }
        }
    }

    /** De combien grandit le contour de cette boîte si on y met cette feuille. */
    private static double growth(Node node, Node leaf) {
        double growth = 0;
        for (int axis = 0; axis < 3; axis++) {
            growth += Math.max(node.high[axis], leaf.high[axis]) - node.high[axis]
                    + node.low[axis] - Math.min(node.low[axis], leaf.low[axis]);
        }
        return growth;
    }

    /** Refait les boîtes et l'équilibre, d'ici à la racine. */
    private void settle(Node from) {
        for (Node node = from; node != null; node = node.parent) {
            node.refit();
            if (Math.abs(node.left.height - node.right.height) > 1) {
                node = lift(node);
            }
        }
    }

    /** Fait monter l'enfant le plus haut à la place de son parent, qui prend le plus bas de ses petits-enfants. */
    private Node lift(Node node) {
        Node high = node.left.height > node.right.height ? node.left : node.right;
        Node small = high.left.height > high.right.height ? high.right : high.left;
        if (node.parent == null) {
            root = high;
            high.parent = null;
        } else {
            node.parent.replace(node, high);
        }
        node.replace(high, small);
        high.replace(small, node);
        node.refit();
        high.refit();
        return high;
    }
}
