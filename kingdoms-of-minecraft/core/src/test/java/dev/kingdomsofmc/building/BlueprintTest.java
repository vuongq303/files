package dev.kingdomsofmc.building;

import dev.kingdomsofmc.building.Blueprint.Material;
import dev.kingdomsofmc.building.Blueprint.Placement;

import java.util.HashMap;
import java.util.Map;

public final class BlueprintTest {
    public static void main(String[] args) {
        var hut = validate(Blueprint.named("hut"), 56, 15);
        require(!hut.containsKey(new Position(2, 0, 0)) && !hut.containsKey(new Position(2, 1, 0)), "Hut entrance is obstructed");
        require(hut.get(new Position(2, 2, 0)) == Material.OAK_PLANKS, "Hut entrance has no lintel");
        for (int x = 0; x < Blueprint.WIDTH; x++) {
            for (int z = 0; z < Blueprint.WIDTH; z++) {
                require(hut.get(new Position(x, 3, z)) == Material.OAK_PLANKS, "The hut roof has a gap");
            }
        }

        var tower = validate(Blueprint.named("watchtower"), 39, 16);
        for (int y = 0; y < 4; y++) {
            var ladder = new Placement(0, y, 1, Material.LADDER);
            var backing = new Placement(0, y, 0, Material.COBBLESTONE);
            require(Blueprint.WATCHTOWER.placements().indexOf(ladder) > Blueprint.WATCHTOWER.placements().indexOf(backing),
                "Ladder must have its attachment block placed first");
        }
        require(!tower.containsKey(new Position(0, 4, 1)), "Watchtower ladder exit is obstructed");
        require(tower.get(new Position(1, 3, 1)) == Material.OAK_PLANKS, "Watchtower ladder has no landing");
        System.out.println("BlueprintTest passed (hut, watchtower, material costs, plot bounds and access)");
    }

    private static Map<Position, Material> validate(Blueprint model, int wood, int stone) {
        require(model.wood() == wood && model.stone() == stone, "Unexpected material bill for " + model.id());
        require(model.placements().size() == wood + stone, "An uncompensated or duplicated charge exists");
        Map<Position, Material> blocks = new HashMap<>();
        for (var step : model.placements()) {
            require(step.x() >= 0 && step.x() < Blueprint.WIDTH && step.z() >= 0 && step.z() < Blueprint.WIDTH
                && step.y() >= 0 && step.y() < model.height(), "A placement lies outside its declared footprint");
            require(blocks.putIfAbsent(new Position(step.x(), step.y(), step.z()), step.material()) == null,
                "A position is charged more than once");
        }
        return blocks;
    }

    private static void require(boolean condition, String failure) {
        if (!condition) {
            throw new AssertionError(failure);
        }
    }

    private record Position(int x, int y, int z) {}
}
