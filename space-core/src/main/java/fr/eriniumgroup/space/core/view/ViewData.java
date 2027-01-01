package fr.eriniumgroup.space.core.view;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Ce qu'un client reçoit de chaque chose. Un champ vide est absent ou caché à ce joueur. Les données d'un mod voyagent
 * en octets : le cœur ne sait pas ce qu'elles disent.
 */
public final class ViewData {
    private ViewData() {
    }

    public record VesselData(UUID id, Id type, Optional<Owner> owner, Optional<Label> name, Optional<VesselState> state,
            List<CrewMember> crew, byte[] clientData, Map<Id, byte[]> attachments) {
    }

    public record ObjectData(UUID id, Id type, Anchor anchor, Optional<Owner> owner, double radius, double expiresAt,
            byte[] clientData) {
    }

    public record RegionData(UUID id, Id type, Id dimension, List<Box> boxes, Optional<Owner> owner, Label name,
            Optional<Anchor> anchor, byte[] clientData, Optional<byte[]> miniature) {
    }

    public record EventData(UUID id, Id type, double start, double end, Optional<Anchor> anchor, byte[] clientData) {
    }

    public record ZoneData(UUID id, Id type, Optional<Owner> owner, Anchor anchor, Id shape, String shapeParams,
            byte[] clientData) {
    }

    /**
     * L'astre sur la surface duquel est le joueur, et le Y de son monde à l'altitude zéro : le serveur seul connaît le
     * niveau de la mer d'un monde.
     */
    public record GroundData(Id body, double zeroY) {
    }

    /** Les points d'une chose, tels qu'ils ont été écrits : sa recharge ne change rien ici, le client la calcule. */
    public record IntegrityData(List<ComponentData> components) {
    }

    /**
     * Un composant.
     *
     * @param points ce qu'il avait à {@code since}, sur son maximum d'aujourd'hui
     * @param since  l'heure d'univers où ses points ont été écrits
     * @param hitAt  l'heure d'univers de son dernier coup, {@code -Infinity} s'il n'en a pas reçu depuis qu'il est entier
     */
    public record ComponentData(String name, double points, double max, boolean vital, double perSecond, double delaySeconds,
            double since, double hitAt) {
    }

    /** Une demande d'un client : les destinations d'un véhicule, ou un départ vers {@code to}. */
    public record RequestData(int number, UUID vessel, Optional<Destination> to) {
    }

    /** La réponse à la demande {@code number} ; un refus donne sa raison et rien d'autre. */
    public record ReplyData(int number, Optional<Id> refusal, List<DestinationData> entries) {
    }

    public record DestinationData(Destination destination, Label name, Optional<Anchor> anchor, double duration,
            byte[] data) {
    }

    /** D'où le joueur regarde : une chose qu'il suit, ou une pose donnée par le serveur. */
    public record ViewpointData(Optional<Ref> follows, Optional<Anchor> anchor, Optional<Pose> pose) {
        public static ViewpointData following(Ref ref) {
            return new ViewpointData(Optional.of(ref), Optional.empty(), Optional.empty());
        }

        public static ViewpointData following(Anchor anchor) {
            return new ViewpointData(Optional.empty(), Optional.of(anchor), Optional.empty());
        }

        public static ViewpointData at(Pose pose) {
            return new ViewpointData(Optional.empty(), Optional.empty(), Optional.of(pose));
        }
    }
}
