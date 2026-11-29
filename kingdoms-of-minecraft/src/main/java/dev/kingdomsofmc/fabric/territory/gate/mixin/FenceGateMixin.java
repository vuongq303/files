package dev.kingdomsofmc.fabric.territory.gate.mixin;

import dev.kingdomsofmc.fabric.territory.gate.GateService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FenceGateBlock.class)
abstract class FenceGateMixin {
    @Inject(method = "useWithoutItem", at = @At("HEAD"), cancellable = true)
    private void kingdoms$checkRegisteredGate(BlockState state, Level level, BlockPos position, Player player,
                                               BlockHitResult hit, CallbackInfoReturnable<InteractionResult> callback) {
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            GateService gates = GateService.active(serverLevel);
            if (gates != null && gates.interact(serverPlayer, position)) callback.setReturnValue(InteractionResult.SUCCESS);
        }
    }

    @Inject(method = "neighborChanged", at = @At("HEAD"), cancellable = true)
    private void kingdoms$controlRegisteredGate(BlockState state, Level level, BlockPos position, Block neighbor,
                                                 Orientation orientation, boolean moving, CallbackInfo callback) {
        if (level instanceof ServerLevel serverLevel) {
            GateService gates = GateService.active(serverLevel);
            if (gates != null && gates.managed(serverLevel, position)) callback.cancel();
        }
    }
}
