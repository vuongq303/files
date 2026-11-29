package dev.kingdomsofmc.fabric.items.mixin;

import dev.kingdomsofmc.fabric.items.ItemRules;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
abstract class ItemStackMixin {
    @Shadow @Final private Holder<Item> item;
    @Shadow @Final private PatchedDataComponentMap components;
    @Unique private int kingdomsofmc$itemRulesVersion;

    @Inject(method = "<init>(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/PatchedDataComponentMap;)V",
            at = @At("RETURN"))
    private void kingdomsofmc$normalizeNewStack(Holder<Item> holder, int count, PatchedDataComponentMap map,
                                               CallbackInfo callback) {
        kingdomsofmc$normalize();
    }

    @Inject(method = {"getComponents", "getComponentsPatch", "immutableComponents"}, at = @At("HEAD"))
    private void kingdomsofmc$onAccessAfterRuleChange(CallbackInfoReturnable<?> callback) {
        if (ItemRules.active() && kingdomsofmc$itemRulesVersion != ItemRules.rules().version()) {
            kingdomsofmc$normalize();
        }
    }

    @Inject(method = "processDurabilityChange", at = @At("HEAD"), cancellable = true)
    private void kingdomsofmc$preventDamage(int amount, ServerLevel level, ServerPlayer player,
                                            CallbackInfoReturnable<Integer> callback) {
        ItemRules.Rules rules = ItemRules.rules();
        if (ItemRules.active() && ItemRules.protect(item, components, rules)) {
            ItemRules.restoreDamage(item, components, rules);
            callback.setReturnValue(0);
        }
    }

    @Inject(method = {"isBroken", "nextDamageWillBreak"}, at = @At("HEAD"), cancellable = true)
    private void kingdomsofmc$permitUsingWornWeapons(CallbackInfoReturnable<Boolean> callback) {
        ItemRules.Rules rules = ItemRules.rules();
        if (ItemRules.active() && ItemRules.protect(item, components, rules)) {
            ItemRules.restoreDamage(item, components, rules);
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "enchant", at = @At("HEAD"), cancellable = true)
    private void kingdomsofmc$rejectMending(Holder<Enchantment> enchantment, int level, CallbackInfo callback) {
        if (ItemRules.active() && ItemRules.rules().disableMending() && ItemRules.isMending(enchantment)) {
            callback.cancel();
        }
    }

    @Redirect(method = "set(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/component/PatchedDataComponentMap;set"
                    + "(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;"))
    private <T> T kingdomsofmc$filterComponent(PatchedDataComponentMap map, DataComponentType<T> type, T value) {
        if ((type == DataComponents.ENCHANTMENTS || type == DataComponents.STORED_ENCHANTMENTS)
                && value instanceof ItemEnchantments enchantments && ItemRules.active() && ItemRules.rules().disableMending()) {
            @SuppressWarnings("unchecked") T cleaned = (T) ItemRules.withoutMending(enchantments);
            return map.set(type, cleaned);
        }
        return map.set(type, value);
    }

    @Redirect(method = "set(Lnet/minecraft/core/component/TypedDataComponent;)Ljava/lang/Object;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/component/PatchedDataComponentMap;set"
                    + "(Lnet/minecraft/core/component/TypedDataComponent;)Ljava/lang/Object;"))
    private <T> T kingdomsofmc$filterTypedComponent(PatchedDataComponentMap map, TypedDataComponent<T> value) {
        return kingdomsofmc$filterComponent(map, value.type(), value.value());
    }

    @Inject(method = {
            "applyComponents(Lnet/minecraft/core/component/DataComponentPatch;)V",
            "applyComponents(Lnet/minecraft/core/component/DataComponentMap;)V",
            "applyComponentsAndValidate"
    }, at = @At("TAIL"))
    private void kingdomsofmc$normalizeAppliedComponents(CallbackInfo callback) {
        if (!ItemRules.active() || item == null) {
            return;
        }
        ItemRules.Rules rules = ItemRules.rules();
        if (rules.disableMending() || rules.removeExistingMending()) {
            ItemRules.removeMending(components);
        }
        ItemRules.restoreDamage(item, components, rules);
    }

    @Unique
    private void kingdomsofmc$normalize() {
        if (!ItemRules.active()) {
            return;
        }
        ItemRules.Rules rules = ItemRules.rules();
        kingdomsofmc$itemRulesVersion = rules.version();
        if (item == null) {
            return;
        }
        if (rules.removeExistingMending()) {
            ItemRules.removeMending(components);
        }
        ItemRules.restoreDamage(item, components, rules);
    }
}
