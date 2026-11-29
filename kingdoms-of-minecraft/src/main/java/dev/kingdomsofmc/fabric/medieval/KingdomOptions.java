package dev.kingdomsofmc.fabric.medieval;

/** Generation and population limits shared by the world generator and settlement simulation. */
public record KingdomOptions(boolean replaceVanillaVillages, boolean generateCastles, boolean generateKing,
                             boolean generateCityWalls, boolean generateResidentialArea,
                             boolean generateProfessionBuildings, boolean generateBlacksmith,
                             boolean generateMilitaryDistrict, boolean biomeSpecificArchitecture,
                             Scale scale, int civilianCap, int guardCap, int golemCap) {
    public enum Scale {
        SMALL(18, 6, 1), MEDIUM(32, 12, 2), LARGE(64, 20, 4);

        private final int civilians;
        private final int guards;
        private final int golems;

        Scale(int civilians, int guards, int golems) {
            this.civilians = civilians;
            this.guards = guards;
            this.golems = golems;
        }

        public int civilians() { return civilians; }
        public int guards() { return guards; }
        public int golems() { return golems; }
    }

    private static volatile KingdomOptions current = defaults();

    public static KingdomOptions defaults() {
        return new KingdomOptions(true, true, true, true, true, true, true, true, true,
                Scale.MEDIUM, 96, 26, 6);
    }

    public static KingdomOptions current() {
        return current;
    }

    public static void configure(KingdomOptions options) {
        current = options;
    }

    public int civilianTarget() { return Math.min(civilianCap, scale.civilians()); }
    public int guardTarget() { return Math.min(guardCap, scale.guards()); }
    public int golemTarget() { return Math.min(golemCap, scale.golems()); }
}
