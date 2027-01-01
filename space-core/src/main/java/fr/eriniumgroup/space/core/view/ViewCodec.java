package fr.eriniumgroup.space.core.view;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.ToIntFunction;

/**
 * La forme envoyée aux clients. Rien n'en est sauvegardé : serveur et client ont la même version, le canal réseau y
 * veille. Des octets abîmés lèvent {@link UncheckedIOException}.
 */
public final class ViewCodec {
    /** Les deux drapeaux et le nombre de changements. */
    static final int PACKET_HEADER = 6;

    private ViewCodec() {
    }

    /**
     * @param reset   le client oublie tout avant de lire ce paquet
     * @param last    le dernier d'une mise à jour : le client l'applique alors d'un bloc
     * @param changes ce qui change
     */
    public record Packet(boolean reset, boolean last, List<ViewSync.Change> changes) {
    }

    private static <T> T read(byte[] bytes, Wire.Reading<T> reading) {
        try {
            return Wire.read(bytes, reading);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (RuntimeException e) {
            throw new UncheckedIOException(new IOException("unreadable view", e));
        }
    }

    public static byte[] packet(boolean reset, boolean last, List<ViewSync.Change> changes) {
        return Wire.bytes(out -> {
            out.writeBoolean(reset);
            out.writeBoolean(last);
            out.writeInt(changes.size());
            for (ViewSync.Change change : changes) {
                out.writeByte(change.entry().kind().ordinal());
                Wire.text(out, change.entry().id());
                optional(out, Optional.ofNullable(change.value()), Wire::blob);
            }
        });
    }

    public static Packet packet(byte[] bytes) {
        return read(bytes, in -> {
            boolean reset = in.readBoolean();
            boolean last = in.readBoolean();
            int count = count(in);
            List<ViewSync.Change> changes = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                ViewSync.Entry entry = new ViewSync.Entry(ViewSync.Kind.values()[in.readUnsignedByte()],
                        Wire.text(in));
                changes.add(new ViewSync.Change(entry, optional(in, Wire::blob).orElse(null)));
            }
            return new Packet(reset, last, changes);
        });
    }

    public static byte[] encode(ViewData.VesselData vessel, ToIntFunction<Id> lawVersion) {
        return Wire.bytes(out -> {
            Wire.uuid(out, vessel.id());
            Wire.id(out, vessel.type());
            Wire.owner(out, vessel.owner().orElse(null));
            optional(out, vessel.name(), Wire::label);
            optional(out, vessel.state(), (to, state) -> state(to, state, lawVersion));
            out.writeInt(vessel.crew().size());
            for (CrewMember member : vessel.crew()) {
                Wire.uuid(out, member.entity());
                Wire.id(out, member.role());
            }
            Wire.blob(out, vessel.clientData());
            // Triées : les mêmes attaches s'écrivent toujours pareil, sans quoi tout paraîtrait changé.
            Map<String, byte[]> attachments = new TreeMap<>();
            vessel.attachments().forEach((key, data) -> attachments.put(key.toString(), data));
            out.writeInt(attachments.size());
            for (Map.Entry<String, byte[]> attachment : attachments.entrySet()) {
                Wire.text(out, attachment.getKey());
                Wire.blob(out, attachment.getValue());
            }
        });
    }

    public static ViewData.VesselData vessel(byte[] bytes) {
        return read(bytes, in -> {
            var id = Wire.uuid(in);
            Id type = Wire.id(in);
            Optional<Owner> owner = Optional.ofNullable(Wire.owner(in));
            Optional<Label> name = optional(in, Wire::label);
            Optional<VesselState> state = optional(in, ViewCodec::state);
            List<CrewMember> crew = new ArrayList<>();
            for (int i = count(in); i > 0; i--) {
                crew.add(new CrewMember(Wire.uuid(in), Wire.id(in)));
            }
            byte[] clientData = Wire.blob(in);
            Map<Id, byte[]> attachments = new LinkedHashMap<>();
            for (int i = count(in); i > 0; i--) {
                attachments.put(Wire.id(in), Wire.blob(in));
            }
            return new ViewData.VesselData(id, type, owner, name, state, crew, clientData, attachments);
        });
    }

