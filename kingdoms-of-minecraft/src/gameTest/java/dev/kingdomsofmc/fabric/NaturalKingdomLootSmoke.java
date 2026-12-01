package dev.kingdomsofmc.fabric;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.fabric.items.NaturalKingdomLoot;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;

public final class NaturalKingdomLootSmoke {
    @GameTest
    public void realNativeLootTypesRespectProbabilityAmountAndEnchantSettings(GameTestHelper test) {
        var saved = NaturalKingdomLoot.options();
        var context = new LootContext.Builder(parameters(test)).withOptionalRandomSeed(26_300_000L).create(Optional.empty());
        var probability = new JsonObject();
        probability.addProperty("chance", 0.35);
        var condition = Objects.requireNonNull(BuiltInRegistries.LOOT_CONDITION_TYPE.getValue(id("natural_rare_chance")))
                .codec().parse(JsonOps.INSTANCE, probability).getOrThrow();
        var count = Objects.requireNonNull(BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(id("scale_natural_rare_count")))
                .codec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        var enchant = Objects.requireNonNull(BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(id("enchant_natural_reward")))
                .codec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        try {
            NaturalKingdomLoot.configure(new NaturalKingdomLoot.Options(0, 0, 0));
            test.assertTrue(!condition.test(context) && count.apply(new ItemStack(Items.DIAMOND, 5), context).isEmpty(),
                    "Zero rarity or quantity disables that part of a deferred roll");
            ItemStack high = enchant.apply(new ItemStack(Items.DIAMOND_SWORD), context);
            var normal = enchantments(high);
            test.assertTrue(!normal.isEmpty() && normal.size() <= 2, "The ordinary result has high, legal enchantments");
            verifyEnchantments(test, high, false);

            NaturalKingdomLoot.configure(new NaturalKingdomLoot.Options(4, 4, 1));
            test.assertTrue(condition.test(context), "Multipliers can raise this configured roll to certainty");
            test.assertValueEqual(count.apply(new ItemStack(Items.DIAMOND, 5), context).getCount(), 20,
                    "Quantity multiplies the native stack after its normal roll");
            test.assertValueEqual(count.apply(new ItemStack(Items.DIAMOND, 30), context).getCount(), 64,
                    "Scaled rare materials still respect the native stack limit");
            test.assertValueEqual(count.apply(new ItemStack(Items.NETHERITE_SWORD), context).getCount(), 1,
                    "The resource quantity multiplier creates no duplicate unstackable equipment");
            ItemStack maximum = enchant.apply(new ItemStack(Items.DIAMOND_SWORD), context);
            test.assertTrue(enchantments(maximum).size() > normal.size(), "Maximum mode chooses a complete compatible set");
            verifyEnchantments(test, maximum, true);
            var book = enchant.apply(new ItemStack(Items.BOOK), context);
            test.assertTrue(book.is(Items.ENCHANTED_BOOK) && !enchantments(book).isEmpty(),
                    "A book receives a genuine stored compatible enchantment profile");
            verifyEnchantments(test, book, true);

            var params = parameters(test);
            var royal = table(test, "royal_treasure_heirloom");
            int premiumRolls = 0;
            int boostedMaterials = 0;
            for (int i = 1; i <= 96; i++) {
                var roll = royal.getRandomItems(params, i * 517L);
                premiumRolls += roll.stream().filter(NaturalKingdomLootSmoke::royalExclusive).mapToInt(ItemStack::getCount).sum();
                boostedMaterials += roll.stream().filter(NaturalKingdomLootSmoke::precious).mapToInt(ItemStack::getCount).sum();
            }
            NaturalKingdomLoot.configure(new NaturalKingdomLoot.Options(0, 1, 1));
            int baselineMaterials = 0;
            for (int i = 1; i <= 96; i++) {
                var roll = royal.getRandomItems(params, i * 517L);
                test.assertTrue(roll.stream().noneMatch(NaturalKingdomLootSmoke::royalExclusive),
                        "Disabling configured rare pools removes their royal-exclusive rewards");
                baselineMaterials += roll.stream().filter(NaturalKingdomLootSmoke::precious).mapToInt(ItemStack::getCount).sum();
            }
            test.assertTrue(premiumRolls > 0 && baselineMaterials > 0 && boostedMaterials > baselineMaterials,
                    "The deployed table responds to both options and keeps its baseline locked rewards");
        } finally {
            NaturalKingdomLoot.configure(saved);
        }
        test.succeed();
    }

