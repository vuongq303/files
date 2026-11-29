package dev.kingdomsofmc.fabric.items.mixin;

import dev.kingdomsofmc.fabric.items.ItemRules;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractVillager.class)
abstract class VillagerOffersMixin {
    @Inject(method = "getOffers", at = @At("RETURN"))
    private void kingdomsofmc$replaceMendingOffers(CallbackInfoReturnable<MerchantOffers> callback) {
        if (!ItemRules.active() || !ItemRules.rules().blockTradeMending()
                || !(((AbstractVillager) (Object) this).level() instanceof ServerLevel level)) {
            return;
        }
        for (var offer : callback.getReturnValue()) {
            var result = offer.getResult();
            ItemRules.removeMending(result);
            if (result.is(Items.ENCHANTED_BOOK)
                    && result.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()) {
                var replacement = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(Enchantments.PROTECTION);
                result.enchant(replacement, 1);
            }
        }
    }
}
