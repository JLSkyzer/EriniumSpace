package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Un véhicule ou une entité arrive sur une surface. La position d'arrivée est employée telle quelle : le moteur ne la
 * corrige jamais selon le terrain. La surface, l'endroit, la vitesse, l'assiette et le voile se changent ici ; les valeurs
 * proposées viennent du composant {@code eriniumspace:atmosphere_entry} de l'astre et des réglages du serveur.
 *
 * <p>Il peut être publié de nouveau pour la même arrivée tant que le monde choisi se prépare : ce qu'un écouteur a choisi
 * est à redire.
 */
@Cancelable
public class AtmosphereEntryEvent extends Event {

    private final Body body;
    private Surface surface;
    private final Vessel vessel;
    private final Entity entity;
    private ResourceKey<Level> level;
    private BlockPos arrival;
    private UnaryOperator<Vec3d> velocity = UnaryOperator.identity();
    private UnaryOperator<Quat> orientation = UnaryOperator.identity();
    private Id effect = TransitService.ATMOSPHERE;
    private final CompoundTag effectData = new CompoundTag();
    private OptionalInt minimumTicks = OptionalInt.empty();

    /**
     * Construit par le moteur.
     *
     * @param body    l'astre
     * @param surface la surface
     * @param vessel  le véhicule, {@code null} pour une entité seule
     * @param entity  l'entité qui mène l'arrivée, {@code null} s'il n'y en a pas
     * @param level   le monde d'arrivée
     * @param arrival l'endroit d'arrivée proposé
     */
    public AtmosphereEntryEvent(Body body, Surface surface, @Nullable Vessel vessel, @Nullable Entity entity,
            ResourceKey<Level> level, BlockPos arrival) {
        this.body = Objects.requireNonNull(body, "body");
        this.surface = Objects.requireNonNull(surface, "surface");
        this.vessel = vessel;
        this.entity = entity;
        this.level = Objects.requireNonNull(level, "level");
        this.arrival = Objects.requireNonNull(arrival, "arrival");
    }

    /** {@return l'astre} */
    public Body body() {
        return body;
    }

    /** {@return la surface} */
    public Surface surface() {
        return surface;
    }

    /**
     * Arrive sur une autre surface du même astre : le monde devient le sien, à sa hauteur d'entrée, à la même colonne si
     * elle est dans son pavé, sinon à son point d'arrivée. Appeler {@link #setArrival} <em>après</em> pour un autre
     * endroit. Un monde que le moteur sait faire est préparé, et l'arrivée l'attend.
     *
     * @param value une surface de l'astre
     * @throws IllegalArgumentException si l'astre n'a pas cette surface
     */
    public void setSurface(Surface value) {
        surface = body.surface(value.id()).orElseThrow(
                () -> new IllegalArgumentException(body.id() + " has no surface " + value.id()));
        level = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(
                surface.dimension().namespace(), surface.dimension().path()));
        boolean inside = surface.box().containsColumn(arrival.getX(), arrival.getZ());
        arrival = new BlockPos(inside ? arrival.getX() : surface.arrivalX(), surface.entryY(),
                inside ? arrival.getZ() : surface.arrivalZ());
    }

    /** {@return ce qu'on fait de la vitesse qu'a l'engin au moment du passage} */
    public UnaryOperator<Vec3d> velocity() {
        return velocity;
    }

    /**
     * Choisit la vitesse d'arrivée d'un engin qui descend d'une zone de vol, en mètres par seconde. La règle reçoit sa
     * vitesse au moment où il change de monde. Proposée : tout droit vers le bas, sans dépasser la vitesse d'entrée de
     * l'astre. Sans effet à la fin d'un trajet qui ne déplace pas d'engin (l'équipage seul est posé).
     *
     * @param rule de l'ancienne vitesse à la nouvelle
     */
    public void setVelocity(UnaryOperator<Vec3d> rule) {
        velocity = Objects.requireNonNull(rule, "rule");
    }

    /** {@return ce qu'on fait de l'orientation qu'a l'engin au moment du passage} */
    public UnaryOperator<Quat> orientation() {
        return orientation;
    }

    /**
     * Choisit l'assiette d'arrivée. La règle reçoit l'orientation de l'engin au moment où il change de monde (à la fin
     * d'un trajet, celle de son départ). Proposée : remise à plat pour un engin qui descend ({@code flight.levelOnEntry}),
     * inchangée à la fin d'un trajet.
     *
     * @param rule de l'ancienne orientation à la nouvelle
     */
    public void setOrientation(UnaryOperator<Quat> rule) {
        orientation = Objects.requireNonNull(rule, "rule");
    }

    /** {@return le voile montré aux joueurs} */
    public Id effect() {
        return effect;
    }

    /**
     * Choisit le voile : un {@code PassageVeil} déclaré côté client sous ce nom.
     *
     * @param value son identifiant ; inconnu d'un client, il montre le voile par défaut
     */
    public void setEffect(Id value) {
        effect = Objects.requireNonNull(value, "value");
    }

    /** {@return ce que le voile reçoit ({@code exit}, {@code body}), à compléter à volonté} */
    public CompoundTag effectData() {
        return effectData;
    }

    /** {@return les ticks que le passage attend au moins ; vide : ceux du serveur} */
    public OptionalInt minimumTicks() {
        return minimumTicks;
    }

    /**
     * Change la durée du voile ({@code TransitRequest.minimumTicks}).
     *
     * @param ticks les ticks, zéro ou plus
     * @throws IllegalArgumentException s'il est négatif
     */
    public void setMinimumTicks(int ticks) {
        if (ticks < 0) {
            throw new IllegalArgumentException("negative minimum ticks " + ticks);
        }
        minimumTicks = OptionalInt.of(ticks);
    }

    /** {@return le véhicule, vide pour une entité seule} */
    public Optional<Vessel> vessel() {
        return Optional.ofNullable(vessel);
    }

    /** {@return l'entité qui mène l'arrivée} */
    public Optional<Entity> entity() {
        return Optional.ofNullable(entity);
    }

    /** {@return le monde d'arrivée} */
    public ResourceKey<Level> level() {
        return level;
    }

    /** {@return l'endroit d'arrivée} */
    public BlockPos arrival() {
        return arrival;
    }

    /**
     * Change l'arrivée : piste, balise, zone tirée au hasard.
     *
     * @param world le monde
     * @param at    l'endroit
     */
    public void setArrival(ResourceKey<Level> world, BlockPos at) {
        level = Objects.requireNonNull(world, "world");
        arrival = Objects.requireNonNull(at, "at");
    }
}
