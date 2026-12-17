package fr.eriniumgroup.space.example.film;

import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.world.phys.Vec3;

/**
 * Un plan du film.
 *
 * @param command commande jouée au début du plan, sans barre oblique, ou {@code null}
 * @param action  geste joué au début du plan, ou {@code null}
 * @param settle  secondes d'attente non filmées après la commande
 * @param seconds durée filmée
 * @param look    direction vers laquelle tourner la caméra en douceur, ou {@code null} pour ne pas bouger
 */
record Shot(@Nullable String command, @Nullable Runnable action, double settle, double seconds,
        @Nullable Supplier<Vec3> look, String caption) {

    Shot(@Nullable String command, double settle, double seconds, @Nullable Supplier<Vec3> look, String caption) {
        this(command, null, settle, seconds, look, caption);
    }
}
