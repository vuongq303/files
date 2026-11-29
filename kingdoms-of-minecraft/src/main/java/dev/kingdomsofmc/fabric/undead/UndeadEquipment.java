package dev.kingdomsofmc.fabric.undead;

import dev.kingdomsofmc.fabric.items.MaximumEnchantments;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.DropChances;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Giant;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** One-time migration of the identifiable part of the previous issued mob kit. */
public final class UndeadEquipment {
    private static final String LEGACY_KIT = "kingdomsofmc.undead_equipment_v2";
    private static final String CAPTAIN = "kingdomsofmc.castle_captain";
    private static final String ARCHER = "kingdomsofmc.castle_archer";
    private static final Identifier HEALTH_MODIFIER = Identifier.fromNamespaceAndPath("kingdomsofmc", "undead_rank_health");
    private static final Identifier SPEED_MODIFIER = Identifier.fromNamespaceAndPath("kingdomsofmc", "undead_rank_speed");
    private static final List<EquipmentSlot> ARMOR = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    private UndeadEquipment() {}

    public static void onLoad(Entity entity, ServerLevel level) {
        if (!(entity instanceof Mob mob) || !mob.isAlive() || !mob.entityTags().contains(LEGACY_KIT)
                || !(mob instanceof Zombie || mob instanceof Giant || mob instanceof AbstractSkeleton)) return;

        var health = mob.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) health.removeModifier(HEALTH_MODIFIER);
        var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(SPEED_MODIFIER);
        if (mob.getHealth() > mob.getMaxHealth()) mob.setHealth(mob.getMaxHealth());

        int rank = legacyRank(mob);
        var enchantments = new MaximumEnchantments();
        var issuedArmor = ARMOR.stream().filter(slot -> matchesArmor(level, mob, slot, rank, enchantments)).toList();
        // The previous version tagged the mob, but never tagged the individual stacks.
        // Require multiple exact matches before treating any of its equipment as issued.
        if (issuedArmor.size() >= 3) {
            var held = mob.getMainHandItem();
            boolean issuedShield = (rank >= 3 || Math.floorMod(mob.getUUID().hashCode(), 7) == 0)
                    && !held.is(Items.BOW) && !held.is(Items.CROSSBOW) && !held.is(Items.TRIDENT)
                    && mob.getDropChances().byEquipment(EquipmentSlot.OFFHAND) == 0F
                    && matches(level, mob, EquipmentSlot.OFFHAND, Items.SHIELD, enchantments);
            var weapon = legacyWeapon(mob);
            boolean issuedWeapon = !(mob instanceof Drowned) && (matches(level, mob, EquipmentSlot.MAINHAND,
                    weapon.diamond, enchantments) || legacyNetherite(mob, EquipmentSlot.MAINHAND, rank)
                    && matches(level, mob, EquipmentSlot.MAINHAND, weapon.netherite, enchantments));

            for (var slot : issuedArmor) replace(mob, slot, ItemStack.EMPTY);
            if (issuedShield) replace(mob, EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            if (issuedWeapon) replace(mob, EquipmentSlot.MAINHAND, baselineWeapon(mob));
        }
        mob.removeTag(LEGACY_KIT);
    }

    private static boolean matchesArmor(ServerLevel level, Mob mob, EquipmentSlot slot, int rank,
                                        MaximumEnchantments enchantments) {
        var item = switch (slot) {
            case HEAD -> new LegacyItem(Items.DIAMOND_HELMET, Items.NETHERITE_HELMET);
            case CHEST -> new LegacyItem(Items.DIAMOND_CHESTPLATE, Items.NETHERITE_CHESTPLATE);
            case LEGS -> new LegacyItem(Items.DIAMOND_LEGGINGS, Items.NETHERITE_LEGGINGS);
            case FEET -> new LegacyItem(Items.DIAMOND_BOOTS, Items.NETHERITE_BOOTS);
            default -> throw new IllegalArgumentException("Expected an armor slot");
        };
        return matches(level, mob, slot, item.diamond, enchantments) || legacyNetherite(mob, slot, rank)
                && matches(level, mob, slot, item.netherite, enchantments);
    }

