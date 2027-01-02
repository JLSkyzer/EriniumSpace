package fr.eriniumgroup.space.example.client;

import com.mojang.blaze3d.platform.InputConstants;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * The keys that turn a skiff: the numeric keypad, held like a stick. AxionEngine provides no key at all, it asks
 * {@link SkiffInput} what these ones command. Moving and steering stay on the keys of the game. The player rebinds them in
 * the controls menu.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
final class SkiffKeys {
    static final KeyMapping PITCH_UP = key("pitch_up", GLFW.GLFW_KEY_KP_2);
    static final KeyMapping PITCH_DOWN = key("pitch_down", GLFW.GLFW_KEY_KP_8);
    static final KeyMapping ROLL_LEFT = key("roll_left", GLFW.GLFW_KEY_KP_4);
    static final KeyMapping ROLL_RIGHT = key("roll_right", GLFW.GLFW_KEY_KP_6);
    static final KeyMapping YAW_LEFT = key("yaw_left", GLFW.GLFW_KEY_KP_7);
    static final KeyMapping YAW_RIGHT = key("yaw_right", GLFW.GLFW_KEY_KP_9);

    private SkiffKeys() {
    }

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key." + EriniumSpaceExample.ID + "." + name, KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM, code, "key.categories." + EriniumSpaceExample.ID);
    }

    @SubscribeEvent
    static void register(RegisterKeyMappingsEvent event) {
        List.of(PITCH_UP, PITCH_DOWN, ROLL_LEFT, ROLL_RIGHT, YAW_LEFT, YAW_RIGHT).forEach(event::register);
    }
}
