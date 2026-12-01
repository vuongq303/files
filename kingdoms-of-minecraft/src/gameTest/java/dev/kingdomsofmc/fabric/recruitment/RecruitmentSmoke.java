package dev.kingdomsofmc.fabric.recruitment;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;

public final class RecruitmentSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 100, skyAccess = true)
    public void ownerCanRegisterOnlyAnOwnedRoofedBarracksWithCompleteBed(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var kingdoms = new Kingdoms();
        var roster = new NpcRoster();
        var territories = new TerritoryService(kingdoms, roster);
        var wanderers = new Wanderers(server, kingdoms, roster);
        var settlements = new SettlementService(server, kingdoms, roster);
        settlements.territories(territories);
        var service = new RecruitmentService(server, kingdoms, roster, wanderers, territories, settlements,
                () -> new RecruitmentService.Options(true, 3), (player, villager, realm) -> false);
        var player = test.makeMockServerPlayerInLevel();
        test.runBeforeTestEnd(() -> server.getPlayerList().remove(player));
        player.setGameMode(GameType.SURVIVAL);
        var owner = player.getUUID();
        var bell = test.absolutePos(new BlockPos(8, 2, 8));
        var bed = bell.east(2);
        var foot = bed.south();
        var visitor = bell.south();
        for (BlockPos pos : BlockPos.betweenClosed(bell.offset(-2, -1, -2), bell.offset(4, -1, 4))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            for (int height = 1; height <= 4; height++) level.setBlockAndUpdate(pos.above(height), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos.above(4), Blocks.STONE.defaultBlockState());
        }
        level.setBlockAndUpdate(bell, Blocks.BELL.defaultBlockState());
        player.snapTo(Vec3.atBottomCenterOf(visitor));
        reject(test, "unauthorized", () -> service.designateBarracks(player, bell));
        territories.found(level, owner, "Recruit" + owner.toString().substring(0, 6), "Barracks proof",
                TerritoryBounds.between(level.dimension().identifier(), bell.offset(-3, -1, -3), bell.offset(5, -1, 5),
                        false), RealmStyle.DEFAULT);
        var state = Blocks.BED.white().defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(foot, state.setValue(BedBlock.PART, BedPart.FOOT));
        test.startSequence().thenWaitUntil(() -> test.assertTrue(!level.canSeeSky(bell.above()) && !level.canSeeSky(bed.above()),
                        "Physical roof light has settled"))
                .thenExecute(() -> {
                    reject(test, "invalid_barracks", () -> service.designateBarracks(player, bell));
                    level.setBlockAndUpdate(bed, state.setValue(BedBlock.PART, BedPart.HEAD));
                    service.designateBarracks(player, bell);
                    test.assertTrue(service.isRegisteredBarracks(level, visitor, owner), "The roofed barracks has a complete bed");
                    test.assertTrue(!service.isRegisteredBarracks(level, bell.east(10), owner), "The owning territory alone is not a barracks");
                    var reopened = new RecruitmentService(server, kingdoms, roster, wanderers, territories, settlements,
                            () -> new RecruitmentService.Options(true, 3), (actor, villager, realm) -> false);
                    test.assertTrue(reopened.isRegisteredBarracks(level, visitor, owner),
                            "Rebuilding the service keeps the designation in world SavedData");
                    level.removeBlock(bed, false);
                    test.assertTrue(!reopened.isRegisteredBarracks(level, visitor, owner), "Breaking the bed makes the little barracks invalid");
                }).thenSucceed();
    }

    private static void reject(GameTestHelper test, String message, Runnable action) {
        try {
            action.run();
            throw test.assertionException("The invalid barracks registration succeeded.");
        } catch (IllegalStateException failure) {
            test.assertValueEqual(failure.getMessage(), "kingdomsofmc.recruitment." + message, "The resource requirement is explained");
        }
    }
}
