package dev.kingdomsofmc.fabric.commandstick.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kingdomsofmc.fabric.CommandStick;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
abstract class CommandStickMenuMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void kingdomsofmc$denyStickDrop(int slot, int button, ContainerInput input, Player player, CallbackInfo callback) {
        if (!(player instanceof ServerPlayer)) return;
        var menu = (AbstractContainerMenu) (Object) this;
        boolean outside = slot == AbstractContainerMenu.SLOT_CLICKED_OUTSIDE && input == ContainerInput.PICKUP
                && CommandStick.isStick(menu.getCarried());
        boolean thrown = input == ContainerInput.THROW && slot >= 0 && slot < menu.slots.size()
                && CommandStick.isStick(menu.getSlot(slot).getItem());
        if (outside || thrown) {
            menu.broadcastFullState();
            callback.cancel();
        }
    }

    @WrapOperation(method = "doClick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)Lnet/minecraft/world/entity/item/ItemEntity;"))
    private ItemEntity kingdomsofmc$retainDisplacedStick(Player player, ItemStack stack, boolean trace, Prediction prediction,
                                                         Operation<ItemEntity> original) {
        if (player instanceof ServerPlayer serverPlayer && CommandStick.isStick(stack)) {
            CommandStick.retain(serverPlayer, stack);
            return null;
        }
        return original.call(player, stack, trace, prediction);
    }

    @Inject(method = "dropOrPlaceInInventory", at = @At("HEAD"), cancellable = true)
    private static void kingdomsofmc$returnStickFromClosedMenu(Player player, ItemStack stack, CallbackInfo callback) {
        if (player instanceof ServerPlayer serverPlayer && CommandStick.isStick(stack)) {
            CommandStick.retain(serverPlayer, stack);
            callback.cancel();
        }
    }
}
