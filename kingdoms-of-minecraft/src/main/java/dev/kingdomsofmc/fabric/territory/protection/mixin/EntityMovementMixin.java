package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class EntityMovementMixin {
    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true)
    private Vec3 kingdoms$movement(Vec3 displacement) {
        Entity entity = (Entity) (Object) this;
        return entity.level() instanceof ServerLevel level
                ? TerritoryProtection.movement(level, entity, displacement) : displacement;
    }

    @Inject(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), cancellable = true)
    private void kingdoms$portal(TeleportTransition transition, CallbackInfoReturnable<Entity> callback) {
        if (!TerritoryProtection.allowsTeleport((Entity) (Object) this, transition)) {
            callback.setReturnValue(null);
        }
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void kingdoms$teleport(double x, double y, double z, CallbackInfo callback) {
        Entity entity = (Entity) (Object) this;
        if (entity.level() instanceof ServerLevel level
                && !TerritoryProtection.allowsTeleport(level, entity, new Vec3(x, y, z))) {
            callback.cancel();
        }
    }
}
