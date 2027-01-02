package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.RuntimeState;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.AssemblyService;
import dev.axion.api.assembly.InteractionListener;
import dev.axion.api.assembly.SeatListener;
import dev.axion.api.attach.AttachmentListener;
import dev.axion.api.content.AxionContent;
import dev.axion.api.content.ContentProvider;
import dev.axion.api.content.ContentQuery;
import dev.axion.api.content.ContentRegistrar;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.ForwardingPilotableBody;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.fml.InterModComms;

/** Le seul paquet du moteur qui touche à AxionEngine. */
public final class AxionBridge {
    private static Boolean compatible;
    private static Boolean stretches;
    private static Boolean impulses;
    private static Boolean parameters;
    private static Boolean leases;
    private static Boolean masses;
    private static Boolean contacts;
    private static Boolean damages;
    private static boolean listingRefused;
    private static Boolean environmentCompatible;
    private static volatile boolean withoutEnvironment;

    /** Le fournisseur des corps qu'AxionEngine donne. */
    public static final Id BODIES = new Id(EriniumSpace.ID, "axion");

    private AxionBridge() {
    }

    /**
     * {@code true} si AxionEngine tourne, même en réduit, et porte ce que le pont appelle. Installé mais désactivé
     * (bibliothèque native absente, réglage de l'administrateur) ou trop ancien, il rend {@code false} : les données
     * de l'espace restent, rien n'est incarné. Fil du serveur, ou fil principal du client.
     */
    public static boolean ready() {
        return compatible()
                && AxionApi.getIfReady().map(api -> api.state() != RuntimeState.DISABLED).orElse(false);
    }

    /** Demande à AxionEngine de suivre ses engins pour nous. À {@code InterModEnqueueEvent}. */
    public static void listen() {
        if (compatible()) {
            InterModComms.sendTo(AxionContent.MOD_ID, AxionContent.REGISTER,
                    () -> (ContentProvider) registrar -> {
                        registrar.registerAssemblyListener(AxionLifecycle.INSTANCE);
                        registrar.registerSeatListener(AxionSeats.INSTANCE);
                        registrar.registerAttachmentListener(AxionLinks.INSTANCE);
                        registrar.registerInteractionListener(AxionLinks.INSTANCE);
                        listenToContacts(registrar);
                    });
        }
    }

    /** Sans suivi des chocs dans cet AxionEngine, le moteur juge lui-même ceux des engins, d'après leurs formes. */
    private static void listenToContacts(ContentRegistrar registrar) {
        try {
            if (contacts()) {
                registrar.registerContactListener(AxionContacts.INSTANCE);
                AxionContacts.INSTANCE.registered();
                return;
            }
        } catch (UnsupportedOperationException e) {
            EriniumSpace.LOGGER.debug("no contact listener", e);
        }
        EriniumSpace.LOGGER.warn("The installed AxionEngine does not tell the contacts of its craft: Erinium Space looks "
                + "for them itself, from the shapes mods declare");
    }

    /**
     * Deux véhicules qui se touchent, vus par AxionEngine : le plus fort de leurs contacts d'un tick.
     *
     * @param vessel  celui qui le dit
     * @param other   l'autre
     * @param time    l'heure de l'univers à la fin de ce tick
     * @param arm     de la place du premier au point de contact, en mètres d'espace, dans les axes du monde
     * @param normal  de longueur un, du premier vers l'autre
     * @param speed   la vitesse d'approche le long de la normale, en mètres par seconde réelle
     * @param impulse en N·s
     */
    public record Touch(UUID vessel, UUID other, double time, Vec3d arm, Vec3d normal, double speed, double impulse) {
    }

    /**
     * Demande, ou ne demande plus, les contacts entre véhicules.
     *
     * @param least l'impulsion au-dessous de laquelle ils n'intéressent pas, lue à chaque tick
     * @param clock l'heure de l'univers
     */
    public static void listenToTouches(boolean wanted, DoubleSupplier least, DoubleSupplier clock) {
        if (contacts()) {
            AxionContacts.INSTANCE.arm(wanted, least, clock);
        }
    }

    /** {@return les contacts entre véhicules notés depuis le dernier appel, un par paire et par tick} */
    public static List<Touch> touches() {
        return contacts() ? AxionContacts.INSTANCE.take() : List.of();
    }

    /** {@return vrai si AxionEngine tient ce corps et dit ce qu'il touche} */
    public static boolean touching(PilotableBody body) {
        return contacts() && AxionContacts.INSTANCE.listens() && bare(body) instanceof AxionBody axion
                && axion.assembly().isValid();
    }

