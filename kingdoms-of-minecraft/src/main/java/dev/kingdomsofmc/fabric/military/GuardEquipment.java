package dev.kingdomsofmc.fabric.military;

import dev.kingdomsofmc.fabric.items.MaximumEnchantments;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;

import java.util.List;

final class GuardEquipment {
    static final String ISSUED = "kingdomsofmc_military_kit";
    private static final List<EquipmentSlot> ARMOR = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    enum Weapon {
        SWORD(Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, 7),
        AXE(Items.DIAMOND_AXE, Items.NETHERITE_AXE, 9),
        SPEAR(Items.DIAMOND_SPEAR, Items.NETHERITE_SPEAR, 6),
        BOW(Items.BOW, Items.BOW, 0),
        CROSSBOW(Items.CROSSBOW, Items.CROSSBOW, 0);

        final Item diamond;
        final Item netherite;
        final float damage;

        Weapon(Item diamond, Item netherite, float damage) {
            this.diamond = diamond;
            this.netherite = netherite;
            this.damage = damage;
        }
    }

    private final MaximumEnchantments enchantments = new MaximumEnchantments();

    void equip(ServerLevel level, Villager guard, VillageDefense.Role role, VillageDefense.Options options) {
        guard.setCanPickUpLoot(false);
        boolean netherite = options.minimumArmorTier() == VillageDefense.ArmorTier.NETHERITE || role.elite();
        for (EquipmentSlot slot : ARMOR) {
            if (options.forceFullArmor() || !guard.getItemBySlot(slot).isEmpty()) {
                maintain(level, guard, slot, armor(slot, netherite), armor(slot, true), options);
            }
        }
        Weapon weapon = role.weapon();
        if (guard.removeTag("kingdomsofmc.work_tool")) {
            guard.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
        maintain(level, guard, EquipmentSlot.MAINHAND,
                netherite ? weapon.netherite : weapon.diamond, weapon.netherite, options);
        if (role.shield()) {
            maintain(level, guard, EquipmentSlot.OFFHAND, Items.SHIELD, Items.SHIELD, options);
        } else if (issued(guard.getOffhandItem())) {
            guard.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        }
    }

    void disarmCivilian(ServerLevel level, Villager villager, boolean allowArmor) {
        for (EquipmentSlot slot : ARMOR) {
            ItemStack stack = villager.getItemBySlot(slot);
            if (isArmor(slot, stack) && (!allowArmor || villager.isBaby() || issued(stack))) {
                remove(level, villager, slot);
            }
        }
        if (issued(villager.getMainHandItem()) || ((!allowArmor || villager.isBaby())
                && (villager.getMainHandItem().is(Items.DIAMOND_SWORD) || villager.getMainHandItem().is(Items.NETHERITE_SWORD)))) {
            remove(level, villager, EquipmentSlot.MAINHAND);
        }
        if (issued(villager.getOffhandItem()) || villager.isBaby() && villager.getOffhandItem().is(Items.SHIELD)) {
            remove(level, villager, EquipmentSlot.OFFHAND);
        }
    }

    private void maintain(ServerLevel level, Villager guard, EquipmentSlot slot, Item item, Item acceptedUpgrade,
                          VillageDefense.Options options) {
        ItemStack stack = guard.getItemBySlot(slot);
        if (!stack.is(item) && !stack.is(acceptedUpgrade)) {
            if (!remove(level, guard, slot)) {
                return;
            }
            stack = new ItemStack(item);
            CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.putBoolean(ISSUED, true));
            if (ARMOR.contains(slot)) {
                addRegionalTrim(level, guard, stack);
            }
            if (options.forceMaxEnchantments()) {
                enchantments.apply(level, stack);
            }
            guard.setItemSlot(slot, stack);
        } else if (options.forceMaxEnchantments()) {
            enchantments.apply(level, stack);
        }
        guard.setDropChance(slot, 0F);
    }

    private static void addRegionalTrim(ServerLevel level, Villager guard, ItemStack stack) {
        var biome = guard.getVillagerData().type();
        var materialKey = biome.is(VillagerType.DESERT) ? TrimMaterials.GOLD
                : biome.is(VillagerType.TAIGA) ? TrimMaterials.COPPER
                : biome.is(VillagerType.SNOW) ? TrimMaterials.QUARTZ
                : biome.is(VillagerType.SAVANNA) ? TrimMaterials.REDSTONE
                : biome.is(VillagerType.SWAMP) ? TrimMaterials.AMETHYST
                : biome.is(VillagerType.JUNGLE) ? TrimMaterials.EMERALD : TrimMaterials.IRON;
        var pattern = level.registryAccess().lookupOrThrow(Registries.TRIM_PATTERN).get(TrimPatterns.SENTRY).orElse(null);
        var material = level.registryAccess().lookupOrThrow(Registries.TRIM_MATERIAL).get(materialKey).orElse(null);
        if (pattern != null && material != null) {
            stack.set(DataComponents.TRIM, new ArmorTrim(material, pattern));
        }
    }

    private static boolean remove(ServerLevel level, Villager villager, EquipmentSlot slot) {
        ItemStack stack = villager.getItemBySlot(slot);
        if (!stack.isEmpty()) {
            if (!issued(stack) && villager.spawnAtLocation(level, stack.copy()) == null) {
                return false;
            }
            villager.setItemSlot(slot, ItemStack.EMPTY);
        }
        return true;
    }

    private static boolean issued(ItemStack stack) {
        CustomData marker = stack.get(DataComponents.CUSTOM_DATA);
        return marker != null && marker.copyTag().getBooleanOr(ISSUED, false);
    }

    private static boolean isArmor(EquipmentSlot slot, ItemStack stack) {
        return stack.is(switch (slot) {
            case HEAD -> ItemTags.HEAD_ARMOR;
            case CHEST -> ItemTags.CHEST_ARMOR;
            case LEGS -> ItemTags.LEG_ARMOR;
            case FEET -> ItemTags.FOOT_ARMOR;
            default -> throw new IllegalArgumentException("Expected a humanoid armor slot.");
        });
    }

    private static Item armor(EquipmentSlot slot, boolean netherite) {
        return switch (slot) {
            case HEAD -> netherite ? Items.NETHERITE_HELMET : Items.DIAMOND_HELMET;
            case CHEST -> netherite ? Items.NETHERITE_CHESTPLATE : Items.DIAMOND_CHESTPLATE;
            case LEGS -> netherite ? Items.NETHERITE_LEGGINGS : Items.DIAMOND_LEGGINGS;
            case FEET -> netherite ? Items.NETHERITE_BOOTS : Items.DIAMOND_BOOTS;
            default -> throw new IllegalArgumentException("Expected a humanoid armor slot.");
        };
    }
}
