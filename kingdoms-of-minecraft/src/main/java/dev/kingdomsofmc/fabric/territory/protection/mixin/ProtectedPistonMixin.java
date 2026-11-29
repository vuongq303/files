package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(PistonStructureResolver.class)
abstract class ProtectedPistonMixin {
    @Shadow @Final private Level level;
    @Shadow @Final private BlockPos pistonPos;
    @Shadow @Final private Direction pistonDirection;
    @Shadow @Final private Direction pushDirection;
    @Shadow @Final private List<BlockPos> toPush;
    @Shadow @Final private List<BlockPos> toDestroy;

    @Inject(method = "resolve", at = @At("RETURN"), cancellable = true)
    private void kingdoms$resolve(CallbackInfoReturnable<Boolean> callback) {
        if (!callback.getReturnValue() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!TerritoryProtection.mayTransfer(serverLevel, pistonPos, pistonPos.relative(pistonDirection))) {
            callback.setReturnValue(false);
            return;
        }
        for (BlockPos pos : toPush) {
            if (!TerritoryProtection.mayTransfer(serverLevel, pistonPos, pos)
                    || !TerritoryProtection.mayTransfer(serverLevel, pistonPos, pos.relative(pushDirection))) {
                callback.setReturnValue(false);
                return;
            }
        }
        for (BlockPos pos : toDestroy) {
            if (!TerritoryProtection.mayTransfer(serverLevel, pistonPos, pos)) {
                callback.setReturnValue(false);
                return;
            }
        }
    }
}
