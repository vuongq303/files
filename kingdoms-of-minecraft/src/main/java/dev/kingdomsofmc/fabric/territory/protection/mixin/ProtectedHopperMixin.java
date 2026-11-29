package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
abstract class ProtectedHopperMixin {
    @Inject(method = "ejectItems", at = @At("HEAD"), cancellable = true)
    private static void kingdoms$eject(Level level, BlockPos origin, HopperBlockEntity hopper,
                                       CallbackInfoReturnable<Boolean> callback) {
        if (level instanceof ServerLevel serverLevel && !TerritoryProtection.mayTransfer(serverLevel, origin,
                origin.relative(hopper.getBlockState().getValue(HopperBlock.FACING)))) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true)
    private static void kingdoms$collect(Level level, Hopper hopper, CallbackInfoReturnable<Boolean> callback) {
        if (level instanceof ServerLevel serverLevel) {
            BlockPos at = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY(), hopper.getLevelZ());
            if (!TerritoryProtection.mayTransfer(serverLevel, at.above(), at)) {
                callback.setReturnValue(false);
            }
        }
    }
}
