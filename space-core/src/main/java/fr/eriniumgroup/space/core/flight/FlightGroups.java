package fr.eriniumgroup.space.core.flight;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Qui partage une case de la zone de vol, et où. Les véhicules proches dans l'espace sont mis dans une même case, à la
 * même distance en blocs qu'en mètres ; ceux qui se sont éloignés la quittent ; et un groupe trop loin de l'origine de
 * sa case y est ramené d'un bloc. La hauteur passe avant le reste : un groupe trop bas ou trop haut est remis à la
 * hauteur de sa case sans bouger de côté, et rien d'autre ne le déplace ce tick.
 */
public final class FlightGroups {
    /** En deçà, un véhicule est à sa place. */
    private static final double STILL = 1e-6;
    /** Au-delà de tant de blocs entre sa place et celle que disent ses mètres, un véhicule est remis à sa place. */
    private static final double ASTRAY = 2;

    /**
     * Ce qui se déplace d'un seul tenant : un véhicule, ou plusieurs attachés les uns aux autres.
     *
     * @param id      celui d'un de ses véhicules
     * @param at      sa place dans la zone, en blocs
     * @param space   sa place dans l'espace, en mètres, depuis une origine commune à toute la liste
     * @param movable s'il peut être déplacé maintenant : son corps est là
     * @param crew    combien sont à bord
     */
    public record Unit(UUID id, Vec3d at, Vec3d space, boolean movable, int crew) {
    }

    /**
     * Les distances réglées.
     *
     * @param recenterRadius le plus loin qu'un groupe s'écarte de l'origine de sa case, à l'horizontale, en blocs
     * @param recenterHeight le plus que son engin le plus bas s'écarte de la hauteur de sa case, dessous ou dessus
     * @param join           en deçà, en mètres, deux véhicules passent dans la même case
     * @param split          au-delà, en mètres, deux véhicules d'une case la quittent l'un l'autre
     */
    public record Limits(double recenterRadius, double recenterHeight, double join, double split) {
    }

    private FlightGroups() {
    }

    /** Un véhicule et la place qu'il aura. */
    private static final class Placed {
        private final Unit unit;
        private Vec3d at;

        private Placed(Unit unit) {
            this.unit = unit;
            this.at = unit.at();
        }

        private void shift(Vec3d by) {
            at = at.plus(by);
        }
    }

    /**
     * {@return la nouvelle place en blocs de ceux qui doivent bouger} Seul ce qui est {@link Unit#movable} y figure.
     *
     * @param zone   la zone de vol
     * @param units  tous les véhicules en vol dans cette zone
     * @param limits les distances réglées
     */
    public static Map<UUID, Vec3d> arrange(FlightZone zone, List<Unit> units, Limits limits) {
        Map<FlightGrid.Cell, List<Placed>> groups = new LinkedHashMap<>();
        units.stream().sorted(Comparator.comparing(Unit::id)).forEach(unit ->
                groups.computeIfAbsent(FlightGrid.at(zone, unit.at()), cell -> new ArrayList<>())
                        .add(new Placed(unit)));
        // La hauteur d'abord, et seule : dans la même colonne, dont les chunks tournent déjà, rien ne la retarde. Un
        // départ, un rapprochement ou un retour vers l'origine vise des chunks peut-être absents, qu'on attend pendant
        // que l'engin continue de tomber : ils viennent aux ticks suivants.
        Set<FlightGrid.Cell> raised = new HashSet<>();
        groups.forEach((cell, group) -> {
            if (atHeight(zone, group, limits)) {
                raised.add(cell);
            }
        });
        split(zone, groups, raised, limits);
        join(groups, raised, limits);
        Map<UUID, Vec3d> moves = new LinkedHashMap<>();
        groups.forEach((cell, group) -> {
            if (!raised.contains(cell)) {
                align(group);
                recentre(zone, cell, group, limits);
            }
            for (Placed placed : group) {
                if (placed.unit.movable() && placed.at.minus(placed.unit.at()).length() > STILL) {
                    moves.put(placed.unit.id(), placed.at);
                }
            }
        });
        return moves;
    }

    /** Remet à la hauteur de sa case un groupe qui s'en est trop écarté, sans le bouger de côté ; vrai s'il l'a fait. */
    private static boolean atHeight(FlightZone zone, List<Placed> group, Limits limits) {
        if (!movable(group)) {
            return false;
        }
        double up = zone.height() - lowest(group);
        if (Math.abs(up) <= limits.recenterHeight()) {
            return false;
        }
        group.forEach(placed -> placed.shift(new Vec3d(0, up, 0)));
        return true;
    }

    private static double lowest(List<Placed> group) {
        return group.stream().mapToDouble(placed -> placed.at.y()).min().orElseThrow();
    }

    /** Ce qui n'est plus lié de proche en proche à moins de {@code split} quitte la case. */
    private static void split(FlightZone zone, Map<FlightGrid.Cell, List<Placed>> groups, Set<FlightGrid.Cell> raised,
                              Limits limits) {
        for (FlightGrid.Cell cell : List.copyOf(groups.keySet())) {
            if (raised.contains(cell)) {
                continue;
            }
            List<List<Placed>> parts = connected(groups.get(cell), limits.split());
            if (parts.size() < 2) {
                continue;
            }
            // Celui qui reste : ce qu'on ne peut pas déplacer, puis le plus d'équipage, puis le plus nombreux.
            parts.sort(Comparator.<List<Placed>, Boolean>comparing(FlightGroups::movable)
                    .thenComparing(part -> -crew(part)).thenComparing(part -> -part.size()));
            groups.put(cell, new ArrayList<>(parts.get(0)));
            for (List<Placed> leaving : parts.subList(1, parts.size())) {
                if (!movable(leaving)) {
                    groups.get(cell).addAll(leaving);
                    continue;
                }
                FlightGrid.Cell free = FlightGrid.free(groups.keySet());
                Vec3d shift = FlightGrid.origin(zone, free).position().minus(leaving.get(0).at);
                leaving.forEach(placed -> placed.shift(shift));
                groups.put(free, leaving);
            }
        }
    }

