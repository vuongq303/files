package dev.kingdomsofmc.fabric.items.mixin;

import dev.kingdomsofmc.fabric.items.ItemRules;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.stream.Stream;

@Mixin(EnchantmentHelper.class)
abstract class EnchantmentHelperMixin {
    @ModifyVariable(method = "getAvailableEnchantmentResults", at = @At("HEAD"), argsOnly = true)
    private static Stream<Holder<Enchantment>> kingdomsofmc$skipMendingInSelection(Stream<Holder<Enchantment>> choices) {
        return ItemRules.active() && ItemRules.rules().disableMending()
                ? choices.filter(holder -> !ItemRules.isMending(holder)) : choices;
    }

    @Inject(method = "getItemEnchantmentLevel", at = @At("HEAD"), cancellable = true)
    private static void kingdomsofmc$disableMendingLevel(Holder<Enchantment> enchantment, ItemInstance item,
            CallbackInfoReturnable<Integer> callback) {
        if (ItemRules.active() && ItemRules.rules().disableMending() && ItemRules.isMending(enchantment)) {
            callback.setReturnValue(0);
        }
    }

    @Inject(method = "getEnchantmentsForCrafting", at = @At("RETURN"), cancellable = true)
    private static void kingdomsofmc$excludeMendingFromAnvils(CallbackInfoReturnable<ItemEnchantments> callback) {
        if (ItemRules.active() && ItemRules.rules().disableMending()) {
            ItemEnchantments existing = callback.getReturnValue();
            ItemEnchantments filtered = ItemRules.withoutMending(existing);
            if (existing != filtered) {
                callback.setReturnValue(filtered);
            }
        }
    }

    @Redirect(method = {
            "runIterationOnItem(Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentVisitor;)V",
            "runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;"
                    + "Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentInSlotVisitor;)V",
            "getRandomItemWith(Lnet/minecraft/core/component/DataComponentType;"
                    + "Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Ljava/util/Optional;"
    },
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/ItemEnchantments;entrySet()Ljava/util/Set;"),
            require = 3)
    private static Set<Object2IntMap.Entry<Holder<Enchantment>>> kingdomsofmc$disableMendingEffects(
            ItemEnchantments source) {
        ItemEnchantments effects = ItemRules.active() && ItemRules.rules().disableMending()
                ? ItemRules.withoutMending(source) : source;
        return effects.entrySet();
    }
}
