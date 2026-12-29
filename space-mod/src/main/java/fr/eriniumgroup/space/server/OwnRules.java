package fr.eriniumgroup.space.server;

import com.mojang.serialization.Dynamic;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.GameRules;

/**
 * Les règles de jeu d'un monde qui en a à lui : la sienne pour celles qu'on lui a données, celle de l'Overworld pour les
 * autres, lue à chaque fois.
 */
final class OwnRules extends GameRules {
    private final Supplier<GameRules> shared;
    private final Map<Key<?>, Value<?>> own = new HashMap<>();

    /**
     * @param values les règles propres, par nom ; un nom qu'aucun mod ne déclare plus est ignoré
     * @param shared les règles de l'Overworld
     */
    OwnRules(Map<String, String> values, Supplier<GameRules> shared) {
        this.shared = shared;
        CompoundTag written = new CompoundTag();
        values.forEach(written::putString);
        GameRules read = new GameRules(new Dynamic<>(NbtOps.INSTANCE, written));
        visitGameRuleTypes(new GameRuleTypeVisitor() {
            @Override
            public <T extends Value<T>> void visit(Key<T> key, Type<T> type) {
                if (values.containsKey(key.getId())) {
                    own.put(key, read.getRule(key));
                }
            }
        });
    }

    /**
     * Refuse une valeur que Minecraft remplacerait en silence par {@code false} ou zéro.
     *
     * @throws IllegalArgumentException si elle ne convient pas à la règle
     */
    static void check(Key<?> rule, String value) {
        Value<?> usual = new GameRules().getRule(rule);
        boolean fits = true;
        if (usual instanceof BooleanValue) {
            fits = value.equals("true") || value.equals("false");
        } else if (usual instanceof IntegerValue) {
            try {
                Integer.parseInt(value);
            } catch (NumberFormatException e) {
                fits = false;
            }
        }
        if (!fits) {
            throw new IllegalArgumentException("game rule " + rule.getId() + " does not take the value " + value);
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T extends Value<T>> T getRule(Key<T> key) {
        Value<?> value = own.get(key);
        return value != null ? (T) value : shared.get().getRule(key);
    }

    /** La valeur propre de ce nom telle qu'elle est maintenant (un mod a pu la changer par l'objet), ou {@code null}. */
    String written(String name) {
        return own.entrySet().stream().filter(entry -> entry.getKey().getId().equals(name))
                .map(entry -> entry.getValue().serialize()).findFirst().orElse(null);
    }
}
