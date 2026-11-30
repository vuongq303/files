package dev.kingdomsofmc.fabric.villager.mixin;

import dev.kingdomsofmc.fabric.military.VillageDefense;
import net.minecraft.world.entity.ai.behavior.ShowTradesToPlayer;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShowTradesToPlayer.class)
abstract class GuardTradeDisplayMixin {
    @Inject(method = "clearHeldItem", at = @At("HEAD"), cancellable = true)
    private static void kingdoms$keepMilitaryHandEmptyOfTrades(Villager villager, CallbackInfo callback) {
        if (VillageDefense.carriesMilitaryEquipment(villager)) callback.cancel();
    }

    @Inject(method = "displayAsHeldItem", at = @At("HEAD"), cancellable = true)
    private static void kingdoms$keepMilitaryWeapon(Villager villager, ItemStack display, CallbackInfo callback) {
        if (VillageDefense.carriesMilitaryEquipment(villager)) callback.cancel();
    }
}