    public static byte[] encode(ViewData.ObjectData object, ToIntFunction<Id> lawVersion) {
        return Wire.bytes(out -> {
            Wire.uuid(out, object.id());
            Wire.id(out, object.type());
            Wire.anchor(out, object.anchor(), lawVersion);
            Wire.owner(out, object.owner().orElse(null));
            out.writeDouble(object.radius());
            out.writeDouble(object.expiresAt());
            Wire.blob(out, object.clientData());
        });
    }

    public static ViewData.ObjectData object(byte[] bytes) {
        return read(bytes, in -> new ViewData.ObjectData(Wire.uuid(in), Wire.id(in), Wire.anchor(in),
                Optional.ofNullable(Wire.owner(in)), in.readDouble(), in.readDouble(), Wire.blob(in)));
    }

    public static byte[] encode(ViewData.RegionData region, ToIntFunction<Id> lawVersion) {
        return Wire.bytes(out -> {
            Wire.uuid(out, region.id());
            Wire.id(out, region.type());
            Wire.id(out, region.dimension());
            out.writeInt(region.boxes().size());
            for (var box : region.boxes()) {
                Wire.box(out, box);
            }
            Wire.owner(out, region.owner().orElse(null));
            Wire.label(out, region.name());
            optional(out, region.anchor(), (to, anchor) -> Wire.anchor(to, anchor, lawVersion));
            Wire.blob(out, region.clientData());
            optional(out, region.miniature(), Wire::blob);
        });
    }

    public static ViewData.RegionData region(byte[] bytes) {
        return read(bytes, in -> {
            var id = Wire.uuid(in);
            Id type = Wire.id(in);
            Id dimension = Wire.id(in);
            var boxes = new ArrayList<fr.eriniumgroup.space.core.coordinates.Box>();
            for (int i = count(in); i > 0; i--) {
                boxes.add(Wire.box(in));
            }
            Optional<Owner> owner = Optional.ofNullable(Wire.owner(in));
            Label name = Wire.label(in);
            Optional<Anchor> anchor = optional(in, Wire::anchor);
            return new ViewData.RegionData(id, type, dimension, boxes, owner, name, anchor, Wire.blob(in),
                    optional(in, Wire::blob));
        });
    }

    public static byte[] encode(ViewData.EventData event, ToIntFunction<Id> lawVersion) {
        return Wire.bytes(out -> {
            Wire.uuid(out, event.id());
            Wire.id(out, event.type());
            out.writeDouble(event.start());
            out.writeDouble(event.end());
            optional(out, event.anchor(), (to, anchor) -> Wire.anchor(to, anchor, lawVersion));
            Wire.blob(out, event.clientData());
        });
    }

    public static ViewData.EventData event(byte[] bytes) {
        return read(bytes, in -> new ViewData.EventData(Wire.uuid(in), Wire.id(in), in.readDouble(), in.readDouble(),
                optional(in, Wire::anchor), Wire.blob(in)));
    }

    public static byte[] encode(ViewData.ZoneData zone, ToIntFunction<Id> lawVersion) {
        return Wire.bytes(out -> {
            Wire.uuid(out, zone.id());
            Wire.id(out, zone.type());
            Wire.owner(out, zone.owner().orElse(null));
            Wire.anchor(out, zone.anchor(), lawVersion);
            Wire.id(out, zone.shape());
            Wire.text(out, zone.shapeParams());
            Wire.blob(out, zone.clientData());
        });
    }

    public static ViewData.ZoneData zone(byte[] bytes) {
        return read(bytes, in -> new ViewData.ZoneData(Wire.uuid(in), Wire.id(in),
                Optional.ofNullable(Wire.owner(in)), Wire.anchor(in), Wire.id(in), Wire.text(in), Wire.blob(in)));
    }

