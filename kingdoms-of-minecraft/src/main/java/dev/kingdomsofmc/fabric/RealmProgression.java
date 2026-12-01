package dev.kingdomsofmc.fabric;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** The kingdom's mining progression, independent of anyone's current Minecraft level. */
public final class RealmProgression extends SavedData {
    public static final int MAX_LEVEL = 30;

    public enum MineResource {
        STONE(1, 5, 1, () -> Items.COBBLESTONE, () -> Blocks.STONE),
        COAL(1, 3, 1, () -> Items.COAL, () -> Blocks.COAL_ORE),
        COPPER(1, 3, 1, () -> Items.RAW_COPPER, () -> Blocks.COPPER_ORE),
        IRON(6, 3, 1, () -> Items.RAW_IRON, () -> Blocks.IRON_ORE),
        GOLD(11, 2, 1, () -> Items.RAW_GOLD, () -> Blocks.GOLD_ORE),
        REDSTONE(11, 4, 1, () -> Items.REDSTONE, () -> Blocks.REDSTONE_ORE),
        LAPIS(11, 3, 1, () -> Items.LAPIS_LAZULI, () -> Blocks.LAPIS_ORE),
        EMERALD(16, 2, 1, () -> Items.EMERALD, () -> Blocks.EMERALD_ORE),
        DIAMOND(21, 1, 1, () -> Items.DIAMOND, () -> Blocks.DIAMOND_ORE),
        ANCIENT_DEBRIS(26, 1, 0.08, () -> Items.ANCIENT_DEBRIS, () -> Blocks.ANCIENT_DEBRIS);

        private final OreRule defaults;
        private final Supplier<Item> output;
        private final Supplier<Block> preview;

        MineResource(int level, int amount, double chance, Supplier<Item> output, Supplier<Block> preview) {
            defaults = new OreRule(level, amount, chance);
            this.output = output;
            this.preview = preview;
        }

        public Item output() { return output.get(); }
        public Block previewBlock() { return preview.get(); }
        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    private record OreRule(int level, int amount, double chance) {}

    private record Options(int startingCost, int increase, double fullYield, Map<MineResource, OreRule> ores,
                           List<List<MineResource>> unlocked) {}

    static final SavedDataType<RealmProgression> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "realm_progression"), RealmProgression::new,
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.intRange(1, MAX_LEVEL)).fieldOf("levels")
                    .xmap(RealmProgression::new, data -> Map.copyOf(data.levels)).codec(),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private static volatile Options options = read(new JsonObject());
    private final Map<UUID, Integer> levels;

    RealmProgression() { this(Map.of()); }

    private RealmProgression(Map<UUID, Integer> saved) { levels = new HashMap<>(saved); }

    public int level(UUID realm) { return levels.getOrDefault(realm, 1); }

    static int upgradeCost(int level) {
        if (level < 1 || level >= MAX_LEVEL) return 0;
        return options.startingCost() + (level - 1) * options.increase();
    }

    public static int minimumLevel(MineResource resource) { return options.ores().get(resource).level(); }

    public static List<MineResource> unlocked(int level) {
        return options.unlocked().get(Math.clamp(level, 1, MAX_LEVEL));
    }

    public static int productionAmount(MineResource resource, int level) {
        if (level < minimumLevel(resource)) return 0;
        int base = options.ores().get(resource).amount();
        return level >= MAX_LEVEL ? (int) Math.ceil(base * options.fullYield()) : base;
    }

    public static double productionChance(MineResource resource) { return options.ores().get(resource).chance(); }

    static long experiencePoints(ServerPlayer player) {
        return pointsAtLevel(player.experienceLevel) + pointsInLevel(player);
    }

    int upgrade(ServerPlayer player, UUID realm) {
        int current = level(realm);
        if (current >= MAX_LEVEL) throw new IllegalStateException("kingdomsofmc.progression.max");
        int cost = upgradeCost(current);
        if (experiencePoints(player) < cost) throw new IllegalStateException("kingdomsofmc.progression.insufficient");

        int remaining = pointsInLevel(player) - cost;
        int playerLevel = player.experienceLevel;
        while (remaining < 0) remaining += pointsForNext(--playerLevel);
        player.setExperienceLevels(playerLevel);
        player.setExperiencePoints(remaining);
        player.totalExperience = Math.max(0, player.totalExperience - cost);
        levels.put(realm, current + 1);
        setDirty();
        return current + 1;
    }

    void remove(UUID realm) {
        if (levels.remove(realm) != null) setDirty();
    }

    private static int pointsInLevel(ServerPlayer player) {
        int cap = pointsForNext(player.experienceLevel);
        return Math.clamp(Math.round(player.experienceProgress * cap), 0, cap - 1);
    }

    private static int pointsForNext(int level) {
        long points = level >= 30 ? 112L + (level - 30L) * 9
                : level >= 15 ? 37L + (level - 15L) * 5 : 7L + level * 2L;
        return (int) Math.clamp(points, 1, Integer.MAX_VALUE);
    }

    private static long pointsAtLevel(int level) {
        long n = Math.clamp(level, 0, 1_000_000_000);
        if (n <= 16) return n * n + 6 * n;
        if (n <= 31) return (5 * n * n - 81 * n + 720) / 2;
        return (9 * n * n - 325 * n + 4440) / 2;
    }

    static void configure(JsonObject values) { options = read(values); }

    static JsonObject defaultsJson() {
        var result = new JsonObject();
        result.addProperty("baseExperience", 45);
        result.addProperty("experienceStep", 30);
        result.addProperty("level30YieldMultiplier", 1.5);
        var ores = new JsonObject();
        for (MineResource ore : MineResource.values()) {
            var rule = new JsonObject();
            rule.addProperty("unlockLevel", ore.defaults.level());
            rule.addProperty("amount", ore.defaults.amount());
            rule.addProperty("chance", ore.defaults.chance());
            ores.add(ore.key(), rule);
        }
        result.add("resources", ores);
        return result;
    }

    private static Options read(JsonObject values) {
        var ores = Settings.group(values, "resources");
        var rules = new EnumMap<MineResource, OreRule>(MineResource.class);
        for (MineResource resource : MineResource.values()) {
            var rule = Settings.group(ores, resource.key());
            rules.put(resource, new OreRule(Settings.integer(rule, "unlockLevel", resource.defaults.level(), 1, MAX_LEVEL),
                    Settings.integer(rule, "amount", resource.defaults.amount(), 1, 32),
                    Settings.number(rule, "chance", resource.defaults.chance(), 0, 1)));
        }
        var unlocked = new java.util.ArrayList<List<MineResource>>(MAX_LEVEL + 1);
        for (int level = 0; level <= MAX_LEVEL; level++) {
            int threshold = level;
            unlocked.add(Arrays.stream(MineResource.values()).filter(resource -> rules.get(resource).level() <= threshold).toList());
        }
        return new Options(Settings.integer(values, "baseExperience", 45, 1, 100_000),
                Settings.integer(values, "experienceStep", 30, 1, 100_000),
                Settings.number(values, "level30YieldMultiplier", 1.5, 1, 2), Map.copyOf(rules), List.copyOf(unlocked));
    }
}
