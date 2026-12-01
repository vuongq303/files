package dev.kingdomsofmc.fabric.items;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Explicit modifiers used by the existing deferred loot tables of natural kingdom chests. */
public final class NaturalKingdomLoot {
    public record Options(double rareChanceMultiplier, double rareQuantityMultiplier, double maximumEnchantChance) {
        public Options {
            if (!within(rareChanceMultiplier, 4) || !within(rareQuantityMultiplier, 4)
                    || !within(maximumEnchantChance, 1)) throw new IllegalArgumentException("Invalid kingdom loot multipliers.");
        }

        public static Options defaults() {
            return new Options(1, 1, 0.35);
        }

        private static boolean within(double value, double max) {
            return value >= 0 && value <= max;
        }
    }

    private static final List<Item> BOOK_SUBJECTS = List.of(Items.DIAMOND_SWORD, Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE,
            Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.BOW,
            Items.CROSSBOW, Items.FISHING_ROD, Items.TRIDENT, Items.MACE, Items.DIAMOND_SPEAR);
    private static final MaximumEnchantments MAXIMUM = new MaximumEnchantments();
    private static volatile Options options = Options.defaults();

    private NaturalKingdomLoot() {}

    public static void register() {
        Registry.register(BuiltInRegistries.LOOT_CONDITION_TYPE, id("natural_rare_chance"), RareChance.CODEC);
        Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE, id("scale_natural_rare_count"), RareCount.CODEC);
        Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE, id("enchant_natural_reward"), EnchantReward.CODEC);
    }

    public static void configure(Options configured) {
        options = Objects.requireNonNull(configured);
    }

    public static Options options() {
        return options;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }

    private record RareChance(float chance) implements LootItemCondition {
        static final MapCodec<RareChance> CODEC = Codec.floatRange(0, 1).fieldOf("chance").xmap(RareChance::new, RareChance::chance);

        @Override
        public MapCodec<RareChance> codec() {
            return CODEC;
        }

        @Override
        public boolean test(LootContext context) {
            double chanceToRoll = Math.min(1, chance * options.rareChanceMultiplier());
            return chanceToRoll >= 1 || chanceToRoll > 0 && context.getRandom().nextFloat() < chanceToRoll;
        }
    }

    private record RareCount() implements LootItemFunction {
        static final MapCodec<RareCount> CODEC = MapCodec.unit(new RareCount());

        @Override
        public MapCodec<RareCount> codec() {
            return CODEC;
        }

        @Override
        public ItemStack apply(ItemStack stack, LootContext context) {
            if (stack.isEmpty() || stack.getMaxStackSize() <= 1) return stack;
            double scaled = Math.min(stack.getMaxStackSize(), stack.getCount() * options.rareQuantityMultiplier());
            int count = (int) scaled;
            if (scaled > count && context.getRandom().nextFloat() < scaled - count) count++;
            stack.setCount(count);
            return stack;
        }
    }

    private record EnchantReward() implements LootItemFunction {
        static final MapCodec<EnchantReward> CODEC = MapCodec.unit(new EnchantReward());

        @Override
        public MapCodec<EnchantReward> codec() {
            return CODEC;
        }

        @Override
        public ItemStack apply(ItemStack stack, LootContext context) {
            if (stack.isEmpty()) return stack;
            var random = context.getRandom();
            var level = context.getLevel();
            boolean book = stack.is(Items.BOOK) || stack.is(Items.ENCHANTED_BOOK);
            ItemStack target = book ? new ItemStack(BOOK_SUBJECTS.get(random.nextInt(BOOK_SUBJECTS.size()))) : stack;
            if (random.nextFloat() < options.maximumEnchantChance()) {
                MAXIMUM.apply(level, target);
            } else {
                var registry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                EnchantmentHelper.setEnchantments(target, highEnchantments(registry, target, random));
            }
            if (!book) return target;

            var stored = EnchantmentHelper.getEnchantmentsForCrafting(target);
            if (stored.isEmpty()) return stack;
            var enchantedBook = stack.transmuteCopy(Items.ENCHANTED_BOOK);
            enchantedBook.set(DataComponents.STORED_ENCHANTMENTS, stored);
            return enchantedBook;
        }
    }

    private static ItemEnchantments highEnchantments(Registry<Enchantment> registry, ItemStack stack, RandomSource random) {
        var remaining = new ArrayList<>(registry.listElements()
                .filter(holder -> MaximumEnchantments.suitable(holder, stack)).toList());
        var selected = new ArrayList<Holder<Enchantment>>();
        var result = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        int limit = 1 + random.nextInt(2);
        while (!remaining.isEmpty() && selected.size() < limit) {
            var candidate = remaining.remove(random.nextInt(remaining.size()));
            if (selected.stream().anyMatch(other -> !Enchantment.areCompatible(candidate, other))) continue;
            int maximum = candidate.value().getMaxLevel();
            int level = maximum < 3 ? maximum : maximum - random.nextInt(2);
            result.set(candidate, level);
            selected.add(candidate);
        }
        return result.toImmutable();
    }
}