    public static byte[] encode(ViewData.ViewpointData viewpoint, ToIntFunction<Id> lawVersion) {
        return Wire.bytes(out -> {
            optional(out, viewpoint.follows(), (to, ref) -> {
                Wire.id(to, ref.kind());
                Wire.text(to, ref.key());
            });
            optional(out, viewpoint.anchor(), (to, anchor) -> Wire.anchor(to, anchor, lawVersion));
            optional(out, viewpoint.pose(), Wire::pose);
        });
    }

    public static ViewData.ViewpointData viewpoint(byte[] bytes) {
        return read(bytes, in -> new ViewData.ViewpointData(
                optional(in, from -> new Ref(Wire.id(from), Wire.text(from))), optional(in, Wire::anchor),
                optional(in, Wire::pose)));
    }

    public static byte[] encode(ViewData.GroundData ground) {
        return Wire.bytes(out -> {
            Wire.id(out, ground.body());
            out.writeDouble(ground.zeroY());
        });
    }

    public static ViewData.GroundData ground(byte[] bytes) {
        return read(bytes, in -> new ViewData.GroundData(Wire.id(in), in.readDouble()));
    }

    public static byte[] encode(ViewData.IntegrityData integrity) {
        return Wire.bytes(out -> {
            out.writeInt(integrity.components().size());
            for (ViewData.ComponentData component : integrity.components()) {
                Wire.text(out, component.name());
                out.writeDouble(component.points());
                out.writeDouble(component.max());
                out.writeBoolean(component.vital());
                out.writeDouble(component.perSecond());
                out.writeDouble(component.delaySeconds());
                out.writeDouble(component.since());
                out.writeDouble(component.hitAt());
            }
        });
    }

    public static ViewData.IntegrityData integrity(byte[] bytes) {
        return read(bytes, in -> {
            List<ViewData.ComponentData> components = new ArrayList<>();
            for (int left = count(in); left > 0; left--) {
                components.add(new ViewData.ComponentData(Wire.text(in), in.readDouble(), in.readDouble(), in.readBoolean(),
                        in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble()));
            }
            return new ViewData.IntegrityData(components);
        });
    }

    public static byte[] encode(ViewData.RequestData request) {
        return Wire.bytes(out -> {
            out.writeInt(request.number());
            Wire.uuid(out, request.vessel());
            optional(out, request.to(), ViewCodec::destination);
        });
    }

    public static ViewData.RequestData request(byte[] bytes) {
        return read(bytes, in -> new ViewData.RequestData(in.readInt(), Wire.uuid(in),
                optional(in, ViewCodec::destination)));
    }

    public static byte[] encode(ViewData.ReplyData reply, ToIntFunction<Id> lawVersion) {
        return Wire.bytes(out -> {
            out.writeInt(reply.number());
            optional(out, reply.refusal(), Wire::id);
            out.writeInt(reply.entries().size());
            for (ViewData.DestinationData entry : reply.entries()) {
                destination(out, entry.destination());
                Wire.label(out, entry.name());
                optional(out, entry.anchor(), (to, anchor) -> Wire.anchor(to, anchor, lawVersion));
                out.writeDouble(entry.duration());
                Wire.blob(out, entry.data());
            }
        });
    }

    public static ViewData.ReplyData reply(byte[] bytes) {
        return read(bytes, in -> {
            int number = in.readInt();
            Optional<Id> refusal = optional(in, Wire::id);
            List<ViewData.DestinationData> entries = new ArrayList<>();
            for (int i = count(in); i > 0; i--) {
                entries.add(new ViewData.DestinationData(destination(in), Wire.label(in), optional(in, Wire::anchor),
                        in.readDouble(), Wire.blob(in)));
            }
            return new ViewData.ReplyData(number, refusal, entries);
        });
    }

