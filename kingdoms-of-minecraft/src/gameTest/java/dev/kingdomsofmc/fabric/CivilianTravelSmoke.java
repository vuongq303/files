package dev.kingdomsofmc.fabric;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class CivilianTravelSmoke {
    @GameTest(structure = "kingdoms_game_test:royal_castle_arena",
            environment = "kingdoms_game_test:overworld_blueprint_working_day", maxTicks = 350)
    public void nativeVillagerKeepsMakingProgressAfterOldRouteTimeout(GameTestHelper test) {
        var start = new BlockPos(8, 14, 24);
        var end = start.east(34);
        var worker = prepareCommute(test, start, end);
        worker.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.075);
        worker.getNavigation().setRequiredPathLength(40);
        var sequence = test.startSequence();
        sequence.thenExecuteAfter(70, () -> {
            var path = worker.getNavigation().getPath();
            var target = Vec3.atBottomCenterOf(test.absolutePos(end));
            double distance = target.distanceTo(worker.position());
            test.assertTrue(path != null && path.canReach() && worker.getNavigation().isInProgress(),
                    "The villager walks a real path through the corridor, current " + worker.blockPosition()
                            + ", destination " + test.absolutePos(end));
            test.runAfterDelay(215, () -> {
                double current = target.distanceTo(worker.position());
                boolean walking = worker.getNavigation().isInProgress()
                        && worker.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET);
                test.assertTrue(current < 2.0 || walking && current < distance - 1.5,
                        "The commute advances after the old timeout, distance at tick 70 " + distance
                                + ", distance now " + current + ", path active " + walking);
                test.succeed();
            });
        });
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena",
            environment = "kingdoms_game_test:overworld_blueprint_working_day", maxTicks = 550)
    public void nativeVillagerContinuesPartialPathsWithoutAnotherOrder(GameTestHelper test) {
        var start = new BlockPos(8, 14, 24);
        var end = start.east(37);
        var worker = prepareCommute(test, start, end);
        worker.getNavigation().setRequiredPathLength(16);
        var target = Vec3.atBottomCenterOf(test.absolutePos(end));
        test.startSequence().thenWaitUntil(() -> test.assertTrue(target.distanceToSqr(worker.position()) < 2.0,
                "The villager reaches the destination through native partial paths, current " + worker.blockPosition()))
                .thenSucceed();
    }

    private static Villager prepareCommute(GameTestHelper test, BlockPos start, BlockPos end) {
        var level = test.getLevel();
        for (int x = start.getX() - 1; x <= end.getX() + 1; x++) {
            var place = new BlockPos(x, start.getY(), start.getZ());
            test.setBlock(place.below(), Blocks.STONE);
            test.setBlock(place, Blocks.AIR);
            test.setBlock(place.above(), Blocks.AIR);
        }
        var worker = test.spawn(EntityTypes.VILLAGER, start);
        // Issue a single commute and let the actual entity AI tick without unrelated schedule commands.
        KingdomsMod.active(level.getServer()).settlements.onUnload(worker, level);
        test.runAfterDelay(10, () -> worker.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                new WalkTarget(test.absolutePos(end), 1.0F, 0)));
        return worker;
    }
}
