package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.BodySeat;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.Cancelable;

/** Ce qui arrive aux sièges du corps d'un véhicule. La descente du véhicule elle-même est {@link VesselLeaveEvent}. */
public abstract class VesselSeatEvent extends VesselEvent {

    private final Entity entity;
    private final BodySeat seat;
    private final Id role;

    private VesselSeatEvent(Vessel vessel, Entity entity, BodySeat seat, Id role) {
        super(vessel);
        this.entity = Objects.requireNonNull(entity, "entity");
        this.seat = Objects.requireNonNull(seat, "seat");
        this.role = Objects.requireNonNull(role, "role");
    }

    /** {@return l'entité} */
    public Entity entity() {
        return entity;
    }

    /** {@return le siège} */
    public BodySeat seat() {
        return seat;
    }

    /** {@return le poste qu'elle y a ou y aurait} */
    public Id role() {
        return role;
    }

    /** Elle va s'asseoir là, ou y changer de siège. L'annuler l'en empêche. */
    @Cancelable
    public static class Enter extends VesselSeatEvent {
        private final BodySeat previous;

        /**
         * Construit par le moteur.
         *
         * @param vessel   le véhicule
         * @param entity   l'entité
         * @param seat     le siège visé
         * @param role     le poste qu'elle y aurait
         * @param previous le siège qu'elle quitte pour celui-ci, {@code null} si elle n'était pas assise
         */
        public Enter(Vessel vessel, Entity entity, BodySeat seat, Id role, @Nullable BodySeat previous) {
            super(vessel, entity, seat, role);
            this.previous = previous;
        }

        /** {@return le siège qu'elle quitte pour celui-ci, vide si elle n'était pas assise} */
        public Optional<BodySeat> previous() {
            return Optional.ofNullable(previous);
        }
    }

    /** Elle est assise là, moteur compris quand c'est lui qui l'assoit. */
    public static class Entered extends VesselSeatEvent {
        private final BodySeat previous;

        /**
         * Construit par le moteur.
         *
         * @param vessel   le véhicule
         * @param entity   l'entité
         * @param seat     son siège
         * @param role     son poste
         * @param previous le siège qu'elle a quitté pour celui-ci, {@code null} si elle n'était pas assise
         */
        public Entered(Vessel vessel, Entity entity, BodySeat seat, Id role, @Nullable BodySeat previous) {
            super(vessel, entity, seat, role);
            this.previous = previous;
        }

        /** {@return le siège qu'elle a quitté pour celui-ci, vide si elle n'était pas assise} */
        public Optional<BodySeat> previous() {
            return Optional.ofNullable(previous);
        }
    }

    /**
     * Un joueur essaie de se lever. L'annuler le garde assis. La descente peut encore ne pas avoir lieu (pas de place
     * autour) et l'événement revenir tant qu'il essaie : {@link VesselLeaveEvent} dit la descente faite.
     */
    @Cancelable
    public static class Leave extends VesselSeatEvent {

        /**
         * Construit par le moteur.
         *
         * @param vessel le véhicule
         * @param entity l'entité
         * @param seat   son siège
         * @param role   son poste
         */
        public Leave(Vessel vessel, Entity entity, BodySeat seat, Id role) {
            super(vessel, entity, seat, role);
        }
    }
}
