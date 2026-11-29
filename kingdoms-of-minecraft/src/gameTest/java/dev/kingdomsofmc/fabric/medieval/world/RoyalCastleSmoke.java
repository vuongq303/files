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
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;

public final class RoyalCastleSmoke {
    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 120)
    public void royalRoomsStairsAndTreasure(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        BlockPos center = test.absolutePos(new BlockPos(27, 10, 55));
        var scale = KingdomOptions.Scale.SMALL;
        var layout = new CityLayout(center, scale.defaults().width(), scale, true);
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
        data.putIntArray("Grades", new int[9]);
        var piece = new MedievalCityPiece(StructurePieceSerializationContext.fromLevel(level), data);
        var column = piece.new Columns(level, List.of());
        var palette = MedievalCityPiece.Palette.forProvince("desert");
        for (int x = -24; x <= 24; x++) {
            for (int z = -52; z <= 6; z++) {
                column.x = center.getX() + x;
                column.z = center.getZ() + z;
                RoyalCastle.place(column, layout, palette, 8);
            }
        }

        test.assertTrue(level.getBlockState(center.offset(18, 7, -31)).is(Blocks.SANDSTONE)
                        || level.getBlockState(center.offset(18, 7, -31)).is(Blocks.CUT_SANDSTONE),
                "The selected biome changes the actual royal exterior materials");
        assertWalkable(test, center.offset(0, 0, -10));
        assertWalkable(test, layout.throne());
        var posts = RoyalCastle.royalPosts(layout);
        test.assertTrue(new HashSet<>(posts).size() == 12, "The palace has twelve distinct royal posts");
        for (var post : posts) assertWalkable(test, post);
        test.assertTrue(level.getBlockState(center.offset(-8, 17, -44)).is(Blocks.BED.orange()),
                "The residence contains actual two-part beds");
        test.assertTrue(level.getBlockState(center.offset(0, 25, -33)).is(Blocks.CARTOGRAPHY_TABLE),
                "The military room is furnished");
        assertWalkable(test, center.offset(0, 17, -8));
        test.assertTrue(level.getBlockState(center.offset(22, 32, -12)).is(Blocks.LADDER),
                "The tower stairwell remains open through the deck");
        test.assertTrue(level.getBlockState(center.offset(22, 33, -12)).is(Blocks.LADDER),
                "The ladder reaches the walkable deck");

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
        column.x = chestPosition.getX();
        column.z = chestPosition.getZ();
        RoyalCastle.place(column, layout, palette, 8);
        test.assertTrue(level.getBlockEntity(chestPosition) == chest && chest.getLootTable() == null,
                "Reprocessing the column preserves an already opened chest");
        test.assertTrue(level.getBlockState(center.offset(6, -2, -42)).is(Blocks.LANTERN),
                "The vault has permanent lighting");

        assertStairPath(test, center.offset(15, -8, -37), center.offset(15, 0, -28));
        assertStairPath(test, center.offset(12, 0, -27), center.offset(12, 9, -37));
        assertStairPath(test, center.offset(15, 9, -37), center.offset(15, 17, -28));
        assertStairPath(test, center.offset(12, 17, -27), center.offset(12, 25, -36));
        test.succeed();
    }

    private static void assertWalkable(GameTestHelper test, BlockPos feet) {
        var level = test.getLevel();
        test.assertTrue(level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)
                        && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                        && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty(),
                "A royal destination has solid ground and two clear blocks at " + feet);
    }

    private static void assertStairPath(GameTestHelper test, BlockPos from, BlockPos to) {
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
