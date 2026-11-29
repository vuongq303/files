package dev.kingdomsofmc.fabric.territory.gate;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.simulation.NpcRoster;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.UUID;

public final class GateSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void realGateStaffingAndScopedPermit(GameTestHelper helper) {
        var f = new Fixture(helper);
        var outsider = player(helper, f.outside);
        var firstGuard = soldier(helper, f, new BlockPos(2, 1, 5));
        var secondGuard = soldier(helper, f, new BlockPos(7, 1, 5));
        rejects(helper, () -> f.gates.register(f.owner, "False Gate", f.first, f.center),
                "A narrow two-gate row cannot fit a golem");
        rejects(helper, () -> f.gates.register(outsider, "Forged Gate", f.first, f.last),
                "A stranger cannot claim control over this physical gate");

        var gate = f.gates.register(f.owner, "South Gate", f.first, f.last);
        helper.assertTrue(gate.guards().size() == 2, "Two real trained villagers are assigned as gate guards");
        helper.assertTrue(VillageDefense.assignment(firstGuard).role() == VillageDefense.Role.GATE_GUARD
                && VillageDefense.assignment(secondGuard).role() == VillageDefense.Role.GATE_GUARD,
                "Gate guards use the existing anchored defense role");
        helper.assertFalse(VillageDefense.assignment(firstGuard).station().equals(
                VillageDefense.assignment(secondGuard).station()), "The first two guards have separate posts");

        f.gates.open(f.owner, gate.id());
        for (BlockPos at : BlockPos.betweenClosed(f.first, f.last)) {
            helper.assertTrue(f.level.getBlockState(at).getValue(FenceGateBlock.OPEN), "Every physical gate opened");
        }
        f.gates.close(f.owner, gate.id());
        helper.assertFalse(f.level.getBlockState(f.center).getValue(FenceGateBlock.OPEN), "Physical path closed");

