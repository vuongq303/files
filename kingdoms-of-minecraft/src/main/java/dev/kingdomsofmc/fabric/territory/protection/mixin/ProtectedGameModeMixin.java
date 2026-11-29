package dev.kingdomsofmc.fabric.territory.protection.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ServerPlayerGameMode.class)
abstract class ProtectedGameModeMixin {
    @WrapMethod(method = "useItemOn")
    private InteractionResult kingdoms$use(ServerPlayer actor, Level level, ItemStack stack, InteractionHand hand,
                                           BlockHitResult hit, Operation<InteractionResult> original) {
        if (level instanceof ServerLevel serverLevel && !TerritoryProtection.mayUseBlock(serverLevel, actor,
                hit.getBlockPos(), stack.getItem() instanceof BlockItem)) {
            return InteractionResult.FAIL;
        }
        var previous = actor.containerMenu;
        InteractionResult result = original.call(actor, level, stack, hand, hit);
        TerritoryProtection.trackMenu(actor, previous, hit.getBlockPos(), Permission.CONTAINER);
        return result;
    }
}
