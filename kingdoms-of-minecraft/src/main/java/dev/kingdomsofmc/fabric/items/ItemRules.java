package dev.kingdomsofmc.fabric.items;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Shared rules for server item mutations. Client reads remain safe on both game distributions. */
public final class ItemRules {
    private static final TagKey<Item> WEAPONS = TagKey.create(Registries.ITEM,
            Identifier.fromNamespaceAndPath("kingdomsofmc", "weapons"));

    private static volatile Rules rules = new Rules(1, true, true, true, false, false, true, true, true, true);
    private static volatile boolean active;

    public record Rules(int version, boolean unbreakable, boolean restoreExistingDurability, boolean includeModdedWeapons,
                        boolean unbreakableArmor, boolean unbreakableNonWeaponTools, boolean disableMending,
                        boolean removeExistingMending, boolean disableMendingTrades, boolean disableMendingLoot) {
        public boolean blockTradeMending() {
            return disableMending || disableMendingTrades;
        }

        public boolean blockLootMending() {
            return disableMending || disableMendingLoot;
        }
    }

    private ItemRules() {}

    public static synchronized void configure(boolean unbreakable, boolean restoreExistingDurability,
            boolean includeModdedWeapons, boolean unbreakableArmor, boolean unbreakableNonWeaponTools,
            boolean disableMending, boolean removeExistingMending, boolean disableMendingTrades,
            boolean disableMendingLoot) {
        rules = new Rules(rules.version() + 1, unbreakable, restoreExistingDurability, includeModdedWeapons,
                unbreakableArmor, unbreakableNonWeaponTools, disableMending, removeExistingMending,
                disableMendingTrades, disableMendingLoot);
    }

    public static Rules rules() {
        return rules;
    }

    public static boolean active() {
        return active;
    }

    public static synchronized void activate() {
        Rules current = rules;
        configure(current.unbreakable(), current.restoreExistingDurability(), current.includeModdedWeapons(),
                current.unbreakableArmor(), current.unbreakableNonWeaponTools(), current.disableMending(),
                current.removeExistingMending(), current.disableMendingTrades(), current.disableMendingLoot());
        active = true;
    }

    public static void deactivate() {
        active = false;
    }

    public static boolean isMending(Holder<Enchantment> enchantment) {
        return enchantment.is(Enchantments.MENDING);
    }

    public static boolean protect(Holder<Item> holder, DataComponentMap components, Rules rules) {
        if (holder == null || components.getOrDefault(DataComponents.MAX_DAMAGE, 0) <= 0) {
            return false;
        }
        var equippable = components.get(DataComponents.EQUIPPABLE);
        if (equippable != null && equippable.slot().isArmor()) {
            return rules.unbreakableArmor();
        }
        Item item = holder.value();
        if (item == Items.BOW || item == Items.CROSSBOW || item == Items.TRIDENT || item == Items.MACE) {
            return rules.unbreakable();
        }
        boolean vanilla = holder.unwrapKey().map(key -> key.identifier().getNamespace().equals("minecraft"))
                .orElse(false);
        if ((vanilla || rules.includeModdedWeapons())
                && (holder.is(ItemTags.SWORDS) || holder.is(ItemTags.AXES) || holder.is(ItemTags.SPEARS)
                    || holder.is(WEAPONS))) {
            return rules.unbreakable();
        }
        return rules.unbreakableNonWeaponTools() && components.has(DataComponents.TOOL);
    }

    public static void restoreDamage(Holder<Item> item, PatchedDataComponentMap components, Rules rules) {
        if (rules.restoreExistingDurability() && components.getOrDefault(DataComponents.DAMAGE, 0) != 0
                && protect(item, components, rules)) {
            components.set(DataComponents.DAMAGE, 0);
        }
    }

    public static void removeMending(PatchedDataComponentMap components) {
        cleanComponent(components, DataComponents.ENCHANTMENTS);
        cleanComponent(components, DataComponents.STORED_ENCHANTMENTS);
    }

    public static void removeMending(ItemStack stack) {
        cleanComponent(stack, DataComponents.ENCHANTMENTS);
        cleanComponent(stack, DataComponents.STORED_ENCHANTMENTS);
    }

    private static void cleanComponent(PatchedDataComponentMap components, DataComponentType<ItemEnchantments> type) {
        ItemEnchantments original = components.get(type);
        ItemEnchantments cleaned = withoutMending(original);
        if (cleaned != original) {
            components.set(type, cleaned);
        }
    }

    private static void cleanComponent(ItemStack stack, DataComponentType<ItemEnchantments> type) {
        ItemEnchantments original = stack.get(type);
        ItemEnchantments cleaned = withoutMending(original);
        if (cleaned != original) {
            stack.set(type, cleaned);
        }
    }

    public static ItemEnchantments withoutMending(ItemEnchantments original) {
        if (original == null || original.isEmpty()) {
            return original;
        }
        for (Holder<Enchantment> enchantment : original.keySet()) {
            if (isMending(enchantment)) {
                ItemEnchantments.Mutable filtered = new ItemEnchantments.Mutable(original);
                filtered.removeIf(ItemRules::isMending);
                return filtered.toImmutable();
            }
        }
        return original;
    }
}