    /**
     * Un serveur de l'espace va tourner : ce qui arrive aux engins est noté, à lire par {@link #drain}. À appeler avant
     * que les mondes ne se chargent.
     */
    public static void follow() {
        if (compatible()) {
            AxionLifecycle.INSTANCE.follow(true);
            AxionLinks.INSTANCE.follow(true);
        }
    }

    /** Plus de serveur de l'espace : rien n'est noté, plus aucune règle de siège ne s'applique. */
    public static void unfollow() {
        if (compatible()) {
            AxionLifecycle.INSTANCE.follow(false);
            AxionLinks.INSTANCE.follow(false);
            AxionLinks.INSTANCE.rules(null);
            listenToTouches(false, () -> 0, () -> 0);
            AxionSeats.INSTANCE.rules = null;
        }
    }

    /** Les règles des amarrages que pose AxionEngine lui-même, pour le serveur qui commence. */
    public static void links(LinkRules rules) {
        if (compatible()) {
            AxionLinks.INSTANCE.rules(rules);
        }
    }

    /** Les règles des sièges du serveur qui commence. */
    public static void seats(SeatRules rules) {
        if (compatible()) {
            AxionSeats.INSTANCE.rules = rules;
        }
    }

    /**
     * {@return le fournisseur de corps du moteur, vide si l'AxionEngine installé est trop ancien} Désactivé, il est là
     * mais ne fait ni ne retrouve rien : voir {@link #ready}.
     *
     * @param definitions la definition du corps d'un véhicule, d'après son type
     * @param poses       la pose d'un véhicule dans l'espace
     * @param relocate    met dans l'espace un véhicule en vol dont un mod déplace le corps
     */
    public static Optional<VesselBodyProvider> bodies(Function<Vessel, Optional<Id>> definitions,
            Function<UUID, Pose> poses, BiConsumer<UUID, Pose> relocate) {
        return compatible() ? Optional.of(new AxionBodyProvider(definitions, poses, relocate)) : Optional.empty();
    }

    /** Ce que {@link #assembliesIn} rend quand AxionEngine tourne mais ne sait pas dire quels engins un monde contient. */
    public static final int UNKNOWN = -1;

    private static final ToIntFunction<ServerLevel> LISTING = level -> AxionApi.get().assemblies().all(level).size();
    private static volatile ToIntFunction<ServerLevel> listing = LISTING;

    /**
     * Le nombre d'engins d'AxionEngine qui sont dans ce monde ; 0 sans AxionEngine (ou désactivé : aucun engin n'existe
     * alors), et {@link #UNKNOWN} si AxionEngine tourne mais n'énumère pas ses engins (une version qui ne sait pas, ou une
     * lecture qui échoue) : <b>l'appelant refuse alors</b> de décharger ou de retirer, car fermer un monde qui a des engins
     * fait lâcher leur corps aux véhicules, et on ne sait pas s'il y en a. Fil du serveur.
     */
    public static int assembliesIn(ServerLevel level) {
        if (!ready()) {
            return 0;
        }
        try {
            return listing.applyAsInt(level);
        } catch (UnsupportedOperationException | LinkageError e) {
            if (!listingRefused) {
                listingRefused = true;
                EriniumSpace.LOGGER.error("The installed AxionEngine does not list the craft of a world: no world is "
                        + "unloaded or removed while it cannot say which craft are in it", e);
            }
            return UNKNOWN;
        }
    }

    /**
     * Le nombre d'engins d'AxionEngine dont l'entité touche cette zone ; 0 sans AxionEngine, {@link #UNKNOWN} s'il ne sait
     * pas les énumérer. Un engin dont l'entité est hors de la zone mais dont la coque y entre n'est <b>pas</b> vu :
     * AxionEngine ne donne pas l'étendue d'un engin. Fil du serveur.
     */
    public static int assembliesIn(ServerLevel level, net.minecraft.world.phys.AABB zone) {
        if (!ready()) {
            return 0;
        }
        try {
            int found = 0;
            for (Assembly assembly : AxionApi.get().assemblies().all(level)) {
                if (assembly.isValid() && assembly.entity().getBoundingBox().intersects(zone)) {
                    found++;
                }
            }
            return found;
        } catch (UnsupportedOperationException | LinkageError e) {
            return UNKNOWN;
        }
    }

