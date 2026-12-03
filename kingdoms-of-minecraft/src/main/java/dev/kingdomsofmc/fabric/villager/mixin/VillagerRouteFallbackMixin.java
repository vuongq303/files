package dev.kingdomsofmc.fabric.villager.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.MoveToTargetSink;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(MoveToTargetSink.class)
abstract class VillagerRouteFallbackMixin {
    @Shadow private Path path;
    @Shadow private float speedModifier;
    @Unique private WalkTarget kingdoms$activeOrder;
    @Unique private WalkTarget kingdoms$retryOrder;
    @Unique private Path kingdoms$yieldPath;
    @Unique private long kingdoms$nextSearch;
    @Unique private long kingdoms$nextProbe;
    @Unique private long kingdoms$nextYield;
    @Unique private Vec3 kingdoms$checkedPosition;

    @Inject(method = "start(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V", at = @At("HEAD"))
    private void kingdoms$recordOrder(ServerLevel level, Mob actor, long now, CallbackInfo callback) {
        if (!(actor instanceof Villager)) return;
        kingdoms$activeOrder = actor.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        kingdoms$checkedPosition = actor.position();
        kingdoms$nextProbe = now + 16 + Math.floorMod(actor.getUUID().hashCode(), 9);
        kingdoms$yieldPath = null;
    }

    @Inject(method = "canStillUse(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)Z",
            at = @At("RETURN"), cancellable = true)
    private void kingdoms$finishReplacedOrder(ServerLevel level, Mob actor, long now, CallbackInfoReturnable<Boolean> callback) {
        if (!(actor instanceof Villager) || kingdoms$activeOrder == null || !callback.getReturnValue()) return;
        var current = actor.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if (current == kingdoms$activeOrder) return;
        if (kingdoms$matchesDestination(path, current) && current.getSpeedModifier() == speedModifier) {
            kingdoms$activeOrder = current;
        } else callback.setReturnValue(false);
    }

    @WrapOperation(method = {"tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V",
            "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)Z"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/behavior/MoveToTargetSink;tryComputePath(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/entity/ai/memory/WalkTarget;J)Z"))
    private boolean kingdoms$pacePathSearch(MoveToTargetSink sink, Mob actor, WalkTarget target, long now, Operation<Boolean> compute) {
        if (!(actor instanceof Villager)) return compute.call(sink, actor, target, now);
        Path previous = actor.getNavigation().getPath();
        if (kingdoms$matchesDestination(previous, target)) {
            path = previous;
            speedModifier = target.getSpeedModifier();
            kingdoms$retryOrder = null;
            actor.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
            return true;
        }
        if (now < kingdoms$nextSearch) {
            kingdoms$retryOrder = target;
            return false;
        }
        kingdoms$nextSearch = now + 12 + Math.floorMod(actor.getUUID().hashCode(), 9);
        float previousSpeed = speedModifier;
        boolean found = compute.call(sink, actor, target, now);
        if (found && path != null && (path.canReach() || path.getNodeCount() >= 3)) {
            kingdoms$retryOrder = null;
            return true;
        }
        // Failed and one-node paths must not interrupt a useful current path or consume the job.
        path = previous != null && !previous.isDone() ? previous : null;
        speedModifier = previousSpeed;
        kingdoms$retryOrder = target;
        return false;
    }

    @WrapOperation(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)Z",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/world/entity/ai/Brain;eraseMemory(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;)V"))
    private void kingdoms$rememberFailedOrder(Brain<?> brain, MemoryModuleType<?> memory, Operation<Void> erase,
                                              ServerLevel level, Mob actor) {
        var order = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if (actor instanceof Villager && order != null && order == kingdoms$retryOrder
                && order.getTarget().currentBlockPosition().distManhattan(actor.blockPosition()) > order.getCloseEnoughDist()) return;
        kingdoms$retryOrder = null;
        erase.call(brain, memory);
    }

