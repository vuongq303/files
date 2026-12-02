package dev.kingdomsofmc.fabric.villager.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.MoveToTargetSink;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MoveToTargetSink.class)
abstract class VillagerRouteFallbackMixin {
    @Shadow private Path path;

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
        if (actor instanceof Villager villager && kingdoms$canContinue(villager)) return;
        erase.call(brain, memory);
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
