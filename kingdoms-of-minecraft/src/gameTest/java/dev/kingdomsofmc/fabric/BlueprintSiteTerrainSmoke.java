package dev.kingdomsofmc.fabric;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.List;

public final class BlueprintSiteTerrainSmoke {
    @GameTest
    public void undergroundTerrainThresholdsSupportOlderAndCustomSettings(GameTestHelper test) {
        var config = new JsonObject();
        test.assertValueEqual(Settings.undergroundLimits(config), UndergroundSurvey.Limits.defaults(),
                "An old config without underground settings keeps the survey defaults");
        config.addProperty("maxCavityCells", 12);
        config.addProperty("maxWaterCells", 0);
        config.addProperty("minimumFloorThickness", 6);
        config.addProperty("floorProbeDepth", 3);
        test.assertValueEqual(Settings.undergroundLimits(config), new UndergroundSurvey.Limits(12, 0, 6, 6),
                "Custom hazard thresholds take effect and the probe checks the complete required thickness");
        test.succeed();
    }

    @GameTest
    public void classifiesActualSolidAndReplaceableTerrain(GameTestHelper test) {
        var wall = Blocks.STONE_BRICKS.defaultBlockState();
        var water = Blocks.WATER.defaultBlockState();
        var flowing = water.setValue(LiquidBlock.LEVEL, 3);
        var snow = Blocks.SNOW.defaultBlockState();

        for (var ground : List.of(Blocks.AIR.defaultBlockState(), Blocks.CAVE_AIR.defaultBlockState(),
                Blocks.VOID_AIR.defaultBlockState(), water, flowing, Blocks.SHORT_GRASS.defaultBlockState(), snow)) {
            test.assertValueEqual(BlueprintSite.classify(ground, wall), BlueprintSite.CellWork.PLACE,
                    "The builder can place its block directly into " + ground);
        }
        for (var ground : List.of(Blocks.STONE.defaultBlockState(), Blocks.CHEST.defaultBlockState(),
                snow.setValue(BlockStateProperties.LAYERS, 2))) {
            test.assertValueEqual(BlueprintSite.classify(ground, wall), BlueprintSite.CellWork.EXCAVATE,
                    "A wrong solid block must have a clearing action before placement");
        }
        test.assertValueEqual(BlueprintSite.classify(wall, wall), BlueprintSite.CellWork.COMPLETE,
                "The builder leaves an existing matching block in place");
        test.assertValueEqual(BlueprintSite.classify(Blocks.CAVE_AIR.defaultBlockState(), null), BlueprintSite.CellWork.COMPLETE,
                "An authored opening can keep existing cave air");
        test.assertValueEqual(BlueprintSite.classify(water, null), BlueprintSite.CellWork.COMPLETE,
                "An authored opening can keep the ambient water");
        test.assertValueEqual(BlueprintSite.classify(flowing, water), BlueprintSite.CellWork.PLACE,
                "An explicit fluid source still requires its paid placement");

        var stair = Blocks.OAK_STAIRS.defaultBlockState();
        var wetStair = BlueprintSite.placementState(water, stair);
        test.assertTrue(wetStair.getValue(BlockStateProperties.WATERLOGGED),
                "A suitable block in a lake retains the source as waterlogging");
        test.assertValueEqual(BlueprintSite.classify(wetStair, stair), BlueprintSite.CellWork.COMPLETE,
                "Reload checks recognize a finished underwater stair");
        test.assertValueEqual(BlueprintSite.afterExcavation(wetStair), water,
                "Excavating a waterlogged obstacle releases its existing water");
        test.assertValueEqual(BlueprintSite.placementState(flowing, stair), stair,
                "Flowing water cannot invent a new source by waterlogging");
        var slab = Blocks.STONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        test.assertValueEqual(BlueprintSite.placementState(water, slab), slab,
                "A double slab cannot be waterlogged");
        test.succeed();
    }
}
