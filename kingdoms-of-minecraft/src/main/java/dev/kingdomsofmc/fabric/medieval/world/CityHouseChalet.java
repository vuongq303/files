package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;

/** Timber chalet with a long front gable, wraparound gallery and planted eaves. */
final class CityHouseChalet {
    private static final BlockState TIMBER = Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
    private static final BlockState WOOD = Blocks.SPRUCE_PLANKS.defaultBlockState();
    private static final BlockState GOLDEN_TRIM = Blocks.OAK_PLANKS.defaultBlockState();
    private static final BlockState PLASTER = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState GLASS = Blocks.GLASS.defaultBlockState();
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState HANGING_LANTERN = LANTERN.setValue(LanternBlock.HANGING, true);
    private static final BlockState RAIL = Blocks.SPRUCE_FENCE.defaultBlockState();
    private static final BlockState LEAVES = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);

    private CityHouseChalet() {}

    static void place(BuildColumns c, Palette palette, int floor, int x, int z) {
        int side = Math.abs(x);
        int end = Math.abs(z);
        if (side > 8 || z < -9 || z > 8) return;
        if (side <= 6 && end <= 6 && (side == 6 || end == 6)) walls(c, palette, floor, x, z);
        if (z >= 7 && side <= 7) gallery(c, floor, x, z);
        if (x >= 7 && z >= -5 && z <= 6) leanTo(c, floor, x, z);
        roof(c, floor, x, z);
    }

    private static void walls(BuildColumns c, Palette palette, int floor, int x, int z) {
        int side = Math.abs(x);
        int end = Math.abs(z);
        boolean corner = side == 6 && end == 6;
        boolean timberBay = corner || (end == 6 ? side == 1 || side == 4 : end == 2);
        boolean glazedBay = end == 6 ? side == 2 || side == 3 : end == 0 || end == 1 || end == 4;
        boolean frontDoor = x == 0 && z == 6;
        BlockState wall = timberBay ? TIMBER : PLASTER;
        c.put(floor + 1, corner ? Blocks.MOSSY_COBBLESTONE.defaultBlockState() : wall);
        c.fill(floor + 2, floor + 4, glazedBay ? GLASS : wall);
        c.put(floor + 5, beam(end == 6));
        c.put(floor + 6, corner ? palette.trim() : GOLDEN_TRIM);
        c.fill(floor + 7, floor + 10, glazedBay ? GLASS : wall);
        c.put(floor + 11, beam(end == 6));
        if (frontDoor) {
            var air = Blocks.AIR.defaultBlockState();
            c.fill(floor + 1, floor + 2, air);
            c.fill(floor + 7, floor + 8, air);
        }
        if (glazedBay) {
            c.put(floor + 1, palette.trim());
            c.put(floor + 7, WOOD);
        }
    }

    private static void gallery(BuildColumns c, int floor, int x, int z) {
        int side = Math.abs(x);
        boolean front = z == 8;
        boolean endPost = side == 7 && front;
        c.pad(floor, z == 7 ? WOOD : GOLDEN_TRIM, 0);
        c.put(floor + 5, front ? underside(Blocks.OAK_STAIRS, Direction.NORTH) : beam(true));
        c.put(floor + 6, front || side == 7 ? GOLDEN_TRIM : WOOD);
        if (endPost) {
            c.put(floor + 1, Blocks.MOSSY_COBBLESTONE.defaultBlockState());
            c.fill(floor + 2, floor + 5, TIMBER);
            c.put(floor + 7, TIMBER);
            c.put(floor + 8, LANTERN);
        } else if (front) {
            c.put(floor + 7, RAIL.setValue(BlockStateProperties.EAST, true)
                    .setValue(BlockStateProperties.WEST, true));
        } else if (side == 7) {
            c.put(floor + 7, RAIL.setValue(BlockStateProperties.NORTH, true)
                    .setValue(BlockStateProperties.SOUTH, true));
        }
        if (!front && (side == 2 || side == 5)) c.put(floor + 4, HANGING_LANTERN);
        if (!front && side == 4) c.put(floor + 1, Blocks.POTTED_FERN.defaultBlockState());
        if (!front && side == 6) {
            c.put(floor + 7, Blocks.COMPOSTER.defaultBlockState());
            c.put(floor + 8, LEAVES);
        }
    }

    private static void leanTo(BuildColumns c, int floor, int x, int z) {
        c.pad(floor, x == 8 ? GOLDEN_TRIM : WOOD, 0);
        c.put(floor + 5, x == 8 ? pitched(Blocks.OAK_STAIRS, Direction.WEST) : WOOD);
        if (x == 8 && (z == -5 || z == 2)) {
            c.put(floor + 1, Blocks.MOSSY_COBBLESTONE.defaultBlockState());
            c.fill(floor + 2, floor + 5, TIMBER);
        }
        if (x == 7 && (z == -3 || z == 3)) c.put(floor + 4, HANGING_LANTERN);
        if (x == 8 && z >= 3 && z <= 5) {
            c.put(floor + 1, Blocks.COMPOSTER.defaultBlockState());
            c.put(floor + 2, LEAVES);
        }
    }

    private static void roof(BuildColumns c, int floor, int x, int z) {
        int side = Math.abs(x);
        int end = Math.abs(z);
        if (end > 8) return;
        int ridge = floor + 20 - side;
        Direction uphill = x < 0 ? Direction.EAST : Direction.WEST;
        boolean verge = end == 8;
        if (side <= 6 && end == 6) {
            c.fill(floor + 12, ridge - 1, side == 0 || side == 4 ? TIMBER : PLASTER);
            if (side <= 1) c.fill(floor + 15, floor + 17, GLASS);
            if (side <= 2) c.put(floor + 14, beam(true));
        }
        if (side <= 5 && end <= 5) {
            c.put(floor + 12, Blocks.SPRUCE_SLAB.defaultBlockState());
            if (side == 3 && end == 3) {
                c.put(floor + 12, WOOD);
                c.put(floor + 13, LANTERN);
            }
        }
        if (side == 0) {
            c.put(ridge, Blocks.SPRUCE_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
            c.put(ridge + 1, Blocks.JUNGLE_SLAB.defaultBlockState());
        } else {
            c.put(ridge - 1, side == 8 || verge ? underside(Blocks.SPRUCE_STAIRS, uphill) : WOOD);
            c.put(ridge, pitched(verge ? Blocks.SPRUCE_STAIRS : Blocks.JUNGLE_STAIRS, uphill));
        }
        if (x >= 2 && x <= 6 && (z == 3 || z == 4 || z == 5 && x <= 4)) {
            c.put(ridge + 1, LEAVES);
            if (x == 4 && z == 4) c.put(ridge + 2, LEAVES);
        }
        if (side == 0 && verge) c.put(ridge + 2, Blocks.SPRUCE_FENCE.defaultBlockState());
    }

    private static BlockState beam(boolean alongX) {
        return TIMBER.setValue(BlockStateProperties.AXIS, alongX ? Direction.Axis.X : Direction.Axis.Z);
    }

    private static BlockState pitched(Block material, Direction uphill) {
        return material.defaultBlockState().setValue(StairBlock.FACING, uphill);
    }

    private static BlockState underside(Block material, Direction uphill) {
        return pitched(material, uphill).setValue(StairBlock.HALF, Half.TOP);
    }
}
