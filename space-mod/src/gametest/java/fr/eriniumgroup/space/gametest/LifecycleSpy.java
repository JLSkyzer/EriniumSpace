package fr.eriniumgroup.space.gametest;

import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.AssemblyListener;
import dev.axion.api.content.AxionContent;
import dev.axion.api.content.ContentProvider;
import fr.eriniumgroup.space.EriniumSpace;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;

/**
 * Un écouteur de la vie des engins, pour les essais qui veulent savoir ce qu'AxionEngine dit : la seule voie d'en
 * enregistrer un est le message d'enregistrement du chargement des mods, d'où ce fournisseur de plus. Jamais livré.
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class LifecycleSpy {
    /** Ce qu'AxionEngine a dit des sorties d'engins, dans l'ordre : « identifiant cause ». */
    private static final List<String> REMOVED = new CopyOnWriteArrayList<>();

    private LifecycleSpy() {
    }

    @SubscribeEvent
    public static void enqueue(InterModEnqueueEvent event) {
        InterModComms.sendTo(AxionContent.MOD_ID, AxionContent.REGISTER, () -> (ContentProvider) registrar ->
                registrar.registerAssemblyListener(new AssemblyListener() {
                    @Override
                    public void removed(Assembly assembly, Cause cause) {
                        REMOVED.add(assembly.id() + " " + cause);
                    }
                }));
    }

    /** Les causes dont AxionEngine a dit la sortie de cet engin. */
    static List<String> removedCauses(UUID craft) {
        String prefix = craft + " ";
        return REMOVED.stream().filter(line -> line.startsWith(prefix)).map(line -> line.substring(prefix.length()))
                .toList();
    }
}
