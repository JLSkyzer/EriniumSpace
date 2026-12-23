package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.example.EriniumSpaceExample;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.forgespi.language.ModFileScanData;
import net.minecraftforge.gametest.GameTestHolder;
import org.objectweb.asm.Type;

/**
 * Choisit les essais d'une passe, pour rejouer un essai instable sans refaire toute la passe.
 *
 * <ul>
 *   <li>{@code -Ptests=<regex>[,<regex>...]} (propriété {@code eriniumspace.tests}) : seuls les essais dont le nom
 *       {@code Classe.méthode} correspond à l'un des motifs (recherche, pas égalité) sont joués ;</li>
 *   <li>{@code -Prepeat=<n>} ({@code eriniumspace.repeat}) : chacun est joué {@code n} fois, chaque fois dans son propre lot
 *       (les essais d'un lot se jouent ensemble, ceux de lots différents l'un après l'autre).</li>
 * </ul>
 *
 * Sans {@code tests}, rien n'est changé. Jamais livré.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class TestFilter {
    private TestFilter() {
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        String filter = System.getProperty("eriniumspace.tests");
        if (filter == null || filter.isBlank()) {
            return;
        }
        // Plusieurs motifs séparés par des virgules : la barre verticale ne passe pas l'interpréteur de commandes.
        List<Pattern> wanted = java.util.Arrays.stream(filter.split(",")).map(String::strip).filter(part -> !part.isEmpty())
                .map(Pattern::compile).toList();
        int repeat = Math.max(1, Integer.getInteger("eriniumspace.repeat", 1));
        Type holder = Type.getType(GameTestHolder.class);
        List<Method> chosen = new ArrayList<>();
        for (ModFileScanData data : ModList.get().getAllScanData()) {
            // Forge ajoute ensuite toutes les classes marquées : on les retire pour ne garder que le choix.
            for (Iterator<ModFileScanData.AnnotationData> each = data.getAnnotations().iterator(); each.hasNext();) {
                ModFileScanData.AnnotationData found = each.next();
                if (!holder.equals(found.annotationType())) {
                    continue;
                }
                each.remove();
                try {
                    Class<?> type = Class.forName(found.clazz().getClassName(), true, TestFilter.class.getClassLoader());
                    for (Method method : type.getDeclaredMethods()) {
                        if (method.isAnnotationPresent(GameTest.class)
                                && wanted.stream().anyMatch(
                                        pattern -> pattern.matcher(type.getSimpleName() + "." + method.getName()).find())) {
                            chosen.add(method);
                        }
                    }
                } catch (ClassNotFoundException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        chosen.sort(Comparator.comparing(Method::getName));
        EriniumSpaceExample.LOGGER.info("[gametest] filter '{}', repeated {} time(s): {} test(s)", filter, repeat, chosen.size());
        if (chosen.isEmpty()) {
            throw new IllegalStateException("no test matches '" + filter + "'");
        }
        for (Method method : chosen) {
            List<TestFunction> before = List.copyOf(GameTestRegistry.getAllTestFunctions());
            GameTestRegistry.register(method, java.util.Set.of());
            List<TestFunction> added = GameTestRegistry.getAllTestFunctions().stream()
                    .filter(function -> !before.contains(function)).toList();
            for (TestFunction function : added) {
                for (int i = 2; i <= repeat; i++) {
                    GameTestRegistry.getAllTestFunctions().add(copy(function, i));
                }
            }
        }
    }

    private static TestFunction copy(TestFunction from, int number) {
        return new TestFunction(from.getBatchName() + "#" + number, from.getTestName() + "#" + number,
                from.getStructureName(), from.getRotation(), from.getMaxTicks(), from.getSetupTicks(), from.isRequired(),
                from.getRequiredSuccesses(), from.getMaxAttempts(), from::run);
    }
}
