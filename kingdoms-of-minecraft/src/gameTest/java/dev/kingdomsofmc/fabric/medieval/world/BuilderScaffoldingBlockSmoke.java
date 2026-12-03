package dev.kingdomsofmc.fabric.medieval.world;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BuilderScaffoldingBlockSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 40)
    public void workScaffoldsRemainDistinctAndYieldNoItems(GameTestHelper test) {
        var level = test.getLevel();
        var temporary = test.absolutePos(new BlockPos(8, 20, 10));
        var normal = temporary.east(6);
        for (int x = 0; x <= 3; x++) {
            level.setBlockAndUpdate(temporary.west(x).below(), Blocks.STONE.defaultBlockState());
        }
        level.setBlockAndUpdate(normal.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(normal, Blocks.SCAFFOLDING.defaultBlockState());
        level.setBlockAndUpdate(temporary, BuilderScaffolding.state());

        var state = level.getBlockState(temporary);
        test.assertTrue(BuilderScaffolding.isScaffold(state) && state.is(BlockTags.CLIMBABLE)
                        && state.isPathfindable(PathComputationType.LAND)
                        && state.getBlock().asItem() == Items.AIR,
                "The work platform is climbable and has no recoverable block item");
        test.assertTrue(!state.isFaceSturdy(level, temporary, Direction.UP)
                        && state.getCollisionShape(level, temporary).max(Direction.Axis.Y) == 1D,
                "Temporary scaffolding supports feet but cannot anchor permanent attachments");
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(5, 20, 10));
        worker.setOnGround(true);
        var approach = worker.getNavigation().createPath(temporary, 0);
        test.assertTrue(approach != null && approach.canReach() && approach.getTarget().equals(temporary),
                "Vanilla villager navigation can reach the base of a supported work platform");
        test.assertTrue(level.getBlockState(normal).is(Blocks.SCAFFOLDING)
                        && !BuilderScaffolding.isScaffold(level.getBlockState(normal)),
                "The original scaffold is a different block and remains outside project cleanup");
        test.assertTrue(!new PistonStructureResolver(level, temporary.south(), Direction.NORTH, true).resolve(),
                "A piston cannot detach a work platform from its recorded position");

        var player = test.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(temporary.west()));
        test.runBeforeTestEnd(() -> level.getServer().getPlayerList().remove(player));
        test.assertTrue(player.gameMode.destroyBlock(temporary) && level.getBlockState(temporary).isAir(),
                "A Survival player can remove the platform");
        test.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(temporary).inflate(2)).isEmpty(),
                "Breaking the temporary platform yields no items");

        level.setBlockAndUpdate(temporary, BuilderScaffolding.state());
        var center = Vec3.atCenterOf(temporary);
        level.explode(null, center.x, center.y, center.z, 2, Level.ExplosionInteraction.TNT);
        test.assertTrue(level.getBlockState(temporary).isAir()
                        && level.getEntitiesOfClass(ItemEntity.class, new AABB(temporary).inflate(2),
                                item -> !item.getItem().is(Items.COBBLESTONE)).isEmpty()
                        && level.getBlockState(normal).is(Blocks.SCAFFOLDING),
                "An explosion yields no scaffold items and leaves nearby Vanilla scaffolding intact");
        test.succeed();
    }
}
