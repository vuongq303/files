package dev.kingdomsofmc.fabric.commandstick.client.mixin;

import dev.kingdomsofmc.fabric.CommandStick;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreativeModeInventoryScreen.class)
abstract class CommandStickCreativeScreenMixin {
    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void kingdomsofmc$keepCreativeStick(Slot slot, int slotId, int button, ContainerInput input, CallbackInfo callback) {
        var menu = ((MenuAccess<?>) (Object) this).getMenu();
        boolean outside = slotId == AbstractContainerMenu.SLOT_CLICKED_OUTSIDE
                && (input == ContainerInput.PICKUP || input == ContainerInput.THROW)
                && CommandStick.isStick(menu.getCarried());
        boolean thrown = input == ContainerInput.THROW && slot != null && CommandStick.isStick(slot.getItem());
        if (outside || thrown) callback.cancel();
    }
}
