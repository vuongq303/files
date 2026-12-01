package dev.kingdomsofmc.fabric.territory.protection.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.kingdomsofmc.fabric.FoundingTerrain;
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
abstract class FoundingFluidMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void kingdomsofmc$deferFoundingFluidTick(ServerLevel level, BlockPos pos, BlockState block, FluidState fluid,
                                                  CallbackInfo ci) {
        if (!FoundingTerrain.blocksFluidAt(level, pos)) return;
        // A cancelled founding survey should leave its remaining water and lava functional.
        level.scheduleTick(pos, fluid.getType(), Math.max(20, fluid.getType().getTickDelay(level)));
        ci.cancel();
    }

    // Intercept the virtual call so this also covers LavaFluid's own spreadTo implementation.
    @WrapWithCondition(method = {"spread", "spreadToSides"}, at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/material/FlowingFluid;spreadTo(Lnet/minecraft/world/level/LevelAccessor;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)V"), require = 2)
    private boolean kingdomsofmc$allowFoundingFluidSpread(FlowingFluid fluid, LevelAccessor level, BlockPos target,
                                                        BlockState replaced, Direction direction, FluidState state) {
        return !(level instanceof ServerLevel server) || !FoundingTerrain.blocksFluidAt(server, target);
    }
}
