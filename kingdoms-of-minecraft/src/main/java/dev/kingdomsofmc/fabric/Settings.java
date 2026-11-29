package dev.kingdomsofmc.fabric;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kingdomsofmc.fabric.items.ItemRules;
import dev.kingdomsofmc.fabric.undead.UndeadEquipment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

record Settings(boolean work, boolean families, boolean army, boolean recruitment,
                boolean castles, boolean capture, boolean diplomacy, boolean war,
                int trainingTicks, int activeSoldiers, JsonObject values) {
    private static Settings current = parse(new JsonObject());

    static Settings current() {
        return current;
    }

    static void load(Path path) {
        try {
            if (Files.notExists(path)) {
                Files.createDirectories(path.getParent());
                var gson = new GsonBuilder().setPrettyPrinting().create();
                Files.writeString(path, gson.toJson(defaultValues()) + System.lineSeparator(), StandardOpenOption.CREATE_NEW);
            }
            try (var reader = Files.newBufferedReader(path)) {
                Settings loaded = parse(JsonParser.parseReader(reader).getAsJsonObject());
                loaded.configureGameplay();
                current = loaded;
            }
        } catch (IOException | RuntimeException ex) {
            KingdomsMod.LOGGER.error("Could not read {}. Using default Kingdoms settings.", path, ex);
            current = parse(new JsonObject());
            current.configureGameplay();
        }
    }

    private static Settings parse(JsonObject root) {
        JsonObject kingdom = group(root, "kingdom");
        JsonObject villagers = group(root, "villager");
        return new Settings(
                bool(kingdom, "enableAutomaticConstruction", true), bool(villagers, "enableFamily", true),
                bool(villagers, "enableMilitary", true), bool(villagers, "enableRecruitment", true),
                bool(kingdom, "enableCastles", true), bool(kingdom, "enableTerritoryCapture", true),
                bool(kingdom, "enableDiplomacy", true), bool(kingdom, "enableWar", true),
                integer(villagers, "trainingTicks", 600, 20, 72_000),
                integer(villagers, "activeSoldiersPerRealm", 8, 1, 24), root);
    }

    void configureGameplay() {
        JsonObject undead = group(values, "undead");
        var defaults = UndeadEquipment.Options.defaults();
        UndeadEquipment.configure(new UndeadEquipment.Options(
                bool(group(values, "zombie"), "enabled", defaults.zombies()),
                bool(group(values, "skeleton"), "enabled", defaults.skeletons()),
                bool(undead, "allowNetherite", defaults.allowNetherite()),
                bool(undead, "balanceLoot", defaults.balanceLoot()),
                number(undead, "weaponDropChance", defaults.weaponDropChance(), 0, 1),
                number(undead, "armorDropChance", defaults.armorDropChance(), 0, 1),
                number(undead, "diamondDropMultiplier", defaults.diamondDropMultiplier(), 0, 1),
                number(undead, "netheriteDropMultiplier", defaults.netheriteDropMultiplier(), 0, 1),
                number(undead, "enchantedDropMultiplier", defaults.enchantedDropMultiplier(), 0, 1),
                number(undead, "lootingBonusPerLevel", defaults.lootingBonusPerLevel(), 0, 1)));
        JsonObject weapons = group(values, "weapons");
        JsonObject enchantments = group(values, "enchantments");
        ItemRules.configure(
                bool(weapons, "unbreakable", true), bool(weapons, "restoreExistingDurability", true),
                bool(weapons, "includeModdedWeapons", true), bool(weapons, "unbreakableArmor", false),
                bool(weapons, "unbreakableNonWeaponTools", false), bool(enchantments, "disableMending", true),
                bool(enchantments, "removeExistingMending", true), bool(enchantments, "disableMendingTrades", true),
                bool(enchantments, "disableMendingLoot", true));
    }

    private static JsonObject defaultValues() {
        var defaults = UndeadEquipment.Options.defaults();
        var root = new JsonObject();
        root.add("zombie", flags("enabled", defaults.zombies()));
        root.add("skeleton", flags("enabled", defaults.skeletons()));
        var undead = flags("allowNetherite", defaults.allowNetherite(), "balanceLoot", defaults.balanceLoot());
        undead.addProperty("weaponDropChance", defaults.weaponDropChance());
        undead.addProperty("armorDropChance", defaults.armorDropChance());
        undead.addProperty("diamondDropMultiplier", defaults.diamondDropMultiplier());
        undead.addProperty("netheriteDropMultiplier", defaults.netheriteDropMultiplier());
        undead.addProperty("enchantedDropMultiplier", defaults.enchantedDropMultiplier());
        undead.addProperty("lootingBonusPerLevel", defaults.lootingBonusPerLevel());
        root.add("undead", undead);
        root.add("weapons", flags("unbreakable", true, "restoreExistingDurability", true, "includeModdedWeapons", true,
                "unbreakableArmor", false, "unbreakableNonWeaponTools", false));
        root.add("enchantments", flags("disableMending", true, "removeExistingMending", true,
                "disableMendingTrades", true, "disableMendingLoot", true));
        var villagers = flags("enableFamily", true, "enableRecruitment", true, "enableMilitary", true);
        villagers.addProperty("trainingTicks", 600);
        villagers.addProperty("activeSoldiersPerRealm", 8);
        root.add("villager", villagers);
        root.add("kingdom", flags("enableCastles", true, "enableTerritoryCapture", true, "enableAutomaticConstruction", true,
                "enableDiplomacy", true, "enableWar", true));
        return root;
    }

    private static JsonObject flags(Object... pairs) {
        JsonObject group = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            group.addProperty((String) pairs[i], (Boolean) pairs[i + 1]);
        }
        return group;
    }

    private static JsonObject group(JsonObject root, String key) {
        return root.has(key) ? root.getAsJsonObject(key) : new JsonObject();
    }

    private static boolean bool(JsonObject group, String key, boolean fallback) {
        if (!group.has(key)) {
            return fallback;
        }
        var value = group.getAsJsonPrimitive(key);
        if (!value.isBoolean()) {
            throw new IllegalArgumentException(key + " must be true or false");
        }
        return value.getAsBoolean();
    }

    private static int integer(JsonObject group, String key, int fallback, int min, int max) {
        double value = number(group, key, fallback, min, max);
        if (value != Math.rint(value)) {
            throw new IllegalArgumentException(key + " must be a whole number");
        }
        return (int) value;
    }

    private static double number(JsonObject group, String key, double fallback, double min, double max) {
        if (!group.has(key)) {
            return fallback;
        }
        var property = group.getAsJsonPrimitive(key);
        if (!property.isNumber()) {
            throw new IllegalArgumentException(key + " must be numeric");
        }
        double value = property.getAsDouble();
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return value;
    }
}
