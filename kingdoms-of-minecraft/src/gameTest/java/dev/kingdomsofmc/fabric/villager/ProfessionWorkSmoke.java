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
