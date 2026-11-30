package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class CityHousesSmoke {
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";

    @GameTest(structure = ARENA, maxTicks = 150)
    public void terraceHasGlazedBaysSteppedRoofAndCoveredVeranda(GameTestHelper test) {
        var house = build(test, 0);
        var level = test.getLevel();
        var origin = house.origin();
        var porchLantern = level.getBlockState(origin.offset(1, 4, 8));
        test.assertTrue(level.getBlockState(origin.offset(-5, 9, 6)).is(Blocks.GLASS_PANE)
                        && level.getBlockState(origin.offset(4, 8, 6)).is(Blocks.GLASS_PANE)
                        && level.getBlockState(origin.offset(8, 12, 7)).is(Blocks.ACACIA_PLANKS)
                        && level.getBlockState(origin.offset(2, 16, 0)).is(Blocks.POLISHED_BLACKSTONE_SLAB)
                        && level.getBlockState(origin.offset(5, 2, 8)).is(Blocks.AZALEA_LEAVES)
                        && porchLantern.is(Blocks.LANTERN) && porchLantern.getValue(LanternBlock.HANGING),
                "The terrace has two glazed bays, an acacia-banded stepped roof, and a planted lantern-lit porch");
        verifyHouse(test, house);
    }

    @GameTest(structure = ARENA, maxTicks = 150)
    public void chaletHasSteepTimberGableAndPlantedGallery(GameTestHelper test) {
        var house = build(test, 1);
        var level = test.getLevel();
        var origin = house.origin();
        test.assertTrue(level.getBlockState(origin.offset(0, 20, 0)).is(Blocks.SPRUCE_LOG)
                        && level.getBlockState(origin.offset(3, 17, 0)).is(Blocks.JUNGLE_STAIRS)
                        && level.getBlockState(origin.offset(4, 18, 4)).is(Blocks.OAK_LEAVES)
                        && level.getBlockState(origin.offset(0, 7, 8)).is(Blocks.SPRUCE_FENCE)
                        && level.getBlockState(origin.offset(8, 3, -5)).is(Blocks.STRIPPED_SPRUCE_LOG),
                "The timber chalet has a pitched, planted roof, railed front gallery and sheltered side annex");
        verifyHouse(test, house);
    }

    @GameTest(structure = ARENA, maxTicks = 150)
    public void copperHouseHasPatinatedGablesAndSmokingChimney(GameTestHelper test) {
        var house = build(test, 2);
        var level = test.getLevel();
        var origin = house.origin();
        var roof = level.getBlockState(origin.offset(0, 15, -4));
        var copper = Blocks.CUT_COPPER_STAIRS.waxed();
        test.assertTrue((roof.is(copper.weathered()) || roof.is(copper.oxidized()))
                        && level.getBlockState(origin.offset(-5, 17, 8)).is(Blocks.DARK_OAK_LOG)
                        && level.getBlockState(origin.offset(4, 24, -3)).is(Blocks.CAMPFIRE)
                        && level.getBlockState(origin.offset(1, 8, 6)).is(Blocks.DARK_OAK_LOG)
                        && level.getBlockState(origin.offset(7, 3, 2)).is(Blocks.LANTERN),
                "The third design has real patinated tiles, a projecting timber gable, a chimney and a lit side porch");
        verifyHouse(test, house);
    }

    private record HouseFixture(BlockPos origin, MedievalCityPiece.Columns columns, MedievalCityPiece.Palette palette,
                                int variant) {
        void paint(int x, int z) {
            columns.x = origin.getX() + x;
            columns.z = origin.getZ() + z;
            CityHouses.place(columns, palette, origin.getY(), x, z, variant);
        }
    }

    private static HouseFixture build(GameTestHelper test, int variant) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(27, 15, 27));
        var layout = new CityLayout(origin, KingdomOptions.COMPACT_CITY_WIDTH, KingdomOptions.Scale.SMALL, true);
        var section = new CompoundTag();
        var box = new BoundingBox(origin.getX(), level.getMinY(), origin.getZ(),
                origin.getX() + 15, level.getMaxY() - 1, origin.getZ() + 15);
        section.store("BB", BoundingBox.CODEC, box);
        section.putInt("O", -1);
        section.putString("Scale", KingdomOptions.Scale.SMALL.name());
        section.putInt("LayoutVersion", 2);
        section.putInt("Width", layout.width());
        section.putInt("X", origin.getX());
        section.putInt("Y", origin.getY());
        section.putInt("Z", origin.getZ());
        section.putIntArray("Grades", new int[4]);
        var context = StructurePieceSerializationContext.fromLevel(level);
        var piece = new MedievalCityPiece(context, section);
        var house = new HouseFixture(origin, piece.new Columns(level, List.of()),
                MedievalCityPiece.Palette.forProvince("plains"), variant);
        for (int x = -8; x <= 8; x++) {
            for (int z = -9; z <= 8; z++) house.paint(x, z);
        }
        return house;
    }

    private static void verifyHouse(GameTestHelper test, HouseFixture house) {
        var level = test.getLevel();
        var origin = house.origin();
        test.assertTrue(level.getBlockState(origin.offset(-5, 2, -5)).is(Blocks.BOOKSHELF)
                        && level.getBlockState(origin.offset(-1, 1, -5)).is(Blocks.CRAFTING_TABLE)
                        && level.getBlockState(origin.offset(1, 1, -5)).is(Blocks.FURNACE)
                        && level.getBlockState(origin.offset(1, 1, -1)).getBlock() instanceof StairBlock
                        && level.getBlockState(origin.offset(0, 4, 0)).is(Blocks.LANTERN),
                "The ground-floor living area contains books, workstations, seating and a hanging chandelier");
        for (int y : new int[]{1, 7}) {
            var lower = level.getBlockState(origin.offset(0, y, 6));
            var upper = level.getBlockState(origin.offset(0, y + 1, 6));
            test.assertTrue(lower.getBlock() instanceof DoorBlock && lower.is(upper.getBlock())
                            && lower.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                            && upper.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER
                            && lower.getValue(DoorBlock.FACING) == Direction.SOUTH,
                    "The porch and balcony have complete outward-facing doors");
        }
        verifyBeds(test, origin);
        for (int z = -3; z <= 2; z++) {
            for (int x = 3; x <= 4; x++) {
                assertStair(test, origin.offset(x, 4 + z, z), Direction.SOUTH);
            }
        }
        for (int z = -2; z <= 4; z++) {
            for (int x = -4; x <= -3; x++) {
                assertStair(test, origin.offset(x, -2 - z, z), Direction.NORTH);
            }
        }
        var hall = origin.offset(0, 1, -3);
        var landing = origin.offset(3, 7, 3);
        var cellar = origin.offset(-3, -6, 5);
        assertPath(test, hall, landing);
        assertPath(test, landing, hall);
        assertPath(test, hall, cellar);
        assertPath(test, cellar, hall);
        assertPath(test, cellar, origin.offset(1, -6, -4));
        verifyLoot(test, house);
        test.succeedWhen(() -> verifyLighting(test, origin));
    }

    private static void verifyBeds(GameTestHelper test, BlockPos origin) {
        var level = test.getLevel();
        int beds = 0;
        for (int y : new int[]{1, 7}) {
            for (int x = -5; x <= 5; x++) {
                for (int z = -5; z <= 5; z++) {
                    var position = origin.offset(x, y, z);
                    var state = level.getBlockState(position);
                    if (!(state.getBlock() instanceof BedBlock) || state.getValue(BedBlock.PART) != BedPart.HEAD) continue;
                    var foot = level.getBlockState(position.relative(state.getValue(BedBlock.FACING).getOpposite()));
                    test.assertTrue(foot.is(state.getBlock()) && foot.getValue(BedBlock.PART) == BedPart.FOOT,
                            "Every bed head has a matching foot");
                    beds++;
                }
            }
        }
        test.assertValueEqual(beds, 14, "Furnished house has fourteen complete beds");
    }

    private static void assertStair(GameTestHelper test, BlockPos position, Direction uphill) {
        var level = test.getLevel();
        var state = level.getBlockState(position);
        test.assertTrue(state.getBlock() instanceof StairBlock && state.getValue(StairBlock.FACING) == uphill,
                "House has a correctly oriented step at " + position);
        test.assertTrue(level.getBlockState(position.above()).isAir() && level.getBlockState(position.above(2)).isAir(),
                "The step has full walking headroom at " + position);
    }

    private static void assertPath(GameTestHelper test, BlockPos from, BlockPos target) {
        var villager = EntityTypes.VILLAGER.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (villager == null) throw test.assertionException("Could not create a pathfinding villager");
        try {
            villager.snapTo(Vec3.atBottomCenterOf(from));
            villager.setOnGround(true);
            var route = villager.getNavigation().createPath(target, 0);
            test.assertTrue(route != null && route.canReach(), "A native villager path connects " + from + " to " + target
                    + ". Closest point was " + (route == null ? "none" : route.getEndNode().asBlockPos()));
        } finally {
            villager.discard();
        }
    }

    private static void verifyLoot(GameTestHelper test, HouseFixture house) {
        var level = test.getLevel();
        var provisions = house.origin().offset(1, -6, -5);
        var heirlooms = house.origin().offset(4, -6, -5);
        var hallChest = house.origin().offset(-5, 1, -3);
        assertLoot(test, hallChest, "city_home");
        var supplies = assertLoot(test, provisions, "city_cellar_supplies");
        var chest = assertLoot(test, heirlooms, "city_cellar_heirloom");
        test.assertTrue(supplies.getLootTableSeed() != chest.getLootTableSeed(),
                "The separate cellar chests have independent world-position seeds");
        chest.unpackLootTable(null);
        chest.clearContent();
        house.paint(4, -5);
        test.assertTrue(level.getBlockEntity(heirlooms) == chest && chest.getLootTable() == null && chest.isEmpty(),
                "Placing the house column again leaves the existing emptied cellar chest intact");
    }

    private static RandomizableContainer assertLoot(GameTestHelper test, BlockPos position, String name) {
        if (!(test.getLevel().getBlockEntity(position) instanceof RandomizableContainer chest)) {
            throw test.assertionException("Missing house chest at " + position);
        }
        test.assertTrue(chest.getLootTable() != null
                        && chest.getLootTable().identifier().toString().equals("kingdomsofmc:chests/" + name),
                "House chest receives " + name);
        return chest;
    }

    private static void verifyLighting(GameTestHelper test, BlockPos origin) {
        var level = test.getLevel();
        for (int y = -6; y <= 10; y++) {
            for (int x = -5; x <= 5; x++) {
                for (int z = -5; z <= 5; z++) {
                    var feet = origin.offset(x, y, z);
                    var support = feet.below();
                    if (!level.getBlockState(feet).isAir() || !level.getBlockState(feet.above()).isAir()
                            || !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) continue;
                    test.assertTrue(level.getBrightness(LightLayer.BLOCK, feet) > 0,
                            "An enclosed floor that can fit a monster has block light at " + feet);
                }
            }
        }
    }
}
