package dev.kingdomsofmc.fabric.medieval;

import java.util.Map;

/** Generation and population limits shared by the world generator and settlement simulation. */
public record KingdomOptions(boolean replaceVanillaVillages, boolean generateCastles, boolean generateKing,
                             boolean generateCityWalls, boolean generateResidentialArea,
                             boolean generateProfessionBuildings, boolean generateBlacksmith,
                             boolean generateMilitaryDistrict, boolean biomeSpecificArchitecture,
                             Scale scale, int civilianCap, int guardCap, int golemCap, Map<Scale, Profile> profiles) {
    public static final int MIN_CITY_WIDTH = 192;
    public static final int MAX_CITY_WIDTH = 640;
    public static final int MAX_CIVILIANS = 200;
    public static final int MAX_GUARDS = 100;
    public static final int MAX_GOLEMS = 15;

    public record Profile(int width, int civilians, int guards, int golems) {
        public Profile {
            if (width < MIN_CITY_WIDTH || width > MAX_CITY_WIDTH || width % 32 != 0) {
                throw new IllegalArgumentException("City width must be 192–640 blocks and divisible by 32.");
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
                scale, civilianCap, guardCap, golemCap, Map.of());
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

    public Profile profile(Scale selected) { return profiles.getOrDefault(selected, selected.defaults()); }
    public int civilianTarget() { return Math.min(civilianCap, profile(scale).civilians()); }
    public int guardTarget() { return Math.min(guardCap, profile(scale).guards()); }
    public int golemTarget() { return Math.min(golemCap, profile(scale).golems()); }
}