    /**
     * Pour les essais : remplace la lecture des engins d'un monde (par une qui lève, par exemple).
     *
     * @param replacement la lecture à employer
     * @return de quoi remettre la lecture d'AxionEngine
     */
    public static Runnable listingForTests(ToIntFunction<ServerLevel> replacement) {
        listing = replacement;
        return () -> listing = LISTING;
    }

    /** Pose sur une dimension ce qu'une zone de vol demande. À n'appeler que si {@link #ready}. */
    public static void zone(Id dimension, double scale, double near, double far) {
        AxionZones.apply(dimension, scale, near, far);
    }

    /** Rend une dimension à ses réglages. À n'appeler que si {@link #ready}. */
    public static void clearZone(Id dimension) {
        AxionZones.clear(dimension);
    }

    /**
     * Vrai si l'AxionEngine qui tourne porte les zones d'environnement (M5b en forme poussée). Sans elles, rien de
     * l'environnement ne lui est donné et ses engins gardent ses réglages.
     */
    public static boolean environmentSupported() {
        return !withoutEnvironment && ready() && environmentCompatible();
    }

    private static synchronized boolean environmentCompatible() {
        if (environmentCompatible == null) {
            try {
                environmentCompatible = has(PhysicsService.class, "environmentZones")
                        && has(PhysicsService.class, "environmentAt") && has(Assembly.class, "applyForce")
                        && has(Assembly.class, "massProperties");
            } catch (LinkageError e) {
                environmentCompatible = false;
            }
            if (!environmentCompatible) {
                EriniumSpace.LOGGER.warn("The installed AxionEngine has no environment zones: its craft keep its own "
                        + "gravity and air until it is updated");
            }
        }
        return environmentCompatible;
    }

    /**
     * Donne à un monde entier cet environnement. À n'appeler que si {@link #ready}. Ce que d'autres mods ont posé par
     * l'API n'est repris que si {@link #environmentSupported}.
     *
     * @param level  le monde, {@code null} s'il n'est pas ouvert
     * @param before ce qu'il avait reçu du moteur
     */
    public static void environment(Id dimension, @Nullable ServerLevel level, EnvironmentPush.World before,
            EnvironmentPush.World world) {
        EnvironmentBridge.world(dimension, environmentSupported() ? level : null, before, world);
    }

    /** {@return vrai si ce que ce monde a reçu du moteur n'y est plus} À n'appeler que si {@link #environmentSupported}. */
    public static boolean environmentErased(ServerLevel level, EnvironmentPush.World world) {
        return EnvironmentBridge.erased(level, world);
    }

    /** Réveille les engins d'un monde. À n'appeler que si {@link #environmentSupported}. */
    public static void wake(ServerLevel level) {
        EnvironmentBridge.wake(level, box -> true);
    }

    /**
     * Fait porter à ce monde ces zones du moteur, et elles seules. À n'appeler que si {@link #environmentSupported}.
     *
     * @param level   le monde dont les engins sont réveillés quand sa pesanteur change, {@code null} : personne
     * @param most    les poses faites au plus cette fois
     * @param waiting les zones qui attendent leur tour, mises à jour ici
     */
    public static EnvironmentPush.Synced environmentZones(@Nullable ServerLevel level, Id dimension,
            List<EnvironmentPush.Zone> zones, int most, Set<String> waiting) {
        return EnvironmentBridge.zones(level, dimension, zones, most, waiting);
    }

    /** {@return où sont les engins d'AxionEngine de ce monde} À n'appeler que si {@link #environmentSupported}. */
    public static List<Vec3d> craft(ServerLevel level) {
        return EnvironmentBridge.craft(level);
    }

    /** {@return les engins qu'une force peut bouger} À n'appeler que si {@link #environmentSupported}. */
    public static List<EnvironmentPush.Craft> bodies(ServerLevel level) {
        return EnvironmentBridge.bodies(level);
    }

    /** Donne à cet engin, pour ce tick, une accélération. À n'appeler que si {@link #environmentSupported}. */
    public static void push(UUID assembly, Vec3d acceleration) {
        EnvironmentBridge.push(assembly, acceleration);
    }

    /** {@return la pesanteur d'AxionEngine en ce point, en vecteur} À n'appeler que si {@link #environmentSupported}. */
    public static Vec3d gravityVector(ServerLevel level, Vec3d at) {
        return EnvironmentBridge.gravity(level, at);
    }

    /** {@return la pesanteur qu'AxionEngine applique en ce point} À n'appeler que si {@link #environmentSupported}. */
    public static double gravityAt(ServerLevel level, Vec3d at) {
        return EnvironmentBridge.gravityAt(level, at);
    }

