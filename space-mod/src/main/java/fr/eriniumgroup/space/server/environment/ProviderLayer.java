package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentProvider;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.environment.EnvironmentLayer;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Le fournisseur d'un mod, pris dans la chaîne. */
public final class ProviderLayer implements EnvironmentLayer {
    private final Id id;
    private final int priority;
    private final EnvironmentProvider provider;
    private final Function<Id, ServerLevel> levels;
    /** Vrai : un monde entier est demandé, et le fournisseur n'en dit que ce qu'il déclare y valoir. */
    private final boolean whole;

    /**
     * Sa priorité est lue ici, une fois ; s'il lève, elle vaut zéro.
     *
     * @param id       l'identifiant sous lequel il est déclaré
     * @param provider le fournisseur
     * @param levels   le monde d'un identifiant, ou {@code null}
     * @param onError  où dire qu'il a levé
     */
    public ProviderLayer(Id id, EnvironmentProvider provider, Function<Id, ServerLevel> levels,
            BiConsumer<Id, Throwable> onError) {
        this.id = id;
        this.provider = provider;
        this.levels = levels;
        int wanted = 0;
        try {
            wanted = provider.priority();
        } catch (RuntimeException | LinkageError error) {
            onError.accept(id, error);
        }
        this.priority = wanted;
        this.whole = false;
    }

    private ProviderLayer(ProviderLayer from) {
        this.id = from.id;
        this.provider = from.provider;
        this.levels = from.levels;
        this.priority = from.priority;
        this.whole = true;
    }

    /** {@return le même fournisseur, demandé pour un monde entier} */
    public ProviderLayer wholeWorld() {
        return new ProviderLayer(this);
    }

    @Override
    public int priority() {
        return priority;
    }

    @Override
    public Id id() {
        return id;
    }

    @Override
    public void apply(EnvironmentQuery query, EnvironmentField out) {
        Environment given = Views.view(out);
        if (query.dimension().isEmpty()) {
            query.pose().ifPresent(pose -> Views.write(out, given, provider.apply(pose, given)));
            return;
        }
        ServerLevel level = levels.apply(query.dimension().get());
        if (level != null) {
            BlockPos pos = BlockPos.containing(query.x(), query.y(), query.z());
            Views.write(out, given, whole ? provider.applyToWorld(level, pos, given) : provider.apply(level, pos, given));
        }
    }
}