    private static boolean matches(ServerLevel level, Mob mob, EquipmentSlot slot, Item item,
                                   MaximumEnchantments enchantments) {
        var stack = mob.getItemBySlot(slot);
        float chance = mob.getDropChances().byEquipment(slot);
        if (!stack.is(item) || stack.getCount() != 1
                || chance != 0F && chance != DropChances.DEFAULT_EQUIPMENT_DROP_CHANCE) return false;
        var issued = new ItemStack(item);
        enchantments.apply(level, issued);
        return ItemStack.isSameItemSameComponents(stack, issued);
    }

    private static void replace(Mob mob, EquipmentSlot slot, ItemStack stack) {
        mob.setItemSlot(slot, stack);
        mob.setDropChance(slot, DropChances.DEFAULT_EQUIPMENT_DROP_CHANCE);
    }

    private static ItemStack baselineWeapon(Mob mob) {
        if (mob instanceof WitherSkeleton) return new ItemStack(Items.STONE_SWORD);
        if (mob instanceof AbstractSkeleton) return new ItemStack(Items.BOW);
        if (mob instanceof ZombifiedPiglin) return new ItemStack(Items.GOLDEN_SWORD);
        return ItemStack.EMPTY;
    }

    private static int legacyRank(Mob mob) {
        if (mob.entityTags().contains(CAPTAIN)) return 4;
        int roll = Math.floorMod(mob.getUUID().hashCode(), 1000);
        if (roll < 300) return 0;
        if (roll < 650) return 1;
        if (roll < 845) return 2;
        if (roll < 950) return 3;
        if (roll < 981) return 4;
        if (roll < 993) return 5;
        if (roll < 999) return 6;
        return 7;
    }

    private static boolean legacyNetherite(Mob mob, EquipmentSlot slot, int rank) {
        int hash = mob.getUUID().hashCode() ^ Integer.rotateLeft(0x9E3779B9, slot.ordinal() + 1);
        return Math.floorMod(hash, 100) < 6 + rank * 8;
    }

    private record LegacyItem(Item diamond, Item netherite) {}

    private static final LegacyItem SWORD = new LegacyItem(Items.DIAMOND_SWORD, Items.NETHERITE_SWORD);
    private static final LegacyItem AXE = new LegacyItem(Items.DIAMOND_AXE, Items.NETHERITE_AXE);
    private static final LegacyItem SPEAR = new LegacyItem(Items.DIAMOND_SPEAR, Items.NETHERITE_SPEAR);
    private static final LegacyItem MACE = new LegacyItem(Items.MACE, Items.MACE);
    private static final LegacyItem TRIDENT = new LegacyItem(Items.TRIDENT, Items.TRIDENT);
    private static final LegacyItem BOW = new LegacyItem(Items.BOW, Items.BOW);
    private static final LegacyItem CROSSBOW = new LegacyItem(Items.CROSSBOW, Items.CROSSBOW);

    private static LegacyItem legacyWeapon(Mob mob) {
        if (mob instanceof Drowned) return TRIDENT;
        if (mob instanceof ZombifiedPiglin || mob instanceof Giant) return SWORD;
        int roll = Math.floorMod(Long.hashCode(mob.getUUID().getLeastSignificantBits()), 20);
        if (mob.entityTags().contains(ARCHER)) return roll < 11 ? BOW : CROSSBOW;
        if (mob instanceof WitherSkeleton || mob.entityTags().contains(CAPTAIN)) {
            if (roll < 10) return SWORD;
            if (roll < 14) return AXE;
            if (roll < 17) return SPEAR;
            return MACE;
        }
        if (mob instanceof AbstractSkeleton) {
            if (roll < 10) return BOW;
            if (roll < 13) return CROSSBOW;
            if (roll < 16) return SWORD;
            if (roll < 18) return AXE;
            return SPEAR;
        }
        if (roll < 7) return SWORD;
        if (roll < 11) return AXE;
        if (roll < 14) return SPEAR;
        if (roll < 16) return MACE;
        if (roll == 16) return TRIDENT;
        if (roll < 19) return BOW;
        return CROSSBOW;
    }
}
