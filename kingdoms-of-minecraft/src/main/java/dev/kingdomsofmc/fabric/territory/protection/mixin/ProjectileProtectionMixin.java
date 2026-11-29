package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.phys.BlockHitResult;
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
        if (!(projectile.level() instanceof ServerLevel level) || hit.getType() == HitResult.Type.MISS) {
            return;
        }
        BlockPos at = switch (hit) {
            case BlockHitResult block -> block.getBlockPos();
            case EntityHitResult entity -> entity.getEntity().blockPosition();
            default -> BlockPos.containing(hit.getLocation());
        };
        if (!TerritoryProtection.mayProjectileHit(level, projectile, at)) {
            projectile.discard();
            callback.setReturnValue(ProjectileDeflection.NONE);
        }
    }
}
