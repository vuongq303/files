package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class BuilderWaterAccessSmoke {
    @GameTest(structure = "kingdoms_game_test:royal_castle_arena",
            environment = "kingdoms_game_test:overworld_blueprint_working_day", maxTicks = 1000)
    public void fallenBuilderSwimsBackToItsDryFooting(GameTestHelper test) {
        var level = test.getLevel();
        for (int x = 18; x <= 27; x++) {
            for (int z = 27; z <= 40; z++) {
                for (int y = 6; y <= 14; y++) {
                    level.setBlock(test.absolutePos(new BlockPos(x, y, z)),
                            (y == 6 ? Blocks.STONE : Blocks.WATER).defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            for (int z = 41; z <= 43; z++) {
                level.setBlock(test.absolutePos(new BlockPos(x, 14, z)), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        BlockPos footing = test.absolutePos(new BlockPos(22, 15, 41));
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(22, 17, 37));
        var originalId = worker.getUUID();
        var access = new BuilderWaterAccess();
        var previous = new Vec3[]{worker.position()};
        var maximumStep = new double[1];
        var wet = new boolean[1];
        test.onEachTick(() -> {
            maximumStep[0] = Math.max(maximumStep[0], previous[0].distanceTo(worker.position()));
            previous[0] = worker.position();
            wet[0] |= worker.isInWater();
            if (worker.isInWater() || access.controls(worker)) access.recover(level, worker, footing, level.getGameTime());
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(wet[0] && worker.onGround() && !worker.isInWater()
                        && !worker.isEyeInFluid(FluidTags.WATER) && footing.distToCenterSqr(worker.position()) < 1.5D,
                "The villager leaves the pool at its dry footing: feet " + worker.position() + ", was wet " + wet[0]
                        + ", air " + worker.getAirSupply() + ", controller " + access.controls(worker)))
                .thenExecute(() -> test.assertTrue(worker.isAlive() && worker.getUUID().equals(originalId) && maximumStep[0] < 1.1D,
                        "Recovery used collision-checked movement and preserved the same villager"))
                .thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena",
            environment = "kingdoms_game_test:overworld_blueprint_working_day", maxTicks = 1500)
    public void submergedBuilderReachesBothCellsAndReturnsForAir(GameTestHelper test) {
        var level = test.getLevel();
        for (int x = 18; x <= 27; x++) {
            for (int z = 25; z <= 40; z++) {
                for (int y = 6; y <= 14; y++) {
                    level.setBlock(test.absolutePos(new BlockPos(x, y, z)),
                            (y == 6 ? Blocks.STONE : Blocks.WATER).defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            for (int z = 41; z <= 44; z++) {
                level.setBlock(test.absolutePos(new BlockPos(x, 14, z)), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(22, 15, 43));
        BlockPos first = test.absolutePos(new BlockPos(22, 8, 30));
        BlockPos second = test.absolutePos(new BlockPos(22, 8, 29));
        var access = new BuilderWaterAccess();
        test.onEachTick(() -> {
            if (access.active()) access.tick(level, worker, level.getGameTime());
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(
                access.request(level, worker, first, false, List.of(first, second), level.getGameTime()),
                "A worker can choose an approach from dry ground"))
                .thenWaitUntil(() -> test.assertTrue(BuilderMotion.aquaticWorking(worker)
                                && worker.isEyeInFluid(FluidTags.WATER)
                                && BlueprintConstruction.inWorkRange(worker, first)
                                && BlueprintConstruction.inWorkRange(worker, second),
                        "Both authored cells are within the same underwater stance: " + worker.position()))
                .thenWaitUntil(() -> test.assertTrue(access.safeAtSurface(worker) && worker.isAlive()
                                && worker.getHealth() == worker.getMaxHealth(),
                        "The working villager returns for air before choking: " + worker.position()
                                + ", air " + worker.getAirSupply()))
                .thenSucceed();
    }
}
