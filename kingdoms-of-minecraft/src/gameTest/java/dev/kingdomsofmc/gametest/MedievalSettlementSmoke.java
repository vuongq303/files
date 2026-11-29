package dev.kingdomsofmc.gametest;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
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
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class MedievalSettlementSmoke {
    @GameTest
    public void legacyUpgradeSuccessionAndAnnexation(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var center = helper.absolutePos(new BlockPos(3, 2, 3));
        Villager first = villager(helper, center.offset(-1, 0, -1), false);
        Villager second = villager(helper, center.offset(-2, 0, 1), false);
        Villager child = villager(helper, center.offset(2, 0, -2), true);
        var roster = new NpcRoster();
        var kingdoms = new Kingdoms();
        var settlement = new SettlementService(server, kingdoms, roster);
        var player = survivalPlayer(level);
        player.snapTo(Vec3.atBottomCenterOf(center));
        player.setGameMode(GameType.SURVIVAL);
        kingdoms.create(player.getUUID(), "Conqueror");
        List<Villager> villagers = List.of(first, second, child);
        List<BlockPos> originals = villagers.stream().map(Villager::blockPosition).toList();
        settlement.validateAdoption(level, center, "plains", villagers);
        helper.assertTrue(settlement.settlementAt(level, center).isEmpty(), "Adoption preview is read-only");
        var adopted = settlement.adopt(level, center, "plains", villagers);
        helper.assertValueEqual(adopted.population(), 3, "Adopts existing adult and child villagers");
        helper.assertValueEqual(villagers.stream().map(Villager::blockPosition).toList(), originals,
                "Adoption does not move existing residents");
        helper.assertTrue(settlement.isSovereignLand(level, center), "Center joins the same realm holdings service");
        helper.assertTrue(roster.find(child.getUUID()).isPresent(), "Existing child is known to shared roster");

        Villager king = first.getUUID().equals(adopted.ruler()) ? first : second;
        Villager heir = king == first ? second : first;
        helper.assertTrue(king.getVillagerData().profession().is(VillagerProfession.FARMER),
                "Legacy villager's profession is preserved when appointed");
        helper.assertTrue(king.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "Royal outfit grants no military helmet");
        rejects(helper, "adult", () -> settlement.appointSuccessor(level, center, child));
        settlement.appointSuccessor(level, center, heir);

        helper.startSequence().thenExecuteAfter(1, () -> strike(helper, settlement, player, heir))
                .thenExecuteAfter(1, () -> {
                    strike(helper, settlement, player, heir);
                    helper.assertFalse(kingdoms.atWar("Conqueror", adopted.realmName()),
                            "A sovereign ruler tolerates two provocations without declaring war");
                })
                .thenExecuteAfter(1, () -> {
                    try {
                        strike(helper, settlement, player, heir);
                        helper.assertTrue(kingdoms.atWar("Conqueror", adopted.realmName()),
                                "The third separate landed hit provokes a sovereign war");
                        helper.assertFalse(kingdoms.offerPeace(player.getUUID(), adopted.realmName()),
                                "The attacking realm requests peace");
                        helper.assertTrue(kingdoms.offerPeace(adopted.id(), "Conqueror"),
                                "Ceasefire clears the earlier provocation war before the siege");
                        player.snapTo(Vec3.atBottomCenterOf(center));
                        successionAndAnnexation(helper, settlement, kingdoms, player, king, heir, child, center, adopted);
                    } finally {
                        villagers.forEach(Villager::discard);
                        server.getPlayerList().remove(player);
                    }
                })
                .thenSucceed();
    }

    private static void strike(GameTestHelper helper, SettlementService settlement, ServerPlayer attacker, Villager victim) {
        var level = helper.getLevel();
        var damage = level.damageSources().playerAttack(attacker);
        float before = victim.getHealth();
        victim.damageCooldownTime = 0;
        helper.assertTrue(victim.hurtServer(level, damage, 1.0F) && victim.getHealth() < before,
                "A direct damaging hit reaches the resident");
        settlement.onDamage(victim, damage);
        settlement.onDamage(victim, damage); // Multiple reports on the same tick must not accelerate war.
    }

    private static void successionAndAnnexation(GameTestHelper helper, SettlementService settlement, Kingdoms kingdoms,
                                               ServerPlayer player, Villager king, Villager heir, Villager child,
                                               BlockPos center, SettlementService.Summary adopted) {
        var level = helper.getLevel();
        long now = level.getServer().overworld().getGameTime();
        settlement.onDeath(king);
        king.discard();
        helper.assertTrue(settlement.settlementAt(level, center).orElseThrow().ruler() == null,
                "Killing the king creates an actual vacancy");
        settlement.tick(now + 7_180);
        helper.assertTrue(settlement.settlementAt(level, center).orElseThrow().ruler() == null,
                "The king may not be replaced before the succession grace period");
        settlement.tick(now + 7_200);
        helper.assertValueEqual(settlement.settlementAt(level, center).orElseThrow().ruler(), heir.getUUID(),
                "The appointed existing adult becomes the successor");

        settlement.onDeath(heir);
        heir.discard();
        rejects(helper, "Declare war", () -> settlement.startConquest(player, now + 7_220));
        kingdoms.war(player.getUUID(), adopted.realmName());
        var siege = settlement.startConquest(player, now + 7_220);
        helper.assertValueEqual(siege, center, "Legacy keep throne is the point of control");
        for (long tick = 7_240; tick < 7_820; tick += 20) settlement.tick(now + tick);
        helper.assertTrue(settlement.isSovereignLand(level, center), "580 ticks cannot complete an annexation");
        settlement.tick(now + 7_820);
        helper.assertFalse(settlement.isSovereignLand(level, center), "Throne hold annexes the NPC realm");
        helper.assertValueEqual(kingdoms.citizenOwner(child.getUUID()).orElseThrow(),
                player.getUUID(), "Surviving civilians become citizens of the controlling realm");
        helper.assertValueEqual(kingdoms.realm(player.getUUID()).orElseThrow().balance(Kingdoms.Resource.IRON),
                54, "Stock transfers with the settlement");
        helper.assertTrue(settlement.settlementAt(level, center).orElseThrow().occupied(), "Occupation is recorded");
    }

    private static ServerPlayer survivalPlayer(ServerLevel level) {
        var profile = new GameProfile(UUID.randomUUID(), "SettlementTest");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static Villager villager(GameTestHelper helper, BlockPos pos, boolean baby) {
        var level = helper.getLevel();
        var villager = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (villager == null) throw helper.assertionException("Villager creation failed");
        villager.setAge(baby ? -24_000 : 0);
        villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.FARMER));
        villager.snapTo(Vec3.atBottomCenterOf(pos));
        helper.assertTrue(level.addFreshEntity(villager), "Villager joins the level");
        return villager;
    }

    private static void rejects(GameTestHelper helper, String reason, Runnable action) {
        try {
            action.run();
        } catch (IllegalStateException rejected) {
            helper.assertTrue(rejected.getMessage().contains(reason), "Expected " + reason + ", got " + rejected.getMessage());
            return;
        }
        throw helper.assertionException("Expected rejection: %s", reason);
    }
}
