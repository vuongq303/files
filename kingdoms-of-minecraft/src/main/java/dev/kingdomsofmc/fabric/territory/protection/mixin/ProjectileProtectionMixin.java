package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownExperienceBottle;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Projectile.class)
abstract class ProjectileProtectionMixin {
    @Inject(method = "hitTargetOrDeflectSelf", at = @At("HEAD"), cancellable = true)
    private void kingdoms$hit(HitResult hit, CallbackInfoReturnable<ProjectileDeflection> callback) {
        Projectile projectile = (Projectile) (Object) this;
        if (!(projectile.level() instanceof ServerLevel level) || !(hit instanceof EntityHitResult entity)
                || projectile instanceof ThrownEnderpearl || projectile instanceof ThrownExperienceBottle
                || projectile instanceof AbstractThrownPotion) {
            return;
        }
        if (FriendlyFire.blocks(level, projectile, entity.getEntity())) {
            projectile.discard();
            callback.setReturnValue(ProjectileDeflection.NONE);
        }
    }
}
