package fr.eriniumgroup.space.example.client;

import dev.axion.api.content.ContentRegistrar;
import dev.axion.api.input.InputFrame;
import dev.axion.api.input.InputProvider;
import net.minecraft.client.KeyMapping;

/**
 * What the keys of {@link SkiffKeys} command: AxionEngine asks once a tick, on the client only, and gives the answer to the
 * seat the player is in if its definition lists {@code pitch}, {@code roll} and {@code yaw} in its controls.
 */
public final class SkiffInput implements InputProvider {
    private SkiffInput() {
    }

    /** To call on a client only, while AxionEngine takes the content of this mod. */
    public static void register(ContentRegistrar registrar) {
        registrar.registerInputProvider("keypad", new SkiffInput());
    }

    @Override
    public void read(InputFrame frame) {
        frame.pitch(axis(SkiffKeys.PITCH_UP, SkiffKeys.PITCH_DOWN));
        frame.roll(axis(SkiffKeys.ROLL_RIGHT, SkiffKeys.ROLL_LEFT));
        frame.yaw(axis(SkiffKeys.YAW_RIGHT, SkiffKeys.YAW_LEFT));
    }

    private static float axis(KeyMapping plus, KeyMapping minus) {
        return (plus.isDown() ? 1f : 0f) - (minus.isDown() ? 1f : 0f);
    }
}
