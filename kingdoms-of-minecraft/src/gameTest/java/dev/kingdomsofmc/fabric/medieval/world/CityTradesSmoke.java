package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.District;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.Job;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.Plot;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public final class CityTradesSmoke {
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";

    @GameTest(structure = ARENA, maxTicks = 150)
    public void allTradesHaveDistinctSilhouettesStockAndWorkstations(GameTestHelper test) {
        var silhouettes = new HashSet<List<Integer>>();
        int index = 0;
        for (Job job : Job.values()) {
            if (job == Job.NONE) continue;
            var origin = test.absolutePos(new BlockPos(6 + index % 5 * 10, 12, 6 + index / 5 * 10));
            var shop = build(test, origin, job, true, CityLayout.HOUSE_VERSION);
            verifyStockAndAccess(test, shop);
            expect(test, origin.offset(-4, 1, 3), Blocks.LANTERN);
            var shape = new ArrayList<Integer>(81);
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 4; z++) {
                    int top = 12;
                    while (top > 0 && test.getLevel().getBlockState(origin.offset(x, top, z)).isAir()) top--;
                    shape.add(top);
                }
            }
            test.assertTrue(silhouettes.add(shape), job + " has a distinct height profile with independent architecture");
            assertRoleCue(test, shop);
            index++;
        }
        test.succeed();
    }

    @GameTest(structure = ARENA, maxTicks = 150)
    public void reformattedTradesPreserveExistingStockAndOldPlotGeometry(GameTestHelper test) {
        var origin = test.absolutePos(new BlockPos(14, 12, 14));
        var armory = build(test, origin, Job.ARMORER, false, CityLayout.HOUSE_VERSION);
        verifyStockAndAccess(test, armory);
        expect(test, origin.offset(2, 1, 8), Blocks.ANVIL);
        var shelfPos = origin.offset(2, 2, 6);
        var level = test.getLevel();
        if (!(level.getBlockEntity(shelfPos) instanceof ShelfBlockEntity shelf)) {
            throw test.assertionException("The wide armory lacks its equipment shelf");
        }
        test.assertTrue(shelf.getItem(0).is(Items.IRON_CHESTPLATE), "The armorer displays finished armor");
        shelf.swapItemNoUpdate(0, ItemStack.EMPTY);
        armory.paint(2, 6);
        test.assertTrue(level.getBlockEntity(shelfPos) == shelf && shelf.getItem(0).isEmpty(),
                "Painting the armory column again keeps the emptied display slot");

        var library = build(test, origin.offset(12, 0, 0), Job.LIBRARIAN, true, CityLayout.HOUSE_VERSION);
        var chest = verifyStockAndAccess(test, library);
        chest.unpackLootTable(null);
        chest.clearContent();
        library.paint(-3, 1);
        test.assertTrue(level.getBlockEntity(library.origin().offset(-3, 1, 1)) == chest
                        && chest.getLootTable() == null && chest.isEmpty(),
                "Painting the library column again keeps its emptied supplies chest");

        var legacy = build(test, origin.offset(27, 0, 0), Job.LIBRARIAN, true, 1);
        expect(test, legacy.origin().offset(-2, 1, -3), Blocks.CHEST);
        expect(test, legacy.origin().offset(0, 1, 3), Blocks.LECTERN);
        test.assertTrue(!(level.getBlockEntity(legacy.origin().offset(-3, 1, 1)) instanceof RandomizableContainer),
                "Saved layout-1 plots retain their previous house geometry");
        test.succeed();
    }

    private record Shop(BlockPos origin, CityLayout layout, Plot plot, MedievalCityPiece.Columns columns) {
        void paint(int x, int z) {
            columns.x = origin.getX() + x;
            columns.z = origin.getZ() + z;
            CityBuildings.place(columns, layout, plot, MedievalCityPiece.Palette.forProvince("plains"), origin.getY());
        }
    }

    private static Shop build(GameTestHelper test, BlockPos origin, Job job, boolean compact, int version) {
        var level = test.getLevel();
        int width = compact ? KingdomOptions.COMPACT_CITY_WIDTH : 192;
        var layout = CityLayout.generated(origin, width, KingdomOptions.Scale.SMALL, true, version);
        var section = new CompoundTag();
        section.store("BB", BoundingBox.CODEC, new BoundingBox(origin.getX() - 4, level.getMinY(), origin.getZ() - 4,
                origin.getX() + 4, level.getMaxY() - 1, origin.getZ() + 12));
        section.putInt("O", -1);
        section.putString("Scale", KingdomOptions.Scale.SMALL.name());
        section.putInt("LayoutVersion", 2);
        section.putInt("HouseVersion", version);
        section.putInt("Width", width);
        section.putInt("X", origin.getX());
        section.putInt("Y", origin.getY());
        section.putInt("Z", origin.getZ());
        section.putIntArray("Grades", new int[4]);
        var piece = new MedievalCityPiece(StructurePieceSerializationContext.fromLevel(level), section);
        var plot = new Plot(District.CRAFT, origin.getX(), origin.getZ(), job, compact);
        var shop = new Shop(origin, layout, plot, piece.new Columns(level, List.of()));
        for (int x = -4; x <= 4; x++) {
            for (int z = compact ? -4 : 2; z <= (compact ? 4 : 12); z++) {
                level.setBlock(origin.offset(x, -1, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                shop.paint(x, z);
            }
        }
        return shop;
    }

    private static RandomizableContainer verifyStockAndAccess(GameTestHelper test, Shop shop) {
        var level = test.getLevel();
        var plot = shop.plot();
        var origin = shop.origin();
        int y = origin.getY() + 1;
        var station = plot.workstation(y);
        var entrance = plot.entrance(y);
        expect(test, station, CityBuildings.workplace(plot.job()).getBlock());
        test.assertTrue(level.getBlockState(station.above()).isAir()
                        && level.getBlockState(entrance).isAir() && level.getBlockState(entrance.above()).isAir(),
                plot.job() + " has an accessible workstation and entrance at the original plot offsets");
        var chestPos = origin.offset(-3, 1, plot.compact() ? 1 : 7);
        if (!(level.getBlockEntity(chestPos) instanceof RandomizableContainer chest)) {
            throw test.assertionException("Missing the supplies chest for " + plot.job());
        }
        String table = "kingdomsofmc:chests/city_" + plot.job().name().toLowerCase(Locale.ROOT);
        test.assertTrue(chest.getLootTable() != null && chest.getLootTable().identifier().toString().equals(table)
                        && level.getBlockState(chestPos.above()).isAir(),
                plot.job() + " has its own openable chest and profession loot table");
        return chest;
    }

    private static void assertRoleCue(GameTestHelper test, Shop shop) {
        var origin = shop.origin();
        switch (shop.plot().job()) {
            case FARMER -> expect(test, origin.offset(-2, 1, 2), Blocks.WHEAT);
            case FISHERMAN -> expect(test, origin.offset(-2, 0, -2), Blocks.WATER);
            case SHEPHERD -> expect(test, origin.offset(1, 5, 1), Blocks.WOOL.yellow());
            case BUTCHER -> expect(test, origin.offset(0, 4, 1), Blocks.WOOL.red());
            case LEATHERWORKER -> expect(test, origin.offset(2, 1, -1), Blocks.WATER_CAULDRON);
            case ARMORER -> expect(test, origin.offset(2, 10, -3), Blocks.CAMPFIRE);
            case TOOLSMITH -> expect(test, origin.offset(-2, 1, 0), Blocks.ANVIL);
            case WEAPONSMITH -> expect(test, origin.offset(3, 2, 3), Blocks.TARGET);
            case MASON -> expect(test, origin.offset(3, 2, 3), Blocks.CHISELED_TUFF_BRICKS);
            case CARTOGRAPHER -> expect(test, origin.offset(2, 12, -2), Blocks.LANTERN);
            case CLERIC -> expect(test, origin.offset(0, 10, -3), Blocks.BELL);
            case LIBRARIAN -> expect(test, origin.offset(-2, 3, -3), Blocks.BOOKSHELF);
            case FLETCHER -> expect(test, origin.offset(3, 2, -3), Blocks.TARGET);
            case CARPENTER -> expect(test, origin.offset(-3, 1, 4), Blocks.OAK_LOG);
            case MINER -> expect(test, origin.offset(3, 1, 4), Blocks.IRON_ORE);
            case BUILDER -> expect(test, origin.offset(3, 3, 2), Blocks.SCAFFOLDING);
            case PORTER -> expect(test, origin.offset(-3, 2, -2), Blocks.BARREL);
            case MERCHANT -> expect(test, origin.offset(1, 4, 2), Blocks.WOOL.white());
            case HUNTER -> expect(test, origin.offset(4, 2, -2), Blocks.TARGET);
            case RANCHER -> expect(test, origin.offset(4, 0, 2), Blocks.WATER);
            case COOK -> expect(test, origin.offset(2, 9, -3), Blocks.CAMPFIRE);
            case STOREKEEPER -> expect(test, origin.offset(3, 3, -2), Blocks.BARREL);
            case HEALER -> expect(test, origin.offset(3, 1, 2), Blocks.POTTED_OXEYE_DAISY);
            case SMITH -> expect(test, origin.offset(2, 11, -3), Blocks.CAMPFIRE);
            case NONE -> throw new IllegalArgumentException("No profession on the test plot");
        }
    }

    private static void expect(GameTestHelper test, BlockPos pos, Block block) {
        test.assertTrue(test.getLevel().getBlockState(pos).is(block), "Expected " + block + " at " + pos);
    }
}
