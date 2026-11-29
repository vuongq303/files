package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.EndCrystalItem;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
abstract class ItemUseOnMixin {
    @Inject(method = "useOn", at = @At("HEAD"), cancellable = true)
    private void kingdoms$useOn(UseOnContext context, CallbackInfoReturnable<InteractionResult> callback) {
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockPos clicked = context.getClickedPos();
        if (!TerritoryProtection.mayAct(level, context.getPlayer(), clicked, Permission.BUILD)) {
            callback.setReturnValue(InteractionResult.FAIL);
            return;
        }
        boolean usesAdjacentPosition = switch (context.getItemInHand().getItem()) {
            case ArmorStandItem ignored -> true;
            case EndCrystalItem ignored -> true;
            case FireChargeItem ignored -> true;
            case FlintAndSteelItem ignored -> true;
            case HangingEntityItem ignored -> true;
            case SpawnEggItem ignored -> true;
            default -> false;
        };
        if (usesAdjacentPosition && !TerritoryProtection.mayAct(level, context.getPlayer(),
                clicked.relative(context.getClickedFace()), Permission.BUILD)) {
            callback.setReturnValue(InteractionResult.FAIL);
        }
    }
}
