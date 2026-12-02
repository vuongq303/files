package dev.kingdomsofmc.fabric.villager;

import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

public final class ProfessionWorkSmoke {
    @GameTest(maxTicks = 40)
    public void builderWindUpContinuesThroughTheScheduledImpact(GameTestHelper test) {
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(0, 1, 0));
        worker.setNoAi(true);
        long now = test.getLevel().getGameTime();
        ProfessionActions.playBuildStroke(worker, Action.BUILD_CLEAR, 9);
        var windUp = ProfessionActions.cue(worker);
        test.assertTrue(windUp.action() == Action.BUILD_CLEAR && windUp.startedAt() == now
                        && windUp.expiresAt() == now + 9 + ProfessionActions.BUILDER_RECOVERY_TICKS,
                "The builder raises the hammer before the scheduled obstruction strike");
        test.runAfterDelay(9, () -> {
            ProfessionActions.playBuildImpact(worker, Action.BUILD_CLEAR);
            test.assertTrue(windUp.equals(ProfessionActions.cue(worker)),
                    "An on-time strike continues the synchronized stroke without restarting it");
            ProfessionActions.playBuildStroke(worker, Action.BUILD_PLACE, 5);
            var placement = ProfessionActions.cue(worker);
            test.assertTrue(placement.action() == Action.BUILD_PLACE
                            && placement.startedAt() == test.getLevel().getGameTime()
                            && worker.getMainHandItem().isEmpty(),
                    "Placement winds up before contact without issuing a hammer item");
            test.runAfterDelay(5, () -> {
                ProfessionActions.playBuildImpact(worker, Action.BUILD_PLACE);
                test.assertTrue(placement.equals(ProfessionActions.cue(worker)),
                        "The placed block uses the scheduled strike instead of starting a late swing");
            });
            test.runAfterDelay(5 + ProfessionActions.BUILDER_RECOVERY_TICKS, () -> {
                test.assertTrue(ProfessionActions.cue(worker) == null, "The building pose returns to idle after recovery");
                test.succeed();
            });
        });
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 100)
    public void fisherCastsOverWaterAndCatchesIntoInventory(GameTestHelper test) {
        var level = test.getLevel();
        var origin = new BlockPos(7, 12, 10);
        var water = origin.east(3);
        var station = origin.south();
        test.setBlock(origin.below(), Blocks.STONE);
        test.setBlock(station, Blocks.BARREL);
        test.setBlock(water.below(), Blocks.STONE);
        test.setBlock(water, Blocks.WATER);
        var fisher = test.spawn(EntityTypes.VILLAGER, origin);
        fisher.setNoAi(true);
        fisher.setVillagerData(fisher.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.FISHERMAN));
        fisher.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), test.absolutePos(station)));
        var behavior = new ProfessionWorkAtPoi();
        behavior.start(level, fisher, level.getGameTime());
        test.assertTrue(ProfessionActions.cue(fisher).action() == Action.CAST_ROD
                        && fisher.getInventory().countItem(Items.COD) == 0,
                "A valid nearby water source starts a cast before generating a catch");
        test.runAfterDelay(44, () -> {
            behavior.tick(level, fisher, level.getGameTime());
            test.assertTrue(ProfessionActions.cue(fisher).action() == Action.REEL_ROD
                            && fisher.getInventory().countItem(Items.COD) == 1,
                    "The completed cast reels in a real catch");
            test.assertTrue(fisher.getMainHandItem().isEmpty(), "The fisherman is not issued a rod item for display");
            test.succeed();
        });
    }
}
