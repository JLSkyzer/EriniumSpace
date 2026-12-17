package fr.eriniumgroup.space.core.legacy.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.orbits.Orbits;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** L'arbre des astres. Immuable ; la racine est à l'origine de l'univers. */
public final class Universe {
    private final Map<Id, Body> bodies;
    private final Map<Id, Body> byDimension = new HashMap<>();
    private final Body root;

    /** L'univers construit et, pour chaque astre écarté ou amputé, une phrase qui dit pourquoi. */
    public record Built(Universe universe, List<String> problems) {
    }

    private Universe(Map<Id, Body> bodies, Body root) {
        this.bodies = Collections.unmodifiableMap(bodies);
        this.root = root;
        for (Body body : bodies.values()) {
            if (body.surface() != null) {
                byDimension.put(body.surface().dimension(), body);
            }
        }
    }

    public static Built of(Collection<Body> input) {
        List<String> problems = new ArrayList<>();
        List<Body> sorted = new ArrayList<>(input);
        sorted.sort((a, b) -> a.id().compareTo(b.id()));

        Map<Id, Body> pending = new LinkedHashMap<>();
        for (Body body : sorted) {
            if ((body.parent() == null) != (body.orbit() == null)) {
                problems.add(body.id() + ": parent and orbit go together");
            } else if (pending.putIfAbsent(body.id(), body) != null) {
                problems.add(body.id() + ": declared twice");
            }
        }

        Body root = chooseRoot(pending.values());
        for (Body body : new ArrayList<>(pending.values())) {
            if (body.parent() == null && body != root) {
                problems.add(body.id() + ": only one body may have no parent, keeping " + root.id());
                pending.remove(body.id());
            }
        }

        Map<Id, Body> accepted = new LinkedHashMap<>();
        Map<Id, Id> claimedDimensions = new HashMap<>();
        if (root != null) {
            pending.remove(root.id());
            accept(accepted, claimedDimensions, root, problems);
            boolean grew = true;
            while (grew) {
                grew = false;
                for (Body body : new ArrayList<>(pending.values())) {
                    if (accepted.containsKey(body.parent())) {
                        pending.remove(body.id());
                        accept(accepted, claimedDimensions, body, problems);
                        grew = true;
                    }
                }
            }
        }
        for (Body body : pending.values()) {
            problems.add(body.id() + ": parent " + body.parent() + " is missing, rejected or part of a cycle");
        }
        return new Built(new Universe(accepted, accepted.isEmpty() ? null : accepted.get(root.id())), problems);
    }

    /** Parmi les astres sans parent : une étoile de préférence, puis celui qui a le plus de descendants. */
    private static Body chooseRoot(Collection<Body> candidates) {
        Map<Id, Body> byId = new HashMap<>();
        candidates.forEach(body -> byId.put(body.id(), body));
        Map<Body, Integer> descendants = new LinkedHashMap<>();
        for (Body body : candidates) {
            if (body.parent() == null) {
                descendants.putIfAbsent(body, 0);
            }
        }
        for (Body body : candidates) {
            Body current = body;
            for (int depth = 0; current != null && current.parent() != null && depth < byId.size(); depth++) {
                current = byId.get(current.parent());
            }
            if (current != null && current != body && current.parent() == null) {
                descendants.merge(current, 1, Integer::sum);
            }
        }
        Body best = null;
        for (Map.Entry<Body, Integer> entry : descendants.entrySet()) {
            if (best == null || isStar(entry.getKey()) && !isStar(best)
                    || isStar(entry.getKey()) == isStar(best) && entry.getValue() > descendants.get(best)) {
                best = entry.getKey();
            }
        }
        return best;
    }

    private static boolean isStar(Body body) {
        return body.type() == BodyType.STAR;
    }

    private static void accept(Map<Id, Body> accepted, Map<Id, Id> claimedDimensions, Body body,
            List<String> problems) {
        Body kept = body;
        if (body.surface() != null) {
            Id owner = claimedDimensions.putIfAbsent(body.surface().dimension(), body.id());
            if (owner != null) {
                problems.add(body.id() + ": dimension " + body.surface().dimension() + " already belongs to " + owner
                        + ", this body cannot be landed on");
                kept = body.withoutSurface();
            }
        }
        accepted.put(kept.id(), kept);
    }

    public Collection<Body> bodies() {
        return bodies.values();
    }

    public Optional<Body> body(Id id) {
        return Optional.ofNullable(bodies.get(id));
    }

    public Optional<Body> bodyByDimension(Id dimension) {
        return Optional.ofNullable(byDimension.get(dimension));
    }

    public SpacePos positionOf(Id id, double time) {
        Body body = bodies.get(id);
        if (body == null) {
            throw new IllegalArgumentException("unknown body " + id);
        }
        Vec3d total = Vec3d.ZERO;
        while (body.parent() != null) {
            total = total.plus(Orbits.positionAt(body.orbit(), time));
            body = bodies.get(body.parent());
        }
        return SpacePos.ORIGIN.plus(total);
    }

    /** L'astre dont la sphère d'influence, la plus petite, contient le point ; sinon la racine. */
    public Body dominantBodyAt(SpacePos position, double time) {
        if (root == null) {
            throw new IllegalStateException("the universe has no bodies");
        }
        Body best = root;
        double bestSize = Double.POSITIVE_INFINITY;
        for (Body body : bodies.values()) {
            if (body != root && body.sphereOfInfluence() < bestSize
                    && positionOf(body.id(), time).distanceTo(position) <= body.sphereOfInfluence()) {
                best = body;
                bestSize = body.sphereOfInfluence();
            }
        }
        return best;
    }
}
