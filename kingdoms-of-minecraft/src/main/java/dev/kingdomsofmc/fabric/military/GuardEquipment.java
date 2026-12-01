package dev.kingdomsofmc.fabric.military;

import com.mojang.serialization.Codec;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.items.MaximumEnchantments;
import dev.kingdomsofmc.fabric.territory.Permission;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;

import java.util.List;

final class GuardEquipment {
    static final String ISSUED = "kingdomsofmc_military_kit";
    private static final double PICKUP_RANGE = 3.0;
    private static final AttachmentType<Integer> SUPPLIED_SLOTS = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "soldier_supplied_slots"), Codec.INT);
    private static final List<EquipmentSlot> ARMOR = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    enum Weapon {
        SWORD(Items.DIAMOND_SWORD, Items.NETHERITE_SWORD),
        AXE(Items.DIAMOND_AXE, Items.NETHERITE_AXE),
        SPEAR(Items.DIAMOND_SPEAR, Items.NETHERITE_SPEAR),
        BOW(Items.BOW, Items.BOW),
        CROSSBOW(Items.CROSSBOW, Items.CROSSBOW);

        final Item diamond;
        final Item netherite;

        Weapon(Item diamond, Item netherite) {
            this.diamond = diamond;
            this.netherite = netherite;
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
        } else if (!supplied(guard, EquipmentSlot.OFFHAND) && issued(guard.getOffhandItem())) {
            guard.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        }
    }

    void acceptSupply(ServerLevel level, Villager guard) {
        var nearby = level.getEntitiesOfClass(ItemEntity.class, guard.getBoundingBox().inflate(PICKUP_RANGE),
                item -> item.isAlive() && !item.hasPickUpDelay() && guard.distanceToSqr(item) <= PICKUP_RANGE * PICKUP_RANGE
                        && slot(guard, item.getItem()) != null && item.getOwner() instanceof ServerPlayer player && !player.isSpectator());
        if (nearby.isEmpty()) return;
        var territories = KingdomsMod.territories(level.getServer());
        var realm = territories == null ? null : territories.realmOf(guard).orElse(null);
        if (realm == null) return;
        ItemEntity best = null;
        EquipmentSlot bestSlot = null;
        double bestUpgrade = 0.01;
        for (var item : nearby) {
            if (!(item.getOwner() instanceof ServerPlayer supplier)
                    || !territories.mayRealm(supplier.getUUID(), realm, Permission.COMMAND_ARMY, guard.getUUID())) continue;
            var offered = item.getItem();
            EquipmentSlot slot = slot(guard, offered);
            if (slot == null) continue;
            var worn = guard.getItemBySlot(slot);
            if (slot.isArmor() && EnchantmentHelper.has(worn, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) continue;
            double prior = slot(guard, worn) == slot ? score(worn, slot) : 0;
            double upgrade = score(offered, slot) - prior;
            if (upgrade <= bestUpgrade || !guard.hasLineOfSight(item)) continue;
            bestUpgrade = upgrade;
            best = item;
            bestSlot = slot;
        }
        if (best == null) return;

        ItemStack previous = guard.getItemBySlot(bestSlot);
        boolean workTool = bestSlot == EquipmentSlot.MAINHAND && slot(guard, previous) == null
                && guard.entityTags().contains("kingdomsofmc.work_tool");
        if (!previous.isEmpty() && !workTool && guard.spawnAtLocation(level, previous.copy()) == null) return;
        ItemStack taken = best.getItem().split(1);
        guard.take(best, 1);
        if (best.getItem().isEmpty()) best.discard();
        if (bestSlot == EquipmentSlot.MAINHAND) guard.removeTag("kingdomsofmc.work_tool");
        if (guard.isUsingItem()) guard.stopUsingItem();
        guard.setItemSlot(bestSlot, taken);
        guard.setDropChance(bestSlot, 2F);
        guard.setAttached(SUPPLIED_SLOTS, guard.getAttachedOrElse(SUPPLIED_SLOTS, 0) | (1 << bestSlot.ordinal()));
    }

    private static EquipmentSlot slot(Villager guard, ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (stack.is(Items.SHIELD)) return EquipmentSlot.OFFHAND;
        if (ranged(stack) || stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.SPEARS)
                || stack.is(Items.TRIDENT) || stack.is(Items.MACE)) return EquipmentSlot.MAINHAND;
        var wearable = stack.get(DataComponents.EQUIPPABLE);
        if (wearable == null || !ARMOR.contains(wearable.slot())
                || wearable.allowedEntities().filter(types -> !types.contains(guard.typeHolder())).isPresent()) return null;
        return wearable.slot();
    }

    static boolean ranged(ItemStack stack) {
        return stack.is(Items.BOW) || stack.is(Items.CROSSBOW);
    }

    static double attribute(ItemStack stack, Holder<Attribute> attribute, double base, EquipmentSlot slot) {
        return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).compute(attribute, base, slot);
    }

    private static double score(ItemStack stack, EquipmentSlot slot) {
        double score = 2;
        if (slot.isArmor()) {
            score += 3 * attribute(stack, Attributes.ARMOR, 0, slot)
                    + 2 * attribute(stack, Attributes.ARMOR_TOUGHNESS, 0, slot)
                    + 10 * attribute(stack, Attributes.KNOCKBACK_RESISTANCE, 0, slot);
        } else if (slot == EquipmentSlot.MAINHAND) {
            score += stack.is(Items.BOW) ? 11 : stack.is(Items.CROSSBOW) ? 12
                    : 1.5 * attribute(stack, Attributes.ATTACK_DAMAGE, 1, slot);
        }
        for (var enchantment : stack.getEnchantments().entrySet()) {
            score += (enchantment.getKey().is(EnchantmentTags.CURSE) ? -0.5 : 1) * enchantment.getIntValue();
        }
        if (stack.getMaxDamage() > 0) {
            score += Math.min(1, stack.getMaxDamage() / 2000D)
                    + 0.75 * (1D - stack.getDamageValue() / (double) stack.getMaxDamage());
        }
        return Math.max(0.1, score);
    }

    private static boolean supplied(Villager guard, EquipmentSlot slot) {
        return (guard.getAttachedOrElse(SUPPLIED_SLOTS, 0) & 1 << slot.ordinal()) != 0;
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
        if (supplied(guard, slot)) return;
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
