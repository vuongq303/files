package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FlowingFluid.class)
abstract class FluidProtectionMixin {
    @Inject(method = "spreadTo", at = @At("HEAD"), cancellable = true)
    private void kingdoms$spread(LevelAccessor level, BlockPos destination, BlockState replacing, Direction incoming,
                                 FluidState fluid, CallbackInfo callback) {
        if (level instanceof ServerLevel serverLevel && !TerritoryProtection.mayTransfer(
                serverLevel, destination.relative(incoming.getOpposite()), destination)) {
            callback.cancel();
        }
    }
}
