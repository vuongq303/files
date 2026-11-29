package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class CampaignSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 760)
    public void physicalCapitalAndSelectiveOccupation(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        BlockPos seat = test.absolutePos(new BlockPos(8, 1, 8));
        var attacker = player(test, seat.east());
        var defender = player(test, seat.above(42));
        defender.setNoGravity(true);
        UUID victor = attacker.getUUID();
        UUID loser = defender.getUUID();
        UUID civilian = UUID.randomUUID(), enemyTroop = UUID.randomUUID();
        test.runBeforeTestEnd(() -> {
            if (session.kingdoms.hasRealm(victor)) session.actions.disband(attacker);
            if (session.kingdoms.hasRealm(loser)) session.actions.disband(defender);
            session.roster.remove(enemyTroop);
            level.getServer().getPlayerList().remove(attacker);
            level.getServer().getPlayerList().remove(defender);
        });
        var a = session.territories.found(level, victor, name("Siege", victor), "Home",
                TerritoryBounds.between(level.dimension().identifier(), seat.offset(-7, 0, -3), seat.offset(-5, 0, 3), false),
                RealmStyle.DEFAULT);
        var b = session.territories.found(level, loser, name("Siege", loser), "Capital",
                TerritoryBounds.between(level.dimension().identifier(), seat.offset(-4, 0, -4), seat.offset(4, 0, 4), false),
                RealmStyle.DEFAULT);
        String rival = session.kingdoms.realm(loser).orElseThrow().id();
        String friendly = session.kingdoms.realm(victor).orElseThrow().id();
        level.setBlockAndUpdate(seat, Blocks.LODESTONE.defaultBlockState());
        session.campaigns.registerSeat(defender, seat);
        test.assertTrue(!session.campaigns.offerAlliance(attacker, rival), "A one-sided offer cannot confer an alliance");
        test.assertTrue(session.campaigns.offerAlliance(defender, friendly) && session.campaigns.allied(victor, loser),
                "The other kingdom must accept to create the alliance");
        cannotStart(test, session, attacker, rival);

        session.actions.war(attacker, rival);
        test.assertTrue(!session.campaigns.allied(victor, loser), "War clears allied recognition");
        cannotStart(test, session, attacker, rival);

        var guard = test.spawn(EntityTypes.VILLAGER, new BlockPos(9, 1, 9));
        guard.setNoAi(true);
        session.kingdoms.recruit(victor, guard.getUUID());
        session.roster.register(guard.getUUID(), null, true);
        session.roster.commission(guard.getUUID(), Role.INFANTRY);
        session.kingdoms.recruit(loser, civilian);
        session.roster.register(civilian, null, true);
        session.kingdoms.recruit(loser, enemyTroop);
        session.roster.register(enemyTroop, null, true);
        session.roster.commission(enemyTroop, Role.GUARD);
        session.kingdoms.add(loser, Resource.IRON, 13);

        session.campaigns.start(attacker, rival, Campaigns.Disposition.ANNEX);
        test.assertTrue(session.kingdoms.hasRealm(loser), "Clicking the control point cannot transfer the kingdom");
        test.startSequence().thenIdle((int) Kingdoms.CAPTURE_TICKS - 40).thenExecute(() ->
                test.assertTrue(session.kingdoms.hasRealm(loser), "Taking the capital requires the full hold"))
                .thenWaitUntil(() -> test.assertFalse(session.kingdoms.hasRealm(loser), "The full physical hold must transfer ownership"))
                .thenExecute(() -> {
                    var taken = session.territories.territory(b.id()).orElseThrow();
                    test.assertTrue(taken.realmId().equals(victor) && taken.status() == TerritoryStatus.OCCUPATION
                            && session.territories.territory(a.id()).orElseThrow().capital(), "The same parcel UUID is transferred; capital is preserved");
                    test.assertTrue(session.kingdoms.realm(victor).orElseThrow().balance(Resource.IRON) == 13, "Stock transfers exactly once");
                    test.assertTrue(session.kingdoms.citizenOwner(civilian).filter(victor::equals).isPresent(),
                            "An eligible civilian joins the occupying kingdom");
                    test.assertTrue(session.kingdoms.citizenOwner(enemyTroop).isEmpty()
                                    && session.roster.find(enemyTroop).orElseThrow().role() == Role.CIVILIAN,
                            "Enemy soldiers are demobilized without changing their UUID");
                    guard.discard();
                }).thenSucceed();
    }

    private static void cannotStart(GameTestHelper test, Session session, ServerPlayer attacker, String rival) {
        try {
            session.campaigns.start(attacker, rival, Campaigns.Disposition.ANNEX);
        } catch (IllegalStateException expected) {
            return;
        }
        test.fail("An unsecured capital capture was accepted");
    }

    private static String name(String prefix, UUID id) {
        return prefix + id.toString().substring(0, 8);
    }

    private static ServerPlayer player(GameTestHelper helper, BlockPos position) {
        var level = helper.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, name("WarTest", id));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var result = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, result, cookie);
        result.setGameMode(GameType.SURVIVAL);
        result.snapTo(Vec3.atBottomCenterOf(position));
        return result;
    }
}
