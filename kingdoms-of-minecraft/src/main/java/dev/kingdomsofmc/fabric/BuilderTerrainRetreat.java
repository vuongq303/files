package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A checked ground route to a dry surface during a construction safety stop. */
final class BuilderTerrainRetreat {
    private static final int RETRY_TICKS = 24;
    private static final int MAX_PATH_TARGETS = 8;
    private static final int ROUTE_CHECK_TICKS = 10;
    private static final int EXIT_RISE = 16;

    private WalkTarget order;
    private BlockPos destination;
    private long retryAt;
    private long checkAt;
    private long expiresAt;
    private int nextBatch;

    boolean arrived(ServerLevel level, Villager worker, BlockPos goal) {
        BlockPos stand = destination == null ? goal : destination;
        return worker.onGround() && worker.blockPosition().distSqr(stand) <= 1
                && dryStand(level, worker, worker.blockPosition());
    }

    boolean walk(ServerLevel level, Villager worker, BlockPos goal, Direction outward, long now) {
        if (order != null && now < expiresAt && worker.getNavigation().isInProgress()
                && !worker.getNavigation().isStuck() && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == order) {
            if (now < checkAt) return true;
            checkAt = now + ROUTE_CHECK_TICKS;
            if (safeRoute(level, worker, worker.getNavigation().getPath(), 8) && dryStand(level, worker, destination)) return true;
        }
        stop(worker);
        if (now < retryAt || worker.isInWater() || worker.isSleeping() || worker.isPassenger()) return false;
        retryAt = now + RETRY_TICKS;
        List<BlockPos> candidates = surfaces(level, worker, goal, outward);
        if (candidates.isEmpty()) return false;
        if (worker.onGround() && candidates.contains(worker.blockPosition())) {
            destination = worker.blockPosition();
            return true;
        }
        int batches = (candidates.size() + MAX_PATH_TARGETS - 1) / MAX_PATH_TARGETS;
        int first = Math.floorMod(nextBatch++, batches) * MAX_PATH_TARGETS;
        Path candidate = worker.getNavigation().createPath(candidates.subList(first,
                Math.min(first + MAX_PATH_TARGETS, candidates.size())).stream(), 0);
        if (candidate == null || !candidate.canReach() || !safeRoute(level, worker, candidate, Integer.MAX_VALUE)) return false;
        destination = candidate.getTarget();
        if (!dryStand(level, worker, destination)) return false;
        order = new WalkTarget(destination, .9F, 0);
        checkAt = now + ROUTE_CHECK_TICKS;
        expiresAt = now + Math.clamp((long) candidate.getNodeCount() * 16, 100, 900);
        worker.getBrain().setMemory(MemoryModuleType.WALK_TARGET, order);
        worker.getNavigation().moveTo(candidate, .9D);
        return true;
    }

    private static List<BlockPos> surfaces(ServerLevel level, Villager worker, BlockPos goal, Direction outward) {
        var candidates = new ArrayList<BlockPos>();
        int low = goal.getY() - 1;
        int high = Math.max(goal.getY(), worker.blockPosition().getY()) + EXIT_RISE;
        for (int x = -8; x <= 8; x += 2) {
            for (int z = -8; z <= 8; z += 2) {
                if (x * outward.getStepX() + z * outward.getStepZ() < -1) continue;
                BlockPos column = goal.offset(x, 0, z);
                if (!level.hasChunkAt(column)) continue;
                int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
                // An unrelated roof can be far above a reachable ramp or ledge under it.
                for (int y = low; y <= Math.min(height, high); y++) {
                    BlockPos stand = column.atY(y);
                    if (dryStand(level, worker, stand)) candidates.add(stand);
                }
                if (height > high && dryStand(level, worker, column.atY(height))) candidates.add(column.atY(height));
            }
        }
        candidates.sort(Comparator.<BlockPos>comparingInt(pos -> level.canSeeSky(pos.above()) ? 0 : 1)
                .thenComparingDouble(pos -> pos.distSqr(goal) + .2D * pos.distToCenterSqr(worker.position())));
        return candidates;
    }

    private static boolean dryStand(ServerLevel level, Villager worker, BlockPos pos) {
        if (pos == null || !level.isInsideBuildHeight(pos.below()) || !level.isInsideBuildHeight(pos.above())
                || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || wetOrBurning(level, pos) || wetOrBurning(level, pos.above())) return false;
        BlockPos floorPos = pos.below();
        var floor = level.getBlockState(floorPos);
        return !BuilderScaffolding.isScaffold(floor) && !BuilderRescue.isTemporary(floor)
                && floor.isFaceSturdy(level, floorPos, Direction.UP) && !wetOrBurning(level, floorPos)
                && level.noBlockCollision(worker, worker.getBoundingBox().move(Vec3.atBottomCenterOf(pos).subtract(worker.position())));
    }

    private static boolean safeRoute(ServerLevel level, Villager worker, Path path, int lookahead) {
        if (!BlueprintConstruction.safeWalkingPath(worker, path)) return false;
        int start = path.getNextNodeIndex();
        for (int i = start; i < path.getNodeCount() && i - start < lookahead; i++) {
            BlockPos pos = path.getNodePos(i);
            if (!level.hasChunkAt(pos) || wetOrBurning(level, pos) || wetOrBurning(level, pos.above())) return false;
        }
        return true;
    }

    private static boolean wetOrBurning(ServerLevel level, BlockPos pos) {
        var fluid = level.getFluidState(pos);
        return fluid.is(FluidTags.WATER) || fluid.is(FluidTags.LAVA);
    }

    void stop(Villager worker) {
        if (order != null && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == order) {
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            worker.getNavigation().stop();
        }
        order = null;
    }
}
