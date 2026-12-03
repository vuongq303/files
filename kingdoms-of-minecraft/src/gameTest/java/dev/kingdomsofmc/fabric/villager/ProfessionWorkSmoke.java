package dev.kingdomsofmc.fabric.villager;

import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

public final class ProfessionWorkSmoke {
    @GameTest(maxTicks = 40)
    public void builderShowsTheCurrentItemAndSwingsTheRightHandOnImpact(GameTestHelper test) {
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(0, 1, 0));
        worker.setNoAi(true);
        worker.setLeftHanded(true);
        var cut = test.absolutePos(new BlockPos(1, 1, 0));
        var place = test.absolutePos(new BlockPos(1, 1, 1));
        test.assertTrue(ProfessionActions.builderBreakingItem(Blocks.STONE_BRICKS.defaultBlockState()) == Items.IRON_PICKAXE
                        && ProfessionActions.builderBreakingItem(Blocks.DIAMOND_ORE.defaultBlockState()) == Items.IRON_PICKAXE
                        && ProfessionActions.builderBreakingItem(Blocks.GRAVEL.defaultBlockState()) == Items.IRON_SHOVEL
                        && ProfessionActions.builderBreakingItem(Blocks.SAND.defaultBlockState()) == Items.IRON_SHOVEL
                        && ProfessionActions.builderBreakingItem(Blocks.DIRT.defaultBlockState()) == Items.IRON_SHOVEL
                        && ProfessionActions.builderBreakingItem(Blocks.BIRCH_LOG.defaultBlockState()) == Items.IRON_AXE
                        && ProfessionActions.builderBreakingItem(Blocks.BIRCH_LEAVES.defaultBlockState()) == Items.SHEARS,
                "Block tags choose a pickaxe, shovel, axe or shears without issuing equipment");
        var originalBlock = BlueprintPlan.placementItem(Blocks.BIRCH_SLAB.defaultBlockState());
        test.assertTrue(originalBlock == Items.BIRCH_SLAB
                        && BlueprintPlan.placementItem(Blocks.WATER.defaultBlockState()) == Items.WATER_BUCKET,
                "Placement props preserve the authored item and represent non-item blocks with their container");
        long now = test.getLevel().getGameTime();
        ProfessionActions.playBuildStroke(worker, Action.BUILD_CLEAR, 9, cut, Items.IRON_PICKAXE);
        var windUp = ProfessionActions.cue(worker);
        test.assertTrue(windUp.action() == Action.BUILD_CLEAR && windUp.startedAt() == now
                        && windUp.expiresAt() == now + 9 + ProfessionActions.BUILDER_RECOVERY_TICKS
                        && cut.equals(windUp.target()) && windUp.prop() == Items.IRON_PICKAXE && !worker.isSwinging(),
                "The builder holds a purely visual pickaxe while aiming at the obstruction before impact");
        test.runAfterDelay(9, () -> {
            ProfessionActions.playBuildImpact(worker, Action.BUILD_CLEAR, cut, Items.IRON_PICKAXE);
            test.assertTrue(windUp.equals(ProfessionActions.cue(worker)) && worker.isSwinging()
                            && worker.getCurrentSwing().hand() == InteractionHand.OFF_HAND,
                    "An on-time hit preserves its cue and swings the physical right arm of a left-handed worker");
            ProfessionActions.playBuildStroke(worker, Action.BUILD_PLACE, 5, place, originalBlock);
            var placement = ProfessionActions.cue(worker);
            test.assertTrue(placement.action() == Action.BUILD_PLACE
                            && placement.startedAt() == test.getLevel().getGameTime()
                            && placement.prop() == Items.BIRCH_SLAB && place.equals(placement.target())
                            && worker.getMainHandItem().isEmpty() && worker.getOffhandItem().isEmpty()
                            && worker.getInventory().isEmpty(),
                    "The prop changes to the exact placement material without putting items in actual hands or inventory");
            test.runAfterDelay(5, () -> {
                ProfessionActions.playBuildImpact(worker, Action.BUILD_PLACE, place, originalBlock);
                test.assertTrue(placement.equals(ProfessionActions.cue(worker)) && worker.isSwinging()
                                && worker.getCurrentSwing().hand() == InteractionHand.OFF_HAND,
                        "Placement keeps the announced prop and plays the vanilla right-hand motion at contact");
            });
            test.runAfterDelay(5 + ProfessionActions.BUILDER_RECOVERY_TICKS, () -> {
                test.assertTrue(ProfessionActions.cue(worker) == null, "The building pose returns to idle after recovery");
                test.succeed();
            });
        });
    }

    @GameTest(maxTicks = 30)
    public void builderSwitchesToScaffoldingAndUsesAnEmptyHandForCleanup(GameTestHelper test) {
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(0, 1, 0));
        worker.setNoAi(true);
        worker.setLeftHanded(true);
        var scaffold = test.absolutePos(new BlockPos(1, 1, 0));
        var masonry = scaffold.east();

        ProfessionActions.playBuildStroke(worker, Action.BUILD_PLACE, 5, masonry, Items.STONE_BRICKS);
        ProfessionActions.playBuildStroke(worker, Action.BUILD_PLACE, 5, scaffold, Items.SCAFFOLDING);
        var cue = ProfessionActions.cue(worker);
        test.assertTrue(cue.prop() == Items.SCAFFOLDING && scaffold.equals(cue.target()),
                "The shown authored block immediately switches to the scaffolding item and its temporary target");

        test.runAfterDelay(5, () -> {
            ProfessionActions.playBuildImpact(worker, Action.BUILD_PLACE, scaffold, Items.SCAFFOLDING);
            test.assertTrue(ProfessionActions.cue(worker).equals(cue)
                            && worker.isSwinging() && worker.getCurrentSwing().hand() == InteractionHand.OFF_HAND,
                    "The temporary block uses the scheduled right-hand placement swing");
            test.assertTrue(worker.getMainHandItem().isEmpty() && worker.getOffhandItem().isEmpty()
                            && worker.getInventory().isEmpty(),
                    "Showing scaffolding leaves both hands and the builder's actual inventory untouched");

            ProfessionActions.playBuildStroke(worker, Action.BUILD_CLEAR, 6, scaffold, Items.AIR);
            var cleanup = ProfessionActions.cue(worker);
            test.assertTrue(cleanup.action() == Action.BUILD_CLEAR && cleanup.prop() == Items.AIR
                            && scaffold.equals(cleanup.target()),
                    "The same work cue shows a bare right hand aimed at the scaffold for cleanup");
            test.runAfterDelay(6, () -> {
                ProfessionActions.playBuildImpact(worker, Action.BUILD_CLEAR, scaffold, Items.AIR);
                test.assertTrue(ProfessionActions.cue(worker).equals(cleanup)
                                && worker.isSwinging() && worker.getCurrentSwing().hand() == InteractionHand.OFF_HAND,
                        "The cleanup impact keeps the empty-hand cue and physically swings the right arm");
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
