package dev.kingdomsofmc.neoforge;

import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class ArmedZombies {
    private static final String ISSUED_TAG = "kingdomsofmc.weapon_issued";

    static void ensureWeapon(Zombie zombie) {
        ItemStack held = zombie.getMainHandItem();
        if (held.is(ItemTags.SWORDS) || held.is(ItemTags.AXES)) {
            return;
        }
        Item weapon = Items.WOODEN_SWORD;
        if (zombie.addTag(ISSUED_TAG)) {
            int roll = zombie.getRandom().nextInt(100);
            int iron = Settings.IRON_ZOMBIE_PERCENT.get();
            if (roll < iron) {
                weapon = Items.IRON_SWORD;
            } else if (roll < iron + 23) {
                weapon = Items.STONE_AXE;
            }
        }
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(weapon));
        zombie.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
    }

    private ArmedZombies() { }
}
