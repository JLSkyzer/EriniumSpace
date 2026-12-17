package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.server.Shuttles;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/** Ce que les essais de navette partagent : le véhicule, l'ordre de partir et l'attente de l'arrivée. */
final class Trips {
    /** Assez vite pour ne pas attendre, assez lent pour qu'une épave ne disparaisse pas en route : 100 s par tick. */
    private static final double FAST = 2000;

    private Trips() {
    }

    static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    static Vessel shuttle(GameTestHelper helper, ServerPlayer player) {
        return Shuttles.ownedBy(helper.getLevel().getServer(), player.getUUID()).orElseThrow();
    }

    /** L'ordre tel que le moteur le reçoit d'un client, droits vérifiés, puis le temps s'accélère. */
    static void leave(GameTestHelper helper, ServerPlayer player, Destination to) {
        space(helper).vessels().travel(player, shuttle(helper, player).id(), to);
        helper.assertTrue(shuttle(helper, player).state() instanceof VesselState.Travelling,
                "the shuttle did not leave for " + to);
        space(helper).setTimeRate(FAST);
    }

    /** À répéter jusqu'à l'arrivée ; le temps reprend alors son cours. */
    static void arrived(GameTestHelper helper, ServerPlayer player) {
        helper.assertTrue(!(shuttle(helper, player).state() instanceof VesselState.Travelling), "not arrived yet");
        space(helper).setTimeRate(1);
    }

    static void standsIn(GameTestHelper helper, ServerPlayer player, String dimension) {
        helper.assertTrue(player.level().dimension().location().toString().equals(dimension),
                "expected to be in " + dimension + ", is in " + player.level().dimension().location());
    }
}
