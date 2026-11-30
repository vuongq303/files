package dev.kingdomsofmc.fabric.commandstick.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kingdomsofmc.fabric.CommandStick;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class CommandStickCreativePacketMixin {
    @WrapOperation(method = "handleSetCreativeModeSlot", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)Lnet/minecraft/world/entity/item/ItemEntity;"))
    private ItemEntity kingdomsofmc$denyCreativeStickDrop(ServerPlayer player, ItemStack stack, boolean trace,
                                                          Prediction prediction, Operation<ItemEntity> original) {
        if (CommandStick.isStick(stack)) {
            player.containerMenu.broadcastFullState();
            return null;
        }
        return original.call(player, stack, trace, prediction);
    }
}
