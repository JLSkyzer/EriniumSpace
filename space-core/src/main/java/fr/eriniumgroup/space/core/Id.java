package fr.eriniumgroup.space.core;

import java.util.regex.Pattern;

/** Identifiant de contenu déclaré, {@code namespace:chemin}, mêmes caractères que les ressources Minecraft. */
public record Id(String namespace, String path) implements Comparable<Id> {
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_./-]+");

    public Id {
        if (!NAMESPACE.matcher(namespace).matches() || !PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("invalid id '" + namespace + ":" + path + "'");
        }
    }

    public static Id parse(String text) {
        int colon = text.indexOf(':');
        if (colon < 0) {
            throw new IllegalArgumentException("invalid id '" + text + "': expected namespace:path");
        }
        return new Id(text.substring(0, colon), text.substring(colon + 1));
    }

    @Override
    public int compareTo(Id other) {
        int byNamespace = namespace.compareTo(other.namespace);
        return byNamespace != 0 ? byNamespace : path.compareTo(other.path);
    }

    @Override
    public String toString() {
        return namespace + ":" + path;
    }
}
