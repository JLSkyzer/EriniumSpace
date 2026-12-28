package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.environment.AltitudeLaw;
import fr.eriniumgroup.space.core.environment.AltitudeLawType;
import fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Ce que les astres disent de leur altitude : le composant lu une fois, la loi construite une fois, les pannes dites.
 * Le serveur et le client (avec chacun le sien) passent tous par là : une seule loi partout. Pas partagé entre fils.
 */
public final class Altitudes {
    /** Au-delà, les lectures gardées sont oubliées : un mod qui fait varier un astre sans fin ne les accumule pas. */
    private static final int REMEMBERED = 1024;

    private final Function<Id, Optional<AltitudeLawType>> laws;
    private final BiConsumer<Id, Throwable> onError;
    private final Map<String, Optional<BodyEnvironment>> declared = new HashMap<>();
    private final Map<LawRef, AltitudeLaw> built = new HashMap<>();

    /**
     * @param laws    la loi d'altitude déclarée sous un identifiant
     * @param onError où dire qu'une donnée ou une loi est fausse
     */
    public Altitudes(Function<Id, Optional<AltitudeLawType>> laws, BiConsumer<Id, Throwable> onError) {
        this.laws = laws;
        this.onError = onError;
    }

    /** {@return ce que cet astre déclare ; vide s'il ne déclare rien, ou une valeur fausse} */
    public Optional<BodyEnvironment> read(Body body) {
        String json = body.component(BodyEnvironment.KEY.id()).orElse(null);
        if (json == null) {
            return Optional.empty();
        }
        if (declared.size() >= REMEMBERED) {
            declared.clear();
        }
        return declared.computeIfAbsent(json, written -> {
            try {
                return Optional.of(BodyEnvironment.KEY.decode(written));
            } catch (IllegalArgumentException error) {
                onError.accept(body.id(), error);
                return Optional.empty();
            }
        });
    }

    /** {@return la loi nommée ; l'identité si aucune ne l'est, ou si elle manque ou ne se construit pas} */
    public AltitudeLaw law(Optional<LawRef> reference) {
        if (reference.isEmpty()) {
            return BuiltinAltitudeLaws.identity();
        }
        if (built.size() >= REMEMBERED) {
            built.clear();
        }
        return built.computeIfAbsent(reference.get(), this::create);
    }

    /** {@return l'altitude de cette hauteur ; la hauteur si la loi manque ou se trompe} */
    public double altitude(Optional<LawRef> reference, double height) {
        AltitudeLaw law = law(reference);
        try {
            double altitude = law.altitude(height);
            return Double.isFinite(altitude) ? altitude : height;
        } catch (RuntimeException | LinkageError error) {
            onError.accept(reference.map(LawRef::id).orElseThrow(), error);
            return height;
        }
    }

    /** {@return les mètres d'un bloc à cette hauteur, au moins 1 ; 1 si la loi manque ou se trompe} */
    public double metresPerBlock(Optional<LawRef> reference, double height) {
        AltitudeLaw law = law(reference);
        try {
            double metres = law.metresPerBlock(height);
            return Double.isFinite(metres) && metres > 1 ? metres : 1;
        } catch (RuntimeException | LinkageError error) {
            onError.accept(reference.map(LawRef::id).orElseThrow(), error);
            return 1;
        }
    }

    private AltitudeLaw create(LawRef reference) {
        try {
            AltitudeLawType type = laws.apply(reference.id()).orElseThrow(
                    () -> new IllegalStateException("no mod declares the altitude law " + reference.id()));
            return Objects.requireNonNull(type.create(reference.paramsJson()), "no law");
        } catch (RuntimeException | LinkageError error) {
            onError.accept(reference.id(), error);
            return BuiltinAltitudeLaws.identity();
        }
    }
}