    @WrapOperation(method = "stop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;stop()V"))
    private void kingdoms$keepInstalledSuccessor(PathNavigation navigation, Operation<Void> stop,
                                                 ServerLevel level, Mob actor, long now) {
        var order = actor.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if (actor instanceof Villager && kingdoms$activeOrder != null && order != kingdoms$activeOrder
                && kingdoms$matchesDestination(navigation.getPath(), order)) return;
        stop.call(navigation);
    }

    @Unique
    private static boolean kingdoms$matchesDestination(Path path, WalkTarget order) {
        return path != null && !path.isDone() && path.canReach() && order != null
                && path.getTarget().equals(order.getTarget().currentBlockPosition());
    }

    @Redirect(method = "tryComputePath", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/util/DefaultRandomPos;getPosTowards(Lnet/minecraft/world/entity/PathfinderMob;IILnet/minecraft/world/phys/Vec3;D)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 kingdoms$stayOnAssignedRoute(PathfinderMob actor, int width, int height, Vec3 target, double angle) {
        return actor instanceof Villager ? null : DefaultRandomPos.getPosTowards(actor, width, height, target, angle);
    }

    @WrapOperation(method = "stop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/world/entity/ai/Brain;eraseMemory(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;)V"))
    private void kingdoms$retainProgressingTarget(Brain<?> brain, MemoryModuleType<?> memory, Operation<Void> erase,
                                                   ServerLevel level, Mob actor, long now) {
        if (actor instanceof Villager villager) {
            var order = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
            boolean same = order != null && order == kingdoms$activeOrder;
            boolean changed = order != null && kingdoms$activeOrder != null && !same;
            boolean displaced = same && actor.getNavigation().isStuck();
            boolean sidestep = same && kingdoms$yieldPath != null && path == kingdoms$yieldPath;
            boolean progressed = same && kingdoms$canContinue(villager);
            kingdoms$activeOrder = null;
            kingdoms$yieldPath = null;
            kingdoms$checkedPosition = null;
            if (displaced && !brain.hasMemoryValue(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE)) {
                brain.setMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE, now);
            }
            if (changed || sidestep || progressed || displaced) return;
        }
        erase.call(brain, memory);
    }

    @Inject(method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V", at = @At("TAIL"))
    private void kingdoms$yieldOnCrowdedPath(ServerLevel level, Mob actor, long now, CallbackInfo callback) {
        if (!(actor instanceof Villager villager) || path == null || path.isDone() || kingdoms$yieldPath != null
                || now < kingdoms$nextProbe || !actor.onGround() || villager.isAggressive() || villager.isPassenger()) return;
        Vec3 position = actor.position();
        Vec3 last = kingdoms$checkedPosition;
        kingdoms$checkedPosition = position;
        kingdoms$nextProbe = now + 16 + Math.floorMod(actor.getUUID().hashCode(), 9);
        if (last == null || last.distanceToSqr(position) >= 0.2025D || now < kingdoms$nextYield) return;

        Vec3 next = path.getNextEntityPos(actor).subtract(position);
        if (next.horizontalDistanceSqr() < 0.01D) return;
        Direction forward = Direction.getApproximateNearest(next.x, 0, next.z);
        AABB ahead = actor.getBoundingBox().move(Vec3.atLowerCornerOf(forward.getUnitVec3i()).scale(0.78D));
        var nearby = level.getEntitiesOfClass(LivingEntity.class, actor.getBoundingBox().inflate(1.5D, 0.35D, 1.5D),
                other -> other != actor && other.isAlive() && other.isPushable());
        if (nearby.stream().noneMatch(other -> other.getBoundingBox().intersects(ahead))) return;
        kingdoms$nextYield = now + 60;
        BlockPos here = villager.blockPosition();
        var right = here.relative(forward.getClockWise());
        var left = here.relative(forward.getCounterClockWise());
        var lane = kingdoms$detour(level, villager, here, right, forward, nearby);
        if (lane == null) lane = kingdoms$detour(level, villager, here, left, forward, nearby);
        if (lane != null && villager.getNavigation().moveTo(lane, speedModifier)) kingdoms$yieldPath = lane;
    }

    @Unique
    private static Path kingdoms$detour(ServerLevel level, Villager actor, BlockPos here, BlockPos side,
                                        Direction forward, List<LivingEntity> nearby) {
        BlockPos ahead = side.relative(forward);
        if (!kingdoms$freeLane(level, actor, side, nearby) || !kingdoms$freeLane(level, actor, ahead, nearby)) return null;
        return new Path(List.of(new Node(here.getX(), here.getY(), here.getZ()), new Node(side.getX(), side.getY(), side.getZ()),
                new Node(ahead.getX(), ahead.getY(), ahead.getZ())), ahead, true);
    }

    @Unique
    private static boolean kingdoms$freeLane(ServerLevel level, Villager actor, BlockPos stand, List<LivingEntity> nearby) {
        if (!level.hasChunkAt(stand) || !level.getWorldBorder().isWithinBounds(stand)) return false;
        var floor = stand.below();
        if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                || !level.getFluidState(stand).isEmpty()) return false;
        AABB space = actor.getBoundingBox().move(Vec3.atBottomCenterOf(stand).subtract(actor.position()));
        return level.noCollision(actor, space) && nearby.stream().noneMatch(other -> other.getBoundingBox().intersects(space));
    }

    @Unique
    private boolean kingdoms$canContinue(Villager villager) {
        if (path == null || !path.isDone() || path.canReach() || path.getNodeCount() < 3
                || villager.getNavigation().isStuck()) return false;
        var order = villager.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if (order == null) return false;
        var target = order.getTarget().currentBlockPosition();
        if (!target.equals(path.getTarget()) || target.distManhattan(villager.blockPosition()) <= order.getCloseEnoughDist()) {
            return false;
        }
        // A search can reach the edge of its local budget before reaching a distant destination.
        // Continue from that frontier only when it was actually reached and made useful progress.
        var first = path.getNode(0).asBlockPos();
        var last = path.getEndNode().asBlockPos();
        return last.distSqr(villager.blockPosition()) <= 4
                && first.distManhattan(target) - last.distManhattan(target) >= 2;
    }
}
