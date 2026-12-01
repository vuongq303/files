package dev.kingdomsofmc.fabric.items;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Caches legal, compatible maximum-level enchantments for issued equipment. */
public final class MaximumEnchantments {
    private final Map<Item, ItemEnchantments> templates = new HashMap<>();
    private Registry<Enchantment> registry;

    public void apply(ServerLevel level, ItemStack stack) {
        Registry<Enchantment> activeRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        if (registry != activeRegistry) {
            templates.clear();
            registry = activeRegistry;
        }
        ItemEnchantments required = templates.computeIfAbsent(stack.getItem(), ignored -> select(activeRegistry, stack));
        if (!required.equals(EnchantmentHelper.getEnchantmentsForCrafting(stack))) {
            EnchantmentHelper.setEnchantments(stack, required);
        }
    }

    private static ItemEnchantments select(Registry<Enchantment> registry, ItemStack stack) {
        var compatible = registry.listElements()
                .filter(holder -> suitable(holder, stack))
                .sorted(Comparator.comparingInt((Holder.Reference<Enchantment> holder) -> preference(holder))
                        .thenComparing(holder -> holder.key().identifier()))
                .toList();
        List<Holder<Enchantment>> selected = new ArrayList<>();
        var result = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (var contender : compatible) {
            if (selected.stream().allMatch(previous -> Enchantment.areCompatible(previous, contender))) {
                result.set(contender, contender.value().getMaxLevel());
                selected.add(contender);
            }
        }
        return result.toImmutable();
    }

    static boolean suitable(Holder<Enchantment> holder, ItemStack stack) {
        return !holder.is(Enchantments.MENDING) && !holder.is(Enchantments.BINDING_CURSE)
                && !holder.is(Enchantments.VANISHING_CURSE) && !holder.is(EnchantmentTags.CURSE)
                && holder.value().isSupportedItem(stack);
    }

    private static int preference(Holder<Enchantment> enchantment) {
        return enchantment.is(Enchantments.PROTECTION) || enchantment.is(Enchantments.SHARPNESS)
                || enchantment.is(Enchantments.INFINITY) || enchantment.is(Enchantments.PIERCING)
                || enchantment.is(Enchantments.DEPTH_STRIDER) || enchantment.is(Enchantments.LOYALTY)
                || enchantment.is(Enchantments.DENSITY) ? 0 : 1;
    }
}
