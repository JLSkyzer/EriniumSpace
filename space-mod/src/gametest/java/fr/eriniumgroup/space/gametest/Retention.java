package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import java.lang.ref.Reference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.AbstractMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.MinecraftForge;

/**
 * Qui retient cet objet ? Un parcours en largeur du graphe d'objets, par réflexion, depuis le serveur, le bus d'événements
 * de Forge et AxionEngine, en suivant aussi les champs statiques des classes rencontrées ; il rend le chemin le plus
 * court (« serveur.champ[clé].champ… »). Ne suit ni les références faibles, ni les entrailles de {@code java.*}
 * (sauf collections et tableaux, lus par leur interface). Ce n'est pas un analyseur de mémoire : un objet retenu par une
 * pile de fil ou une classe qu'on ne rencontre pas n'aura pas de chemin, et le dit. Aide d'essai, jamais livrée.
 */
final class Retention {
    private static final int LIMIT = 3_000_000;

    private Retention() {
    }

    static String describe(MinecraftServer server, Object target) {
        if (target == null) {
            return "nothing left to look for";
        }
        Map<Object, Object> parent = new IdentityHashMap<>();
        Map<Object, String> via = new IdentityHashMap<>();
        Set<Class<?>> scanned = new HashSet<>();
        ArrayDeque<Object> queue = new ArrayDeque<>();
        Map<String, Object> roots = new java.util.LinkedHashMap<>();
        roots.put("server", server);
        roots.put("forgeBus", MinecraftForge.EVENT_BUS);
        try {
            roots.put("axion", AxionApi.get());
        } catch (RuntimeException | LinkageError e) {
            // pas d'AxionEngine
        }
        roots.forEach((name, root) -> {
            parent.put(root, Optional.empty());
            via.put(root, name);
            queue.add(root);
        });
        while (!queue.isEmpty() && parent.size() < LIMIT) {
            Object at = queue.poll();
            List<Map.Entry<String, Object>> children = new ArrayList<>();
            children(at, children, scanned);
            for (Map.Entry<String, Object> child : children) {
                Object next = child.getValue();
                if (next == null || parent.containsKey(next)) {
                    continue;
                }
                parent.put(next, at);
                via.put(next, child.getKey());
                if (next == target) {
                    return path(next, parent, via) + " (after " + parent.size() + " objects)";
                }
                queue.add(next);
            }
        }
        return "no path found from the server, the Forge event bus or AxionEngine after " + parent.size() + " objects";
    }

    private static String path(Object end, Map<Object, Object> parent, Map<Object, String> via) {
        List<String> steps = new ArrayList<>();
        for (Object at = end; at != null && !(at instanceof Optional); at = parent.get(at)) {
            steps.add(via.get(at) + " <" + at.getClass().getSimpleName() + ">");
        }
        Collections.reverse(steps);
        return String.join(" -> ", steps);
    }

    private static void children(Object at, List<Map.Entry<String, Object>> out, Set<Class<?>> scanned) {
        Class<?> type = at.getClass();
        if (at instanceof Reference<?> || type.isPrimitive() || at instanceof Class<?>) {
            return;
        }
        if (type.isArray()) {
            if (!type.getComponentType().isPrimitive()) {
                int length = Array.getLength(at);
                for (int i = 0; i < length; i++) {
                    out.add(entry("[" + i + "]", Array.get(at, i)));
                }
            }
            return;
        }
        if (at instanceof Map<?, ?> map) {
            try {
                for (Map.Entry<?, ?> slot : new ArrayList<>(map.entrySet())) {
                    out.add(entry("[" + slot.getKey() + "].key", slot.getKey()));
                    out.add(entry("[" + slot.getKey() + "]", slot.getValue()));
                }
            } catch (RuntimeException e) {
                // modifié en route : on n'en dira pas plus
            }
        }
        if (at instanceof Collection<?> collection) {
            try {
                int i = 0;
                for (Object each : new ArrayList<>(collection)) {
                    out.add(entry("{" + i++ + "}", each));
                }
            } catch (RuntimeException e) {
                // idem
            }
        }
        if (at instanceof Optional<?> optional) {
            optional.ifPresent(value -> out.add(entry("get()", value)));
            return;
        }
        if (at instanceof AtomicReference<?> reference) {
            out.add(entry("get()", reference.get()));
            return;
        }
        if (type.getName().startsWith("java.") || type.getName().startsWith("jdk.") || type.getName().startsWith("sun.")) {
            return;
        }
        for (Class<?> each = type; each != null && each != Object.class; each = each.getSuperclass()) {
            if (each.getName().startsWith("java.")) {
                break;
            }
            boolean first = scanned.add(each);
            for (Field field : each.getDeclaredFields()) {
                if (field.getType().isPrimitive()) {
                    continue;
                }
                boolean isStatic = Modifier.isStatic(field.getModifiers());
                if (isStatic && !first) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(isStatic ? null : at);
                    if (value != null) {
                        out.add(entry((isStatic ? each.getSimpleName() + "::" : "") + field.getName(), value));
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    // champ fermé (module) : sauté
                }
            }
        }
    }

    private static Map.Entry<String, Object> entry(String label, Object value) {
        return new AbstractMap.SimpleEntry<>(label, value);
    }
}