    /**
     * {@return vrai si ce corps est un engin d'AxionEngine qu'une force peut bouger, lui ou ce qu'il traîne} À n'appeler
     * que si {@link #environmentSupported}.
     */
    public static boolean pullable(PilotableBody body) {
        return bare(body) instanceof AxionBody axion && axion.assembly().isValid()
                && (!axion.assembly().isFrozen() || !axion.towed().isEmpty());
    }

    /**
     * Donne pour ce tick une accélération dans le repère du monde à l'engin de ce corps et à ce qu'il traîne sans être un
     * véhicule, chacun avec sa masse. Un véhicule attaché reçoit la sienne. À n'appeler que si
     * {@link #environmentSupported}.
     *
     * @param pulled les engins déjà servis ce tick, complétés ici
     */
    public static void pull(PilotableBody body, Vec3d acceleration, Set<UUID> pulled) {
        if (!(bare(body) instanceof AxionBody axion)) {
            return;
        }
        if (pulled.add(axion.assembly().id())) {
            RadialGravity.pull(axion.assembly(), acceleration);
        }
        for (Assembly other : axion.towed()) {
            if (pulled.add(other.id())) {
                RadialGravity.pull(other, acceleration);
            }
        }
    }

    /** {@return l'engin d'AxionEngine de cette clé, véhicule ou non, s'il est chargé} */
    public static Optional<PilotableBody> loose(UUID key) {
        return ready() ? AxionBody.loose(AxionApi.get().assemblies().byId(key)) : Optional.empty();
    }

    /**
     * {@return l'engin d'AxionEngine de cette clé, véhicule ou non, s'il est chargé dans ce monde-là} Un autre monde peut en
     * avoir un second exemplaire, que la recherche d'AxionEngine rendrait aussi bien.
     */
    public static Optional<PilotableBody> loose(ServerLevel level, UUID key) {
        return ready() ? AxionBody.loose(Optional.ofNullable(level.getEntity(key))
                .flatMap(AxionApi.get().assemblies()::byEntity).filter(Assembly::isValid)) : Optional.empty();
    }

    /** Le corps sous les habillages des mods : c'est lui que le moteur reconnaît comme sien. */
    private static PilotableBody bare(PilotableBody body) {
        PilotableBody under = body;
        while (under instanceof ForwardingPilotableBody dressed) {
            under = dressed.delegate();
        }
        return under;
    }

    /**
     * {@return vrai si la place de ce corps est celle que le moteur calcule, sans rien demander à un mod} L'habillage
     * d'un mod n'y change rien, sauf s'il répond lui-même à {@code pose()}.
     */
    public static boolean placedByEngine(VesselBody body) {
        if (!(body instanceof PilotableBody pilotable) || !(bare(pilotable) instanceof AxionBody)) {
            return false;
        }
        PilotableBody under = pilotable;
        while (under instanceof ForwardingPilotableBody dressed) {
            if (!forwardsPose(dressed.getClass())) {
                return false;
            }
            under = dressed.delegate();
        }
        return true;
    }

    private static boolean forwardsPose(Class<?> dress) {
        try {
            return dress.getMethod("pose").getDeclaringClass() == ForwardingPilotableBody.class;
        } catch (NoSuchMethodException | LinkageError e) {
            // Dans le doute, il est interrogé : cela ne coûte que du temps.
            return false;
        }
    }

    /** {@return vrai si ce corps est un engin d'AxionEngine dont la traînée se règle} */
    public static boolean draggable(PilotableBody body) {
        return bare(body) instanceof AxionBody axion && axion.assembly().isValid();
    }

    /**
     * Met la traînée de l'engin de ce corps à {@code ratio} fois celle de sa fiche et des autres causes ; à 1, la lui
     * rend. Sans effet avec un AxionEngine sans paramètres réglables. À n'appeler que si {@link #environmentSupported}.
     */
    public static void drag(PilotableBody body, double ratio) {
        if (parameters() && bare(body) instanceof AxionBody axion && axion.assembly().isValid()) {
            ParameterDrag.scale(axion.assembly(), ratio);
        }
    }

    /**
     * Pour les essais : un AxionEngine sans zones d'environnement.
     *
     * @return de quoi revenir à celui qui tourne
     */
    public static Runnable withoutEnvironmentForTests() {
        withoutEnvironment = true;
        return () -> withoutEnvironment = false;
    }

