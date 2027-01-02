package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.BodyHit;
import fr.eriniumgroup.space.api.vessels.BodyImpact;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.BodyPart;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Le corps d'un mod, sans AxionEngine : une simple place que les essais font avancer. Il doit passer par la même
 * logique de vol que les engins du moteur.
 */
final class TestDrone implements PilotableBody {
    static final Id TYPE = new Id(EriniumSpace.ID, "test_drone");
    /** Un corps qui dure mais ne sait pas changer de monde : il garde les défauts de l'API. */
    static final Id STUCK = new Id(EriniumSpace.ID, "test_stuck_drone");
    /** Un corps qui ne dure pas et ne sait pas changer de monde non plus. */
    static final Id PLAIN = new Id(EriniumSpace.ID, "test_plain_drone");
    /** Un corps qui dure et sait changer de monde. */
    static final Id KEPT = new Id(EriniumSpace.ID, "test_kept_drone");
    /** Un corps qui ne dure pas, ne change pas de monde, mais emmène son équipage en trajet. */
    static final Id CREWED = new Id(EriniumSpace.ID, "test_crewed_drone");
    /** Un corps qu'un décorateur complète, et pour lequel deux fournisseurs se présentent. */
    static final Id DRESSED = new Id(EriniumSpace.ID, "test_dressed_drone");
    /** Les mètres d'un de ses blocs. */
    static final double FACTOR = 10;
    static final Map<UUID, TestDrone> CRAFTS = new HashMap<>();
    /** Les corps déjà faits que les fournisseurs donnent à ces véhicules, au lieu d'en faire un. */
    static final Map<UUID, TestDrone> GIVEN = new HashMap<>();
    /** Combien de fois on a demandé son rang au fournisseur de {@link #KEPT}. */
    static int ranked;

    WorldPos location;
    /** Ce qu'il dit de lui, {@code null} s'il n'en dit rien. */
    UUID key;
    /** Vrai pour un corps déchargé : ni valide, ni trouvé. */
    boolean asleep;
    Vec3d velocity = Vec3d.ZERO;
    Vec3d spin = Vec3d.ZERO;
    /** Faux pour un corps qui ne redéfinit pas {@code changeWorld} ni {@code canChangeWorld}. */
    private final boolean mobile;
    /** Vrai pour un corps qui dit pouvoir changer de monde puis refuse : un autre mod a annulé le changement. */
    boolean liar;
    /** Ce qui est dessus : un essai y met ce qu'il veut. */
    final List<net.minecraft.world.entity.Entity> riding = new ArrayList<>();
    /** Ce que le corps a su de ses attaches défaites ou refaites, dans l'ordre. */
    final List<String> docked = new ArrayList<>();
    final Set<Id> holds = new LinkedHashSet<>();
    private boolean released;
    /** Ce que fait un mod au milieu de son changement de monde. */
    Runnable passing = () -> {
    };
    boolean grounded;
    /** Les échelles qu'il a reçues, par cause : mètres par bloc, puis les distances sous et au-delà desquelles. */
    final Map<Id, List<Double>> stretched = new HashMap<>();
    final List<BodyLink> links = new ArrayList<>();
    /** Vrai pour un corps qui ne sait plus dire ses attaches : un mod qui lève. */
    boolean failingLinks;
    /** Combien de lectures ont levé : la preuve que le service a bien lu pendant la panne. */
    int failedReads;
    /** Les demandes de chargement de sa course, dans l'ordre : leur durée, ou 0 pour un retrait. */
    final List<Integer> loads = new ArrayList<>();
    /** Vrai pour un corps dont la course est chargée sans qu'on le demande, comme un véhicule conduit. */
    boolean loadsItself;
    /** Les impulsions reçues, en N·s, dans l'ordre. */
    final List<Vec3d> impulses = new ArrayList<>();
    /** L'énergie qui détruit une de ses pièces, en joules. */
    static final double TOUGH = 1e6;
    /**
     * Ses pièces et leur santé ; aucune à moins qu'un essai n'en mette. Comme celles d'AxionEngine, elles ne bougent qu'au tick
     * suivant, et ce qu'on y pose passe après les chocs du même tick.
     */
    final Map<String, Float> health = new LinkedHashMap<>();
    /** La pièce que touche tout ce qui le frappe. */
    String target = "";
    /** Les chocs reçus, dans l'ordre. */
    final List<BodyImpact> impacts = new ArrayList<>();
    /** Ce que répond un rayon tiré sur lui. */
    Optional<BodyHit> surface = Optional.empty();
    private final Map<String, Float> asked = new HashMap<>();
    private double taken;
    private int since;
    /** Combien de fois une santé lui a été demandée. */
    int sets;