    private static List<List<Placed>> connected(List<Placed> group, double reach) {
        List<List<Placed>> parts = new ArrayList<>();
        Set<Placed> seen = new HashSet<>();
        for (Placed start : group) {
            if (!seen.add(start)) {
                continue;
            }
            List<Placed> part = new ArrayList<>();
            Deque<Placed> open = new ArrayDeque<>(List.of(start));
            while (!open.isEmpty()) {
                Placed next = open.pop();
                part.add(next);
                for (Placed other : group) {
                    if (!seen.contains(other) && !FlightMath.split(apart(next, other), reach)) {
                        seen.add(other);
                        open.push(other);
                    }
                }
            }
            parts.add(part);
        }
        return parts;
    }

    /** Les deux plus proches d'une paire de cases, et laquelle des deux va rejoindre l'autre. */
    private record Meeting(FlightGrid.Cell from, FlightGrid.Cell to, Placed mover, Placed target) {
    }

    private static void join(Map<FlightGrid.Cell, List<Placed>> groups, Set<FlightGrid.Cell> raised, Limits limits) {
        for (Optional<Meeting> found = meeting(groups, raised, limits); found.isPresent();
                found = meeting(groups, raised, limits)) {
            Meeting meet = found.get();
            Vec3d place = meet.target().at.plus(meet.mover().unit.space().minus(meet.target().unit.space()));
            Vec3d shift = place.minus(meet.mover().at);
            List<Placed> moving = groups.remove(meet.from());
            moving.forEach(placed -> placed.shift(shift));
            groups.get(meet.to()).addAll(moving);
        }
    }

    private static Optional<Meeting> meeting(Map<FlightGrid.Cell, List<Placed>> groups, Set<FlightGrid.Cell> raised,
                                            Limits limits) {
        List<FlightGrid.Cell> cells = groups.keySet().stream().filter(cell -> !raised.contains(cell)).toList();
        for (int i = 0; i < cells.size(); i++) {
            for (int j = i + 1; j < cells.size(); j++) {
                List<Placed> one = groups.get(cells.get(i));
                List<Placed> other = groups.get(cells.get(j));
                if (!movable(one) && !movable(other)) {
                    continue;
                }
                // Celui qui bouge : le déplaçable, et des deux le moins d'équipage puis le moins nombreux.
                boolean first = movable(one) && (!movable(other) || crew(one) < crew(other)
                        || crew(one) == crew(other) && one.size() < other.size());
                Meeting closest = null;
                double nearest = Double.POSITIVE_INFINITY;
                for (Placed mover : first ? one : other) {
                    for (Placed target : first ? other : one) {
                        double metres = apart(mover, target);
                        if (metres < nearest) {
                            nearest = metres;
                            closest = new Meeting(cells.get(first ? i : j), cells.get(first ? j : i), mover, target);
                        }
                    }
                }
                if (closest != null && FlightMath.join(nearest, limits.join())) {
                    return Optional.of(closest);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Dans une case, un bloc vaut un mètre : un véhicule qu'un mod a déplacé dans l'espace sans le bouger en blocs est
     * remis où ses mètres le disent, par rapport à celui qui reste.
     */
    private static void align(List<Placed> group) {
        Placed anchor = group.stream().min(Comparator.<Placed, Boolean>comparing(placed -> placed.unit.movable())
                .thenComparing(placed -> -placed.unit.crew()).thenComparing(placed -> placed.unit.id()))
                .orElseThrow();
        for (Placed placed : group) {
            Vec3d place = anchor.at.plus(placed.unit.space().minus(anchor.unit.space()));
            if (placed.unit.movable() && place.minus(placed.at).length() > ASTRAY) {
                placed.at = place;
            }
        }
    }

    /** Le groupe est ramené d'un bloc : sa forme est celle qu'il a dans l'espace. */
    private static void recentre(FlightZone zone, FlightGrid.Cell cell, List<Placed> group, Limits limits) {
        if (!movable(group)) {
            return;
        }
        Vec3d origin = FlightGrid.origin(zone, cell).position();
        double x = 0;
        double z = 0;
        for (Placed placed : group) {
            x += placed.at.x() / group.size();
            z += placed.at.z() / group.size();
        }
        double lowest = lowest(group);
        Vec3d across = new Vec3d(x - origin.x(), 0, z - origin.z());
        // La hauteur se juge au plus bas : le vide est en dessous. Un rapprochement peut l'avoir mise hors marge.
        if (FlightMath.recentre(across, limits.recenterRadius()).isEmpty()
                && Math.abs(lowest - origin.y()) <= limits.recenterHeight()) {
            return;
        }
        Vec3d shift = new Vec3d(-across.x(), origin.y() - lowest, -across.z());
        group.forEach(placed -> placed.shift(shift));
    }

    private static double apart(Placed one, Placed other) {
        return one.unit.space().minus(other.unit.space()).length();
    }

    private static boolean movable(List<Placed> group) {
        return group.stream().allMatch(placed -> placed.unit.movable());
    }

    private static int crew(List<Placed> group) {
        return group.stream().mapToInt(placed -> placed.unit.crew()).sum();
    }
}
