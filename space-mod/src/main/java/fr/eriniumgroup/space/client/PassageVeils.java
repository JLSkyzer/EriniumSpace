package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.api.client.PassageVeil;
import fr.eriniumgroup.space.api.client.RegisterSpaceClientEvent;
import fr.eriniumgroup.space.core.Id;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Les voiles de passage que les mods ont déclarés. */
final class PassageVeils extends RegisterSpaceClientEvent {
    static final PassageVeils INSTANCE = new PassageVeils();

    private final Map<Id, PassageVeil> veils = new LinkedHashMap<>();

    private PassageVeils() {
    }

    @Override
    public synchronized void passage(Id effect, PassageVeil veil) {
        Objects.requireNonNull(effect, "effect");
        Objects.requireNonNull(veil, "veil");
        if (veils.putIfAbsent(effect, veil) != null) {
            throw new IllegalStateException("a passage veil is already declared as " + effect);
        }
    }

    synchronized Optional<PassageVeil> get(Id effect) {
        return Optional.ofNullable(veils.get(effect));
    }
}