    private TestDrone(WorldPos at, boolean mobile) {
        location = at;
        this.mobile = mobile;
    }

    /** Un corps déjà là, qui dure et change de monde, avec de quoi se faire reconnaître. */
    static TestDrone keyed(WorldPos at) {
        TestDrone drone = new TestDrone(at, true);
        drone.key = UUID.randomUUID();
        return drone;
    }

    /** Un tick de sa propre physique : en blocs, sa vitesse divisée par l'échelle. */
    void step() {
        if (holds.isEmpty()) {
            location = new WorldPos(location.dimension(), location.position().plus(velocity.scale(0.05 / FACTOR)),
                    location.orientation());
        }
    }

    static VesselType type() {
        return type(TYPE);
    }

    static VesselType type(Id id) {
        return new VesselType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public boolean holdWhenUnattended(Vessel vessel) {
                return !vessel.data().contains("Alone");
            }
        };
    }

    static VesselBodyProvider provider() {
        return provider(TYPE, true, false);
    }

    static VesselBodyProvider provider(Id id, boolean mobile, boolean lasting) {
        return new VesselBodyProvider() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public boolean persistent() {
                return lasting;
            }

            @Override
            public int priority() {
                ranked += id.equals(KEPT) ? 1 : 0;
                return 0;
            }

            @Override
            public boolean travelsWithCrew() {
                return id.equals(CREWED);
            }

            @Override
            public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
                return embodyInFlight(vessel, level, at).map(VesselBody.class::cast);
            }

            @Override
            public Optional<PilotableBody> embodyInFlight(Vessel vessel, ServerLevel level, WorldPos at) {
                if (!vessel.type().equals(id)) {
                    return Optional.empty();
                }
                TestDrone given = GIVEN.remove(vessel.id());
                TestDrone craft = given == null ? new TestDrone(at, mobile) : given;
                CRAFTS.put(vessel.id(), craft);
                TestDeclarations.MADE.add(vessel.id());
                return Optional.of(craft);
            }

            @Override
            public Optional<VesselBody> find(Vessel vessel, ServerLevel level) {
                return Optional.<VesselBody>ofNullable(CRAFTS.get(vessel.id()))
                        .filter(craft -> vessel.type().equals(id) && craft.valid());
            }

            @Override
            public void removed(Vessel vessel) {
                TestDeclarations.REMOVED.add(vessel.id());
            }

            @Override
            public void freed(UUID key, Id world) {
                failing(key);
            }

            @Override
            public boolean loaded(UUID key, ServerLevel level) {
                failing(key);
                return false;
            }

            private void failing(UUID key) {
                if (key.equals(TestDeclarations.failing)) {
                    throw new IllegalStateException("this provider fails on purpose");
                }
            }
        };
    }

    /** Ce qui attend depuis le tick d'avant arrive. */
    private void arrive() {
        int now = ServerLifecycleHooks.getCurrentServer().getTickCount();
        if (now == since) {
            return;
        }
        since = now;
        if (taken > 0) {
            float lost = (float) (taken / TOUGH);
            health.computeIfPresent(target, (part, had) -> Math.max(0, had - lost));
            taken = 0;
        }
        health.putAll(asked);
        asked.clear();
    }

    @Override
    public boolean impact(BodyImpact impact) {
        if (health.isEmpty()) {
            return false;
        }
        arrive();
        impacts.add(impact);
        taken += impact.joules();
        return true;
    }

    @Override
    public List<BodyPart> parts() {
        arrive();
        return health.entrySet().stream().map(part -> new BodyPart(part.getKey(), part.getValue())).toList();
    }

    @Override
    public boolean setPart(String name, double value) {
        arrive();
        if (!health.containsKey(name)) {
            return false;
        }
        sets++;
        asked.put(name, (float) value);
        return true;
    }

    @Override
    public Optional<BodyHit> raycast(Vec3d from, Vec3d to) {
        return surface;
    }

    /** Quitte le sol en montant d'autant, ou redescend. */
    void lift(double up) {
        grounded = false;
        location = new WorldPos(location.dimension(), location.position().plus(new Vec3d(0, up, 0)),
                location.orientation());
    }

    @Override
    public void stretch(Id cause, double metresPerBlock, double near, double far) {
        stretched.put(cause, List.of(metresPerBlock, near, far));
    }

    @Override
    public void unstretch(Id cause) {
        stretched.remove(cause);
    }

    @Override
    public boolean grounded() {
        return grounded;
    }

    @Override
    public List<BodyLink> links() {
        if (failingLinks) {
            failedReads++;
            throw new IllegalStateException("the links of this body cannot be read");
        }
        return List.copyOf(links);
    }

    @Override
    public boolean undock(String socket) {
        docked.add("undock " + socket);
        return links.removeIf(link -> link.socket().equals(socket));
    }

    @Override
    public boolean canChangeWorld(ServerLevel to, WorldPos at) {
        return mobile;
    }

    @Override
    public Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at) {
        if (!mobile || liar) {
            return Optional.empty();
        }
        passing.run();
        location = at;
        return Optional.of(this);
    }

    @Override
    public fr.eriniumgroup.space.api.vessels.DockResult dock(String socket, VesselBody other, String otherSocket) {
        docked.add("dock " + socket);
        links.add(BodyLink.builder(socket).otherBody(other.key().orElse(null))
                .otherVessel(CRAFTS.entrySet().stream().filter(entry -> entry.getValue() == other).map(Map.Entry::getKey)
                        .findFirst().orElse(null))
                .otherSocket(otherSocket).build());
        return fr.eriniumgroup.space.api.vessels.DockResult.DOCKED;
    }

    @Override
    public java.util.Collection<net.minecraft.world.entity.Entity> carried() {
        return List.copyOf(riding);
    }

    @Override
    public Vec3d angularVelocity() {
        return spin;
    }

    @Override
    public WorldPos location() {
        return location;
    }

    @Override
    public Pose pose() {
        return Pose.at(SpacePos.origin(StarSystem.DEFAULT));
    }

    @Override
    public void teleport(Pose pose) {
    }

    @Override
    public void release() {
        released = true;
    }

    @Override
    public boolean valid() {
        return !released && !asleep;
    }

    @Override
    public Optional<UUID> key() {
        return Optional.ofNullable(key);
    }

    @Override
    public Vec3d velocity() {
        return velocity;
    }

    @Override
    public double distanceFactor() {
        return FACTOR;
    }

    @Override
    public void setMotion(Vec3d linear, Vec3d angular) {
        velocity = linear;
        spin = angular;
    }

    @Override
    public void moveTo(WorldPos at, boolean keepMotion) {
        location = at;
        if (!keepMotion) {
            velocity = Vec3d.ZERO;
        }
    }

    @Override
    public void applyImpulse(Vec3d impulse, Vec3d at) {
        impulses.add(impulse);
    }

    @Override
    public boolean loadAhead(int ticks) {
        return loads.add(ticks);
    }

    @Override
    public void stopLoadingAhead() {
        loads.add(0);
    }

    @Override
    public boolean loadsOwnPath() {
        return loadsItself;
    }

    @Override
    public void hold(Id cause) {
        holds.add(cause);
    }

    @Override
    public void unhold(Id cause) {
        holds.remove(cause);
    }
}