        helper.assertFalse(f.gates.gateTransit(f.level, outsider, f.outside, f.center, f.territory),
                "An unauthenticated visitor cannot cross a claimed gate");
        f.territories.issuePermit(f.owner.getUUID(), outsider.getUUID(), f.territory.id(), gate.id(), f.territory.bounds(),
                Set.of(Permission.TRADE), 60);
        f.gates.setLockdown(f.owner, gate.id(), true);
        helper.assertFalse(f.gates.gateTransit(f.level, outsider, f.outside, f.center, f.territory),
                "Lockdown stops a valid visitor permit");
        f.gates.setLockdown(f.owner, gate.id(), false);
        helper.assertFalse(f.gates.gateTransit(f.level, outsider, f.outside, f.center.above(4), f.territory),
                "A visitor permit cannot be used overhead");
        helper.assertFalse(f.territories.mayEnter(outsider, f.territory, f.center),
                "A gate-specific permit is dormant before crossing");
        helper.assertTrue(f.gates.gateTransit(f.level, outsider, f.outside, f.center, f.territory),
                "A valid visitor passes through the specific physical opening");
        helper.assertTrue(f.territories.mayEnter(outsider, f.territory, f.center),
                "Legal crossing activates the visitor scope");
        helper.assertFalse(f.territories.may(outsider.getUUID(), f.territory, Permission.BUILD, f.center),
                "Visitor gate admission confers no unrelated build rights");
        f.gates.remove(f.owner, gate.id());
        firstGuard.discard();
        secondGuard.discard();
        removePlayers(f.level, outsider, f.owner);
        helper.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 180)
    public void capturedGateAllowsOnlyRealAttackingRealm(GameTestHelper helper) {
        var f = new Fixture(helper);
        var attacker = player(helper, f.outside);
        var outsider = player(helper, f.outside.east());
        String invader = "Invader" + attacker.getUUID().toString().substring(0, 6);
        f.kingdoms.create(attacker.getUUID(), invader);
        var gate = f.gates.register(f.owner, "South Gate", f.first, f.last);
        rejects(helper, () -> f.gates.beginCapture(attacker, gate.id()), "Peace cannot grant a gate assault");
        f.kingdoms.war(attacker.getUUID(), f.defender);
        var adjacent = f.territories.claim(f.owner.getUUID(), f.owner.getUUID(), "Neighbor Ground",
                TerritoryBounds.between(f.level.dimension().identifier(), helper.absolutePos(new BlockPos(11, 1, 1)),
                        helper.absolutePos(new BlockPos(13, 1, 8)), false));
        helper.assertFalse(f.gates.gateTransit(f.level, attacker, f.outside, f.center, f.territory),
                "War declaration does not bypass the physical gate");
        f.gates.beginCapture(attacker, gate.id());

        helper.startSequence().thenIdle(30).thenExecute(() -> {
            f.gates.tick(f.clock());
            helper.assertFalse(f.gates.gateTransit(f.level, attacker, f.outside, f.center, f.territory),
                    "A charge before the capture timer finishes fails");
        }).thenIdle(78).thenExecute(() -> {
            f.gates.tick(f.clock());
            helper.assertTrue(f.gates.inspect(f.owner, gate.id()).orElseThrow().state() == GateService.State.CAPTURED,
                    "Standing on the exterior approach long enough captures the gate");
            helper.assertFalse(f.gates.gateTransit(f.level, outsider, f.outside, f.center, f.territory),
                    "An unrelated player cannot use the attacker realm's lane");
            helper.assertFalse(f.gates.gateTransit(f.level, attacker, f.outside.east(4), f.center.east(4), f.territory),
                    "Capture leaves the rest of the border protected");
            helper.assertTrue(f.gates.gateTransit(f.level, attacker, f.outside, f.center, f.territory),
                    "Actual gate passage admits the attacker");
            attacker.snapTo(Vec3.atBottomCenterOf(f.center));
            helper.assertTrue(f.gates.gateTransit(f.level, attacker, f.center.north(3), f.center.north(4), f.territory),
                    "An admitted attacker can progress inside the same realm toward the existing conquest site");
            var exactEdge = helper.absolutePos(new BlockPos(10, 1, 6));
            helper.assertFalse(f.gates.gateTransit(f.level, attacker, exactEdge, exactEdge.east(), adjacent),
                    "The same defender's neighboring exact territory needs its own captured gate");
            helper.assertFalse(f.gates.gateTransit(f.level, attacker, f.outside.east(4), f.center.east(4), f.territory),
                    "Admission does not unlock other border entry points");
            helper.assertFalse(f.kingdoms.offerPeace(attacker.getUUID(), f.defender), "First realm offers peace");
            helper.assertTrue(f.kingdoms.offerPeace(f.owner.getUUID(), invader), "Second realm accepts peace");
            helper.assertFalse(f.gates.gateTransit(f.level, attacker, f.center.north(3), f.center.north(4), f.territory),
                    "Peace immediately revokes the timed admission");
            f.gates.remove(f.owner, gate.id());
            removePlayers(f.level, attacker, outsider, f.owner);
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 250)
    public void exactAnnexationRequiresSeparateUncontestedHoldAndConfirmation(GameTestHelper helper) {
        var f = new Fixture(helper);
        var attacker = player(helper, f.outside);
        f.kingdoms.create(attacker.getUUID(), "Raider" + attacker.getUUID().toString().substring(0, 6));
        f.kingdoms.war(attacker.getUUID(), f.defender);
        var gate = f.gates.register(f.owner, "South Gate", f.first, f.last);
        f.gates.beginCapture(attacker, gate.id());
        helper.onEachTick(() -> f.gates.tick(f.clock()));

        helper.startSequence().thenIdle(106).thenExecute(() -> {
            var objective = f.gates.annexationObjective(attacker, gate.id()).orElseThrow();
            rejects(helper, () -> f.gates.beginAnnexation(attacker, gate.id()), "A gate capture alone cannot annex land");
            helper.assertTrue(f.gates.gateTransit(f.level, attacker, f.outside, f.center, f.territory),
                    "A legitimate invasion enters through the captured opening");
            attacker.snapTo(Vec3.atBottomCenterOf(objective));
            rejects(helper, () -> f.gates.beginAnnexation(attacker, gate.id()), "The defending player contests the objective");
            f.owner.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(14, 1, 3))));
            f.gates.beginAnnexation(attacker, gate.id());
            rejects(helper, () -> f.gates.finishAnnexation(attacker, gate.id()), "The first annex request starts a hold");
        }).thenIdle(103).thenExecute(() -> {
            helper.assertTrue(f.gates.annexationProgress(attacker, gate.id()).orElseThrow().ready(),
                    "A held objective is ready for explicit confirmation");
            helper.assertTrue(f.territories.territory(f.territory.id()).orElseThrow().realmId().equals(f.owner.getUUID()),
                    "Completing the hold without confirmation leaves ownership unchanged");
            Territory annexed = f.gates.finishAnnexation(attacker, gate.id());
            helper.assertTrue(annexed.id().equals(f.territory.id()) && annexed.realmId().equals(attacker.getUUID())
                    && annexed.status() == TerritoryStatus.OCCUPATION, "Only the held territory transfers to the attacker");
            f.gates.remove(attacker, gate.id());
            removePlayers(f.level, attacker, f.owner);
        }).thenSucceed();
    }

    private static void rejects(GameTestHelper helper, Runnable action, String assertion) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw helper.assertionException(assertion);
    }

    private static Villager soldier(GameTestHelper helper, Fixture f, BlockPos relative) {
        var soldier = EntityTypes.VILLAGER.create(f.level, EntitySpawnReason.COMMAND);
        if (soldier == null) throw helper.assertionException("Could not create a villager");
        soldier.setAge(0);
        soldier.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(relative)));
        helper.assertTrue(f.level.addFreshEntity(soldier), "Soldier joins the level");
        f.kingdoms.recruit(f.owner.getUUID(), soldier.getUUID());
        f.roster.register(soldier.getUUID(), null, true);
        f.roster.commission(soldier.getUUID(), NpcRoster.Role.GUARD);
        return soldier;
    }

    private static ServerPlayer player(GameTestHelper helper, BlockPos position) {
        var level = helper.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "GateTest" + id.toString().substring(0, 6));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var result = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, result, cookie);
        result.setGameMode(GameType.SURVIVAL);
        result.snapTo(Vec3.atBottomCenterOf(position));
        return result;
    }

    private static void removePlayers(ServerLevel level, ServerPlayer... players) {
        for (ServerPlayer player : players) level.getServer().getPlayerList().remove(player);
    }

    private static final class Fixture {
        final ServerLevel level;
        final ServerPlayer owner;
        final Kingdoms kingdoms = new Kingdoms();
        final NpcRoster roster = new NpcRoster();
        final TerritoryService territories = new TerritoryService(kingdoms, roster);
        final Territory territory;
        final String defender;
        final GateService gates;
        final BlockPos first;
        final BlockPos last;
        final BlockPos center;
        final BlockPos outside;

        Fixture(GameTestHelper helper) {
            level = helper.getLevel();
            for (int x = 1; x <= 11; x++) {
                for (int z = 1; z <= 11; z++) helper.setBlock(x, 0, z, Blocks.STONE);
            }
            helper.setBlock(14, 0, 3, Blocks.STONE);
            for (int x = 4; x <= 6; x++) helper.setBlock(x, 1, 8, Blocks.OAK_FENCE_GATE);
            first = helper.absolutePos(new BlockPos(4, 1, 8));
            last = helper.absolutePos(new BlockPos(6, 1, 8));
            center = helper.absolutePos(new BlockPos(5, 1, 8));
            outside = center.south();
            owner = player(helper, helper.absolutePos(new BlockPos(5, 1, 3)));
            defender = "Defender" + owner.getUUID().toString().substring(0, 6);
            kingdoms.create(owner.getUUID(), defender);
            var bounds = TerritoryBounds.between(level.dimension().identifier(), helper.absolutePos(new BlockPos(1, 1, 1)),
                    helper.absolutePos(new BlockPos(10, 1, 8)), false);
            territory = territories.claim(owner.getUUID(), owner.getUUID(), "Gate Ground", bounds);
            var settlements = new SettlementService(level.getServer(), kingdoms, roster);
            territories.setNpcIdentity(settlements::npcIdentity);
            gates = new GateService(level.getServer(), kingdoms, roster, territories, settlements,
                    () -> new GateOptions(2, 5, 10, 12, true));
        }

        long clock() {
            return level.getServer().overworld().getGameTime();
        }
    }
}
