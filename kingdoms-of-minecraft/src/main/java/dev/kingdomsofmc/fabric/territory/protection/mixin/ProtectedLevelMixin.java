package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class ProtectedLevelMixin {
    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void kingdoms$beforeTick(Entity entity, CallbackInfo callback) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (entity instanceof Projectile projectile && !TerritoryProtection.allowsProjectile(level, projectile,
                projectile.position().add(projectile.getDeltaMovement()))) {
            projectile.discard();
            callback.cancel();
            return;
        }
        TerritoryProtection.verifyResident(level, entity);
    }

    @Inject(method = "tickPassenger", at = @At("HEAD"))
    private void kingdoms$passenger(Entity vehicle, Entity passenger, CallbackInfo callback) {
        TerritoryProtection.verifyResident((ServerLevel) (Object) this, passenger);
    }
}
