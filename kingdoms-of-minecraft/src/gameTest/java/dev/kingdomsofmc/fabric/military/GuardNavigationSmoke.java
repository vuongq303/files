package dev.kingdomsofmc.fabric.military;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class GuardNavigationSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void airborneGuardKeepsRouteWhenFormationSlotMoves(GameTestHelper test) {
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        var guard = test.spawn(EntityTypes.VILLAGER, new BlockPos(3, 1, 3));
        guard.setOnGround(true);
        var routeGoal = test.absolutePos(new BlockPos(12, 1, 3));
        var nextGoal = Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(12, 1, 11)));
        var navigation = guard.getNavigation();
        GuardCombat.goTo(guard, routeGoal, 1.05F);
        var initial = navigation.getPath();
        test.assertTrue(initial != null && navigation.isInProgress(), "The soldier starts its ground route");

        guard.setOnGround(false);
        test.assertTrue(navigation.createPath(nextGoal.x, nextGoal.y, nextGoal.z, 1) == null,
                "Vanilla cannot replace the route while the guard is airborne");
        GuardCombat.goTo(guard, nextGoal, 1.05F);
        test.assertTrue(navigation.getPath() == initial && navigation.isInProgress(),
                "The failed replacement keeps the soldier's active route");

        guard.setOnGround(true);
        GuardCombat.goTo(guard, nextGoal, 1.05F);
        test.assertTrue(navigation.isInProgress() && navigation.getPath() != initial,
                "The updated formation route starts once the soldier lands");
        test.succeed();
    }
}
