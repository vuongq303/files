package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.FoundingTerrain;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
abstract class BlockItemMixin {
    @Inject(method = "placeBlock", at = @At("RETURN"))
    private void kingdoms$rememberTerrainPlacement(BlockPlaceContext context, BlockState block, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValue() && context.getPlayer() instanceof ServerPlayer player) {
            FoundingTerrain.rememberPlacement(player.level(), context.getClickedPos(), block);
        }
    }
}
