package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;

public final class RoyalCastleSmoke {
    private record CastleFixture(CityLayout layout, MedievalCityPiece.Columns column,
                                 MedievalCityPiece.Palette palette) {}

    private static CastleFixture build(GameTestHelper test, int version) {
        ServerLevel level = test.getLevel();
        BlockPos center = test.absolutePos(new BlockPos(27, 10, 55));
        var scale = KingdomOptions.Scale.SMALL;
        int width = version == RoyalCastle.KEEP_VERSION ? 128 : 256;
        var layout = new CityLayout(center, width, scale, true);
        var data = new CompoundTag();
        data.putIntArray("BB", new int[] {
                center.getX() - 28, level.getMinY(), center.getZ() - 56,
                center.getX() + 35, level.getMaxY(), center.getZ() + 7
        });
        data.putInt("GD", 0);
        data.putInt("O", -1);
        data.putInt("X", center.getX());
        data.putInt("Y", center.getY());
        data.putInt("Z", center.getZ());
        data.putInt("Width", layout.width());
        data.putString("Scale", scale.name());
        data.putInt("LayoutVersion", 2);
        if (version > 1) data.putInt("CastleVersion", version);
        data.putIntArray("Grades", new int[9]);
        var context = StructurePieceSerializationContext.fromLevel(level);
        var piece = new MedievalCityPiece(context, data);
        int savedVersion = piece.createTag(context).getIntOr("CastleVersion", -1);
        test.assertValueEqual(savedVersion, version, "The castle geometry version persists in native structure data");
        var column = piece.new Columns(level, List.of());
        var palette = MedievalCityPiece.Palette.forProvince("desert");
        for (int x = -24; x <= 24; x++) {
            for (int z = -52; z <= 6; z++) {
                column.x = center.getX() + x;
                column.z = center.getZ() + z;
                RoyalCastle.place(column, layout, palette, 8, savedVersion);
            }
        }
        return new CastleFixture(layout, column, palette);
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 120)
    public void compactKeepFitsTheCityAndRetainsRoyalPaths(GameTestHelper test) {
        var fixture = build(test, RoyalCastle.KEEP_VERSION);
        var level = test.getLevel();
        var layout = fixture.layout();
        var center = layout.center();
        var column = fixture.column();
        column.x = center.getX() + RoyalCastle.KEEP_HALF_WIDTH + 1;
        column.z = center.getZ();
        test.assertTrue(!RoyalCastle.place(column, layout, fixture.palette(), 8, RoyalCastle.KEEP_VERSION),
                "The keep does not consume adjacent lots outside the planned 39-column width");
        column.x = center.getX();
        column.z = center.getZ() + RoyalCastle.KEEP_NORTH - 1;
        test.assertTrue(!RoyalCastle.place(column, layout, fixture.palette(), 8, RoyalCastle.KEEP_VERSION),
                "The northern roof leaves room between the keep and the city wall");
        column.z = center.getZ() + RoyalCastle.KEEP_SOUTH + 1;
        test.assertTrue(!RoyalCastle.place(column, layout, fixture.palette(), 8, RoyalCastle.KEEP_VERSION),
                "The southern apron meets the street without overwriting it");

        test.assertTrue(level.getBlockState(center.offset(0, 5, -8)).isAir()
                        && level.getBlockState(center.offset(3, 3, -8)).is(Blocks.DEEPSLATE_BRICKS)
                        && level.getBlockState(center.offset(0, 13, -8)).isAir()
                        && level.getBlockState(center.offset(7, 11, -10)).is(Blocks.IRON_BARS)
                        && level.getBlockState(center.offset(8, 10, -9)).is(Blocks.CUT_SANDSTONE)
                        && level.getBlockState(center.offset(0, 18, -8)).is(Blocks.CUT_SANDSTONE),
                "The projecting gatehouse has stepped arches, slit windows, pilasters and broad crenellations");
        test.assertTrue(level.getBlockState(center.offset(15, 19, -12)).is(Blocks.STRIPPED_BIRCH_LOG)
                        && level.getBlockState(center.offset(19, 21, -12)).is(Blocks.CUT_SANDSTONE)
                        && level.getBlockState(center.offset(18, 25, -12)).is(Blocks.DEEPSLATE_TILE_STAIRS)
                        && level.getBlockState(center.offset(15, 31, -12)).is(Blocks.DEEPSLATE_TILE_SLAB)
                        && level.getBlockState(center.offset(10, 27, -34)).is(Blocks.DEEPSLATE_TILE_SLAB)
                        && level.getBlockState(center.offset(16, 34, -12)).is(Blocks.WOOL.red()),
                "The four towers have biome timber, projecting eaves, two slate roof heights and real pennants");
        test.assertTrue(level.getBlockState(center.offset(-10, 9, -32)).is(Blocks.BED.orange())
                        && level.getBlockState(center.offset(10, 9, -32)).is(Blocks.CARTOGRAPHY_TABLE)
                        && level.getBlockState(center.offset(-7, 0, -19)).is(Blocks.LECTERN),
                "The narrower keep still has a bedroom, council table and reception desk");
        for (int z = 4; z >= -29; z--) assertWalkable(test, center.offset(0, 0, z));
        for (int z = -7; z >= -29; z--) assertWalkable(test, center.offset(0, 9, z));
        for (int z = -12; z >= -32; z--) assertWalkable(test, center.offset(0, -8, z));
        var posts = RoyalCastle.royalPosts(layout);
        test.assertValueEqual(new HashSet<>(posts).size(), 12, "Every royal guard station remains distinct");
        for (var post : posts) assertWalkable(test, post);
        assertRoute(test, center.offset(0, 0, -13), center.offset(-10, 0, -15),
                center.offset(-10, 9, -25), layout.throne());
        assertRoute(test, layout.throne(), center.offset(-10, 9, -25), center.offset(-11, 9, -31));
        assertRoute(test, layout.throne(), center.offset(10, 9, -25), center.offset(11, 9, -31));
        assertRoute(test, center.offset(0, 0, -23), center.offset(10, 0, -23),
                center.offset(10, -8, -32), center.offset(0, -8, -32));
        assertPath(test, center.offset(10, -8, -32), center.offset(10, 0, -23));

        var lootKinds = new HashSet<String>();
        int chests = 0;
        for (int z : new int[]{-33, -30, -27, -24, -21, -18}) {
            for (int x : new int[]{-8, 8}) {
                if (level.getBlockEntity(center.offset(x, -8, z)) instanceof RandomizableContainer chest
                        && chest.getLootTable() != null) {
                    lootKinds.add(chest.getLootTable().identifier().getPath());
                    chests++;
                }
            }
        }
        test.assertTrue(chests == 8 && lootKinds.size() == 3, "The compact vault keeps the same chest count and loot tiers");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 120)
    public void royalRoomsStairsAndTreasure(GameTestHelper test) {
        var fixture = build(test, RoyalCastle.ORNATE_VERSION);
        var level = test.getLevel();
        var layout = fixture.layout();
        var center = layout.center();
        test.assertTrue(level.getBlockState(center.offset(18, 7, -31)).is(Blocks.SANDSTONE)
                        || level.getBlockState(center.offset(18, 7, -31)).is(Blocks.CUT_SANDSTONE),
                "The selected biome changes the actual royal exterior materials");
        for (int z = 6; z >= -43; z--) assertWalkable(test, center.offset(0, 0, z));
        for (int z = -8; z >= -29; z--) assertWalkable(test, center.offset(0, 9, z));
        for (int z = -12; z >= -43; z--) assertWalkable(test, center.offset(0, -8, z));
        assertWalkable(test, layout.throne());
        var posts = RoyalCastle.royalPosts(layout);
        test.assertTrue(new HashSet<>(posts).size() == 12, "The palace has twelve distinct royal posts");
        for (var post : posts) assertWalkable(test, post);
        var head = level.getBlockState(center.offset(-11, 9, -44));
        var foot = level.getBlockState(center.offset(-11, 9, -43));
        test.assertTrue(head.is(Blocks.BED.orange()) && head.getValue(BedBlock.PART) == BedPart.HEAD
                        && foot.is(Blocks.BED.orange()) && foot.getValue(BedBlock.PART) == BedPart.FOOT,
                "An accessible room on the throne floor contains the two-part royal bed");
        test.assertTrue(level.getBlockState(center.offset(-8, 0, -23)).is(Blocks.LECTERN)
                        && level.getBlockState(center.offset(8, 0, -29)).is(Blocks.SMITHING_TABLE)
                        && level.getBlockState(center.offset(8, 9, -23)).is(Blocks.CARTOGRAPHY_TABLE),
                "The reception, guard supply and upper council areas contain their actual furnishings");
        test.assertTrue(level.getBlockState(center.offset(2, -1, -20)).is(Blocks.OCHRE_FROGLIGHT)
                        && level.getBlockState(center.offset(2, 8, -20)).is(Blocks.OCHRE_FROGLIGHT),
                "The main flat paths have inset lighting on both floors");
        test.assertTrue(level.getBlockState(center.offset(15, 11, -35)).isAir()
                        && level.getBlockState(center.offset(0, 16, -28)).is(Blocks.BIRCH_PLANKS)
                        && level.getBlockState(center.offset(0, 26, -30)).isAir(),
                "The new roof caps the two-story palace without adding an accessible floor");
        test.assertTrue(level.getBlockState(center.offset(18, 13, -31)).isAir()
                        && level.getBlockState(center.offset(18, 13, -32)).is(Blocks.CUT_SANDSTONE)
                        && level.getBlockState(center.offset(17, 13, -31)).is(Blocks.STAINED_GLASS.orange()),
                "A recessed window has a narrower arched top and glazing behind the facade");
        test.assertTrue(level.getBlockState(center.offset(-16, 17, -30)).is(Blocks.SMOOTH_SANDSTONE_STAIRS)
                        && level.getBlockState(center.offset(0, 8, -5)).is(Blocks.SMOOTH_SANDSTONE_SLAB)
                        && level.getBlockState(center.offset(22, 26, -12)).is(Blocks.SMOOTH_SANDSTONE_STAIRS)
                        && level.getBlockState(center.offset(19, 28, -12)).is(Blocks.CUT_SANDSTONE)
                        && level.getBlockState(center.offset(20, 33, -12)).is(Blocks.WOOL.orange()),
                "The process builds the sloping roof, balcony lip, tiered tower dome and physical banner");
        test.assertTrue(level.getBlockState(center.offset(-11, 12, -44)).is(Blocks.WOOL.orange())
                        && level.getBlockState(center.offset(11, 9, -44)).is(Blocks.CARTOGRAPHY_TABLE)
                        && level.getBlockState(center.offset(0, -8, -46)).is(Blocks.GILDED_BLACKSTONE),
                "The king's canopy, dedicated map room and gilded vault have actual decorative fixtures");

        var lootKinds = new HashSet<String>();
        int count = 0;
        for (int z : new int[]{-43, -39, -35, -31, -27, -23}) {
            for (int x : new int[]{-10, 10}) {
                var chest = level.getBlockEntity(center.offset(x, -8, z));
                if (!(chest instanceof RandomizableContainer container)) continue;
                if (container.getLootTable() == null) throw test.assertionException("A treasure chest has no loot table");
                lootKinds.add(container.getLootTable().identifier().getPath());
                count++;
            }
        }
        test.assertTrue(count == 8 && lootKinds.size() == 3, "The configured chests use three deferred treasure rarities");
        var chestPosition = center.offset(-10, -8, -43);
        var chest = (RandomizableContainer) level.getBlockEntity(chestPosition);
        if (chest == null) throw test.assertionException("The first heirloom chest is missing");
        chest.unpackLootTable(null);
        test.assertTrue(!chest.isEmpty(), "An heirloom loot table generates items");
        fixture.column().x = chestPosition.getX();
        fixture.column().z = chestPosition.getZ();
        RoyalCastle.place(fixture.column(), layout, fixture.palette(), 8, RoyalCastle.ORNATE_VERSION);
        test.assertTrue(level.getBlockEntity(chestPosition) == chest && chest.getLootTable() == null,
                "Reprocessing the column preserves an already opened chest");
        test.assertTrue(level.getBlockState(center.offset(6, -2, -42)).is(Blocks.LANTERN),
                "The vault has permanent lighting");

        assertRoute(test, center.offset(0, 0, -13), center.offset(-10, 0, -15),
                center.offset(-10, 9, -25), layout.throne());
        assertRoute(test, layout.throne(), center.offset(-10, 9, -25),
                center.offset(-10, 0, -15), center.offset(0, 0, -13));
        assertRoute(test, center.offset(0, 0, -23), center.offset(12, 0, -23),
                center.offset(12, -8, -32), center.offset(0, -8, -32));
        assertPath(test, center.offset(12, -8, -32), center.offset(12, 0, -23));
        assertRoute(test, layout.throne(), center.offset(-9, 9, -35), center.offset(-12, 9, -43));
        assertRoute(test, layout.throne(), center.offset(10, 9, -37), center.offset(9, 9, -42));
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 120)
    public void originalPalaceRemainsAvailableForSavedPieces(GameTestHelper test) {
        var center = build(test, 1).layout().center();
        var level = test.getLevel();
        test.assertTrue(level.getBlockState(center.offset(-8, 17, -44)).is(Blocks.BED.orange())
                        && level.getBlockState(center.offset(0, 25, -33)).is(Blocks.CARTOGRAPHY_TABLE),
                "The original modern palace still places both original upper levels");
        assertWalkable(test, center.offset(0, 17, -8));
        test.assertTrue(level.getBlockState(center.offset(22, 32, -12)).is(Blocks.LADDER)
                        && level.getBlockState(center.offset(22, 33, -12)).is(Blocks.LADDER),
                "The original tower decks keep their ladder access");
        assertPath(test, center.offset(15, 9, -37), center.offset(15, 17, -28));
        assertPath(test, center.offset(12, 17, -27), center.offset(12, 25, -36));
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 120)
    public void firstTwoStoryPalaceKeepsItsOriginalSilhouette(GameTestHelper test) {
        var center = build(test, 2).layout().center();
        var level = test.getLevel();
        test.assertTrue(level.getBlockState(center.offset(22, 18, -12)).is(Blocks.CUT_SANDSTONE)
                        && level.getBlockState(center.offset(22, 26, -12)).isAir()
                        && level.getBlockState(center.offset(0, 22, -31)).is(Blocks.CUT_SANDSTONE)
                        && level.getBlockState(center.offset(0, 24, -31)).isAir(),
                "The saved version-2 castle retains its original deck and lower roof profile");
        assertWalkable(test, center.offset(0, 9, -8));
        assertPath(test, center.offset(-10, 0, -15), center.offset(-10, 9, -25));
        test.succeed();
    }

    private static void assertWalkable(GameTestHelper test, BlockPos feet) {
        var level = test.getLevel();
        test.assertTrue(level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)
                        && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                        && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty(),
                "A royal destination has solid ground and two clear blocks at " + feet);
    }

    private static void assertRoute(GameTestHelper test, BlockPos... waypoints) {
        // A natural villager plans at most sixteen blocks ahead at a time.
        for (int i = 1; i < waypoints.length; i++) assertPath(test, waypoints[i - 1], waypoints[i]);
    }

    private static void assertPath(GameTestHelper test, BlockPos from, BlockPos to) {
        var level = test.getLevel();
        var villager = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (villager == null) throw test.assertionException("Could not create a pathfinding villager");
        villager.snapTo(Vec3.atBottomCenterOf(from));
        villager.setOnGround(true);
        try {
            var path = villager.getNavigation().createPath(to, 0);
            test.assertTrue(path != null && path.canReach(), "Vanilla pathfinding can traverse " + from + " to " + to);
        } finally {
            villager.discard();
        }
    }
}
