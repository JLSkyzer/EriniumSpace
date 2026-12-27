package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.structures.StructureEvent;
import fr.eriniumgroup.space.api.structures.StructureStartEvent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * Les travaux de constructions que le moteur a lancés pendant un essai. Les essais d'un même lot tournent ensemble sur un seul
 * bus d'événements : un essai ne juge que ce qui touche <b>son</b> lieu ({@link #placing}), jamais le nombre total. Il retire
 * son écouteur à la fin ({@link #close}), et un essai tombé en route ne laisse qu'un écouteur qui note sans rien changer.
 */
public final class StartLog {
    private final List<StructureStartEvent> all = new CopyOnWriteArrayList<>();
    private final Consumer<StructureStartEvent> listener = all::add;
    private boolean listening;

    /** Commence à noter. */
    public StartLog() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, StructureStartEvent.class, listener);
        listening = true;
    }

    /** Cesse de noter (sans effet la seconde fois). */
    public void close() {
        if (listening) {
            MinecraftForge.EVENT_BUS.unregister(listener);
            listening = false;
        }
    }

    /**
     * Les poses lancées dans ce monde qui écrivent cette place, sauf celles de {@code except} (le travail qu'un essai a lancé
     * lui-même pour tenir une zone, par exemple).
     *
     * @param dimension le monde
     * @param at        une place de la zone que le lieu écrit
     * @param except    les travaux à ne pas compter
     * @return les événements de départ, dans l'ordre
     */
    public List<StructureStartEvent> placing(Id dimension, BlockPos at, UUID... except) {
        List<UUID> skipped = List.of(except);
        return all.stream().filter(event -> event.kind() == StructureEvent.Kind.PLACE && event.dimension().equals(dimension)
                && contains(event.box(), at) && !skipped.contains(event.job().id())).toList();
    }

    private static boolean contains(Box box, BlockPos at) {
        return box.minX() <= at.getX() && at.getX() <= box.maxX() && box.minY() <= at.getY() && at.getY() <= box.maxY()
                && box.minZ() <= at.getZ() && at.getZ() <= box.maxZ();
    }
}
