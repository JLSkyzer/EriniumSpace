package fr.eriniumgroup.space.server;

import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * La graine propre à chaque monde, lue par {@code ServerLevelMixin} quand Minecraft demande {@code ServerLevel.getSeed()}.
 *
 * <p>La table est remplie <b>avant</b> qu'un monde se construise (Minecraft lit la graine pendant la construction du
 * monde, pour son générateur de terrain et ses structures) et vidée quand le monde est retiré. Une clé absente laisse la
 * graine de Minecraft : le moteur seul, sans réglage ni déclaration, ne change rien.
 *
 * <p>Lue depuis les fils de génération de terrain : la table se lit sans verrou.
 */
public final class LevelSeeds {
    private static volatile Map<ResourceKey<Level>, Long> seeds = new ConcurrentHashMap<>();

    private LevelSeeds() {
    }

    /** Remplace toute la table. */
    public static void install(Map<ResourceKey<Level>, Long> table) {
        seeds = new ConcurrentHashMap<>(table);
    }

    /** Donne sa graine à un monde, à poser avant sa construction. */
    public static void put(ResourceKey<Level> key, long seed) {
        seeds.put(key, seed);
    }

    /** Rend sa graine à Minecraft. */
    public static void forget(ResourceKey<Level> key) {
        seeds.remove(key);
    }

    /** Le nombre de mondes qui ont une graine propre : zéro tant que rien n'en a donné. */
    public static int size() {
        return seeds.size();
    }

    /** La graine de ce monde ; vide : celle de Minecraft. */
    public static OptionalLong of(ResourceKey<Level> key) {
        Long seed = seeds.get(key);
        return seed == null ? OptionalLong.empty() : OptionalLong.of(seed);
    }
}
