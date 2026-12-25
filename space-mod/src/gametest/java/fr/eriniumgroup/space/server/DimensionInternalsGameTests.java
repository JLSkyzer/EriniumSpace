package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce que le service de mondes fait de ses pièces internes (file de fin de tick, nom du dossier d'une clé), essayé dans leur
 * paquet : ni {@link Deferred} ni {@link Worlds} ne sont publics. Aucun monde n'est créé ici. N'utilise que les
 * assertions de l'essai : une autre exception arrêterait tout le serveur d'essai.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DimensionInternalsGameTests {
    private DimensionInternalsGameTests() {
    }

    private static ResourceKey<Level> key(String namespace, String path) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(namespace, path));
    }

    /** Une clé qui ne donne pas un dossier à elle sous {@code dimensions/<espace>/} est refusée ; une clé ordinaire passe. */
    @GameTest(template = "empty", batch = "dimInternals")
    public static void aKeyMustBeAFolderOfItsOwn(GameTestHelper helper) {
        Worlds worlds = new Worlds(helper.getLevel().getServer());
        List<ResourceKey<Level>> hostile = List.of(key("eriniumspace", "../escape"), key("eriniumspace", "a/../b"),
                key("eriniumspace", "./a"), key("eriniumspace", "a/./b"), key("eriniumspace", "a//b"),
                key("eriniumspace", "/rooted"), key("eriniumspace", "trailing/"), key("eriniumspace", "dotted."),
                key("eriniumspace", "a./b"), key("eriniumspace", ".."), key("eriniumspace", "."),
                key("..", "namespace"), key(".", "namespace"), key("dotted.", "namespace"));
        List<ResourceKey<Level>> fine = List.of(key("eriniumspace", "dim_a"), key("eriniumspace", "a/b/c"),
                key("eriniumspace", "a.b"), key("eriniumspace", ".hidden"), key("my-mod", "world_1"),
                key("eriniumspace", "a-b/c_d"));
        List<String> problems = new ArrayList<>();
        for (ResourceKey<Level> key : hostile) {
            try {
                worlds.checkKey(key);
                problems.add(key.location() + " was accepted");
            } catch (IllegalArgumentException expected) {
                // le refus attendu
            }
        }
        for (ResourceKey<Level> key : fine) {
            try {
                worlds.checkKey(key);
            } catch (IllegalArgumentException refused) {
                problems.add(key.location() + " was refused: " + refused.getMessage());
            }
        }
        helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
        helper.succeed();
    }

    /** La file de fin de tick : rien ne tourne dans la pile de l'appelant, l'ordre est celui des demandes, ce qui est demandé en tournant attend. */
    @GameTest(template = "empty", batch = "dimInternals")
    public static void theQueueRunsInOrderAndNeverInTheCallersStack(GameTestHelper helper) {
        Deferred deferred = new Deferred();
        List<String> ran = new ArrayList<>();
        CompletableFuture<String> first = deferred.post(() -> {
            ran.add("first");
            deferred.post(() -> {
                ran.add("nested");
                return "n";
            });
            return "a";
        });
        CompletableFuture<String> second = deferred.post(() -> {
            ran.add("second");
            throw new IllegalStateException("a job that fails");
        });
        CompletableFuture<String> third = deferred.post(() -> {
            ran.add("third");
            return "c";
        });
        helper.assertTrue(ran.isEmpty() && !first.isDone() && deferred.pending() == 3, "a job ran in the stack of the caller");
        deferred.run();
        helper.assertTrue(ran.equals(List.of("first", "second", "third")), "the order or the content is " + ran
                + " (a job asked while running waits for the next run)");
        helper.assertTrue(first.isDone() && "a".equals(first.getNow(null)), "the first job did not complete with its result");
        helper.assertTrue(second.isCompletedExceptionally(), "a job that throws did not fail its future");
        helper.assertTrue("c".equals(third.getNow(null)), "a job that fails stopped the following ones");
        helper.assertTrue(deferred.pending() == 1, "the nested job is not waiting: " + deferred.pending());
        deferred.run();
        helper.assertTrue(ran.equals(List.of("first", "second", "third", "nested")), "the nested job did not run at the next run: " + ran);
        helper.succeed();
    }

    /** Un serveur qui s'arrête annule ce qui attend, et plus rien ne s'accepte ensuite. */
    @GameTest(template = "empty", batch = "dimInternals")
    public static void closingCancelsWhatWaits(GameTestHelper helper) {
        Deferred deferred = new Deferred();
        List<String> ran = new ArrayList<>();
        CompletableFuture<String> waiting = deferred.post(() -> {
            ran.add("waiting");
            return "w";
        });
        CompletableFuture<String> other = deferred.post(() -> {
            ran.add("other");
            return "o";
        });
        deferred.close();
        helper.assertTrue(waiting.isCancelled() && other.isCancelled(), "what was waiting was not cancelled");
        helper.assertTrue(deferred.pending() == 0, "the queue still holds " + deferred.pending());
        CompletableFuture<String> after = deferred.post(() -> {
            ran.add("after");
            return "x";
        });
        helper.assertTrue(after.isCancelled(), "a request after the close was accepted");
        deferred.run();
        helper.assertTrue(ran.isEmpty(), "a job ran after the close: " + ran);
        helper.succeed();
    }
}
