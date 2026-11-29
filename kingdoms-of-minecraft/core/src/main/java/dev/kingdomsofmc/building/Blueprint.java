package dev.kingdomsofmc.building;

import dev.kingdomsofmc.core.Kingdoms.Resource;

import java.util.ArrayList;
import java.util.List;

/** An ordered bill of materials and a footprint relative to a northwest corner. */
public enum Blueprint {
    HUT("hut", 4, hut()),
    WATCHTOWER("watchtower", 5, watchtower());

    public static final int WIDTH = 5;

    public enum Material {
        COBBLESTONE(Resource.STONE),
        OAK_PLANKS(Resource.WOOD),
        LADDER(Resource.WOOD),
        OAK_FENCE(Resource.WOOD);

        private final Resource resource;

        Material(Resource resource) {
            this.resource = resource;
        }

        public Resource resource() {
            return resource;
        }
    }

    public record Placement(int x, int y, int z, Material material) {}

    private final String id;
    private final int height;
    private final List<Placement> placements;
    private final int wood;
    private final int stone;

    Blueprint(String id, int height, List<Placement> placements) {
        this.id = id;
        this.height = height;
        this.placements = List.copyOf(placements);
        this.wood = (int) placements.stream().filter(step -> step.material().resource() == Resource.WOOD).count();
        this.stone = placements.size() - wood;
    }

    public static Blueprint named(String id) {
        return switch (id) {
            case "hut" -> HUT;
            case "watchtower" -> WATCHTOWER;
            default -> throw new IllegalArgumentException("Choose hut or watchtower.");
        };
    }

    public String id() { return id; }
    public int height() { return height; }
    public List<Placement> placements() { return placements; }
    public int wood() { return wood; }
    public int stone() { return stone; }

    private static List<Placement> hut() {
        List<Placement> placements = new ArrayList<>();
        for (int y = 0; y < 3; y++) {
            Material material = y == 0 ? Material.COBBLESTONE : Material.OAK_PLANKS;
            for (int x = 0; x < WIDTH; x++) {
                for (int z = 0; z < WIDTH; z++) {
                    if (perimeter(x, z) && !(z == 0 && x == 2 && y < 2)) {
                        placements.add(new Placement(x, y, z, material));
                    }
                }
            }
        }
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                placements.add(new Placement(x, 3, z, Material.OAK_PLANKS));
            }
        }
        return placements;
    }

    private static List<Placement> watchtower() {
        List<Placement> placements = new ArrayList<>();
        for (int y = 0; y < 4; y++) {
            for (int x : new int[] {0, WIDTH - 1}) {
                for (int z : new int[] {0, WIDTH - 1}) {
                    placements.add(new Placement(x, y, z, Material.COBBLESTONE));
                }
            }
            placements.add(new Placement(0, y, 1, Material.LADDER));
        }
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                boolean support = (x == 0 || x == WIDTH - 1) && (z == 0 || z == WIDTH - 1);
                if (!support && !ladderOpening(x, z)) {
                    placements.add(new Placement(x, 3, z, Material.OAK_PLANKS));
                }
            }
        }
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                if (perimeter(x, z) && !ladderOpening(x, z)) {
                    placements.add(new Placement(x, 4, z, Material.OAK_FENCE));
                }
            }
        }
        return placements;
    }

    private static boolean perimeter(int x, int z) {
        return x == 0 || x == WIDTH - 1 || z == 0 || z == WIDTH - 1;
    }

    private static boolean ladderOpening(int x, int z) {
        return x == 0 && z == 1;
    }
}
