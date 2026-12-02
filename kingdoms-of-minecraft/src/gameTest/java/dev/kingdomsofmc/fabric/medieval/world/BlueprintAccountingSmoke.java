package dev.kingdomsofmc.fabric.medieval.world;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static java.util.Map.entry;

public final class BlueprintAccountingSmoke {
    @GameTest
    public void exactCostsGroupPaidBedDoorAndDisplayItems(GameTestHelper test) {
        var door = Blocks.OAK_DOOR.defaultBlockState();
        var bed = Blocks.BED.white().defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        var floor = Blocks.OAK_PLANKS.defaultBlockState();
        var cells = List.of(
                cell(0, -2, 0, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE)),
                cell(2, 0, 0, floor), cell(3, 0, 0, floor), cell(4, 0, 0, floor),
                cell(2, 1, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)),
                cell(2, 2, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER)),
                cell(3, 1, 0, bed.setValue(BedBlock.PART, BedPart.FOOT)),
                cell(4, 1, 0, bed.setValue(BedBlock.PART, BedPart.HEAD)),
                cell(0, 0, 3, Blocks.FARMLAND.defaultBlockState()),
                cell(0, 1, 3, Blocks.WHEAT.defaultBlockState()),
                cell(1, 0, 3, Blocks.WATER.defaultBlockState()),
                cell(2, 0, 3, Blocks.SPRUCE_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)),
                cell(3, 0, 3, Blocks.WATER_CAULDRON.defaultBlockState()),
                cell(4, 0, 3, Blocks.POTTED_FERN.defaultBlockState()),
                new Blueprint.Block(new BlockPos(5, 1, 3), Blocks.SPRUCE_SHELF.defaultBlockState(),
                        List.of(Items.APPLE, Items.IRON_AXE, Items.APPLE)),
                cell(6, 0, 3, Blocks.CHEST.defaultBlockState()),
                cell(1, 3, 5, Blocks.STONE.defaultBlockState()),
                cell(1, 2, 5, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true)),
                cell(7, 0, 3, Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.CANDLES, 3)
                        .setValue(BlockStateProperties.LIT, true)));
        var blueprint = model(cells);
        var plan = BlueprintPlan.compute(blueprint);
        test.assertValueEqual(plan.required(), Map.ofEntries(
                entry(Items.OAK_SLAB, 2), entry(Items.OAK_PLANKS, 3), entry(Items.OAK_DOOR, 1), entry(Blocks.BED.white().asItem(), 1),
                entry(Items.DIRT, 1), entry(Items.WHEAT_SEEDS, 1), entry(Items.WATER_BUCKET, 3), entry(Items.SPRUCE_SLAB, 1),
                entry(Items.CAULDRON, 1), entry(Items.FLOWER_POT, 1), entry(Items.FERN, 1), entry(Items.SPRUCE_SHELF, 1),
                entry(Items.APPLE, 2), entry(Items.IRON_AXE, 1), entry(Items.CHEST, 1), entry(Items.STONE, 1),
                entry(Items.LANTERN, 1), entry(Items.CANDLE, 3)), "The total matches every survival item placed or consumed");
        test.assertValueEqual(plan.steps().stream().filter(step -> step.cells().size() == 2).count(), 2L,
                "A door and bed are each a single transactional placement");
        for (int i = 1; i < plan.steps().size(); i++) {
            test.assertTrue(plan.steps().get(i - 1).phase().compareTo(plan.steps().get(i).phase()) <= 0,
                    "Completion order never returns to an earlier phase");
        }
        var lantern = plan.steps().stream().filter(step -> step.costs().containsKey(Items.LANTERN)).findFirst().orElseThrow();
        var support = plan.steps().stream().filter(step -> step.costs().containsKey(Items.STONE)).findFirst().orElseThrow();
        test.assertTrue(lantern.phase() == BlueprintPlan.Phase.LIGHTING && plan.steps().indexOf(lantern) > plan.steps().indexOf(support),
                "A lantern waits for its ceiling and the lighting phase");
        var reversed = new ArrayList<>(cells);
        Collections.reverse(reversed);
        test.assertValueEqual(BlueprintPlan.compute(model(reversed)).fingerprint(), plan.fingerprint(),
                "Stable fingerprints do not depend on snapshot traversal order");
        test.assertValueEqual(BlueprintPlan.compute(blueprint.rotated(Rotation.CLOCKWISE_90)).required(), plan.required(),
                "Rotating the same snapshot cannot change its materials");
        test.succeed();
    }

    @GameTest
    public void invalidSnapshotCannotPlaceUnpaidHalvesOrFlowingFluids(GameTestHelper test) {
        rejects(test, cell(0, 1, 0, Blocks.OAK_DOOR.defaultBlockState()), "Incomplete two-block");
        rejects(test, cell(0, 1, 0, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3)), "source block");
        test.succeed();
    }

    @GameTest
    public void catalogFrontageUsesTheAuthoredEntranceRatherThanLegacyPivot(GameTestHelper test) {
        for (String name : List.of("undead_castle", "watchtower", "corner_tower")) {
            var id = Identifier.fromNamespaceAndPath("kingdomsofmc", name);
            var blueprint = BlueprintCatalog.get(id, "plains");
            var frontage = BlueprintCatalog.frontage(blueprint);
            var entrance = frontage.entranceOffset();
            test.assertTrue(frontage.facing() == Direction.NORTH && entrance.getZ() < 0
                            && blueprint.clearance().contains(entrance.above())
                            && blueprint.clearance().contains(entrance.above(2)),
                    "The selected north-facing entrance is an actual ground-level doorway for " + name);
        }
        for (String name : List.of("house_terrace", "fletcher", "castle", "gate", "extraction_mine")) {
            var blueprint = BlueprintCatalog.get(Identifier.fromNamespaceAndPath("kingdomsofmc", name), "plains");
            test.assertValueEqual(BlueprintCatalog.frontage(blueprint),
                    new BlueprintCatalog.Frontage(Direction.SOUTH, BlockPos.ZERO),
                    "The existing pivot already identifies the south-facing approach for " + name);
        }
        test.succeed();
    }

    private static void rejects(GameTestHelper test, Blueprint.Block block, String reason) {
        try {
            BlueprintPlan.compute(model(List.of(block)));
        } catch (IllegalArgumentException invalid) {
            test.assertTrue(invalid.getMessage().contains(reason), "The server rejects invalid geometry before spending");
            return;
        }
        throw test.assertionException("A blueprint was expected to fail with " + reason);
    }

    private static Blueprint model(List<Blueprint.Block> cells) {
        var air = List.of(new BlockPos(-1, -2, -1));
        return new Blueprint(Identifier.fromNamespaceAndPath("kingdomsofmc", "accounting_qa"), cells,
                Blueprint.bounds(cells, air), air, 1, 0);
    }

    private static Blueprint.Block cell(int x, int y, int z, BlockState state) {
        return new Blueprint.Block(new BlockPos(x, y, z), state, List.of());
    }
}
