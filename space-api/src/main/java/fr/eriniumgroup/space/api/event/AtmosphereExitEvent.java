package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Quelque chose dépasse l'altitude de sortie d'une surface. Si {@link #leaving()} est vrai et que l'événement n'est pas
 * annulé, il repart : le véhicule est placé à {@link #anchor()} dans l'espace, et les entités sont déplacées à
 * {@link #destination()} si elle est donnée. Un véhicule habité ou incarné repart par défaut ; une entité seule, non.
 *
 * <p>Publié <strong>une fois par franchissement</strong>, à la montée. Annulé ou non suivi d'un départ, il ne revient
 * qu'après que la chose est redescendue sous l'altitude de sortie et l'a franchie de nouveau.
 */
@Cancelable
public class AtmosphereExitEvent extends Event {

    private final Body body;
    private final Surface surface;
    private final Vessel vessel;
    private final Entity entity;
    private Anchor anchor;
    private ResourceKey<Level> level;
    private BlockPos destination;
    private boolean leaving;
    private Id effect = TransitService.ATMOSPHERE;
    private final CompoundTag effectData = new CompoundTag();
    private OptionalInt minimumTicks = OptionalInt.empty();

    /**
     * Construit par le moteur.
     *
     * @param body    l'astre quitté
     * @param surface la surface quittée
     * @param vessel  le véhicule, {@code null} pour une entité seule
     * @param entity  l'entité qui a franchi l'altitude, {@code null} pour un véhicule sans corps ni équipage présent
     * @param anchor  la place proposée dans l'espace, en orbite basse
     */
    public AtmosphereExitEvent(Body body, Surface surface, @Nullable Vessel vessel, @Nullable Entity entity,
            Anchor anchor) {
        this.body = Objects.requireNonNull(body, "body");
        this.surface = Objects.requireNonNull(surface, "surface");
        this.vessel = vessel;
        this.entity = entity;
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.leaving = vessel != null;
    }

    /** {@return l'astre quitté} */
    public Body body() {
        return body;
    }

    /** {@return la surface quittée} */
    public Surface surface() {
        return surface;
    }

    /** {@return le véhicule, vide pour une entité seule} */
    public Optional<Vessel> vessel() {
        return Optional.ofNullable(vessel);
    }

    /** {@return l'entité qui a franchi l'altitude} */
    public Optional<Entity> entity() {
        return Optional.ofNullable(entity);
    }

    /** {@return la place que prendra le véhicule, ou la vue de l'entité, dans l'espace} */
    public Anchor anchor() {
        return anchor;
    }

    /**
     * Change cette place.
     *
     * @param value la nouvelle place
     */
    public void setAnchor(Anchor value) {
        anchor = Objects.requireNonNull(value, "anchor");
    }

    /** {@return le monde où les entités sont emmenées, vide si elles restent} */
    public Optional<ResourceKey<Level>> destinationLevel() {
        return Optional.ofNullable(level);
    }

    /** {@return l'endroit où les entités sont emmenées, vide si elles restent} */
    public Optional<BlockPos> destination() {
        return Optional.ofNullable(destination);
    }

    /**
     * Fait emmener les entités quelque part : un intérieur, un monde orbital.
     *
     * @param world le monde
     * @param at    l'endroit
     */
    public void setDestination(ResourceKey<Level> world, BlockPos at) {
        level = Objects.requireNonNull(world, "world");
        destination = Objects.requireNonNull(at, "at");
    }

    /** {@return le voile montré aux joueurs qui partent} */
    public Id effect() {
        return effect;
    }

    /**
     * Choisit le voile : un {@code PassageVeil} déclaré côté client sous ce nom. Proposé : celui de l'astre
     * ({@code eriniumspace:atmosphere_entry}), sinon {@code eriniumspace:atmosphere}.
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

    /** {@return si la sortie a lieu} */
    public boolean leaving() {
        return leaving;
    }

    /**
     * Décide si la sortie a lieu.
     *
     * @param value vrai pour repartir
     */
    public void setLeaving(boolean value) {
        leaving = value;
    }
}
