package dev.kingdomsofmc.fabric.territory.protection.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BucketItem.class)
abstract class BucketProtectionMixin {
    @WrapOperation(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;mayInteract(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean kingdoms$collect(Level level, Entity actor, BlockPos at, Operation<Boolean> original) {
        return original.call(level, actor, at)
                && (!(level instanceof ServerLevel serverLevel) || TerritoryProtection.mayAct(
                        serverLevel, actor, at, Permission.BUILD));
    }

    @Inject(method = "emptyContents", at = @At("HEAD"), cancellable = true)
    private void kingdoms$pour(LivingEntity actor, Level level, BlockPos at, BlockHitResult hit,
                                CallbackInfoReturnable<Boolean> callback) {
        if (level instanceof ServerLevel serverLevel
                && !TerritoryProtection.mayAct(serverLevel, actor, at, Permission.BUILD)) {
            callback.setReturnValue(false);
        }
    }
}
