package dev.kingdomsofmc.fabric.items.mixin;

import dev.kingdomsofmc.fabric.items.ItemRules;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.EnchantRandomlyFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

import java.util.function.Predicate;

@Mixin(EnchantRandomlyFunction.class)
abstract class EnchantRandomlyMixin {
    @Shadow @Final private boolean includeAdditionalCostComponent;

    @ModifyArg(method = "run(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/storage/loot/LootContext;)Lnet/minecraft/world/item/ItemStack;",
            at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;filter(Ljava/util/function/Predicate;)Ljava/util/stream/Stream;"))
    private Predicate<Holder<Enchantment>> kingdomsofmc$skipMendingInLootChoice(
            Predicate<Holder<Enchantment>> vanilla) {
        return ItemRules.active() && ItemRules.rules().blockLootMending() && !includeAdditionalCostComponent
                ? vanilla.and(holder -> !ItemRules.isMending(holder)) : vanilla;
    }

    @ModifyArgs(method = "run(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/storage/loot/LootContext;)Lnet/minecraft/world/item/ItemStack;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/storage/loot/functions/EnchantRandomlyFunction;enchantItem"
                    + "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;"
                    + "Lnet/minecraft/world/level/storage/loot/LootContext;)Lnet/minecraft/world/item/ItemStack;"))
    private void kingdomsofmc$replaceMendingOnTrade(Args args) {
        Holder<Enchantment> chosen = args.get(1);
        if (!ItemRules.active() || !includeAdditionalCostComponent || !ItemRules.isMending(chosen)) {
            return;
        }
        LootContext context = args.get(2);
        boolean trade = context.hasParameter(LootContextParams.ADDITIONAL_COST_COMPONENT_ALLOWED);
        ItemRules.Rules rules = ItemRules.rules();
        if (trade ? rules.blockTradeMending() : rules.blockLootMending()) {
            args.set(1, context.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.PROTECTION));
        }
    }
}
