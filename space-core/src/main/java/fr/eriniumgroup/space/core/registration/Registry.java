package fr.eriniumgroup.space.core.registration;

import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Ce que les mods déclarent d'une sorte, dans l'ordre des déclarations ; un identifiant ne sert qu'une fois, sauf à
 * dire qu'on remplace.
 */
public final class Registry<T> {
    private record Entry<T>(T value, String owner, boolean replaces) {
    }

    private final String kind;
    private final Map<Id, Entry<T>> entries = new LinkedHashMap<>();

    public Registry(String kind) {
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    /**
     * @param owner le mod qui déclare
     * @throws IllegalStateException si l'identifiant est déjà pris ; le message nomme les deux mods
     */
    public synchronized void add(Id id, T value, String owner) {
        add(id, value, owner, false);
    }

    /**
     * Déclare, ou remplace ce qu'un autre a déclaré sous le même identifiant, qu'il soit passé avant ou après. De deux
     * remplacements, le dernier l'emporte.
     *
     * @param owner    le mod qui déclare
     * @param replaces vrai pour prendre la place de ce qui porte cet identifiant
     * @return vrai si cette valeur est celle qui compte désormais, faux si un remplacement la devançait
     * @throws IllegalStateException sans remplacement, si l'identifiant est déjà pris par une déclaration simple
     */
    public synchronized boolean add(Id id, T value, String owner, boolean replaces) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(value, "value");
        Entry<T> entry = new Entry<>(value, Objects.requireNonNull(owner, "owner"), replaces);
        Entry<T> taken = entries.get(id);
        if (taken != null && !replaces) {
            if (taken.replaces()) {
                return false;
            }
            throw new IllegalStateException(kind + " " + id + " is declared by both " + taken.owner() + " and "
                    + owner);
        }
        entries.put(id, entry);
        return true;
    }

    public synchronized Optional<T> get(Id id) {
        return Optional.ofNullable(entries.get(id)).map(Entry::value);
    }

    public synchronized List<T> all() {
        List<T> values = new ArrayList<>();
        entries.values().forEach(entry -> values.add(entry.value()));
        return values;
    }

    /** {@return les valeurs dans l'ordre des identifiants, quel que soit l'ordre de chargement des mods} */
    public synchronized List<T> sorted() {
        return entries.entrySet().stream().sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                .map(entry -> entry.getValue().value()).toList();
    }

    /** Vrai si un autre que {@code engine} a déclaré quelque chose. */
    public synchronized boolean declaredByOtherThan(String engine) {
        return entries.values().stream().anyMatch(entry -> !entry.owner().equals(engine));
    }
}
