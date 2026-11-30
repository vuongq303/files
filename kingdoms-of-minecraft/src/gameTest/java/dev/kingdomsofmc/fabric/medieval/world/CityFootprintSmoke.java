package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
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
        for (int width : new int[] {128, 192, 256, 384, 512, 640}) {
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
        var oldDefault = MedievalCityPlacement.grid(KingdomOptions.DEFAULT_CITY_SPACING, 256);
        var compactDefault = MedievalCityPlacement.grid(KingdomOptions.DEFAULT_CITY_SPACING, 128);
        helper.assertTrue(compactDefault.spacing() == oldDefault.spacing() && compactDefault.separation() == oldDefault.separation()
                        && MedievalCityPlacement.placementEnvelope(128) == 256,
                "Compact cities use the former default's candidate grid and terrain envelope");
        for (int x : new int[]{-512, -33, 0, 271}) {
            for (int z : new int[]{-520, -1, 17, 204}) {
                helper.assertValueEqual(compactDefault.getPotentialStructureChunk(seed, x, z),
                        oldDefault.getPotentialStructureChunk(seed, x, z), "City starts remain stable at signed seed coordinates");
            }
        }
        helper.assertTrue(MedievalCityPlacement.grid(50, 256).spacing() == 50,
                "A custom candidate spacing changes the grid");
        helper.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void kingdomStartsKeepTheirGridAndAvoidNativeVillages(GameTestHelper helper) {
        var registry = helper.getLevel().registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        var villages = registry.getValueOrThrow(BuiltinStructureSets.VILLAGES);
        if (!(villages.placement() instanceof RandomSpreadStructurePlacement villageGrid)) {
            throw helper.assertionException("Native village placement is not RandomSpread");
        }
        var historical = new RandomSpreadStructurePlacement(28, 18, RandomSpreadType.LINEAR, 10387312);
        var kingdomGrid = MedievalCityPlacement.activeGrid(KingdomOptions.defaults());
        helper.assertTrue(kingdomGrid.spacing() == historical.spacing() && kingdomGrid.separation() == historical.separation(),
                "The default historical kingdom lattice parameters are unchanged");
        int clear = 0;
        int excluded = 0;
        for (long seed : new long[] {42L, -17_731L}) {
            for (int x = -6; x <= 6; x++) {
                for (int z = -6; z <= 6; z++) {
                    int atX = x * historical.spacing();
                    int atZ = z * historical.spacing();
                    var city = historical.getPotentialStructureChunk(seed, atX, atZ);
                    helper.assertValueEqual(kingdomGrid.getPotentialStructureChunk(seed, atX, atZ), city,
                            "The migrated kingdom set does not reroll old anchors");
                    if (MedievalCityPlacement.clearsVillageCandidates(seed, city, 128, villageGrid)) clear++;
                    else excluded++;
                }
            }
            var village = villageGrid.getPotentialStructureChunk(seed, -34, 34);
            helper.assertFalse(MedievalCityPlacement.clearsVillageCandidates(seed, village, 128, villageGrid),
                    "A kingdom cannot use a native village's exact center");
            helper.assertFalse(MedievalCityPlacement.clearsVillageCandidates(seed,
                    new ChunkPos(village.x(), village.z() - 12), 128, villageGrid),
                    "The south gate approach is included in the village exclusion envelope");
        }
        helper.assertTrue(clear > 0 && excluded > 0, "Some historical candidates remain available and village-adjacent ones are excluded");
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

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void fivePatrolSquadsCoverTheRoadNetwork(GameTestHelper helper) {
        var center = new BlockPos(-448, 67, 544);
        for (int width : new int[]{128, 192, 224, 256, 288, 384, 512, 640}) {
            var layout = new CityLayout(center, width, KingdomOptions.Scale.MEDIUM, true);
            var coverage = new HashSet<BlockPos>();
            var squadRoutes = new HashSet<Set<BlockPos>>();
            var firstPosts = new HashSet<BlockPos>();
            for (int index = 0; index < 20; index++) {
                var route = layout.innerPatrol(index);
                helper.assertTrue(route.size() > 12, "Each street patrol covers several city blocks");
                helper.assertTrue(firstPosts.add(route.getFirst()), "Each patrol member starts at its own post");
                if (index % 4 == 0) squadRoutes.add(Set.copyOf(route));
                for (int point = 0; point < route.size(); point++) {
                    var from = route.get(point);
                    var to = route.get((point + 1) % route.size());
                    helper.assertTrue(layout.contains(from.getX(), from.getZ(), 0) && from.getY() == center.getY(),
                            "Patrol addresses stay on the city's street plane");
                    int dx = Math.abs(from.getX() - to.getX());
                    int dz = Math.abs(from.getZ() - to.getZ());
                    helper.assertTrue((dx == 0) != (dz == 0) && dx + dz <= 8,
                            "The street walk remains connected, including the last leg back to its start");
                    if (layout.compact()) {
                        for (int step = 0; step <= dx + dz; step++) {
                            var cell = from.offset(Integer.signum(to.getX() - from.getX()) * step, 0,
                                    Integer.signum(to.getZ() - from.getZ()) * step);
                            helper.assertTrue(layout.compactRoad(cell.getX(), cell.getZ()), "Compact patrols stay on authored road cells");
                        }
                    }
                }
                coverage.addAll(route);
            }
            helper.assertValueEqual(squadRoutes.size(), 5, "The five patrol squads have distinct circuits");
            helper.assertTrue(coverage.contains(center.south(5))
                            && coverage.contains(new BlockPos(center.getX(), center.getY(), layout.maxZ() - 20)),
                    "The patrol network reaches the royal forecourt and main gate avenue");
            int outer = layout.compact() ? 27 : 31;
            for (int x : new int[]{layout.minX() + outer, layout.maxX() - outer - 1}) {
                for (int z : new int[]{layout.minZ() + outer, layout.maxZ() - outer - 1}) {
                    helper.assertTrue(coverage.contains(new BlockPos(x, center.getY(), z)),
                            "Patrols reach the outer street junctions in every quarter");
                }
            }
            for (var plot : layout.professionSites()) {
                BlockPos entrance = plot.entrance(center.getY());
                helper.assertTrue(coverage.stream().anyMatch(point -> Math.abs(point.getX() - entrance.getX()) <= CityLayout.PLOT_SIZE
                                && Math.abs(point.getZ() - entrance.getZ()) <= CityLayout.PLOT_SIZE),
                        "Every profession district has a patrol street within one block of buildings");
            }
        }
        helper.succeed();
    }
}
