package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * Entre le champ de la chaîne, qui distingue ce que personne n'a dit, et les conditions de l'API, qui n'ont que des
 * valeurs. Ce qu'un mod voit d'une grandeur dont personne n'a rien dit est {@code -0.0} : pour lui c'est zéro, et s'il
 * rend {@code 0.0}, c'est qu'il l'a dit.
 */
public final class Views {
    private Views() {
    }

    /** {@return ce que voit la couche suivante} */
    static Environment view(EnvironmentField field) {
        return build(field, -0.0);
    }

    /** {@return ce que lit celui qui demande les conditions : zéro pour ce dont personne n'a rien dit} */
    public static Environment resolved(EnvironmentField field) {
        return build(field, 0.0);
    }

    private static Environment build(EnvironmentField field, double unsaid) {
        Environment.Builder builder = Environment.builder()
                .gravity(said(field.gravity(), unsaid))
                .pressure(said(field.pressure(), unsaid))
                .temperature(said(field.temperature(), unsaid))
                .radiation(said(field.radiation(), unsaid));
        forget(builder, Contribution.GRAVITY, field.gravity());
        forget(builder, Contribution.PRESSURE, field.pressure());
        forget(builder, Contribution.TEMPERATURE, field.temperature());
        forget(builder, Contribution.RADIATION, field.radiation());
        field.composition().ifPresent(builder::composition);
        field.valueKeys().forEach(key -> builder.value(key, field.value(key).getAsDouble()));
        return builder.build();
    }

    private static void forget(Environment.Builder builder, Id quantity, double value) {
        if (Double.isNaN(value)) {
            builder.leaveUnsaid(quantity);
        }
    }

    private static double said(double value, double unsaid) {
        return Double.isNaN(value) ? unsaid : value;
    }

    /**
     * Écrit dans {@code out} ce que la réponse d'un mod change à ce qu'on lui a montré.
     *
     * @throws NullPointerException s'il n'a rien rendu
     */
    static void write(EnvironmentField out, Environment given, Environment answer) {
        Objects.requireNonNull(answer, "the answer is null");
        if (answer == given) {
            return;
        }
        // Double.compare : 0.0 n'est pas le -0.0 montré pour ce que personne n'avait dit.
        if (Double.compare(answer.gravity(), given.gravity()) != 0) {
            out.gravity(answer.gravity());
        }
        if (Double.compare(answer.pressure(), given.pressure()) != 0) {
            out.pressure(answer.pressure());
        }
        if (Double.compare(answer.temperature(), given.temperature()) != 0) {
            out.temperature(answer.temperature());
        }
        if (Double.compare(answer.radiation(), given.radiation()) != 0) {
            out.radiation(answer.radiation());
        }
        if (!answer.composition().equals(given.composition())) {
            out.composition(answer.composition());
        }
        for (Id key : answer.valueKeys()) {
            OptionalDouble value = answer.value(key);
            OptionalDouble before = given.value(key);
            if (value.isPresent()
                    && (before.isEmpty() || Double.compare(value.getAsDouble(), before.getAsDouble()) != 0)) {
                out.value(key, value.getAsDouble());
            }
        }
    }
}
