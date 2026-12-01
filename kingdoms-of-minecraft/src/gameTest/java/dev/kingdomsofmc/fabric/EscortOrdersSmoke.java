package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.military.VillageDefense;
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
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class EscortOrdersSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 270)
    public void ordersFromCommandStickProtectCommanderThenReturnToFormation(GameTestHelper test) {
        var session = KingdomsMod.active(test.getLevel().getServer());
        var commander = commander(test, session);
        var owner = commander.getUUID();
        var soldier = soldier(test, session, commander, 5, 7);
        var decoy = test.spawn(EntityTypes.CREEPER, new BlockPos(6, 1, 9));
        var attacker = test.spawn(EntityTypes.CREEPER, new BlockPos(10, 1, 7));
        var ally = test.spawn(EntityTypes.VILLAGER, new BlockPos(8, 1, 10));
        decoy.setNoAi(true);
        attacker.setNoAi(true);
        attacker.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        attacker.setHealth(200);
        attacker.setTarget(commander);
        ally.setNoAi(true);
        float allyHealth = ally.getHealth();
        float decoyHealth = decoy.getHealth();
        Vec3[] combatPosition = new Vec3[1];

        test.startSequence().thenIdle(35).thenExecute(() -> {
            test.assertTrue(VillageDefense.orderedTarget(soldier) == null && attacker.getHealth() == 200,
                    "An unassigned soldier waits until the protective order");
            var view = session.management.openView(commander, soldier, false);
            var snapshot = session.management.update(commander, view, Page.CONTEXT);
            var actions = snapshot.sections().getFirst().rows().getFirst().actions();
            test.assertTrue(actions.stream().map(action -> action.id()).toList().equals(List.of("army_order:ESCORT",
                            "begin_order:GUARD_GATE", "army_order:PATROL", "begin_order:GUARD_WALL")),
                    "The soldier context contains exactly the four supported orders");
            session.management.request(commander, new Request(view.token, view.revision, 1,
                    "army_order:ESCORT", soldier.getUUID().toString(), List.of("ESCORT"), false));
            test.assertTrue(session.army.escorting(owner, soldier.getUUID()) && VillageDefense.orderedTarget(soldier) == attacker,
                    "The individual escort selects the commander’s attacker before a closer hostile");
        }).thenWaitUntil(() -> test.assertTrue(attacker.getHealth() < 200, "The escort deals real damage to the selected attacker"))
                .thenExecute(() -> {
                    test.assertTrue(ally.getHealth() == allyHealth && decoy.getHealth() == decoyHealth,
                            "The escort protects friendly actors and engages the highest priority enemy first");
                    attacker.discard();
                    decoy.discard();
                    combatPosition[0] = soldier.position();
                    commander.snapTo(at(test, 11, 10));
                }).thenWaitUntil(() -> test.assertTrue(VillageDefense.orderedTarget(soldier) == null
                                && soldier.distanceToSqr(commander) <= 7 * 7 && soldier.distanceToSqr(combatPosition[0]) > 4,
                        "After the fight the escort resumes moving with the commander"))
                .thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 200)
    public void companyEscortCanExcludeAnIndividualAndDropsThreatsOutsideItsLeash(GameTestHelper test) {
        var session = KingdomsMod.active(test.getLevel().getServer());
        var commander = commander(test, session);
        var owner = commander.getUUID();
        var first = soldier(test, session, commander, 6, 6);
        var second = soldier(test, session, commander, 6, 8);
        var threat = test.spawn(EntityTypes.CREEPER, new BlockPos(11, 1, 7));
        threat.setNoAi(true);
        threat.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        threat.setHealth(200);
        session.army.issue(session, commander, owner, ArmyOrders.Mode.ESCORT, commander.blockPosition(), null);
        test.assertTrue(VillageDefense.orderedTarget(first) == threat && VillageDefense.orderedTarget(second) == threat,
                "A company order activates both of the nearby soldiers");
        session.army.cancelEscort(session, commander, owner, first.getUUID());
        var codec = ArmyOrders.TYPE.codec();
        var saved = codec.encodeStart(JsonOps.INSTANCE, session.army).getOrThrow();
        var restored = codec.parse(JsonOps.INSTANCE, saved).getOrThrow();
        test.assertTrue(!restored.escorting(owner, first.getUUID()) && restored.escorting(owner, second.getUUID())
                        && VillageDefense.orderedTarget(first) == null && VillageDefense.orderedTarget(second) == threat,
                "An individual can be excluded immediately and the choice survives serialization");

        threat.setNoGravity(true);
        threat.snapTo(commander.position().add(19, 0, 0));
        test.startSequence().thenIdle(24).thenExecute(() -> {
            test.assertTrue(VillageDefense.orderedTarget(second) == null && threat.getHealth() == 200,
                    "An enemy outside the commander’s leash is no longer pursued or damaged");
            threat.discard();
            session.army.cancelEscort(session, commander, owner, null);
            test.assertTrue(!session.army.escorting(owner, second.getUUID()), "Cancelling company escort ends its order");
        }).thenSucceed();
    }

    private static ServerPlayer commander(GameTestHelper test, Session session) {
        for (int x = 2; x <= 14; x++) for (int z = 2; z <= 14; z++) {
            test.setBlock(x, 0, z, Blocks.STONE);
            for (int y = 1; y <= 3; y++) test.setBlock(x, y, z, Blocks.AIR);
        }
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "Escort" + id.toString().substring(0, 7));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var server = test.getLevel().getServer();
        var commander = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, commander, cookie);
        commander.setGameMode(GameType.SURVIVAL);
        commander.snapTo(at(test, 7, 7));
        commander.getInventory().setItem(0, new ItemStack(CommandStick.ITEM));
        session.kingdoms.create(id, profile.name());
        test.runBeforeTestEnd(() -> {
            session.army.remove(id);
            session.kingdoms.disband(id);
            server.getPlayerList().remove(commander);
            channel.finishAndReleaseAll();
        });
        return commander;
    }

    private static Villager soldier(GameTestHelper test, Session session, ServerPlayer commander, int x, int z) {
        var soldier = test.spawn(EntityTypes.VILLAGER, new BlockPos(x, 1, z));
        session.kingdoms.recruit(commander.getUUID(), soldier.getUUID());
        session.roster.register(soldier.getUUID(), null, true);
        session.roster.commission(soldier.getUUID(), Role.INFANTRY);
        soldier.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        test.runBeforeTestEnd(() -> {
            session.roster.remove(soldier.getUUID());
            soldier.discard();
        });
        return soldier;
    }

    private static Vec3 at(GameTestHelper test, int x, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, z)));
    }
}
