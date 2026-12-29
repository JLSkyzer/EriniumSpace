package fr.eriniumgroup.space.example.film;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.client.CameraType;
import net.minecraft.world.phys.Vec3;

/**
 * Un plan du film.
 *
 * @param command commande jouée au début du plan, sans barre oblique, ou {@code null}
 * @param action  geste joué au début du plan, ou {@code null}
 * @param settle  secondes d'attente non filmées après la commande
 * @param seconds durée filmée ; avec {@code until}, la durée au-delà de laquelle on abandonne l'attente
 * @param look    direction vers laquelle tourner la caméra en douceur, ou {@code null} pour ne pas bouger
 * @param until   condition qui termine le plan (après au moins une image), ou {@code null} pour durer {@code seconds}
 * @param speed   accélération : 1 filme en temps réel, 10 prend une image sur dix (la vidéo va dix fois plus vite)
 * @param camera  vue à prendre au début du plan, ou {@code null} pour garder la vue courante : dans un engin, F5 passe du
 *                cockpit (première personne) à la poursuite (troisième personne) ; le plan appuie dessus jusqu'à l'avoir
 * @param orbit   degrés par seconde réelle dont la caméra de poursuite tourne autour de l'engin
 * @param each    geste joué à chaque image filmée, avec le temps écoulé dans le plan, ou {@code null}
 * @param readout relevé affiché en haut à gauche, lu à chaque image (les lignes séparées par {@code \n}), ou {@code null}
 */
record Shot(@Nullable String command, @Nullable Runnable action, double settle, double seconds,
        @Nullable Supplier<Vec3> look, String caption, @Nullable BooleanSupplier until, double speed,
        @Nullable CameraType camera, double orbit, @Nullable DoubleConsumer each,
        @Nullable Supplier<String> readout) {

    Shot(@Nullable String command, @Nullable Runnable action, double settle, double seconds,
            @Nullable Supplier<Vec3> look, String caption) {
        this(command, action, settle, seconds, look, caption, null, 1, null, 0, null, null);
    }

    Shot(@Nullable String command, double settle, double seconds, @Nullable Supplier<Vec3> look, String caption) {
        this(command, null, settle, seconds, look, caption);
    }

    Shot until(BooleanSupplier condition) {
        return new Shot(command, action, settle, seconds, look, caption, condition, speed, camera, orbit, each, readout);
    }

    /** Une vitesse de 0 joue le plan sans le filmer (attentes, mises en place). */
    Shot speed(double factor) {
        return new Shot(command, action, settle, seconds, look, caption, until, factor, camera, orbit, each, readout);
    }

    Shot camera(CameraType view) {
        return new Shot(command, action, settle, seconds, look, caption, until, speed, view, orbit, each, readout);
    }

    Shot orbit(double degreesPerSecond) {
        return new Shot(command, action, settle, seconds, look, caption, until, speed, camera, degreesPerSecond, each,
                readout);
    }

    Shot each(DoubleConsumer gesture) {
        return new Shot(command, action, settle, seconds, look, caption, until, speed, camera, orbit, gesture, readout);
    }

    Shot readout(Supplier<String> text) {
        return new Shot(command, action, settle, seconds, look, caption, until, speed, camera, orbit, each, text);
    }
}