    @GameTest
    public void royalTierOutranksCommonStockAndBothVaryAcrossSeeds(GameTestHelper test) {
        var saved = NaturalKingdomLoot.options();
        var params = parameters(test);
        var common = table(test, "city_home");
        var royal = table(test, "royal_treasure_heirloom");
        var military = table(test, "city_barracks");
        var commonVariants = new HashSet<String>();
        var royalVariants = new HashSet<String>();
        var professionVariants = new HashSet<Identifier>();
        var royalPremium = new HashSet<Identifier>();
        int commonTreasures = 0;
        int royalTreasures = 0;
        int enchantedArms = 0;
        try {
            NaturalKingdomLoot.configure(NaturalKingdomLoot.Options.defaults());
            for (int i = 1; i <= 240; i++) {
                long seed = i * 52_387L;
                var commonItems = common.getRandomItems(params, seed);
                var royalItems = royal.getRandomItems(params, seed);
                var militaryItems = military.getRandomItems(params, seed);
                commonVariants.add(signature(commonItems));
                royalVariants.add(signature(royalItems));
                commonTreasures += commonItems.stream().filter(NaturalKingdomLootSmoke::precious).mapToInt(ItemStack::getCount).sum();
                for (var stack : royalItems) {
                    if (precious(stack)) royalTreasures += stack.getCount();
                    if (premium(stack)) royalPremium.add(BuiltInRegistries.ITEM.getKey(stack.getItem()));
                    if (!enchantments(stack).isEmpty()) verifyEnchantments(test, stack, false);
                }
                for (var stack : militaryItems) {
                    professionVariants.add(BuiltInRegistries.ITEM.getKey(stack.getItem()));
                    if (!stack.is(Items.ENCHANTED_BOOK) && !enchantments(stack).isEmpty()) {
                        enchantedArms++;
                        verifyEnchantments(test, stack, false);
                    }
                }
            }
        } finally {
            NaturalKingdomLoot.configure(saved);
        }
        test.assertTrue(royalTreasures > commonTreasures * 2 && !royalPremium.isEmpty(),
                "Royal heirlooms yield distinctly more and rarer valuables than homes");
        test.assertTrue(commonVariants.size() >= 20 && royalVariants.size() >= 20 && professionVariants.size() >= 5,
                "Native table rolls for houses, royal rewards and barracks vary across seeds");
        test.assertTrue(enchantedArms > 0, "Military loot yields genuinely enchanted equipment");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void savedUnopenedChestUsesUpdatedTableAndOpenedOrPlacedChestsNeverRefill(GameTestHelper test) {
        var level = test.getLevel();
        var saved = NaturalKingdomLoot.options();
        var oldPos = test.absolutePos(new BlockPos(4, 2, 4));
        var placedPos = test.absolutePos(new BlockPos(7, 2, 4));
        var table = key("royal_treasure_heirloom");
        level.setBlockAndUpdate(oldPos, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(placedPos, Blocks.CHEST.defaultBlockState());
        var old = (RandomizableContainer) level.getBlockEntity(oldPos);
        if (old == null) throw test.assertionException("Could not create the old chest fixture");
        old.setLootTable(table, 1_234_567L);
        var data = ((BlockEntity) old).saveWithFullMetadata(level.registryAccess());
        var restored = BlockEntity.loadStatic(oldPos, level.getBlockState(oldPos), data, level.registryAccess());
        if (!(restored instanceof RandomizableContainer existing)) throw test.assertionException("Deferred old chest could not load");
        level.setBlockEntity(restored);
        test.assertTrue(existing.getLootTable().equals(table) && existing.getLootTableSeed() == 1_234_567L,
                "The unchanged native key and seed carry forward from the unopened old save");
        try {
            NaturalKingdomLoot.configure(new NaturalKingdomLoot.Options(4, 4, 1));
            existing.unpackLootTable(null);
            test.assertTrue(existing.getLootTable() == null && !existing.isEmpty(),
                    "First open of a saved kingdom chest consumes the updated deferred reward exactly once");
            existing.clearContent();
            existing.setItem(0, new ItemStack(Items.APPLE, 9));
            var placed = (RandomizableContainer) level.getBlockEntity(placedPos);
            if (placed == null) throw test.assertionException("Could not create the placed chest fixture");
            placed.setItem(1, new ItemStack(Items.COBBLESTONE, 7));
            NaturalKingdomLoot.configure(new NaturalKingdomLoot.Options(1, 2, 0));
            placed.unpackLootTable(null);
            existing.unpackLootTable(null);
            test.assertTrue(placed.getLootTable() == null && placed.getItem(1).getCount() == 7
                            && existing.getLootTable() == null && existing.getItem(0).getCount() == 9
                            && IntStream.range(1, existing.getContainerSize()).allMatch(slot -> existing.getItem(slot).isEmpty()),
                    "Changing settings cannot overwrite player stock or refill an opened native chest");
        } finally {
            NaturalKingdomLoot.configure(saved);
        }
        test.succeed();
    }

    private static void verifyEnchantments(GameTestHelper test, ItemStack stack, boolean maximum) {
        var enchantments = enchantments(stack);
        var applied = List.copyOf(enchantments.keySet());
        for (int i = 0; i < applied.size(); i++) {
            var enchantment = applied.get(i);
            test.assertTrue(!enchantment.is(Enchantments.MENDING), "Natural rewards never include Mending");
            int level = enchantments.getLevel(enchantment);
            int max = enchantment.value().getMaxLevel();
            test.assertTrue(level > 0 && level <= max && (!maximum || level == max), "Native reward levels stay within actual enchantment limits");
            test.assertTrue(stack.is(Items.ENCHANTED_BOOK) || enchantment.value().isSupportedItem(stack), "The reward supports its enchantment");
            for (int j = i + 1; j < applied.size(); j++) {
                test.assertTrue(Enchantment.areCompatible(enchantment, applied.get(j)), "Natural reward enchantments are mutually compatible");
            }
        }
    }

    private static ItemEnchantments enchantments(ItemStack stack) {
        return EnchantmentHelper.getEnchantmentsForCrafting(stack);
    }

    private static boolean precious(ItemStack stack) {
        return stack.is(Items.EMERALD) || stack.is(Items.DIAMOND) || stack.is(Items.GOLD_INGOT) || premium(stack);
    }

    private static boolean premium(ItemStack stack) {
        return stack.is(Items.ANCIENT_DEBRIS) || stack.is(Items.NETHERITE_INGOT) || stack.is(Items.NETHERITE_SCRAP)
                || stack.is(Items.ENCHANTED_GOLDEN_APPLE) || stack.is(Items.TOTEM_OF_UNDYING) || stack.is(Items.ENCHANTED_BOOK)
                || BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_smithing_template");
    }

    private static boolean royalExclusive(ItemStack stack) {
        return stack.is(Items.NETHERITE_INGOT) || stack.is(Items.ENCHANTED_GOLDEN_APPLE) || stack.is(Items.TOTEM_OF_UNDYING)
                || BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_smithing_template");
    }

    private static String signature(List<ItemStack> items) {
        return items.stream().map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()) + "/" + stack.getCount()).sorted().toList().toString();
    }

    private static LootParams parameters(GameTestHelper test) {
        return new LootParams.Builder(test.getLevel()).withParameter(LootContextParams.ORIGIN, Vec3.ZERO).create(LootContextParamSets.CHEST);
    }

    private static LootTable table(GameTestHelper test, String name) {
        return test.getLevel().getServer().reloadableRegistries().getLootTable(key(name));
    }

    private static ResourceKey<LootTable> key(String name) {
        return ResourceKey.create(Registries.LOOT_TABLE, id("chests/" + name));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }
}
