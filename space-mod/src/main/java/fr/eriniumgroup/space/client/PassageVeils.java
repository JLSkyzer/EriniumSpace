package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.api.client.PassageVeil;
import fr.eriniumgroup.space.api.client.RegisterSpaceClientEvent;
import fr.eriniumgroup.space.api.client.VacuumSoundRule;
import fr.eriniumgroup.space.core.Id;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** Ce que les mods ont déclaré au client : voiles de passage et règles de son. */
final class PassageVeils extends RegisterSpaceClientEvent {
    static final PassageVeils INSTANCE = new PassageVeils();

    private final Map<Id, PassageVeil> veils = new LinkedHashMap<>();
    private final List<VacuumSoundRule> sounds = new CopyOnWriteArrayList<>();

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

    @Override
    public void vacuumSound(VacuumSoundRule rule) {
        sounds.add(Objects.requireNonNull(rule, "rule"));
    }

    List<VacuumSoundRule> vacuumSounds() {
        return sounds;
    }

    synchronized Optional<PassageVeil> get(Id effect) {
        return Optional.ofNullable(veils.get(effect));
    }
}
