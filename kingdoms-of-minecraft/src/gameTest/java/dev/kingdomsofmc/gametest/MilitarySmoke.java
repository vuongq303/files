package dev.kingdomsofmc.gametest;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.TestManagement;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.military.VillageDefense.Role;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class MilitarySmoke {
    private static final String ARENA = "kingdoms_game_test:castle_arena";
    private static final Map<EquipmentSlot, Set<Item>> HIGH_ARMOR = Map.of(
            EquipmentSlot.HEAD, Set.of(Items.DIAMOND_HELMET, Items.NETHERITE_HELMET),
            EquipmentSlot.CHEST, Set.of(Items.DIAMOND_CHESTPLATE, Items.NETHERITE_CHESTPLATE),
            EquipmentSlot.LEGS, Set.of(Items.DIAMOND_LEGGINGS, Items.NETHERITE_LEGGINGS),
            EquipmentSlot.FEET, Set.of(Items.DIAMOND_BOOTS, Items.NETHERITE_BOOTS));

    @GameTest(structure = ARENA, maxTicks = 80)
    public void guardArmorAndCivilianSafety(GameTestHelper helper) {
        floor(helper);
        UUID settlement = UUID.randomUUID();
        var level = helper.getLevel();
        String name = "Guard" + settlement.toString().substring(0, 8);
        var profile = new GameProfile(settlement, name);
        var owner = new ServerPlayer(level.getServer(), level, profile,
                CommonListenerCookie.createInitial(profile, false).clientInformation());
        TestManagement.createLegacy(owner, name);
        helper.runBeforeTestEnd(() -> TestManagement.dissolve(owner));
        var guards = new ArrayList<Villager>();
        for (Role role : Role.values()) {
            if (role.military()) {
                var guard = villager(helper, 2 + guards.size(), 6, false);
                if (role == Role.ARCHER) {
                    guard.setVillagerData(guard.getVillagerData().withType(helper.getLevel().registryAccess(), VillagerType.DESERT));
                }
                TestManagement.recruit(owner, guard);
                VillageDefense.assignGuard(guard, settlement, role, guard.blockPosition(), List.of());
                guards.add(guard);
            }
        }
        var civilian = villager(helper, 4, 3, false);
        TestManagement.recruit(owner, civilian);
        VillageDefense.assignCivilian(civilian, settlement, civilian.blockPosition());
        civilian.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_HOE));
        civilian.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        var child = villager(helper, 6, 3, true);
        TestManagement.recruit(owner, child);
        VillageDefense.assignCivilian(child, settlement, child.blockPosition());
        child.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        child.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));

        helper.runAfterDelay(30, () -> {
            for (Villager guard : guards) {
                for (var slot : HIGH_ARMOR.entrySet()) {
                    var armor = guard.getItemBySlot(slot.getKey());
                    helper.assertTrue(slot.getValue().contains(armor.getItem()),
                            VillageDefense.assignment(guard).role() + " has high-tier " + slot.getKey());
                    assertMaximumEnchantments(helper, armor);
                }
                assertMaximumEnchantments(helper, guard.getMainHandItem());
                var trim = guard.getItemBySlot(EquipmentSlot.CHEST).get(DataComponents.TRIM);
                var material = VillageDefense.assignment(guard).role() == Role.ARCHER ? TrimMaterials.GOLD : TrimMaterials.IRON;
                helper.assertTrue(trim != null && trim.material().is(material), "High-tier armor keeps a regional uniform trim");
            }
            helper.assertTrue(guards.get(0).getOffhandItem().is(Items.SHIELD), "Gate guard holds a shield");
            helper.assertTrue(civilian.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "Civilian does not wear guard armor");
            helper.assertTrue(civilian.getMainHandItem().is(Items.IRON_HOE), "Civilian keeps a trade tool");
            helper.assertTrue(child.getItemBySlot(EquipmentSlot.HEAD).isEmpty() && child.getMainHandItem().isEmpty(),
                    "Children cannot keep military gear");
            var cavalry = guards.stream().filter(guard -> VillageDefense.assignment(guard).role() == Role.CAVALRY)
                    .findFirst().orElseThrow();
            helper.assertTrue(cavalry.getVehicle() instanceof Horse, "Cavalry mounts an actual horse");
            float health = civilian.getHealth();
            civilian.hurtServer(helper.getLevel(), guards.get(0).damageSources().mobAttack(guards.get(0)), 10F);
            helper.assertTrue(civilian.getHealth() == health, "Guard damage is rejected for a civilian ally");
            helper.succeed();
        });
    }

    @GameTest(structure = ARENA, maxTicks = 180)
    public void patrolMovesToSecondPost(GameTestHelper helper) {
        floor(helper);
        var patrol = villager(helper, 3, 5, false);
        BlockPos station = patrol.blockPosition();
        BlockPos next = helper.absolutePos(new BlockPos(11, 1, 5));
        VillageDefense.assignGuard(patrol, UUID.randomUUID(), Role.PATROL, station, List.of(station, next));
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(patrol.distanceToSqr(Vec3.atBottomCenterOf(next)) < 5,
                "Patrol walks to its second post")).thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 150)
    public void bowGuardShoots(GameTestHelper helper) {
        assertRangedCombat(helper, Role.ARCHER, Items.BOW);
    }

    @GameTest(structure = ARENA, maxTicks = 150)
    public void crossbowGuardShoots(GameTestHelper helper) {
        assertRangedCombat(helper, Role.CROSSBOWMAN, Items.CROSSBOW);
    }

    private static void assertRangedCombat(GameTestHelper helper, Role role, Item weapon) {
        floor(helper);
        var guard = villager(helper, 3, 8, false);
        VillageDefense.assignGuard(guard, UUID.randomUUID(), role, guard.blockPosition(), List.of());
        var level = helper.getLevel();
        var spider = EntityTypes.SPIDER.create(level, EntitySpawnReason.COMMAND);
        if (spider == null) {
            throw helper.assertionException("Could not make a hostile target");
        }
        spider.setNoAi(true);
        spider.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(11, 1, 8))));
        helper.assertTrue(level.addFreshEntity(spider), "Hostile target enters the arena");
        float originalHealth = spider.getHealth();
        helper.startSequence().thenWaitUntil(() -> {
            helper.assertTrue(guard.getMainHandItem().is(weapon), "Guard holds the weapon for its ranged duty");
            helper.assertTrue(spider.getHealth() < originalHealth, "A real projectile injured the hostile target");
        }).thenSucceed();
    }

    private static Villager villager(GameTestHelper helper, int x, int z, boolean child) {
        var villager = EntityTypes.VILLAGER.create(helper.getLevel(), EntitySpawnReason.COMMAND);
        if (villager == null) {
            throw helper.assertionException("Could not make an arena villager");
        }
        villager.setBaby(child);
        villager.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(x, 1, z))));
        helper.assertTrue(helper.getLevel().addFreshEntity(villager), "Villager enters the defense arena");
        return villager;
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) {
                helper.setBlock(x, 0, z, Blocks.STONE);
            }
        }
    }

    private static void assertMaximumEnchantments(GameTestHelper helper, ItemStack stack) {
        var enchantments = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        helper.assertTrue(!enchantments.isEmpty(), "Military kit is enchanted");
        var previous = new ArrayList<Holder<Enchantment>>();
        for (var entry : enchantments.entrySet()) {
            var enchantment = entry.getKey();
            helper.assertTrue(!enchantment.is(Enchantments.MENDING) && !enchantment.is(EnchantmentTags.CURSE),
                    "No Mending or curse survives armor issuance");
            helper.assertTrue(entry.getIntValue() == enchantment.value().getMaxLevel()
                            && enchantment.value().isSupportedItem(stack)
                            && previous.stream().allMatch(other -> Enchantment.areCompatible(other, enchantment)),
                    "Each issued enchantment is supported, compatible and maximum level");
            previous.add(enchantment);
        }
    }
}