    // Valeurs communes

    @FunctionalInterface
    private interface Put<T> {
        void write(DataOutputStream out, T value) throws IOException;
    }

    private static <T> void optional(DataOutputStream out, Optional<T> value, Put<T> put) throws IOException {
        out.writeBoolean(value.isPresent());
        if (value.isPresent()) {
            put.write(out, value.get());
        }
    }

    private static <T> Optional<T> optional(DataInputStream in, Wire.Reading<T> reading) throws IOException {
        return in.readBoolean() ? Optional.of(reading.read(in)) : Optional.empty();
    }

    /** Un nombre d'éléments : jamais plus que ce qu'il reste à lire. */
    private static int count(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > in.available()) {
            throw new IOException("invalid count " + count);
        }
        return count;
    }

    private static void destination(DataOutputStream out, Destination destination) throws IOException {
        Wire.id(out, destination.type());
        Wire.text(out, destination.key());
    }

    private static Destination destination(DataInputStream in) throws IOException {
        return new Destination(Wire.id(in), Wire.text(in));
    }

    private static void state(DataOutputStream out, VesselState state, ToIntFunction<Id> lawVersion)
            throws IOException {
        if (state instanceof VesselState.Parked parked) {
            out.writeByte(0);
            destination(out, parked.at());
        } else if (state instanceof VesselState.Landed landed) {
            out.writeByte(1);
            Wire.id(out, landed.body());
            Wire.id(out, landed.surface());
            Wire.worldPos(out, landed.at());
        } else if (state instanceof VesselState.Travelling leg) {
            out.writeByte(2);
            optional(out, leg.from(), ViewCodec::destination);
            destination(out, leg.to());
            out.writeDouble(leg.departure());
            out.writeDouble(leg.arrival());
            Wire.pose(out, leg.start());
            Wire.id(out, leg.planner());
            Wire.text(out, leg.params());
            out.writeInt(leg.version());
        } else if (state instanceof VesselState.Free free) {
            out.writeByte(3);
            Wire.anchor(out, free.anchor(), lawVersion);
        } else if (state instanceof VesselState.Custom custom) {
            out.writeByte(6);
            Wire.id(out, custom.type());
            Wire.anchor(out, custom.anchor(), lawVersion);
            Wire.text(out, custom.params());
            out.writeInt(custom.version());
        } else if (state instanceof VesselState.Flying flying) {
            out.writeByte(5);
            Wire.id(out, flying.around().kind());
            Wire.text(out, flying.around().key());
            Wire.vec(out, flying.offset());
            Wire.quat(out, flying.orientation());
            Wire.vec(out, flying.velocity());
            Wire.worldPos(out, flying.at());
        } else {
            out.writeByte(4);
            Wire.pose(out, ((VesselState.Driven) state).pose());
        }
    }

    private static VesselState state(DataInputStream in) throws IOException {
        int tag = in.readUnsignedByte();
        return switch (tag) {
            case 0 -> new VesselState.Parked(destination(in));
            case 1 -> new VesselState.Landed(Wire.id(in), Wire.id(in), Wire.worldPos(in));
            case 2 -> new VesselState.Travelling(optional(in, ViewCodec::destination), destination(in),
                    in.readDouble(), in.readDouble(), Wire.pose(in), Wire.id(in), Wire.text(in), in.readInt());
            case 3 -> new VesselState.Free(Wire.anchor(in));
            case 4 -> new VesselState.Driven(Wire.pose(in));
            case 5 -> new VesselState.Flying(new Ref(Wire.id(in), Wire.text(in)), Wire.vec(in), Wire.quat(in),
                    Wire.vec(in), Wire.worldPos(in));
            case 6 -> new VesselState.Custom(Wire.id(in), Wire.anchor(in), Wire.text(in), in.readInt());
            default -> throw new IOException("unknown vessel state " + tag);
        };
    }
}
