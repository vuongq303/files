package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class BuilderScaffoldCleanupSmoke {
    @GameTest(maxTicks = 320, structure = "kingdoms_game_test:royal_castle_arena")
    public void villagerDescendsBeforeTemporaryTowerIsRemoved(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos ground = new BlockPos(30, 16, 30);
        for (int x = -2; x <= 6; x++) {
            for (int z = -2; z <= 2; z++) {
                var floor = ground.offset(x, 0, z);
                test.setBlock(floor, Blocks.STONE);
                for (int y = 1; y <= 12; y++) test.setBlock(floor.above(y), Blocks.AIR);
            }
        }
        Set<BlockPos> owned = new HashSet<>();
        for (int height = 1; height <= 8; height++) {
            var pos = test.absolutePos(ground.above(height));
            level.setBlock(pos, BuilderScaffolding.state(), Block.UPDATE_ALL);
            owned.add(pos);
        }
        var stale = test.absolutePos(ground.east(4).above());
        level.setBlock(stale, Blocks.SCAFFOLDING.defaultBlockState(), Block.UPDATE_ALL);
        owned.add(stale);
        var worker = test.spawn(EntityTypes.VILLAGER, ground.above(9));
        worker.setNoAi(false);
        worker.setPersistenceRequired();
        var helper = new BuilderScaffoldCleanup();
        double[] lastY = { worker.getY() };
        boolean[] didClimb = { false };
        test.onEachTick(() -> {
            helper.tick(level, owned, List.of(worker), null, Set.of(), level.getGameTime(), true);
            test.assertTrue(worker.getY() > lastY[0] - 0.6,
                    "The worker does not free-fall during scaffold cleanup: y=" + worker.getY());
            lastY[0] = worker.getY();
            didClimb[0] |= worker.isShiftKeyDown() && worker.onClimbable();
        });
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(owned.isEmpty(), "The helper should remove the whole tower after safe descent: held=" + owned.size()
                    + " y=" + worker.getY() + " onClimbable=" + worker.onClimbable());
        }).thenExecute(() -> {
            test.assertTrue(didClimb[0], "The worker actually descends the connected scaffold");
            test.assertTrue(level.getBlockState(stale).is(Blocks.SCAFFOLDING), "It leaves ordinary player-owned scaffold alone");
            test.assertTrue(!worker.isShiftKeyDown(), "The worker cancels its temporary crouch after reaching ground");
        }).thenSucceed();
    }

    @GameTest(maxTicks = 110, structure = "kingdoms_game_test:royal_castle_arena")
    public void cleanupWaitsForAnotherOccupantToLeave(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos ground = new BlockPos(30, 16, 30);
        test.setBlock(ground, Blocks.STONE);
        Set<BlockPos> owned = new HashSet<>();
        for (int y = 1; y <= 3; y++) {
            var pos = test.absolutePos(ground.above(y));
            level.setBlock(pos, BuilderScaffolding.state(), Block.UPDATE_ALL);
            owned.add(pos);
        }
        var stand = test.spawn(EntityTypes.ARMOR_STAND, ground.above(4));
        var helper = new BuilderScaffoldCleanup();
        test.onEachTick(() -> helper.tick(level, owned, List.of(), null, Set.of(), level.getGameTime(), true));
        test.startSequence().thenExecuteAfter(25, () -> {
            test.assertValueEqual(owned.size(), 3, "A different entity occupies this scaffold and protects its exit");
            stand.discard();
        }).thenWaitUntil(() -> {
            test.assertTrue(owned.isEmpty(), "The abandoned tower is removed after losing its last occupant");
        }).thenSucceed();
    }

    @GameTest(maxTicks = 110, structure = "kingdoms_game_test:royal_castle_arena")
    public void unloadedTowerDoesNotBlockCleanupOfSeparateLoadedTower(GameTestHelper test) {
        var level = test.getLevel();
        var foundation = new BlockPos(30, 16, 30);
        test.setBlock(foundation, Blocks.STONE);
        BlockPos local = test.absolutePos(foundation.above());
        BlockPos unavailable = local.offset(16_384, 0, 0);
        test.assertTrue(!level.isPositionEntityTicking(unavailable), "The second component starts unloaded");
        level.setBlock(local, BuilderScaffolding.state(), Block.UPDATE_ALL);
        Set<BlockPos> savedPositions = new HashSet<>(Set.of(local, unavailable));
        var helper = new BuilderScaffoldCleanup();
        test.onEachTick(() -> helper.tick(level, savedPositions, List.of(), null, Set.of(), level.getGameTime(), true));
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(level.getBlockState(local).isAir(), "The loaded scaffold is reclaimed independently");
            test.assertValueEqual(savedPositions, Set.of(unavailable), "The unloaded scaffold remains reserved");
            test.assertTrue(!level.isPositionEntityTicking(unavailable), "Cleanup does not load any remote chunk");
        }).thenSucceed();
    }
}
