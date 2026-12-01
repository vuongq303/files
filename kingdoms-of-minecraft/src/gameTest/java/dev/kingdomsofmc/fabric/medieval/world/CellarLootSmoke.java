package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CellarLootSmoke {
    private static final String SUPPLIES = "city_cellar_supplies";
    private static final String HEIRLOOM = "city_cellar_heirloom";
    private static final Set<Item> HOUSEHOLD_PREMIUM = Set.of(Items.GOLD_INGOT, Items.EMERALD, Items.DIAMOND,
            Items.ENCHANTED_BOOK, Items.DIAMOND_PICKAXE, Items.DIAMOND_SWORD, Items.DIAMOND_HELMET,
            Items.BOW, Items.SHIELD, Items.GOLDEN_APPLE);

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void householdCellarsVaryAndNeverRefill(GameTestHelper test) {
        var level = test.getLevel();
        var suppliesPos = test.absolutePos(new BlockPos(3, 2, 3));
        var heirloomPos = test.absolutePos(new BlockPos(7, 2, 3));
        var secondHeirloomPos = test.absolutePos(new BlockPos(7, 2, 7));
        var data = new CompoundTag();
        data.putIntArray("BB", new int[]{
                suppliesPos.getX() - 1, level.getMinY(), suppliesPos.getZ() - 1,
                secondHeirloomPos.getX() + 1, level.getMaxY(), secondHeirloomPos.getZ() + 1
        });
        data.putInt("GD", 0);
        data.putInt("O", -1);
        data.putInt("X", suppliesPos.getX());
        data.putInt("Y", suppliesPos.getY());
        data.putInt("Z", suppliesPos.getZ());
        data.putString("Scale", KingdomOptions.Scale.SMALL.name());
        data.putIntArray("Grades", new int[4]);
        var piece = new MedievalCityPiece(StructurePieceSerializationContext.fromLevel(level), data);
        var column = piece.new Columns(level, List.of());
        var supplies = chest(test, column, suppliesPos, SUPPLIES);
        var heirloom = chest(test, column, heirloomPos, HEIRLOOM);
        var secondHeirloom = chest(test, column, secondHeirloomPos, HEIRLOOM);
        test.assertTrue(key(SUPPLIES).equals(supplies.getLootTable()) && key(HEIRLOOM).equals(heirloom.getLootTable()),
                "The two household chest tiers load as deferred loot");
        test.assertTrue(heirloom.getLootTableSeed() != secondHeirloom.getLootTableSeed(),
                "The same heirloom table samples distinct seeds at separate houses");

        var parameters = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(heirloomPos))
                .create(LootContextParamSets.CHEST);
        var tables = level.getServer().reloadableRegistries();
        assertVarietyAndBudget(test, parameters, tables.getLootTable(key(SUPPLIES)), tables.getLootTable(key(HEIRLOOM)));

        heirloom.unpackLootTable(null);
        test.assertTrue(!heirloom.isEmpty() && heirloom.getLootTable() == null, "The first open rolls and consumes the loot table");
        heirloom.clearContent();
        var reprocessed = chest(test, column, heirloomPos, HEIRLOOM);
        test.assertTrue(reprocessed == heirloom && reprocessed.isEmpty() && reprocessed.getLootTable() == null,
                "Reprocessing the chest column cannot refill the emptied inventory");
        heirloom.setItem(0, new ItemStack(Items.STICK, 9));
        test.assertTrue(chest(test, column, heirloomPos, HEIRLOOM).getItem(0).getCount() == 9,
                "Reprocessing the chest column preserves items later stored by a player");
        heirloom.clearContent();
        var saved = ((BlockEntity) reprocessed).saveWithFullMetadata(level.registryAccess());
        var loaded = BlockEntity.loadStatic(heirloomPos, level.getBlockState(heirloomPos), saved, level.registryAccess());
        test.assertTrue(loaded instanceof RandomizableContainer stored && stored.isEmpty() && stored.getLootTable() == null,
                "An emptied chest remains empty when its saved block entity is loaded");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void naturalChestsHaveDistinctRewardTiers(GameTestHelper test) {
        var level = test.getLevel();
        var parameters = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(test.absolutePos(new BlockPos(3, 2, 3))))
                .create(LootContextParamSets.CHEST);
        var home = sample(test, parameters, "city_home");
        test.assertTrue(home.containsAll(Set.of(Items.BREAD, Items.COAL, Items.GOLD_INGOT, Items.EMERALD, Items.DIAMOND))
                && !home.contains(Items.NETHERITE_INGOT), "Residential chests contain supplies and occasional small valuables");

        var forge = sample(test, parameters, "city_forge");
        var farm = sample(test, parameters, "city_farmer");
        var library = sample(test, parameters, "city_librarian");
        test.assertTrue(forge.containsAll(Set.of(Items.IRON_INGOT, Items.COAL, Items.DIAMOND_PICKAXE))
                        && farm.containsAll(Set.of(Items.WHEAT_SEEDS, Items.CARROT, Items.DIAMOND_HOE))
                        && library.containsAll(Set.of(Items.PAPER, Items.BOOK, Items.ENCHANTED_BOOK)),
                "Workplaces offer distinct resources and equipment for their occupation");

        var militaryGear = Set.of(Items.DIAMOND_SWORD, Items.DIAMOND_SPEAR, Items.DIAMOND_HELMET,
                Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.SHIELD, Items.BOW, Items.CROSSBOW);
        for (String table : List.of("city_barracks", "gatehouse", "watchtower")) {
            test.assertTrue(sample(test, parameters, table).containsAll(militaryGear),
                    "Each defense chest tier can roll armor, shields, and melee and ranged weapons");
        }

        var vault = sample(test, parameters, "royal_treasure_heirloom");
        test.assertTrue(vault.containsAll(Set.of(Items.DIAMOND_BLOCK, Items.EMERALD_BLOCK, Items.GOLD_BLOCK,
                        Items.NETHERITE_SCRAP, Items.NETHERITE_INGOT, Items.NETHERITE_SWORD, Items.ENCHANTED_GOLDEN_APPLE,
                        Items.TOTEM_OF_UNDYING, Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE, Items.ENCHANTED_BOOK)),
                "Royal heirlooms include the exclusive relics and highest gear tier");
        test.succeed();
    }

    private static Set<Item> sample(GameTestHelper test, LootParams parameters, String tableName) {
        var table = test.getLevel().getServer().reloadableRegistries().getLootTable(key(tableName));
        var random = RandomSource.create(263_017L);
        Set<Item> seen = new HashSet<>();
        for (int index = 0; index < 384; index++) {
            var stacks = table.getRandomItems(parameters, random.nextLong());
            test.assertTrue(!stacks.isEmpty(), "Natural chests contain at least their base supplies");
            for (var stack : stacks) {
                seen.add(stack.getItem());
                boolean book = stack.is(Items.ENCHANTED_BOOK);
                var components = book ? DataComponents.STORED_ENCHANTMENTS : DataComponents.ENCHANTMENTS;
                var enchantments = stack.getOrDefault(components, ItemEnchantments.EMPTY);
                for (var holder : enchantments.keySet()) {
                    test.assertTrue(!holder.is(Enchantments.MENDING) && !holder.is(EnchantmentTags.CURSE)
                                    && (book || holder.value().isSupportedItem(stack))
                                    && enchantments.getLevel(holder) <= holder.value().getMaxLevel()
                                    && enchantments.keySet().stream().allMatch(other ->
                                    holder.equals(other) || Enchantment.areCompatible(holder, other)),
                            "Natural loot enchantments are legal, compatible and free from Mending and curses");
                }
            }
        }
        return seen;
    }

    private static void assertVarietyAndBudget(GameTestHelper test, LootParams parameters, LootTable supplies, LootTable heirlooms) {
        var supplySelections = new HashSet<Map<Item, Integer>>();
        var heirloomSelections = new HashSet<Map<Item, Integer>>();
        boolean generatedDiamond = false;
        boolean generatedScribedBook = false;
        var random = RandomSource.create(263_028L);
        for (int sample = 0; sample < 512; sample++) {
            var supplyItems = supplies.getRandomItems(parameters, random.nextLong());
            var heirloomItems = heirlooms.getRandomItems(parameters, random.nextLong());
            supplySelections.add(counts(supplyItems));
            heirloomSelections.add(counts(heirloomItems));
            int valuables = 0;
            for (ItemStack stack : heirloomItems) {
                if (HOUSEHOLD_PREMIUM.contains(stack.getItem())) {
                    valuables++;
                    test.assertTrue(stack.getCount() <= 2, "A cellar keeps household-sized stacks of valuables");
                }
                if (stack.is(Items.DIAMOND)) generatedDiamond = true;
                if (stack.is(Items.ENCHANTED_BOOK)) {
                    generatedScribedBook = true;
                    var enchantments = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
                    test.assertTrue(!enchantments.isEmpty() && enchantments.keySet().stream().noneMatch(e -> e.is(Enchantments.MENDING)),
                            "The rare books have real enchantments that respect the server's Mending rule");
                }
            }
            test.assertTrue(valuables <= 1, "One household heirloom chest can roll only one premium stack");
        }
        test.assertTrue(supplySelections.size() >= 20 && heirloomSelections.size() >= 20,
                "The household tables produce a variety of material and count combinations");
        test.assertTrue(generatedDiamond && generatedScribedBook, "Bulk seeded rolls expose both rare diamonds and enchanted books");
    }

    private static RandomizableContainer chest(GameTestHelper test, MedievalCityPiece.Columns column, BlockPos position, String table) {
        column.x = position.getX();
        column.z = position.getZ();
        column.loot(position.getY(), Blocks.CHEST.defaultBlockState(), table);
        if (!(test.getLevel().getBlockEntity(position) instanceof RandomizableContainer chest)) {
            throw test.assertionException("The residential cellar chest was not placed");
        }
        return chest;
    }

    private static ResourceKey<LootTable> key(String name) {
        return ResourceKey.create(Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath("kingdomsofmc", "chests/" + name));
    }

    private static Map<Item, Integer> counts(List<ItemStack> stacks) {
        var counts = new HashMap<Item, Integer>();
        for (var stack : stacks) counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
        return counts;
    }
}
