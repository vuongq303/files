package dev.kingdomsofmc.fabric;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kingdomsofmc.fabric.items.ItemRules;
import dev.kingdomsofmc.fabric.items.NaturalKingdomLoot;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.golem.GolemOptions;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.undead.ZombieTactics;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService;
import dev.kingdomsofmc.fabric.territory.gate.GateOptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;

record Settings(boolean work, boolean families, boolean army, boolean recruitment,
                boolean castles, boolean capture, boolean war,
                int trainingTicks, int activeSoldiers, GolemOptions golems,
                TerritoryService.Limits territoryLimits, GateOptions gates, boolean preventNaturalHostileSpawns,
                BorderDefense.Options defense, RecruitmentService.Options recruiting, ZombieTactics.Options zombieTactics,
                UndergroundSurvey.Limits undergroundTerrain,
                JsonObject values) {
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
        var area = group(root, "territory");
        var gates = group(root, "gates");
        var protection = group(root, "borderProtection");
        var defense = group(root, "borderDefense");
        var zombies = group(root, "zombie");
        var zombieDefaults = ZombieTactics.Options.defaults();
        int training = integer(villagers, "trainingTicks", 600, 20, 72_000);
        return new Settings(
                bool(kingdom, "enableAutomaticConstruction", true), bool(villagers, "enableFamily", true),
                bool(villagers, "enableMilitary", true), bool(villagers, "enableRecruitment", true),
                bool(kingdom, "enableCastles", true), bool(kingdom, "enableTerritoryCapture", true),
                bool(kingdom, "enableWar", true),
                training,
                integer(villagers, "activeSoldiersPerRealm", 16, 1, 64),
                GolemOptions.fromJson(group(root, "ironGolem")),
                new TerritoryService.Limits(integer(area, "maxTerritoriesPerRealm", 24, 1, 64),
                        integer(area, "maxSideLength", 512, 16, 1024), integer(area, "maxTotalArea", 1_048_576, 256, 4_194_304)),
                new GateOptions(integer(gates, "guardsPerGate", 2, 2, 8), integer(gates, "threatRadius", 12, 4, 24),
                        bool(gates, "closeWhenThreatened", true)),
                bool(protection, "preventNaturalHostileSpawns", true),
                new BorderDefense.Options(integer(defense, "detectionRange", 10, 2, 32),
                        integer(defense, "chaseRange", 32, 12, 64)),
                RecruitmentService.Options.fromJson(group(root, "recruitment"),
                        bool(villagers, "enableRecruitment", true)),
                new ZombieTactics.Options(bool(zombies, "tacticsEnabled", zombieDefaults.enabled()),
                        number(zombies, "nightSpawnMultiplier", zombieDefaults.nightSpawnMultiplier(), 0, 4)),
                undergroundLimits(group(root, "undergroundTerrain")), root);
    }

    static UndergroundSurvey.Limits undergroundLimits(JsonObject config) {
        var defaults = UndergroundSurvey.Limits.defaults();
        int thickness = integer(config, "minimumFloorThickness", defaults.minimumFloorThickness(), 1, 8);
        int probeDepth = integer(config, "floorProbeDepth", defaults.floorProbeDepth(), 2, 24);
        return new UndergroundSurvey.Limits(
                integer(config, "maxCavityCells", defaults.maxCavityCells(), 0, 4096),
                integer(config, "maxWaterCells", defaults.maxWaterCells(), 0, 4096),
                thickness, Math.max(thickness, probeDepth));
    }

    void configureGameplay() {
        var villagers = group(values, "villager");
        RealmProgression.configure(group(values, "realmProgression"));
        VillagerPresentation.configure(number(villagers, "adultHeight", 1.85, 1.80, 1.90),
                bool(villagers, "showName", false), bool(villagers, "generatePersonalName", false));
        var world = group(values, "kingdom");
        var defaultsWorld = KingdomOptions.defaults();
        boolean generateKingdoms = world.has("generateKingdoms")
                ? bool(world, "generateKingdoms", true) : bool(world, "replaceVanillaVillages", true);
        KingdomOptions.configure(new KingdomOptions(
                generateKingdoms, bool(world, "generateCastles", true),
                bool(world, "generateKing", true), bool(world, "generateCityWalls", true),
                bool(world, "generateResidentialArea", true), bool(world, "generateProfessionBuildings", true),
                bool(world, "generateBlacksmith", true), bool(world, "generateMilitaryDistrict", true),
                bool(world, "biomeSpecificArchitecture", true),
                choice(world, "scale", defaultsWorld.scale()),
                integer(world, "civilianCap", defaultsWorld.civilianCap(), 0, 200),
                integer(world, "guardCap", defaultsWorld.guardCap(), 0, 100),
                integer(world, "golemCap", defaultsWorld.golemCap(), 0, 15), profiles(world),
                integer(world, "citySpacingChunks", defaultsWorld.citySpacingChunks(), 20, 160),
                integer(world, "cityMaxTerrainRelief", defaultsWorld.cityMaxTerrainRelief(), 12, 32),
                integer(world, "royalTreasureChests", defaultsWorld.royalTreasureChests(), 6, 12)));
        var military = group(values, "military");
        VillageDefense.configure(new VillageDefense.Options(
                choice(military, "minimumArmorTier", VillageDefense.ArmorTier.DIAMOND),
                bool(military, "forceFullArmor", true), bool(military, "forceMaxEnchantments", true),
                bool(military, "civilianArmor", false), bool(military, "royalGuardEnabled", true),
                bool(military, "patrolEnabled", true)));
        JsonObject weapons = group(values, "weapons");
        JsonObject enchantments = group(values, "enchantments");
        JsonObject loot = group(values, "naturalKingdomLoot");
        var defaultLoot = NaturalKingdomLoot.Options.defaults();
        NaturalKingdomLoot.configure(new NaturalKingdomLoot.Options(
                number(loot, "rareChanceMultiplier", defaultLoot.rareChanceMultiplier(), 0, 4),
                number(loot, "rareQuantityMultiplier", defaultLoot.rareQuantityMultiplier(), 0, 4),
                number(loot, "maximumEnchantChance", defaultLoot.maximumEnchantChance(), 0, 1)));
        ItemRules.configure(
                bool(weapons, "unbreakable", true), bool(weapons, "restoreExistingDurability", true),
                bool(weapons, "includeModdedWeapons", true), bool(weapons, "unbreakableArmor", false),
                bool(weapons, "unbreakableNonWeaponTools", false), bool(enchantments, "disableMending", true),
                bool(enchantments, "removeExistingMending", true), bool(enchantments, "disableMendingTrades", true),
                bool(enchantments, "disableMendingLoot", true));
    }

    private static JsonObject defaultValues() {
        var zombieDefaults = ZombieTactics.Options.defaults();
        var root = new JsonObject();
        var zombies = flags("tacticsEnabled", zombieDefaults.enabled());
        zombies.addProperty("nightSpawnMultiplier", zombieDefaults.nightSpawnMultiplier());
        root.add("zombie", zombies);
        root.add("weapons", flags("unbreakable", true, "restoreExistingDurability", true, "includeModdedWeapons", true,
                "unbreakableArmor", false, "unbreakableNonWeaponTools", false));
        root.add("enchantments", flags("disableMending", true, "removeExistingMending", true,
                "disableMendingTrades", true, "disableMendingLoot", true));
        var loot = new JsonObject();
        var lootDefaults = NaturalKingdomLoot.Options.defaults();
        loot.addProperty("rareChanceMultiplier", lootDefaults.rareChanceMultiplier());
        loot.addProperty("rareQuantityMultiplier", lootDefaults.rareQuantityMultiplier());
        loot.addProperty("maximumEnchantChance", lootDefaults.maximumEnchantChance());
        root.add("naturalKingdomLoot", loot);
        var villagers = flags("enableFamily", true, "enableRecruitment", true, "enableMilitary", true,
                "showName", false, "generatePersonalName", false);
        villagers.addProperty("trainingTicks", 600);
        villagers.addProperty("activeSoldiersPerRealm", 8);
        villagers.addProperty("adultHeight", 1.85);
        root.add("villager", villagers);
        var world = flags("enableCastles", true, "enableTerritoryCapture", true, "enableAutomaticConstruction", true,
                "enableWar", true, "generateKingdoms", true, "generateCastles", true,
                "generateKing", true, "generateCityWalls", true, "generateResidentialArea", true,
                "generateProfessionBuildings", true, "generateBlacksmith", true, "generateMilitaryDistrict", true,
                "biomeSpecificArchitecture", true);
        var options = KingdomOptions.defaults();
        world.addProperty("scale", options.scale().name());
        world.addProperty("civilianCap", options.civilianCap());
        world.addProperty("guardCap", options.guardCap());
        world.addProperty("golemCap", options.golemCap());
        world.addProperty("citySpacingChunks", options.citySpacingChunks());
        world.addProperty("cityMaxTerrainRelief", options.cityMaxTerrainRelief());
        world.addProperty("royalTreasureChests", options.royalTreasureChests());
        var populations = new JsonObject();
        for (var scale : KingdomOptions.Scale.values()) {
            var profile = options.profile(scale);
            var values = new JsonObject();
            values.addProperty("width", profile.width());
            values.addProperty("civilians", profile.civilians());
            values.addProperty("guards", profile.guards());
            values.addProperty("golems", profile.golems());
            populations.add(scale.name().toLowerCase(Locale.ROOT), values);
        }
        world.add("profiles", populations);
        root.add("kingdom", world);
        var military = flags("forceFullArmor", true, "forceMaxEnchantments", true, "civilianArmor", false,
                "royalGuardEnabled", true, "patrolEnabled", true);
        military.addProperty("minimumArmorTier", VillageDefense.ArmorTier.DIAMOND.name());
        root.add("military", military);
        root.add("ironGolem", GolemOptions.defaultsJson());
        var area = new JsonObject();
        area.addProperty("maxTerritoriesPerRealm", 24);
        area.addProperty("maxSideLength", 512);
        area.addProperty("maxTotalArea", 1_048_576);
        root.add("territory", area);
        var gates = flags("closeWhenThreatened", true);
        gates.addProperty("guardsPerGate", 2);
        gates.addProperty("threatRadius", 12);
        root.add("gates", gates);
        root.add("borderProtection", flags("preventNaturalHostileSpawns", true));
        var defense = new JsonObject();
        defense.addProperty("detectionRange", 10);
        defense.addProperty("chaseRange", 32);
        root.add("borderDefense", defense);
        var underground = new JsonObject();
        var undergroundDefaults = UndergroundSurvey.Limits.defaults();
        underground.addProperty("maxCavityCells", undergroundDefaults.maxCavityCells());
        underground.addProperty("maxWaterCells", undergroundDefaults.maxWaterCells());
        underground.addProperty("minimumFloorThickness", undergroundDefaults.minimumFloorThickness());
        underground.addProperty("floorProbeDepth", undergroundDefaults.floorProbeDepth());
        root.add("undergroundTerrain", underground);
        root.add("recruitment", RecruitmentService.Options.defaultsJson());
        root.add("realmProgression", RealmProgression.defaultsJson());
        return root;
    }

    static EnumMap<KingdomOptions.Scale, KingdomOptions.Profile> profiles(JsonObject world) {
        var profiles = new EnumMap<KingdomOptions.Scale, KingdomOptions.Profile>(KingdomOptions.Scale.class);
        var profilesJson = group(world, "profiles");
        boolean legacy = !world.has("citySpacingChunks");
        boolean previousDefaults = Arrays.stream(KingdomOptions.Scale.values()).allMatch(scale ->
                integer(group(profilesJson, scale.name().toLowerCase(Locale.ROOT)), "width", -1, -1, 640) == 256);
        for (var scale : KingdomOptions.Scale.values()) {
            var fallback = KingdomOptions.defaultNewProfile(scale);
            var configured = group(profilesJson, scale.name().toLowerCase(Locale.ROOT));
            int width = integer(configured, "width", fallback.width(), KingdomOptions.MIN_CITY_WIDTH, 640);
            int civilians = integer(configured, "civilians", fallback.civilians(), 0, 200);
            if (previousDefaults) width = fallback.width();
            if (legacy && configured.has("width") && width == scale.defaults().width()) width = fallback.width();
            if (legacy && configured.has("civilians") && civilians == scale.defaults().civilians()) civilians = fallback.civilians();
            int supported = width == KingdomOptions.COMPACT_CITY_WIDTH ? width : Math.clamp(width, 224, 288);
            profiles.put(scale, new KingdomOptions.Profile(supported, civilians,
                    integer(configured, "guards", fallback.guards(), 0, 100),
                    integer(configured, "golems", fallback.golems(), 0, 15)));
        }
        return profiles;
    }

    private static <T extends Enum<T>> T choice(JsonObject group, String key, T fallback) {
        if (!group.has(key)) {
            return fallback;
        }
        var property = group.getAsJsonPrimitive(key);
        if (!property.isString()) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        return Enum.valueOf(fallback.getDeclaringClass(), property.getAsString().toUpperCase(Locale.ROOT));
    }

    private static JsonObject flags(Object... pairs) {
        JsonObject group = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            group.addProperty((String) pairs[i], (Boolean) pairs[i + 1]);
        }
        return group;
    }

    static JsonObject group(JsonObject root, String key) {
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

    static int integer(JsonObject group, String key, int fallback, int min, int max) {
        double value = number(group, key, fallback, min, max);
        if (value != Math.rint(value)) {
            throw new IllegalArgumentException(key + " must be a whole number");
        }
        return (int) value;
    }

    static double number(JsonObject group, String key, double fallback, double min, double max) {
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
