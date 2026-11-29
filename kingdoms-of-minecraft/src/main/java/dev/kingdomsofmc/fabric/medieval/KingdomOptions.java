package dev.kingdomsofmc.fabric.medieval;

import java.util.Map;

/** Generation and population limits shared by the world generator and settlement simulation. */
public record KingdomOptions(boolean replaceVanillaVillages, boolean generateCastles, boolean generateKing,
                             boolean generateCityWalls, boolean generateResidentialArea,
                             boolean generateProfessionBuildings, boolean generateBlacksmith,
                             boolean generateMilitaryDistrict, boolean biomeSpecificArchitecture,
                             Scale scale, int civilianCap, int guardCap, int golemCap, Map<Scale, Profile> profiles,
                             int citySpacingChunks, int cityMaxTerrainRelief, int royalTreasureChests) {
    public static final int COMPACT_CITY_WIDTH = 128;
    public static final int MIN_CITY_WIDTH = COMPACT_CITY_WIDTH;
    public static final int MAX_CITY_WIDTH = 640;
    public static final int MAX_CIVILIANS = 200;
    public static final int MAX_GUARDS = 100;
    public static final int MAX_GOLEMS = 15;
    public static final int DEFAULT_CITY_SPACING = 28;
    public static final int DEFAULT_TERRAIN_RELIEF = 22;
    public static final int DEFAULT_TREASURE_CHESTS = 8;
    public static final int MIN_MODERN_GUARDS = 80;
    public static final int MIN_MODERN_GOLEMS = 8;

    public record Profile(int width, int civilians, int guards, int golems) {
        public Profile {
            if (width != COMPACT_CITY_WIDTH && (width < 192 || width > MAX_CITY_WIDTH || width % 32 != 0)) {
                throw new IllegalArgumentException("City width must be 128 blocks or a multiple of 32 from 192 to 640 blocks.");
            }
            if (civilians < 0 || civilians > MAX_CIVILIANS || guards < 0 || guards > MAX_GUARDS
                    || golems < 0 || golems > MAX_GOLEMS) {
                throw new IllegalArgumentException("Invalid city population, guard, or Iron Golem count.");
            }
        }
    }

    public enum Scale {
        SMALL(new Profile(256, 30, 18, 3)), MEDIUM(new Profile(384, 62, 36, 6)), LARGE(new Profile(512, 120, 70, 10));

        private final Profile defaults;

        Scale(Profile defaults) {
            this.defaults = defaults;
        }

        public Profile defaults() { return defaults; }
    }

    private static volatile KingdomOptions current = defaults();

    public KingdomOptions {
        profiles = Map.copyOf(profiles);
    }

    public KingdomOptions(boolean replaceVanillaVillages, boolean generateCastles, boolean generateKing,
                          boolean generateCityWalls, boolean generateResidentialArea,
                          boolean generateProfessionBuildings, boolean generateBlacksmith,
                          boolean generateMilitaryDistrict, boolean biomeSpecificArchitecture,
                          Scale scale, int civilianCap, int guardCap, int golemCap) {
        this(replaceVanillaVillages, generateCastles, generateKing, generateCityWalls, generateResidentialArea,
                generateProfessionBuildings, generateBlacksmith, generateMilitaryDistrict, biomeSpecificArchitecture,
                scale, civilianCap, guardCap, golemCap, Map.of(), DEFAULT_CITY_SPACING,
                DEFAULT_TERRAIN_RELIEF, DEFAULT_TREASURE_CHESTS);
    }

    public static KingdomOptions defaults() {
        return new KingdomOptions(true, true, true, true, true, true, true, true, true,
                Scale.MEDIUM, MAX_CIVILIANS, MAX_GUARDS, MAX_GOLEMS);
    }

    public static KingdomOptions current() {
        return current;
    }

    public static void configure(KingdomOptions options) {
        current = options;
    }

    public static Profile defaultNewProfile(Scale scale) {
        int civilians = switch (scale) {
            case SMALL -> 36;
            case MEDIUM -> 48;
            case LARGE -> 64;
        };
        return new Profile(COMPACT_CITY_WIDTH, civilians, MIN_MODERN_GUARDS, MIN_MODERN_GOLEMS);
    }

    public Profile profile(Scale selected) { return profiles.getOrDefault(selected, defaultNewProfile(selected)); }
    public int civilianTarget() { return Math.min(civilianCap, profile(scale).civilians()); }
    public int guardTarget() { return Math.min(guardCap, profile(scale).guards()); }
    public int golemTarget() { return Math.min(golemCap, profile(scale).golems()); }
    public int modernGuardTarget(Scale selected) { return Math.max(MIN_MODERN_GUARDS, Math.min(guardCap, profile(selected).guards())); }
    public int modernGolemTarget(Scale selected) { return Math.max(MIN_MODERN_GOLEMS, Math.min(golemCap, profile(selected).golems())); }
}
