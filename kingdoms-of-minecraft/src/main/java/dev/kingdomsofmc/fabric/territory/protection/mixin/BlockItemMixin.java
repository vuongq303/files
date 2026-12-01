package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.FoundingTerrain;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
abstract class BlockItemMixin {
    @Inject(method = "placeBlock", at = @At("HEAD"), cancellable = true)
    private void kingdoms$placement(BlockPlaceContext context, BlockState block, CallbackInfoReturnable<Boolean> callback) {
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockPos pos = context.getClickedPos();
        if (!TerritoryProtection.mayAct(level, context.getPlayer(), pos, Permission.BUILD)) {
            callback.setReturnValue(false);
            return;
        }
        BlockPos second = switch (block.getBlock()) {
            case DoorBlock ignored -> pos.above();
            case DoublePlantBlock ignored -> pos.above();
            case BedBlock ignored -> pos.relative(block.getValue(BedBlock.FACING));
            default -> null;
        };
        if (second != null && !TerritoryProtection.mayAct(level, context.getPlayer(), second, Permission.BUILD)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "placeBlock", at = @At("RETURN"))
    private void kingdoms$rememberTerrainPlacement(BlockPlaceContext context, BlockState block, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValue() && context.getPlayer() instanceof ServerPlayer player) {
            FoundingTerrain.rememberPlacement(player.level(), context.getClickedPos(), block);
        }
    }
}
