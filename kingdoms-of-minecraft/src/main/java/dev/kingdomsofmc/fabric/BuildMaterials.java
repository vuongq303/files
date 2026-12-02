package dev.kingdomsofmc.fabric;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChainBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Construction currencies. Every item matches at most one bill entry, identified by its representative item. */
public final class BuildMaterials {
    private static final String LANGUAGE_PREFIX = "kingdomsofmc.blueprint.material.";

    private record Family(String name, Item icon, Predicate<Item> accepts) {}

    private static final List<Family> FAMILIES = List.of(
            blocks("stairs", Items.COBBLESTONE_STAIRS, BlockTags.STAIRS),
            blocks("slabs", Items.STONE_SLAB, BlockTags.SLABS),
            blocks("walls", Items.COBBLESTONE_WALL, BlockTags.WALLS),
            blocks("fences", Items.OAK_FENCE, BlockTags.FENCES),
            blocks("fence_gates", Items.OAK_FENCE_GATE, BlockTags.FENCE_GATES),
            blocks("doors", Items.OAK_DOOR, BlockTags.DOORS),
            blocks("trapdoors", Items.OAK_TRAPDOOR, BlockTags.TRAPDOORS),
            items("planks", Items.OAK_PLANKS, ItemTags.PLANKS),
            items("logs", Items.OAK_LOG, ItemTags.LOGS),
            new Family("glass", Items.GLASS, item -> item == Items.TINTED_GLASS || isBlock(item, StainedGlassBlock.class)),
            new Family("glass_panes", Items.GLASS_PANE, item -> isBlock(item, StainedGlassPaneBlock.class)),
            new Family("bars", Items.IRON_BARS, item -> isBlock(item, IronBarsBlock.class)),
            items("beds", Items.BED.white(), ItemTags.BEDS),
            items("wool", Items.WOOL.white(), ItemTags.WOOL),
            items("carpets", Items.CARPET.white(), ItemTags.WOOL_CARPETS),
            items("leaves", Items.OAK_LEAVES, ItemTags.LEAVES),
            items("shelves", Items.OAK_SHELF, ItemTags.WOODEN_SHELVES),
            items("banners", Items.BANNER.white(), ItemTags.BANNERS),
            items("candles", Items.CANDLE, ItemTags.CANDLES),
            items("terracotta", Items.TERRACOTTA, ItemTags.TERRACOTTA),
            items("glazed_terracotta", Items.GLAZED_TERRACOTTA.white(), ItemTags.GLAZED_TERRACOTTA),
            items("concrete", Items.CONCRETE.white(), ItemTags.CONCRETE),
            items("concrete_powder", Items.CONCRETE_POWDER.white(), ItemTags.CONCRETE_POWDERS),
            items("saplings", Items.OAK_SAPLING, ItemTags.SAPLINGS),
            blocks("flowers", Items.DANDELION, BlockTags.SMALL_FLOWERS),
            items("mushrooms", Items.BROWN_MUSHROOM, ItemTags.MUSHROOMS),
            fixed("azaleas", Items.AZALEA, Items.FLOWERING_AZALEA),
            fixed("torches", Items.TORCH, Items.SOUL_TORCH, Items.COPPER_TORCH),
            new Family("lanterns", Items.LANTERN, item -> isBlock(item, LanternBlock.class)),
            new Family("campfires", Items.CAMPFIRE, item -> isBlock(item, CampfireBlock.class)),
            fixed("froglights", Items.OCHRE_FROGLIGHT, Items.PEARLESCENT_FROGLIGHT, Items.VERDANT_FROGLIGHT),
            new Family("chains", Items.IRON_CHAIN, item -> isBlock(item, ChainBlock.class)),
            new Family("lightning_rods", Items.LIGHTNING_ROD.weathering().unaffected(), item -> isBlock(item, LightningRodBlock.class)),
            fixed("dirt", Items.DIRT, Items.COARSE_DIRT, Items.ROOTED_DIRT, Items.GRASS_BLOCK, Items.PODZOL, Items.MYCELIUM),
            items("moss_blocks", Items.MOSS_BLOCK, ItemTags.MOSS_BLOCKS),
            items("sand", Items.SAND, ItemTags.SAND),
            fixed("cobblestone", Items.COBBLESTONE, Items.MOSSY_COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.BLACKSTONE),
            fixed("stone", Items.STONE, Items.SMOOTH_STONE, Items.ANDESITE, Items.DIORITE, Items.GRANITE,
                    Items.DEEPSLATE, Items.TUFF, Items.CALCITE),
            fixed("polished_stone", Items.POLISHED_ANDESITE, Items.POLISHED_DIORITE, Items.POLISHED_GRANITE,
                    Items.POLISHED_DEEPSLATE, Items.POLISHED_BLACKSTONE, Items.POLISHED_TUFF),
            fixed("bricks", Items.STONE_BRICKS, Items.BRICKS, Items.MOSSY_STONE_BRICKS, Items.CRACKED_STONE_BRICKS,
                    Items.CHISELED_STONE_BRICKS, Items.DEEPSLATE_BRICKS, Items.CRACKED_DEEPSLATE_BRICKS,
                    Items.DEEPSLATE_TILES, Items.CRACKED_DEEPSLATE_TILES, Items.CHISELED_DEEPSLATE, Items.TUFF_BRICKS,
                    Items.CHISELED_TUFF_BRICKS, Items.MUD_BRICKS, Items.POLISHED_BLACKSTONE_BRICKS,
                    Items.CRACKED_POLISHED_BLACKSTONE_BRICKS, Items.CHISELED_POLISHED_BLACKSTONE, Items.NETHER_BRICKS,
                    Items.RED_NETHER_BRICKS, Items.CRACKED_NETHER_BRICKS, Items.CHISELED_NETHER_BRICKS,
                    Items.PRISMARINE_BRICKS, Items.RESIN_BRICKS, Items.CHISELED_RESIN_BRICKS),
            fixed("sandstone", Items.SANDSTONE, Items.SMOOTH_SANDSTONE, Items.CHISELED_SANDSTONE, Items.CUT_SANDSTONE,
                    Items.RED_SANDSTONE, Items.SMOOTH_RED_SANDSTONE, Items.CHISELED_RED_SANDSTONE, Items.CUT_RED_SANDSTONE),
            items("coal_ores", Items.COAL_ORE, ItemTags.COAL_ORES),
            items("iron_ores", Items.IRON_ORE, ItemTags.IRON_ORES)
    );

