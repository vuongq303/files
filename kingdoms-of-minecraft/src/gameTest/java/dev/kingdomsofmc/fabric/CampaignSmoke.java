package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.medieval.settlement.RoyalGuardFixture;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Rank;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;
import java.util.List;
import java.util.Map;

public final class CampaignSmoke {
    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 100)
    public void livingRoyalGuardsCannotCancelDamageOrConquest(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var local = new BlockPos(25, 12, 25);
        var center = test.absolutePos(local);
        var killer = player(test, center);
        var previousSovereign = UUID.randomUUID();
        session.kingdoms.create(previousSovereign, name("Allegiance", previousSovereign));
        session.territories.appoint(previousSovereign, previousSovereign, killer.getUUID(), Rank.COPPER);
        var residents = List.of(courtResident(test, local.east(2)), courtResident(test, local.south(2)),
                courtResident(test, local.west(2)), courtResident(test, local.north(2)));
        var site = session.settlements.adopt(level, center, "plains", residents);
        var king = residents.stream().filter(resident -> resident.getUUID().equals(site.ruler())).findFirst().orElseThrow();
        var subjects = residents.stream().filter(resident -> resident != king).toList();
        var guard = subjects.getFirst();
        var infantry = subjects.get(1);
        var civilian = subjects.getLast();
        RoyalGuardFixture.assign(level, site, guard, true);
        RoyalGuardFixture.assign(level, site, infantry, false);
        var parcel = session.territories.at(level, center).orElseThrow();
        var strongbox = local.south(4);
        test.setBlock(strongbox, Blocks.CHEST);
        var chest = (ChestBlockEntity) level.getBlockEntity(test.absolutePos(strongbox));
        chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        var former = session.kingdoms.realm(site.id()).orElseThrow();
        var strike = level.damageSources().playerAttack(killer);
        test.runBeforeTestEnd(() -> {
            if (session.kingdoms.hasRealm(killer.getUUID())) session.actions.disband(killer);
            session.territories.removeRealm(previousSovereign);
            if (session.kingdoms.hasRealm(previousSovereign)) session.kingdoms.disband(previousSovereign);
            level.getServer().getPlayerList().remove(killer);
        });

        float initialHealth = king.getHealth();
        test.assertTrue(guard.isAlive() && king.hurtServer(level, strike, 2) && king.getHealth() < initialHealth,
                "A living assigned royal guard does not cancel hostile damage");
        float woundedHealth = king.getHealth();
        test.assertTrue(!king.hurtServer(level, strike, 2) && king.getHealth() == woundedHealth,
                "Minecraft still ignores another same-strength hit during the native hurt cooldown");
        UUID royalId = guard.getUUID();
        BlockPos post = guard.blockPosition();
        guard.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        test.assertTrue(level.getEntity(royalId) == null && guard.getHealth() > 0,
                "A living guard may unload while the wounded ruler remains");

        test.runAfterDelay(22, () -> {
            test.assertTrue(king.hurtServer(level, strike, 2) && king.getHealth() < woundedHealth,
                    "An unloaded royal guard does not stop the next hostile hit");
            var reloaded = EntityTypes.VILLAGER.create(level, EntitySpawnReason.LOAD);
            reloaded.setUUID(royalId);
            reloaded.setNoAi(true);
            reloaded.snapTo(Vec3.atBottomCenterOf(post));
            VillageDefense.assignGuard(reloaded, site.id(), VillageDefense.Role.ROYAL_GUARD, post, List.of());
            test.assertTrue(level.addFreshEntity(reloaded), "The same guard UUID can return to its loaded chunk");
            test.assertTrue(reloaded.hurtServer(level, strike, 2) && reloaded.getHealth() < reloaded.getMaxHealth()
                    && infantry.isAlive(), "A foreign player can wound the living royal guard without a declaration of war");
            test.runAfterDelay(22, () -> {
                test.assertTrue(reloaded.isAlive() && king.hurtServer(level, strike, 1_000) && !king.isAlive(),
                        "The monarch dies with his original royal guard alive");
                var realm = session.kingdoms.realm(killer.getUUID()).orElseThrow();
                test.assertTrue(realm.id().equals(former.id()) && realm.name().equals(former.name())
                        && realm.claims().equals(former.claims()) && realm.resources().equals(former.resources())
                        && realm.citizens().contains(civilian.getUUID()), "The killer inherits the original title, land, stock and residents");
                var inherited = session.territories.at(level, center).orElseThrow();
                test.assertTrue(inherited.id().equals(parcel.id()) && inherited.realmId().equals(killer.getUUID())
                        && chest.getItem(0).getCount() == 5 && session.settlements.settlementAt(level, center).orElseThrow().occupied(),
                        "The same castle site, parcel and strongbox remain in place");
                test.assertTrue(session.territories.member(killer.getUUID()).isEmpty() && session.kingdoms.hasRealm(previousSovereign),
                        "A non-owner member receives the crown personally");
                session.campaigns.onMonarchKilled(king, strike);
                test.assertValueEqual(session.kingdoms.realm(killer.getUUID()).orElseThrow().resources(), realm.resources(),
                        "Replaying the death cannot transfer resources a second time");
                test.succeed();
            });
        });
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 260)
    public void aManagedSoldierKillsEvenWhenTheVictorsStockIsFull(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var local = new BlockPos(25, 12, 25);
        var center = test.absolutePos(local);
        var player = player(test, center.east(3));
        UUID winner = player.getUUID();
        session.kingdoms.create(winner, name("Commander", winner));
        session.kingdoms.add(winner, Resource.IRON, Kingdoms.MAX_RESOURCE);
        var king = courtResident(test, local);
        var fortress = session.settlements.adopt(level, center, "plains", List.of(king));
        var defeated = session.kingdoms.realm(fortress.id()).orElseThrow();
        var treasuryTool = new ItemStack(Items.DIAMOND_PICKAXE);
        treasuryTool.setDamageValue(23);
        test.assertTrue(session.warehouse.deposit(fortress.id(), treasuryTool), "The palace owns the damaged mining tool");
        var soldier = courtResident(test, local.east(2));
        session.kingdoms.recruit(winner, soldier.getUUID());
        session.roster.register(soldier.getUUID(), null, true);
        session.roster.commission(soldier.getUUID(), Role.INFANTRY);
        test.runBeforeTestEnd(() -> {
            session.warehouse.consume(winner, Map.of(Items.DIAMOND_PICKAXE, 1));
            session.warehouse.consume(fortress.id(), Map.of(Items.DIAMOND_PICKAXE, 1));
            if (session.kingdoms.hasRealm(winner)) session.actions.disband(player);
            level.getServer().getPlayerList().remove(player);
        });
        var strike = level.damageSources().mobAttack(soldier);
        test.assertTrue(king.hurtServer(level, strike, 1_000) && !king.isAlive(),
                "The army's actual attributed killing blow can defeat a king in peacetime");
        test.assertTrue(session.kingdoms.realm(fortress.id()).orElseThrow().resources().equals(defeated.resources())
                && !session.settlements.hasMonarch(fortress.id())
                && session.kingdoms.realm(winner).orElseThrow().balance(Resource.IRON) == Kingdoms.MAX_RESOURCE
                && session.warehouse.count(fortress.id(), Items.DIAMOND_PICKAXE) == 1
                && session.warehouse.count(winner, Items.DIAMOND_PICKAXE) == 0,
                "A full treasury cannot save the monarch or destroy either holding's stock");
        test.assertValueEqual(RoyalGuardFixture.savedConqueror(level, fortress.id()), winner,
                "The saved settlement codec retains the original managing player's claim");
        session.campaigns.onMonarchKilled(king, strike);
        test.assertValueEqual(session.settlements.pendingOccupations().get(fortress.id()), winner,
                "Replaying the killing blow leaves the original claim intact");
        session.kingdoms.spend(winner, Resource.IRON, defeated.balance(Resource.IRON));
        test.startSequence().thenWaitUntil(() -> test.assertFalse(session.settlements.occupationPending(fortress.id()),
                "The physical holding transfers once capacity becomes available")).thenExecute(() -> {
            test.assertTrue(!session.kingdoms.hasRealm(fortress.id()) && session.kingdoms.realm(winner).orElseThrow()
                    .balance(Resource.IRON) == Kingdoms.MAX_RESOURCE && session.territories.owns(level, center, winner),
                    "The managing player's kingdom receives the same holding and complete stock without war");
            test.assertTrue(session.settlements.resolvePendingOccupation(fortress.id()).isEmpty(),
                    "No pending transfer survives a successful conquest");
            test.assertTrue(session.warehouse.isEmpty(fortress.id())
                            && session.warehouse.count(winner, Items.DIAMOND_PICKAXE) == 1
                            && ItemStack.isSameItemSameComponents(treasuryTool,
                            session.warehouse.peekTool(winner, stack -> stack.is(Items.DIAMOND_PICKAXE))),
                    "The physical treasury moves exactly once with its tool data intact");
        }).thenSucceed();
    }

    private static Villager courtResident(GameTestHelper test, BlockPos pos) {
        test.setBlock(pos.below(), Blocks.STONE);
        var resident = test.spawn(EntityTypes.VILLAGER, pos);
        resident.setNoAi(true);
        return resident;
    }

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
        cannotStart(test, session, attacker, rival);
        test.assertFalse(session.kingdoms.atWar(friendly, rival), "A rejected physical siege does not start hostilities");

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
        test.assertTrue(session.kingdoms.atWar(friendly, rival), "The accepted siege itself begins hostilities");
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
