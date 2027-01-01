package fr.eriniumgroup.space.core.view;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ViewCodecTest {
    private static final Id HOME = new Id("test", "home");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000007");
    private static final Pose POSE = new Pose(SpacePos.origin(new Id("test", "system")).plus(new Vec3d(1, 2, 3)),
            Quat.IDENTITY, new Vec3d(4, 5, 6), Vec3d.ZERO);
    private static final Anchor ANCHOR = new Anchor(Ref.body(HOME), new Motion(new Id("test", "law"), "{}", 2));

    private static ViewData.VesselData vessel(VesselState state) {
        return new ViewData.VesselData(ID, new Id("test", "vessel"), Optional.of(Owner.player(ID)),
                Optional.of(Label.literal("name")), Optional.ofNullable(state),
                List.of(new CrewMember(ID, new Id("test", "pilot"))), new byte[] {1, 2},
                Map.of(new Id("test", "tank"), new byte[] {3}));
    }

    @Test
    void everyVesselStateSurvivesTheWire() {
        Destination orbit = Destination.orbit(HOME);
        List<VesselState> states = List.of(new VesselState.Parked(orbit),
                new VesselState.Landed(HOME, new Id("test", "ground"),
                        new WorldPos(new Id("minecraft", "overworld"), new Vec3d(1, 2, 3), Quat.IDENTITY)),
                new VesselState.Travelling(Optional.of(orbit), Destination.vessel(ID), 10, 20, POSE,
                        new Id("test", "planner"), "{\"a\":1}", 3),
                new VesselState.Travelling(Optional.empty(), orbit, 10, 20, POSE, new Id("test", "planner"), "{}", 0),
                new VesselState.Free(ANCHOR), new VesselState.Driven(POSE),
                new VesselState.Custom(new Id("test", "captured"), ANCHOR, "{}", 4),
                new VesselState.Flying(Ref.body(HOME), new Vec3d(1, 2, 3), new Quat(0, 1, 0, 0), new Vec3d(4, 5, 6),
                        new WorldPos(new Id("test", "flight"), new Vec3d(7, 8, 9), Quat.IDENTITY)));
        for (VesselState state : states) {
            ViewData.VesselData read = ViewCodec.vessel(ViewCodec.encode(vessel(state), law -> 9));
            assertEquals(Optional.of(state), read.state());
            assertEquals(vessel(state).owner(), read.owner());
            assertEquals(vessel(state).name(), read.name());
            assertEquals(vessel(state).crew(), read.crew());
            assertArrayEquals(new byte[] {1, 2}, read.clientData());
            assertArrayEquals(new byte[] {3}, read.attachments().get(new Id("test", "tank")));
        }
    }

    @Test
    void thePointsOfAThingSurviveTheWire() {
        ViewData.IntegrityData points = new ViewData.IntegrityData(List.of(
                new ViewData.ComponentData("hull", 61.5, 100, true, 0, 0, 12, 12),
                new ViewData.ComponentData("shield", 50, 50, false, 2.5, 8, 0, Double.NEGATIVE_INFINITY)));
        assertEquals(points, ViewCodec.integrity(ViewCodec.encode(points)));
    }

    @Test
    void whatIsHiddenStaysEmpty() {
        ViewData.VesselData hidden = new ViewData.VesselData(ID, new Id("test", "vessel"), Optional.empty(), Optional.empty(),
                Optional.empty(), List.of(), new byte[0], Map.of());
        ViewData.VesselData read = ViewCodec.vessel(ViewCodec.encode(hidden, law -> 0));
        assertEquals(Optional.empty(), read.owner());
        assertEquals(Optional.empty(), read.name());
        assertEquals(Optional.empty(), read.state());
    }

    @Test
    void anEqualViewIsWrittenTheSameWay() {
        // La différence envoyée au client se décide sur les octets : l'ordre d'une table ne doit pas y compter.
        Map<Id, byte[]> one = new java.util.LinkedHashMap<>();
        one.put(new Id("test", "a"), new byte[] {1});
        one.put(new Id("test", "b"), new byte[] {2});
        Map<Id, byte[]> other = new java.util.LinkedHashMap<>();
        other.put(new Id("test", "b"), new byte[] {2});
        other.put(new Id("test", "a"), new byte[] {1});
        ViewData.VesselData base = vessel(null);
        assertArrayEquals(
                ViewCodec.encode(new ViewData.VesselData(base.id(), base.type(), base.owner(), base.name(), base.state(),
                        base.crew(), base.clientData(), one), law -> 0),
                ViewCodec.encode(new ViewData.VesselData(base.id(), base.type(), base.owner(), base.name(), base.state(),
                        base.crew(), base.clientData(), other), law -> 0));
    }

    @Test
    void objectsRegionsEventsAndViewpointsSurviveTheWire() {
        ViewData.ObjectData object = new ViewData.ObjectData(ID, new Id("test", "rock"), ANCHOR, Optional.empty(), 2.5,
                Double.POSITIVE_INFINITY, new byte[] {4});
        ViewData.ObjectData objectRead = ViewCodec.object(ViewCodec.encode(object, law -> 9));
        assertEquals(object.anchor(), objectRead.anchor());
        assertEquals(object.radius(), objectRead.radius());
        assertEquals(object.expiresAt(), objectRead.expiresAt());

        ViewData.RegionData region = new ViewData.RegionData(ID, new Id("test", "claim"), HOME,
                List.of(new Box(1, 2, 3, 4, 5, 6)), Optional.of(Owner.player(ID)), Label.literal("claim"),
                Optional.of(ANCHOR), new byte[0], Optional.of(new byte[] {4, 0, 0, 0}));
        ViewData.RegionData regionRead = ViewCodec.region(ViewCodec.encode(region, law -> 9));
        assertEquals(region.boxes(), regionRead.boxes());
        assertEquals(region.anchor(), regionRead.anchor());
        assertArrayEquals(region.miniature().orElseThrow(), regionRead.miniature().orElseThrow());

        ViewData.EventData event = new ViewData.EventData(ID, new Id("test", "storm"), 1, 2, Optional.empty(), new byte[] {5});
        ViewData.EventData eventRead = ViewCodec.event(ViewCodec.encode(event, law -> 9));
        assertEquals(Optional.empty(), eventRead.anchor());
        assertEquals(2, eventRead.end());

        ViewData.ZoneData zone = new ViewData.ZoneData(ID, new Id("test", "belt"), Optional.of(Owner.player(ID)), ANCHOR,
                new Id("eriniumspace", "sphere"), "{\"radius\":5.0}", new byte[] {6});
        ViewData.ZoneData zoneRead = ViewCodec.zone(ViewCodec.encode(zone, law -> 9));
        assertEquals(zone.owner(), zoneRead.owner());
        assertEquals(zone.anchor(), zoneRead.anchor());
        assertEquals(zone.shapeParams(), zoneRead.shapeParams());
        assertArrayEquals(zone.clientData(), zoneRead.clientData());

        assertEquals(Optional.of(Ref.body(HOME)),
                ViewCodec.viewpoint(ViewCodec.encode(ViewData.ViewpointData.following(Ref.body(HOME)), law -> 0)).follows());
        ViewData.ViewpointData fixed = ViewCodec.viewpoint(ViewCodec.encode(ViewData.ViewpointData.at(POSE), law -> 0));
        assertEquals(Optional.of(POSE), fixed.pose());
        assertEquals(Optional.empty(), fixed.follows());
    }

    @Test
    void aMotionWrittenAsCurrentGetsItsNumber() {
        ViewData.ObjectData object = new ViewData.ObjectData(ID, new Id("test", "rock"),
                new Anchor(Ref.body(HOME), new Motion(new Id("test", "law"), "{}", Motion.CURRENT)), Optional.empty(),
                1, 1, new byte[0]);
        assertEquals(9, ViewCodec.object(ViewCodec.encode(object, law -> 9)).anchor().motion().version());
    }

    @Test
    void aPacketSaysWhetherItStartsAndEndsAnUpdate() {
        List<ViewSync.Change> changes = List.of(
                new ViewSync.Change(new ViewSync.Entry(ViewSync.Kind.VESSEL, "a"), new byte[] {1}),
                new ViewSync.Change(new ViewSync.Entry(ViewSync.Kind.EVENT, "b"), null));
        ViewCodec.Packet packet = ViewCodec.packet(ViewCodec.packet(true, false, changes));
        assertEquals(true, packet.reset());
        assertEquals(false, packet.last());
        assertArrayEquals(new byte[] {1}, packet.changes().get(0).value());
        assertNull(packet.changes().get(1).value());
    }

    @Test
    void requestsAndRepliesSurviveTheWire() {
        ViewData.RequestData list = ViewCodec.request(ViewCodec.encode(
                new ViewData.RequestData(3, ID, Optional.empty())));
        assertEquals(Optional.empty(), list.to());
        ViewData.RequestData go = ViewCodec.request(ViewCodec.encode(
                new ViewData.RequestData(4, ID, Optional.of(Destination.orbit(HOME)))));
        assertEquals(Optional.of(Destination.orbit(HOME)), go.to());
        assertEquals(4, go.number());

        ViewData.ReplyData reply = ViewCodec.reply(ViewCodec.encode(new ViewData.ReplyData(3, Optional.empty(),
                List.of(new ViewData.DestinationData(Destination.orbit(HOME), Label.literal("home"),
                        Optional.of(ANCHOR), 12, new byte[] {1}))), law -> 9));
        assertEquals(Destination.orbit(HOME), reply.entries().get(0).destination());
        assertEquals(Optional.of(ANCHOR), reply.entries().get(0).anchor());
        assertEquals(12, reply.entries().get(0).duration());
        assertEquals(Optional.of(new Id("test", "no")), ViewCodec.reply(ViewCodec.encode(
                new ViewData.ReplyData(5, Optional.of(new Id("test", "no")), List.of()), law -> 9)).refusal());
    }

    @Test
    void theGroundOfAPlayerSurvivesTheWire() {
        ViewData.GroundData ground = new ViewData.GroundData(HOME, -63.5);

        assertEquals(ground, ViewCodec.ground(ViewCodec.encode(ground)));
    }

    @Test
    void damagedBytesAreRefused() {
        assertThrows(java.io.UncheckedIOException.class, () -> ViewCodec.vessel(new byte[] {1, 2, 3}));
    }
}