    /** Dit ce qui est arrivé aux engins depuis le dernier appel. Fil du serveur. */
    public static void drain(BodyChanges changes, Function<UUID, Pose> poses, BiConsumer<UUID, Pose> relocate) {
        if (compatible()) {
            AxionLifecycle.INSTANCE.drain(changes, poses, relocate);
            AxionLinks.INSTANCE.drain(changes);
        }
    }

    /**
     * Vrai si l'API d'AxionEngine chargée porte ce que le pont appelle. Sa version n'est publiée qu'en instantané et
     * ne change pas de nom d'une construction à l'autre : on regarde les méthodes. Le refus est dit une fois.
     */
    static synchronized boolean compatible() {
        if (compatible == null) {
            try {
                compatible = has(AssemblyService.class, "byId") && has(Assembly.class, "setLinearVelocity")
                        && has(PhysicsService.class, "setEnvironment") && has(ContentQuery.class, "describe")
                        // Sans elle, un changement de siège ne passe par aucune règle.
                        && has(SeatListener.class, "allowSwitch")
                        // Sans eux, un amarrage défait ou posé par ailleurs ne serait ni dit ni jugé.
                        && has(AttachmentListener.class, "detached") && has(InteractionListener.class, "allow");
            } catch (LinkageError e) {
                compatible = false;
            }
            if (!compatible) {
                EriniumSpace.LOGGER.error("The installed AxionEngine is older than the one Erinium Space needs: "
                        + "no vessel gets a physical body until it is updated. Space data is kept.");
            }
        }
        return compatible;
    }

    /**
     * Vrai si une assembly de l'AxionEngine chargé sait porter sa propre échelle des distances (A181). Sans elle, les
     * engins gardent celle de leur monde.
     */
    static synchronized boolean stretches() {
        if (stretches == null) {
            try {
                stretches = compatible() && has(Assembly.class, "setDistanceScale")
                        && has(Assembly.class, "clearDistanceScale");
            } catch (LinkageError e) {
                stretches = false;
            }
        }
        return stretches;
    }

    /** Vrai si une assembly du moteur chargé a des paramètres réglables. */
    private static synchronized boolean parameters() {
        if (parameters == null) {
            try {
                parameters = compatible() && has(Assembly.class, "parameters");
            } catch (LinkageError e) {
                parameters = false;
            }
        }
        return parameters;
    }

    /** Vrai si une assembly du moteur chargé reçoit une impulsion (ajoutée après sa publication : une par défaut lève). */
    static synchronized boolean impulses() {
        if (impulses == null) {
            try {
                impulses = compatible() && has(Assembly.class, "applyImpulse");
            } catch (LinkageError e) {
                impulses = false;
            }
        }
        return impulses;
    }

    /** Vrai si l'AxionEngine chargé dit les contacts de ses engins. */
    private static synchronized boolean contacts() {
        if (contacts == null) {
            try {
                contacts = compatible() && has(ContentRegistrar.class, "registerContactListener");
            } catch (LinkageError e) {
                contacts = false;
            }
        }
        return contacts;
    }

    /** Vrai si l'AxionEngine chargé sait abîmer ses engins (M6) : chocs, santé des pièces, et la pièce qu'un rayon touche. */
    static synchronized boolean damages() {
        if (damages == null) {
            try {
                damages = compatible() && has(AxionApi.class, "damage")
                        && has(dev.axion.api.damage.DamageService.class, "setPartHealth")
                        && has(dev.axion.api.physics.RayHit.class, "approximate");
            } catch (LinkageError e) {
                damages = false;
            }
        }
        return damages;
    }

    /** Vrai si une assembly du moteur chargé dit sa masse. */
    static synchronized boolean masses() {
        if (masses == null) {
            try {
                masses = compatible() && has(Assembly.class, "massProperties");
            } catch (LinkageError e) {
                masses = false;
            }
        }
        return masses;
    }

    /** Vrai si une assembly du moteur chargé fait charger sa trajectoire à la demande (CAP-97). */
    static synchronized boolean leases() {
        if (leases == null) {
            try {
                leases = compatible() && has(Assembly.class, "requestTrajectoryLoading")
                        && has(Assembly.class, "cancelTrajectoryLoading");
            } catch (LinkageError e) {
                leases = false;
            }
        }
        return leases;
    }

    private static boolean has(Class<?> type, String method) {
        return Arrays.stream(type.getMethods()).anyMatch(found -> found.getName().equals(method));
    }
}
