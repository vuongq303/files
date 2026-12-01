package dev.kingdomsofmc.fabric.recruitment;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class RecruitmentSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 100, skyAccess = true)
    public void directRecruitmentRechecksOwnershipAndAvailabilityBeforeCollectingPayment(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var kingdoms = new Kingdoms();
        var roster = new NpcRoster();
        var territories = new TerritoryService(kingdoms, roster);
        var wanderers = new Wanderers(server, kingdoms, roster);
        var service = new RecruitmentService(server, kingdoms, roster, wanderers, territories,
                () -> new RecruitmentService.Options(true, 1));
        var player = test.makeMockServerPlayerInLevel();
        test.runBeforeTestEnd(() -> server.getPlayerList().remove(player));
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(7, 2, 8))));
        player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 20));

        var owner = player.getUUID();
        var other = UUID.randomUUID();
        var home = test.absolutePos(new BlockPos(8, 2, 7));
        var foreign = test.absolutePos(new BlockPos(9, 2, 7));
        var first = test.spawn(EntityTypes.VILLAGER, new BlockPos(9, 2, 7));
        var second = test.spawn(EntityTypes.VILLAGER, new BlockPos(8, 2, 9));
        for (BlockPos pos : BlockPos.betweenClosed(home.offset(-2, -1, -1), foreign.offset(2, -1, 3))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            for (int y = 1; y <= 3; y++) level.setBlockAndUpdate(pos.above(y), Blocks.AIR.defaultBlockState());
        }
        var dimension = level.dimension().identifier();
        territories.found(level, owner, "Recruit" + owner.toString().substring(0, 6), "Open field",
                TerritoryBounds.between(dimension, home.offset(-2, 0, -1), home.offset(0, 0, 3), false), RealmStyle.DEFAULT);
        territories.found(level, other, "Neighbor" + other.toString().substring(0, 6), "Neighbor's field",
                TerritoryBounds.between(dimension, foreign.offset(0, 0, -1), foreign.offset(2, 0, 3), false), RealmStyle.DEFAULT);

        test.startSequence().thenWaitUntil(() -> test.assertTrue(level.getEntity(first.getUUID()) == first
                        && level.getEntity(second.getUUID()) == second, "The native villagers must be loaded"))
                .thenExecute(() -> {
                    reject(test, "outside_territory", () -> service.recruitExistingCivilian(player, first));
                    test.assertTrue(kingdoms.citizenOwner(first.getUUID()).isEmpty() && roster.find(first.getUUID()).isEmpty()
                                    && player.getInventory().countItem(Items.EMERALD) == 20,
                            "The actor standing on owned land cannot buy a villager in another kingdom");

                    first.snapTo(Vec3.atBottomCenterOf(home));
                    service.recruitExistingCivilian(player, first);
                    test.assertTrue(kingdoms.citizenOwner(first.getUUID()).filter(owner::equals).isPresent()
                                    && player.getInventory().countItem(Items.EMERALD) == 10,
                            "Moving the same villager onto owned land permits one charge");
                    reject(test, "candidate_missing", () -> service.recruitExistingCivilian(player, first));
                    reject(test, "population_limit", () -> service.recruitExistingCivilian(player, second));
                    test.assertTrue(kingdoms.citizenOwner(second.getUUID()).isEmpty() && roster.find(second.getUUID()).isEmpty()
                                    && player.getInventory().countItem(Items.EMERALD) == 10,
                            "Already recruited villagers and a full realm leave the remaining inventory untouched");
                }).thenSucceed();
    }

    private static void reject(GameTestHelper test, String message, Runnable action) {
        try {
            action.run();
            throw test.assertionException("The invalid recruitment succeeded.");
        } catch (IllegalStateException failure) {
            test.assertValueEqual(failure.getMessage(), "kingdomsofmc.recruitment." + message, "The server reports the rejection");
        }
    }
}
