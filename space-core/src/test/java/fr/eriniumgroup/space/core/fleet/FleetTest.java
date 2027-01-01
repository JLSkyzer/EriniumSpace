package fr.eriniumgroup.space.core.fleet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FleetTest {
    private static final Id SHIP = Id.parse("t:ship");
    private static final Id HOME = Id.parse("t:home");
    private static final Id SURFACE = Id.parse("t:ground");
    private static final Owner ALICE = Owner.player(new UUID(1, 1));

    @TempDir
    Path directory;

    /** Des clés à la version {@code version}, converties en ajoutant « /v » ; « broken » ne se convertit pas. */
    private static Fleet.SaveRules rules(int version) {
        return new Fleet.SaveRules() {
            @Override
            public int keyVersion(Id type) {
                return type.equals(Id.parse("t:beacon")) ? version : type.namespace().equals("eriniumspace") ? 0 : -1;
            }

            @Override
            public String upgradeKey(Id type, String key, int from) {
                if (key.equals("broken")) {
                    throw new IllegalStateException("cannot read");
                }
                return key + "/v";
            }

            @Override
            public int motionVersion(Id law) {
                return 0;
            }
        };
    }

    private CachedStore store() throws IOException {
        return new CachedStore(RecordBackend.open(directory), Runnable::run);
    }

    private static FleetVessel ship(Owner owner, VesselState state) {
        return FleetVessel.create(UUID.randomUUID(), SHIP, owner, Label.literal("Ship"), state, Blob.EMPTY);
    }

    private static VesselState parked() {
        return new VesselState.Parked(Destination.orbit(HOME));
    }

    private static Refused.Reason refusal(org.junit.jupiter.api.function.Executable action) {
        return assertThrows(Refused.class, action).reason();
    }

    @Test
    void anOwnerHasSeveralVesselsUpToTheLimit() throws IOException {
        Fleet fleet = new Fleet(store(), rules(0));
        fleet.add(ship(ALICE, parked()), 2);
        fleet.add(ship(ALICE, parked()), 2);
        assertEquals(2, fleet.ownedBy(ALICE).size());
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> fleet.add(ship(ALICE, parked()), 2)));
        assertEquals(2, fleet.all().size());
        // Sans propriétaire, pas de limite ; négative, pas de limite non plus ; zéro, plus aucun.
        fleet.add(ship(null, parked()), 1);
        fleet.add(ship(null, parked()), 1);
        fleet.add(ship(ALICE, parked()), -1);
        assertEquals(3, fleet.ownedBy(ALICE).size());
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> fleet.add(ship(Owner.team("crew"), parked()), 0)));
    }

    @Test
    void everythingSurvivesAReopening() throws IOException {
        SpacePos at = new SpacePos(Id.parse("t:sol"), 10, -20, 30, 0.5, 0.25, 0);
        Pose pose = new Pose(at, new Quat(0, 1, 0, 0), new Vec3d(1, 2, 3), Vec3d.ZERO);
        List<VesselState> states = List.of(parked(),
                new VesselState.Landed(HOME, SURFACE, new WorldPos(Id.parse("minecraft:overworld"),
                        new Vec3d(1.5, 100, -2), Quat.IDENTITY)),
                new VesselState.Travelling(Optional.of(Destination.orbit(HOME)),
                        Destination.surface(HOME, SURFACE, 4, -5), 10, 70, pose, Id.parse("t:hop"), "{\"a\":1}", 3),
                new VesselState.Free(new Anchor(Ref.body(HOME), Motion.fixed(1, 2, 3))),
                new VesselState.Driven(pose),
                new VesselState.Custom(Id.parse("t:wrecked"), new Anchor(Ref.body(HOME), Motion.fixed(4, 5, 6)), "{\"by\":1}", 2));
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID pilot = new UUID(2, 2);
        List<FleetVessel> saved = states.stream().map(state -> {
            FleetVessel vessel = ship(ALICE, state).withData(new Blob(2, new byte[] {1, 2}))
                    .withAttachments(Map.of(Id.parse("t:tank"), new Blob(1, new byte[] {9})));
            fleet.add(vessel, -1);
            return vessel;
        }).toList();
        assertTrue(fleet.board(saved.get(0).id(), pilot, CrewMember.PILOT, 4));
        store.flush();

        Fleet again = new Fleet(store(), rules(0));
        assertEquals(List.of(), again.problems());
        for (int i = 0; i < states.size(); i++) {
            FleetVessel back = again.get(saved.get(i).id()).orElseThrow();
            // Un mouvement « à la version actuelle » revient avec le numéro de sa loi.
            VesselState expected = states.get(i) instanceof VesselState.Free
                    ? new VesselState.Free(new Anchor(Ref.body(HOME),
                            new Motion(Motion.FIXED, Motion.fixed(1, 2, 3).params(), 0)))
                    : states.get(i);
            if (states.get(i) instanceof VesselState.Custom custom) {
                expected = new VesselState.Custom(custom.type(), new Anchor(Ref.body(HOME),
                        new Motion(Motion.FIXED, Motion.fixed(4, 5, 6).params(), 0)), custom.params(), custom.version());
            }
            assertEquals(expected, back.state());
            assertEquals(SHIP, back.type());
            assertEquals(Optional.of(ALICE), back.ownerIfAny());
            assertEquals(new Blob(2, new byte[] {1, 2}), back.data());
            assertArrayEquals(new byte[] {9}, back.attachments().get(Id.parse("t:tank")).bytes());
        }
        assertEquals(List.of(new CrewMember(pilot, CrewMember.PILOT)), again.get(saved.get(0).id()).orElseThrow().crew());
        assertEquals(Optional.of(saved.get(0).id()), again.vesselOf(pilot).map(FleetVessel::id));
    }

    @Test
    void aRecordFromANewerEngineIsLeftAlone() throws IOException {
        CachedStore store = store();
        Key key = new Key("fleet", "0", new UUID(0, 1).toString());
        byte[] future = ByteBuffer.allocate(4).putInt(99).array();
        store.commit(new Transaction().put(key, future));
        store.flush();

        CachedStore reopened = store();
        Fleet fleet = new Fleet(reopened, rules(0));
        assertTrue(fleet.all().isEmpty());
        assertEquals(1, fleet.problems().size());
        fleet.add(ship(ALICE, parked()), -1);
        reopened.flush();
        assertArrayEquals(future, store().get(key).orElseThrow());
        // Un passage illisible promettait peut-être un lieu : il compte ; un corps écarté, non.
        reopened.commit(new Transaction().put(new Key("fleet_passages", "0", new UUID(0, 7).toString()), future));
        reopened.commit(new Transaction().put(new Key("fleet_convoys", "0", new UUID(0, 7).toString()), future));
        assertEquals(1, fleet.unreadable());
        assertEquals(2, new Fleet(reopened, rules(0)).unreadable());
    }

    @Test
    void destinationKeysFollowTheirTypeAndAreNeverDowngraded() throws IOException {
        Id beacon = Id.parse("t:beacon");
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(1));
        FleetVessel fine = ship(ALICE, new VesselState.Parked(new Destination(beacon, "a")));
        FleetVessel broken = ship(ALICE, new VesselState.Parked(new Destination(beacon, "broken")));
        fleet.add(fine, -1);
        fleet.add(broken, -1);
        store.flush();

        // Le mod passe à la version 2 : « a » se convertit, « broken » reste tel quel et ne mène plus nulle part.
        CachedStore second = store();
        Fleet upgraded = new Fleet(second, rules(2));
        assertEquals(new VesselState.Parked(new Destination(beacon, "a/v")), upgraded.get(fine.id()).orElseThrow().state());
        assertFalse(upgraded.get(fine.id()).orElseThrow().unreadable(new Destination(beacon, "a/v")));
        FleetVessel kept = upgraded.get(broken.id()).orElseThrow();
        assertTrue(kept.unreadable(new Destination(beacon, "broken")));
        // Réécrit pour autre chose, sa clé garde sa version d'origine.
        upgraded.update(kept.withName(Label.literal("Renamed")));
        upgraded.update(upgraded.get(fine.id()).orElseThrow().withName(Label.literal("Saved at 2")));
        second.flush();

        // Retour à la version 1 : « a/v », écrit par la version 2, n'est ni converti ni réécrit.
        CachedStore third = store();
        Fleet older = new Fleet(third, rules(1));
        assertTrue(older.get(fine.id()).orElseThrow().unreadable(new Destination(beacon, "a/v")));
        older.update(older.get(fine.id()).orElseThrow().withName(Label.literal("Saved at 1")));
        third.flush();
        assertFalse(new Fleet(store(), rules(2)).get(fine.id()).orElseThrow().unreadable(new Destination(beacon, "a/v")));
    }

    /** Un passage dont un lieu ne se lit pas promet on ne sait quoi : il compte parmi les illisibles tant qu'il dure. */
    @Test
    void aPassageToAPlaceItCannotReadCountsUntilItEnds() throws IOException {
        VesselState gate = new VesselState.Parked(new Destination(Id.parse("t:beacon"), "a"));
        Id from = Id.parse("minecraft:overworld");
        WorldPos at = new WorldPos(Id.parse("t:zone"), Vec3d.ZERO, Quat.IDENTITY);
        CachedStore store = store();
        Fleet newer = new Fleet(store, rules(2));
        FleetVessel leaving = newer.add(ship(ALICE, parked()), -1);
        FleetVessel arriving = newer.add(ship(ALICE, parked()), -1);
        FleetVessel fine = newer.add(ship(ALICE, parked()), -1);
        FleetVessel again = newer.add(ship(ALICE, parked()), -1);
        newer.note(leaving.id(), new Passage(gate, parked(), from, at, Map.of()));
        newer.note(arriving.id(), new Passage(parked(), gate, from, at, Map.of()));
        newer.note(fine.id(), new Passage(parked(), parked(), from, at, Map.of()));
        newer.note(again.id(), new Passage(gate, gate, from, at, Map.of()));
        assertEquals(0, newer.unreadable());
        store.flush();

        CachedStore second = store();
        Fleet older = new Fleet(second, rules(1));
        assertEquals(4, older.passages().size());
        assertEquals(3, older.unreadable(), "one per passage, however many places");
        assertThrows(IllegalStateException.class, () -> second.batch(false, () -> {
            older.clearPassage(leaving.id());
            throw new IllegalStateException("a batch that breaks");
        }));
        assertEquals(3, older.unreadable(), "after a rollback");
        older.clearPassage(leaving.id());
        assertEquals(2, older.unreadable());
        older.remove(arriving.id());
        assertEquals(1, older.unreadable());
        older.note(again.id(), new Passage(parked(), parked(), from, at, Map.of()));
        assertEquals(0, older.unreadable(), "noted again, with places it can read");
        assertEquals(0, new Fleet(second, rules(1)).unreadable());
    }

    @Test
    void crewIsBoundedAndAnEntityIsAboardOnlyOneVessel() throws IOException {
        Fleet fleet = new Fleet(store(), rules(0));
        FleetVessel one = fleet.add(ship(ALICE, parked()), -1);
        FleetVessel two = fleet.add(ship(ALICE, parked()), -1);
        UUID a = new UUID(3, 1);
        UUID b = new UUID(3, 2);
        assertTrue(fleet.board(one.id(), a, CrewMember.PILOT, 1));
        assertFalse(fleet.board(one.id(), b, CrewMember.PASSENGER, 1), "beyond the capacity");
        assertFalse(fleet.board(two.id(), a, CrewMember.PILOT, 4), "aboard another vessel");
        assertTrue(fleet.board(one.id(), a, CrewMember.PASSENGER, 1), "changing role needs no free seat");
        assertEquals(List.of(new CrewMember(a, CrewMember.PASSENGER)), fleet.get(one.id()).orElseThrow().crew());
        assertFalse(fleet.leave(one.id(), b));
        assertTrue(fleet.leave(one.id(), a));
        assertTrue(fleet.vesselOf(a).isEmpty());
        assertTrue(fleet.board(two.id(), a, CrewMember.PILOT, 1));
        fleet.remove(two.id());
        assertTrue(fleet.vesselOf(a).isEmpty());
    }

    @Test
    void newerDataIsRefusedNotReplaced() {
        Blob newer = new Blob(5, new byte[] {1});
        assertEquals(Refused.Reason.NEWER_DATA, refusal(() -> newer.replacedBy(new byte[] {2}, 4)));
        assertEquals(new Blob(5, new byte[] {2}), newer.replacedBy(new byte[] {2}, 5));
    }

    @Test
    void onlyAVesselAtRestCanBeDriven() throws IOException {
        Fleet fleet = new Fleet(store(), rules(0));
        Pose pose = Pose.at(SpacePos.origin(Id.parse("t:sol")));
        FleetVessel parked = fleet.add(ship(ALICE, parked()), -1);
        fleet.drive(parked.id(), pose);
        fleet.drive(parked.id(), pose);
        assertEquals(new VesselState.Driven(pose), fleet.get(parked.id()).orElseThrow().state());
        FleetVessel travelling = fleet.add(ship(ALICE, new VesselState.Travelling(Optional.empty(),
                Destination.orbit(HOME), 0, 60, pose, Id.parse("eriniumspace:direct"), "{}", 0)), -1);
        assertEquals(Refused.Reason.BUSY, refusal(() -> fleet.drive(travelling.id(), pose)));
        FleetVessel landed = fleet.add(ship(ALICE, new VesselState.Landed(HOME, SURFACE,
                new WorldPos(Id.parse("minecraft:overworld"), Vec3d.ZERO, Quat.IDENTITY))), -1);
        assertEquals(Refused.Reason.BUSY, refusal(() -> fleet.drive(landed.id(), pose)));
        assertEquals(List.of(travelling.id()), fleet.due(60).stream().map(FleetVessel::id).toList());
        assertTrue(fleet.due(59).isEmpty());
    }

    private static final Id ZONE = Id.parse("t:flight");

    private static VesselState flying() {
        return new VesselState.Flying(Ref.body(HOME), new Vec3d(1_000, -20, 0.5), new Quat(0, 1, 0, 0),
                new Vec3d(4, 5, 6), new WorldPos(ZONE, new Vec3d(10, 128, -3), Quat.IDENTITY));
    }

    private static Embodiment link(boolean wrecked) {
        return new Embodiment(Id.parse("t:axion"), new UUID(7, 7),
                new WorldPos(ZONE, new Vec3d(1.5, 2, 3), new Quat(0, 0, 1, 0)), wrecked);
    }

    @Test
    void aVesselInFlightAndItsBodyLinkSurviveAReopening() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        FleetVessel inFlight = fleet.add(ship(ALICE, flying()).withBody(link(false)), -1);
        Embodiment unkeyed = new Embodiment(Id.parse("t:other"), null, link(false).at(), true);
        FleetVessel wreck = fleet.add(ship(ALICE, parked()).withBody(unkeyed), -1);
        FleetVessel bare = fleet.add(ship(ALICE, parked()), -1);
        store.flush();

        Fleet again = new Fleet(store(), rules(0));
        assertEquals(List.of(), again.problems());
        assertEquals(flying(), again.get(inFlight.id()).orElseThrow().state());
        assertEquals(Optional.of(link(false)), again.get(inFlight.id()).orElseThrow().bodyLink());
        assertEquals(Optional.of(unkeyed), again.get(wreck.id()).orElseThrow().bodyLink());
        assertEquals(Optional.empty(), again.get(bare.id()).orElseThrow().bodyLink());
        // Une autre modification ne perd pas le lien.
        again.update(again.get(inFlight.id()).orElseThrow().withName(Label.literal("renamed")));
        assertEquals(Optional.of(link(false)), again.get(inFlight.id()).orElseThrow().bodyLink());
    }

    @Test
    void aVesselInFlightOrWithABodyCannotBeDriven() throws IOException {
        Fleet fleet = new Fleet(store(), rules(0));
        Pose pose = Pose.at(SpacePos.origin(Id.parse("t:sol")));
        FleetVessel inFlight = fleet.add(ship(ALICE, flying()), -1);
        assertEquals(Refused.Reason.BUSY, refusal(() -> fleet.drive(inFlight.id(), pose)));
        FleetVessel embodied = fleet.add(ship(ALICE, parked()).withBody(link(false)), -1);
        assertEquals(Refused.Reason.BUSY, refusal(() -> fleet.drive(embodied.id(), pose)));
        assertEquals(parked(), fleet.get(embodied.id()).orElseThrow().state());
    }

    /** Le corps d'une épave ne dit plus où elle est : un mod peut la faire dériver ou la remorquer. */
    @Test
    void aWreckCanStillBeDriven() throws IOException {
        Fleet fleet = new Fleet(store(), rules(0));
        Pose pose = Pose.at(SpacePos.origin(Id.parse("t:sol")));
        FleetVessel wreck = fleet.add(ship(ALICE, parked()).withBody(link(true)), -1);
        assertEquals(new VesselState.Driven(pose), fleet.drive(wreck.id(), pose).state());
        assertEquals(Optional.of(link(true)), fleet.get(wreck.id()).orElseThrow().bodyLink(), "still a wreck");
    }

    @Test
    void theBodyOfARemovedVesselIsRememberedAsAbandoned() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        FleetVessel embodied = fleet.add(ship(ALICE, parked()).withBody(link(false)), -1);
        UUID key = link(false).key();
        assertFalse(fleet.abandoned(key));
        fleet.remove(embodied.id());
        assertTrue(fleet.abandoned(key));
        store.flush();
        Fleet again = new Fleet(store(), rules(0));
        assertTrue(again.abandoned(key), "forgotten after a restart");
        assertEquals(List.of(), again.problems());
        assertTrue(again.all().isEmpty());
    }

    private static final Id HELD = Id.parse("t:held");

    @Test
    void theBodyOfARemovedWreckStaysAndItsPlaceIsKnown() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        Embodiment unkeyed = new Embodiment(Id.parse("t:other"), null, link(true).at(), true);
        FleetVessel keyed = fleet.add(ship(ALICE, parked()).withBody(link(true)), -1);
        FleetVessel bare = fleet.add(ship(ALICE, parked()).withBody(unkeyed), -1);
        FleetVessel empty = fleet.add(ship(ALICE, parked()).withBody(Embodiment.NOTHING_LEFT), -1);
        assertEquals(Map.of(), fleet.strays(), "a wreck still knows its craft");
        List.of(keyed, bare, empty).forEach(wreck -> fleet.remove(wreck.id()));
        assertFalse(fleet.abandoned(link(true).key()), "the craft of a removed wreck is one to remove");
        // Un corps sans clé se reconnaît à son véhicule.
        Map<UUID, Stray> left = Map.of(link(true).key(), new Stray(link(true).at(), null), bare.id(),
                new Stray(unkeyed.at(), null));
        assertEquals(left, fleet.strays());
        store.flush();
        Fleet again = new Fleet(store(), rules(0));
        assertEquals(left, again.strays(), "after a restart");
        assertEquals(List.of(), again.problems());
    }

    @Test
    void aBodyPutAsideIsRememberedUntilItIsDestroyed() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        Stray held = new Stray(link(false).at(), HELD);
        fleet.putAside(key, held);
        assertFalse(fleet.abandoned(key), "a body that is held is never one to remove");
        Stray moved = held.moved(new WorldPos(ZONE, new Vec3d(9, 9, 9), Quat.IDENTITY));
        assertEquals(HELD, moved.heldBy());
        fleet.putAside(key, moved);
        store.flush();
        Fleet again = new Fleet(store(), rules(0));
        assertEquals(Optional.of(moved), again.stray(key), "after a restart");
        again.forget(key);
        assertEquals(Map.of(), again.strays());
        again.forget(key);
    }

    @Test
    void aBodyAVesselHasIsNoStrayAndIsNotToBeRemoved() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        fleet.putAside(key, new Stray(link(false).at(), HELD));
        FleetVessel taker = fleet.add(ship(ALICE, parked()), -1);
        assertEquals(1, fleet.strays().size());
        fleet.update(taker.withBody(link(false)));
        assertEquals(Map.of(), fleet.strays(), "it is a stray, and somebody has it");
        fleet.remove(taker.id());
        assertTrue(fleet.abandoned(key));
        FleetVessel next = fleet.add(ship(ALICE, parked()).withBody(link(false)), -1);
        assertFalse(fleet.abandoned(key), "it is to be removed, and somebody has it");
        fleet.remove(fleet.update(next.withBody(link(true))).id());
        store.flush();
        Fleet again = new Fleet(store(), rules(0));
        assertFalse(again.abandoned(key), "it is to be removed again after a restart");
        assertEquals(Optional.of(new Stray(link(true).at(), null)), again.stray(key));
    }

    /** Deux fiches saines nomment le même corps : celle qui s'en va ne l'emporte pas, il est à l'autre. */
    @Test
    void aBodyAnotherVesselHasIsNotToBeRemovedWithTheFirst() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        for (Embodiment shared : List.of(link(false), link(true))) {
            FleetVessel first = fleet.add(ship(ALICE, parked()).withBody(shared), -1);
            FleetVessel other = fleet.add(ship(ALICE, parked()).withBody(link(false)), -1);
            fleet.remove(first.id());
            assertFalse(fleet.abandoned(key), "it is to be removed, and somebody has it");
            assertEquals(Map.of(), fleet.strays(), "it is a stray, and somebody has it");
            fleet.remove(other.id());
            assertTrue(fleet.abandoned(key), "the last one that has it takes it away");
        }
        store.flush();
        assertTrue(new Fleet(store(), rules(0)).abandoned(key), "after a restart");
    }

    /** L'engin d'un véhicule retiré n'est à retirer que là où il était : ailleurs, c'est un second exemplaire. */
    @Test
    void theBodyOfARemovedVesselIsOnlyToBeRemovedWhereItWas() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        Id away = Id.parse("t:other");
        FleetVessel embodied = fleet.add(ship(ALICE, parked()).withBody(link(false)), -1);
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            fleet.remove(embodied.id());
            throw new IllegalStateException("not paid");
        }));
        assertFalse(fleet.abandoned(key, ZONE), "its vessel was not removed");
        fleet.remove(embodied.id());
        assertTrue(fleet.abandoned(key, ZONE));
        assertFalse(fleet.abandoned(key, away), "a craft in another world is one to remove");
        store.flush();
        Fleet again = new Fleet(store(), rules(0));
        assertTrue(again.abandoned(key, ZONE), "forgotten after a restart");
        assertFalse(again.abandoned(key, away), "a craft in another world is one to remove after a restart");
        assertEquals(List.of(), again.problems());
    }

    /** Une note d'avant, sans monde, garde son sens : il est à retirer où qu'il reparaisse. */
    @Test
    void anOldNoteOfARemovedVesselStandsForEveryWorld() throws IOException {
        CachedStore store = store();
        UUID key = link(false).key();
        store.commit(new Transaction().put(new Key("fleet_abandoned", key.toString().substring(0, 1), key.toString()), new byte[0]));
        Fleet fleet = new Fleet(store, rules(0));
        assertTrue(fleet.abandoned(key, ZONE));
        assertTrue(fleet.abandoned(key, Id.parse("t:other")));
        assertEquals(List.of(), fleet.problems());
    }

    /** Un second exemplaire qu'on garde, arrivé là où était l'engin du véhicule retiré, n'est pas celui-ci, même oublié ensuite. */
    @Test
    void aCopyKeptWhereTheRemovedVesselWasIsNotToBeRemoved() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        WorldPos there = new WorldPos(Id.parse("t:other"), new Vec3d(4, 5, 6), Quat.IDENTITY);
        fleet.putCopy(key, new Stray(there, null));
        fleet.remove(fleet.add(ship(ALICE, parked()).withBody(link(false)), -1).id());
        fleet.putCopy(key, new Stray(there, HELD));
        assertTrue(fleet.abandoned(key, ZONE), "a copy in another world changes nothing to it");
        Runnable arrival = () -> {
            fleet.forgetCopy(key, there.dimension());
            fleet.putCopy(key, new Stray(link(false).at(), null));
        };
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            arrival.run();
            throw new IllegalStateException("not paid");
        }));
        assertTrue(fleet.abandoned(key, ZONE), "the copy did not come there");
        arrival.run();
        assertFalse(fleet.abandoned(key, ZONE), "a copy that is kept is one to remove");
        fleet.forgetCopy(key, ZONE);
        store.flush();
        assertFalse(new Fleet(store(), rules(0)).abandoned(key), "once it is forgotten, after a restart");
    }

    /** Une fiche qui ne se lisait pas se lit de nouveau : son corps, noté entre-temps comme celui de personne, est à elle. */
    @Test
    void aBodyThatARecordNamesAgainIsNobodysNoMore() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        Stray away = new Stray(new WorldPos(Id.parse("t:other"), new Vec3d(4, 5, 6), Quat.IDENTITY), HELD);
        for (boolean wrecked : new boolean[] {false, true}) {
            FleetVessel vessel = fleet.add(ship(ALICE, parked()).withBody(link(wrecked)), -1);
            fleet.putAside(key, new Stray(link(false).at(), HELD));
            fleet.putCopy(key, new Stray(link(false).at(), HELD));
            fleet.putCopy(key, away);
            store.flush();
            Fleet again = new Fleet(store(), rules(0));
            assertEquals(Optional.empty(), again.stray(key), "a vessel has it, and it is nobody's");
            assertEquals(Map.of(key, Map.of(away.at().dimension(), away)), again.copies(), "the only second copy is the other one");
            assertEquals(Optional.of(link(wrecked)), again.get(vessel.id()).orElseThrow().bodyLink());
            fleet.forget(key);
            fleet.remove(vessel.id());
        }
    }

    /** Un second exemplaire est noté dans son monde, à côté de celui qu'on connaît, que celui-ci soit à un véhicule ou non. */
    @Test
    void aSecondCopyIsKnownInItsOwnWorld() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        Id away = Id.parse("t:other");
        WorldPos there = new WorldPos(away, new Vec3d(4, 5, 6), Quat.IDENTITY);
        FleetVessel vessel = fleet.add(ship(ALICE, parked()).withBody(link(false)), -1);
        fleet.putCopy(key, new Stray(there, HELD));
        fleet.putCopy(key, new Stray(there, null));
        fleet.update(vessel.withName(Label.literal("renamed")));
        store.flush();
        Fleet again = new Fleet(store(), rules(0));
        assertEquals(Map.of(key, Map.of(away, new Stray(there, null))), again.copies(), "after a restart");
        assertEquals(List.of(), again.problems());
        assertEquals(Optional.empty(), again.copy(key, ZONE));
        again.remove(vessel.id());
        assertEquals(Optional.of(new Stray(there, null)), again.copy(key, away), "the copy goes with the vessel");
        again.putAside(key, new Stray(link(false).at(), HELD));
        assertEquals(1, again.copies().size(), "the one that is known is elsewhere");
        again.putAside(key, new Stray(there, HELD));
        assertEquals(Map.of(), again.copies(), "the one that is known is there now: it is not a copy of itself");
        again.putCopy(key, new Stray(link(false).at(), HELD));
        again.add(ship(ALICE, parked()).withBody(link(false)), -1);
        assertEquals(Map.of(), again.copies(), "a vessel has it");
        again.putCopy(key, new Stray(there, HELD));
        again.forgetWorld(ZONE);
        assertEquals(1, again.copies().size());
        again.forgetWorld(away);
        assertEquals(Map.of(), again.copies(), "its world is gone");
        again.putCopy(key, new Stray(there, HELD));
        again.forgetCopy(key, ZONE);
        again.forgetCopy(key, away);
        assertEquals(Map.of(), again.copies());
        assertEquals(List.of(), new Fleet(store, rules(0)).problems());
    }

    @Test
    void aBatchGivenUpChangesNoCopy() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        WorldPos there = new WorldPos(Id.parse("t:other"), new Vec3d(4, 5, 6), Quat.IDENTITY);
        Stray before = new Stray(there, HELD);
        fleet.putCopy(key, before);
        for (Runnable work : List.<Runnable>of(() -> fleet.putCopy(key, new Stray(there, null)),
                () -> fleet.putCopy(key, new Stray(link(false).at(), null)), () -> fleet.forgetCopy(key, there.dimension()),
                () -> fleet.putAside(key, new Stray(there, null)), () -> fleet.forgetWorld(there.dimension()))) {
            assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
                work.run();
                throw new IllegalStateException("not paid");
            }));
            assertEquals(Map.of(key, Map.of(there.dimension(), before)), fleet.copies());
        }
    }

    @Test
    void theStraysOfAWorldGoWithIt() throws IOException {
        Fleet fleet = new Fleet(store(), rules(0));
        Stray here = new Stray(link(false).at(), null);
        Stray elsewhere = new Stray(new WorldPos(Id.parse("t:other"), Vec3d.ZERO, Quat.IDENTITY), HELD);
        fleet.putAside(new UUID(1, 1), here);
        fleet.putAside(new UUID(2, 2), elsewhere);
        fleet.forgetWorld(ZONE);
        assertEquals(Map.of(new UUID(2, 2), elsewhere), fleet.strays());
    }

    @Test
    void aBatchGivenUpChangesNoStray() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        UUID key = link(false).key();
        Stray before = new Stray(link(false).at(), HELD);
        fleet.putAside(key, before);
        FleetVessel taker = fleet.add(ship(ALICE, parked()), -1);
        FleetVessel wreck = fleet.add(ship(ALICE, parked()).withBody(new Embodiment(Id.parse("t:other"), new UUID(8, 8),
                link(true).at(), true)), -1);
        for (Runnable work : List.<Runnable>of(() -> fleet.update(taker.withBody(link(false))), () -> fleet.forget(key),
                () -> fleet.putAside(key, new Stray(before.at(), null)), () -> fleet.forgetWorld(ZONE),
                () -> fleet.remove(wreck.id()))) {
            assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
                work.run();
                throw new IllegalStateException("not paid");
            }));
            assertEquals(Map.of(key, before), fleet.strays());
        }
    }

    @Test
    void aCraftThatIsStillToBeTakenBackIsSoAfterARestart() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        Embodiment claimed = link(true).claim();
        assertTrue(claimed.claimed() && !claimed.wrecked() && !claimed.leftBehind());
        assertTrue(claimed.moved(link(true).at()).claimed(), "forgotten once it has moved");
        assertFalse(claimed.withWrecked(true).claimed() || claimed.withWrecked(false).claimed());
        assertTrue(link(true).leftBehind() && !link(false).leftBehind() && !Embodiment.NOTHING_LEFT.leftBehind());
        FleetVessel vessel = fleet.add(ship(ALICE, parked()).withBody(claimed), -1);
        store.flush();
        assertEquals(Optional.of(claimed), new Fleet(store(), rules(0)).get(vessel.id()).orElseThrow().bodyLink());
    }

    @Test
    void anAbandonedBatchForgetsNoBody() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        FleetVessel embodied = fleet.add(ship(ALICE, parked()).withBody(link(false)), -1);
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            fleet.remove(embodied.id());
            throw new IllegalStateException("not paid");
        }));
        assertFalse(fleet.abandoned(link(false).key()));
    }

    @Test
    void anUnknownStateIsKeptAndIgnored() throws IOException {
        CachedStore store = store();
        Key key = new Key("fleet", "0", new UUID(0, 2).toString());
        byte[] unknown = Wire.bytes(out -> {
            out.writeInt(1);
            Wire.id(out, SHIP);
            Wire.owner(out, ALICE);
            Wire.label(out, Label.literal("Ship"));
            out.writeByte(9);
        });
        store.commit(new Transaction().put(key, unknown));
        store.flush();

        CachedStore reopened = store();
        Fleet fleet = new Fleet(reopened, rules(0));
        assertTrue(fleet.all().isEmpty());
        assertEquals(1, fleet.problems().size());
        fleet.add(ship(ALICE, parked()), -1);
        reopened.flush();
        assertArrayEquals(unknown, store().get(key).orElseThrow());
    }

    @Test
    void aVesselInFlightBelongsToWhatItFliesAround() {
        FleetVessel inFlight = ship(ALICE, flying());
        assertTrue(Flight.refersTo(inFlight, HOME));
        assertFalse(Flight.refersTo(inFlight, Id.parse("t:moon")));
    }

    @Test
    void bodiesOfNamesTheOnlyBodyAVesselHoldsTo() {
        Id moon = Id.parse("t:moon");
        Pose pose = new Pose(new SpacePos(Id.parse("t:sol"), 1, 2, 3, 0, 0, 0), Quat.IDENTITY, Vec3d.ZERO, Vec3d.ZERO);
        assertEquals(java.util.Set.of(HOME), Flight.bodiesOf(ship(ALICE, parked())));
        assertEquals(java.util.Set.of(HOME), Flight.bodiesOf(ship(ALICE, flying())));
        assertEquals(java.util.Set.of(moon), Flight.bodiesOf(ship(ALICE, new VesselState.Landed(moon, SURFACE,
                new WorldPos(Id.parse("minecraft:overworld"), new Vec3d(0, 70, 0), Quat.IDENTITY)))));
        assertEquals(java.util.Set.of(moon), Flight.bodiesOf(ship(ALICE, new VesselState.Travelling(
                Optional.of(Destination.orbit(HOME)), Destination.surface(moon, SURFACE, 4, -5), 10, 70, pose,
                Id.parse("t:hop"), "{}", 3))), "a trip holds to where it goes");
        assertEquals(java.util.Set.of(moon), Flight.bodiesOf(ship(ALICE,
                new VesselState.Free(new Anchor(Ref.body(moon), Motion.fixed(1, 2, 3))))));
        assertEquals(java.util.Set.of(), Flight.bodiesOf(ship(ALICE,
                new VesselState.Free(new Anchor(Ref.system(Id.parse("t:sol")), Motion.fixed(1, 2, 3))))),
                "adrift in a system, no body");
        assertEquals(java.util.Set.of(), Flight.bodiesOf(ship(ALICE, new VesselState.Driven(pose))));
        assertTrue(Flight.refersTo(ship(ALICE, parked()), HOME));
        assertFalse(Flight.refersTo(ship(ALICE, parked()), moon));
    }

    @Test
    void anAbandonedBatchLeavesTheFleetAsItWas() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        FleetVessel kept = fleet.add(ship(ALICE, parked()), -1);
        FleetVessel changed = fleet.add(ship(ALICE, parked()), -1);
        UUID pilot = new UUID(9, 1);
        UUID guest = new UUID(9, 2);
        fleet.board(kept.id(), pilot, CrewMember.PILOT, 4);
        List<FleetVessel> before = List.copyOf(fleet.all());

        FleetVessel made = ship(ALICE, parked());
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            fleet.add(made, -1);
            fleet.leave(kept.id(), pilot);
            fleet.board(changed.id(), pilot, CrewMember.PILOT, 4);
            fleet.board(changed.id(), guest, CrewMember.PASSENGER, 4);
            fleet.update(fleet.get(changed.id()).orElseThrow().withName(Label.literal("renamed")));
            fleet.remove(kept.id());
            throw new IllegalStateException("not paid");
        }));

        assertTrue(fleet.get(made.id()).isEmpty(), "the vessel created in the batch is still there");
        assertEquals(java.util.Set.copyOf(before), java.util.Set.copyOf(fleet.all()));
        assertEquals(Optional.of(kept.id()), fleet.vesselOf(pilot).map(FleetVessel::id));
        assertTrue(fleet.vesselOf(guest).isEmpty());
        store.flush();
        assertEquals(java.util.Set.copyOf(before), java.util.Set.copyOf(new Fleet(store(), rules(0)).all()));
    }

    @Test
    void aPassageNoteIsReadBackAfterARestartAndGoesWithItsVessel() throws IOException {
        CachedStore first = store();
        Fleet fleet = new Fleet(first, rules(0));
        WorldPos at = new WorldPos(Id.parse("t:zone"), new Vec3d(1, 2, 3), Quat.IDENTITY);
        VesselState flying = new VesselState.Flying(Ref.body(HOME), new Vec3d(5, 0, 0), Quat.IDENTITY, Vec3d.ZERO, at);
        FleetVessel ship = fleet.add(ship(ALICE, parked()), -1);
        FleetVessel other = fleet.add(ship(ALICE, parked()), -1);
        UUID pilot = UUID.randomUUID();
        Id from = Id.parse("minecraft:overworld");
        VesselState landed = new VesselState.Landed(HOME, Id.parse("t:main"),
                new WorldPos(from, new Vec3d(9, 8, 7), Quat.IDENTITY));
        fleet.note(ship.id(), new Passage(landed, flying, from, at, Map.of(pilot, "seat")));
        fleet.note(other.id(), new Passage(parked(), parked(), from, at, Map.of()));
        UUID cargo = UUID.randomUUID();
        Convoy convoy = new Convoy(List.of(other.id()), Map.of(cargo, at),
                List.of(new Convoy.Tie(ship.id(), "port", cargo, "")));
        fleet.convoy(ship.id(), convoy);
        fleet.convoy(other.id(), convoy);
        fleet.remove(other.id());
        first.flush();

        Fleet second = new Fleet(store(), rules(0));
        assertEquals(List.of(), second.problems());
        assertEquals(Map.of(ship.id(), new Passage(landed, flying, from, at, Map.of(pilot, "seat"))), second.passages());
        // Ce qu'il était avant le passage, et d'où partait l'engin : de quoi revenir en arrière.
        assertEquals(landed, second.passage(ship.id()).orElseThrow().departure());
        assertEquals(from, second.passage(ship.id()).orElseThrow().from());
        // Ce qu'il emmenait, tant que sa note est là ; celui du véhicule retiré est parti avec lui.
        assertEquals(Map.of(ship.id(), convoy), second.convoys());
        // La note ne change rien au véhicule lui-même.
        assertEquals(parked(), second.get(ship.id()).orElseThrow().state());
        second.clearPassage(ship.id());
        assertTrue(second.passage(ship.id()).isEmpty());
    }

    /** Un passage dont la note revient avec un lot abandonné emmène toujours les mêmes. */
    @Test
    void whatAPassageTakesAlongComesBackWithItsNote() throws IOException {
        CachedStore store = store();
        Fleet fleet = new Fleet(store, rules(0));
        WorldPos at = new WorldPos(Id.parse("t:zone"), Vec3d.ZERO, Quat.IDENTITY);
        FleetVessel ship = fleet.add(ship(ALICE, parked()), -1);
        FleetVessel first = fleet.add(ship(ALICE, parked()), -1);
        FleetVessel second = fleet.add(ship(ALICE, parked()), -1);
        Passage passage = new Passage(parked(), parked(), Id.parse("minecraft:overworld"), at, Map.of());
        Convoy one = new Convoy(List.of(first.id()), Map.of(), List.of());
        Convoy other = new Convoy(List.of(second.id()), Map.of(), List.of());
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            fleet.note(ship.id(), passage);
            fleet.convoy(ship.id(), one);
            throw new IllegalStateException("a batch that breaks");
        }));
        assertEquals(Map.of(), fleet.convoys(), "a convoy that never left");
        fleet.note(ship.id(), passage);
        fleet.convoy(ship.id(), one);
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            fleet.convoy(ship.id(), other);
            throw new IllegalStateException("a batch that breaks");
        }));
        assertEquals(Map.of(ship.id(), one), fleet.convoys(), "a convoy that did not change");
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            fleet.clearPassage(ship.id());
            throw new IllegalStateException("a batch that breaks");
        }));
        assertEquals(Map.of(ship.id(), passage), fleet.passages());
        assertEquals(Map.of(ship.id(), one), fleet.convoys(), "a passage that did not end");
        store.flush();
        assertEquals(Map.of(ship.id(), one), new Fleet(store(), rules(0)).convoys(), "after a restart");
        fleet.clearPassage(ship.id());
        assertEquals(Map.of(), fleet.convoys());
    }
}