    private static final Map<Item, Family> REPRESENTATIVES = FAMILIES.stream()
            .collect(Collectors.toUnmodifiableMap(Family::icon, family -> family));
    static final Comparator<Item> ITEM_ORDER = Comparator.comparing(BuiltInRegistries.ITEM::getKey);

    private BuildMaterials() {}

    private static Family items(String name, Item icon, TagKey<Item> tag) {
        return new Family(name, icon, item -> item.builtInRegistryHolder().is(tag));
    }

    private static Family blocks(String name, Item icon, TagKey<Block> tag) {
        return new Family(name, icon, item -> item instanceof BlockItem block && block.getBlock().builtInRegistryHolder().is(tag));
    }

    private static Family fixed(String name, Item icon, Item... variants) {
        var members = Set.of(variants);
        return new Family(name, icon, members::contains);
    }

    private static boolean isBlock(Item item, Class<? extends Block> type) {
        return item instanceof BlockItem block && type.isInstance(block.getBlock());
    }

    public static Item group(Item item) {
        if (REPRESENTATIVES.containsKey(item)) return item;
        for (Family family : FAMILIES) {
            if (family.accepts().test(item)) return family.icon();
        }
        return item;
    }

    /** A singleton uses its ordinary Minecraft item name. */
    public static String translationKey(Item representative) {
        var family = REPRESENTATIVES.get(representative);
        return family == null ? null : LANGUAGE_PREFIX + family.name();
    }

    public static Map<Item, Integer> totals(Map<Item, Integer> items) {
        var counts = new HashMap<Item, Integer>();
        items.forEach((item, amount) -> counts.merge(group(item), amount, Integer::sum));
        var ordered = new LinkedHashMap<Item, Integer>();
        counts.keySet().stream().sorted(ITEM_ORDER).forEach(item -> ordered.put(item, counts.get(item)));
        return Collections.unmodifiableMap(ordered);
    }
}
