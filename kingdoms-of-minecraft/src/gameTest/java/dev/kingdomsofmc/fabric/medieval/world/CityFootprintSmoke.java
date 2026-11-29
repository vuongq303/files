package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;

import java.util.HashSet;
import java.util.Set;

public final class CityFootprintSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void nativeSectionsCoverEveryCityChunkExactlyOnce(GameTestHelper helper) {
        long seed = 617303L;
        var options = KingdomOptions.current();
        var placement = MedievalCityPlacement.INSTANCE;
        for (int width : new int[] {192, 256, 384, 512, 640}) {
            var grid = MedievalCityPlacement.grid(options.citySpacingChunks(), width);
            ChunkPos center = grid.getPotentialStructureChunk(seed, -191, 253);
            int diameter = width / 16;
            int minX = center.x() - diameter / 2;
            int minZ = center.z() - diameter / 2;
            var covered = new HashSet<Long>();
            int sections = 0;
            for (int x = minX; x < minX + diameter; x++) {
                for (int z = minZ; z < minZ + diameter; z++) {
                    var section = placement.section(seed, x, z, options, width);
                    if (section == null) continue;
                    sections++;
                    helper.assertTrue(section.city().equals(center), "The section is located from the canonical city anchor");
                    for (int tileX = section.x(); tileX < section.x() + section.width(); tileX++) {
                        for (int tileZ = section.z(); tileZ < section.z() + section.depth(); tileZ++) {
                            helper.assertTrue(Math.abs(tileX - x) <= 8 && Math.abs(tileZ - z) <= 8,
                                    "Every section fits the native structure reference radius");
                            helper.assertTrue(tileX >= minX && tileX < minX + diameter
                                            && tileZ >= minZ && tileZ < minZ + diameter,
                                    "A tile leaves no world-generation footprint outside its city");
                            helper.assertTrue(covered.add(ChunkPos.pack(tileX, tileZ)), "Section generation never overlaps");
                        }
                    }
                }
            }
            helper.assertTrue(covered.size() == diameter * diameter, "All chunks inside the city are covered");
            helper.assertTrue(sections <= 25, "The number of native starts is bounded at every supported width");
            int regionX = Math.floorDiv(center.x(), grid.spacing());
            int regionZ = Math.floorDiv(center.z(), grid.spacing());
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    ChunkPos nearby = grid.getPotentialStructureChunk(seed, (regionX + dx) * grid.spacing(),
                            (regionZ + dz) * grid.spacing());
                    helper.assertTrue(Math.abs(nearby.x() - center.x()) >= diameter + 3
                                    || Math.abs(nearby.z() - center.z()) >= diameter + 3,
                            "Neighboring cities leave a two-chunk gap beyond the gate approach");
                }
            }
        }
        helper.assertTrue(MedievalCityPlacement.grid(KingdomOptions.DEFAULT_CITY_SPACING, 256).spacing() == 28,
                "The default supports a denser candidate grid for full-size sites that pass terrain checks");
        helper.assertTrue(MedievalCityPlacement.grid(50, 256).spacing() == 50,
                "A custom candidate spacing changes the grid");
        var fallback = new KingdomOptions(false, true, true, true, true, true, true, true, true,
                KingdomOptions.Scale.MEDIUM, 30, 18, 3);
        var vanilla = new RandomSpreadStructurePlacement(34, 8, RandomSpreadType.LINEAR, 10387312);
        for (int x : new int[]{-67, 0, 512}) {
            var former = MedievalCityPlacement.activeGrid(fallback);
            helper.assertTrue(former.getPotentialStructureChunk(seed, x, -251)
                            .equals(vanilla.getPotentialStructureChunk(seed, x, -251)),
                    "Disabling the city override retains the exact Vanilla seed placement");
        }
        helper.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void districtsAndGatePostsSpreadAcrossTheNewFootprints(GameTestHelper helper) {
        BlockPos center = new BlockPos(-448, 67, 544);
        for (var scale : KingdomOptions.Scale.values()) {
            var profile = scale.defaults();
            var city = new CityLayout(center, profile.width(), scale);
            helper.assertTrue(city.maxX() - city.minX() + 1 == profile.width(), "City has exact configured width");
            helper.assertTrue(city.gates().size() == (scale == KingdomOptions.Scale.SMALL ? 2 : 4), "Gates differ by scale");
            helper.assertTrue(CityLayout.readSiteTag(city.siteTag()).equals(center), "Marker coordinates survive negative X");
            for (var gate : city.gates()) {
                BlockPos outside = gate.outsideWall(center.getY()).relative(gate.outward());
                BlockPos post = gate.post(center.getY());
                helper.assertTrue(!city.contains(outside.getX(), outside.getZ(), 0) && city.contains(post.getX(), post.getZ(), 0),
                        "Gate separates a real outside position from a defensive post inside the city");
            }
            Set<CityLayout.District> districtTypes = new HashSet<>();
            city.plots().forEach(plot -> districtTypes.add(plot.district()));
            helper.assertTrue(districtTypes.size() == CityLayout.District.values().length, "Each scale has all district types");
            helper.assertTrue(city.entrances(CityLayout.District.RESIDENTIAL).stream()
                    .anyMatch(post -> Math.abs(post.getX() - center.getX()) > profile.width() / 4),
                    "Housing is distributed beyond the old compact core");
        }
        helper.succeed();
    }
}
