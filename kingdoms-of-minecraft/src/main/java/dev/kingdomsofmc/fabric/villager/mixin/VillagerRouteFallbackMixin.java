package dev.kingdomsofmc.fabric.villager.mixin;

import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.MoveToTargetSink;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MoveToTargetSink.class)
abstract class VillagerRouteFallbackMixin {
    @Redirect(method = "tryComputePath", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/util/DefaultRandomPos;getPosTowards(Lnet/minecraft/world/entity/PathfinderMob;IILnet/minecraft/world/phys/Vec3;D)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 kingdoms$stayOnAssignedRoute(PathfinderMob actor, int width, int height, Vec3 target, double angle) {
        return actor instanceof Villager ? null : DefaultRandomPos.getPosTowards(actor, width, height, target, angle);
    }
}
