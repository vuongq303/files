package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

/** Half-timbered house with a patinated roof, a side porch and projecting gables. */
final class CityHouseCopper {
    private static final BlockState TIMBER = Blocks.DARK_OAK_LOG.defaultBlockState();
    private static final BlockState CROSSBEAM = TIMBER.setValue(BlockStateProperties.AXIS, Direction.Axis.X);
    private static final BlockState LONG_BEAM = TIMBER.setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
    private static final BlockState PLASTER = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE_BRICKS.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.POLISHED_ANDESITE.defaultBlockState();
    private static final BlockState GLASS = Blocks.GLASS.defaultBlockState();
    private static final BlockState BOARD = Blocks.DARK_OAK_PLANKS.defaultBlockState();
    private static final BlockState SLAB = Blocks.DARK_OAK_SLAB.defaultBlockState();
    private static final BlockState RAIL = Blocks.DARK_OAK_FENCE.defaultBlockState();
    private static final BlockState HANGING_LANTERN = Blocks.LANTERN.defaultBlockState()
            .setValue(BlockStateProperties.HANGING, true);
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState LEAVES = Blocks.AZALEA_LEAVES.defaultBlockState()
            .setValue(BlockStateProperties.PERSISTENT, true);
    private static final BlockState FLOWERS = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
            .setValue(BlockStateProperties.PERSISTENT, true);

    private CityHouseCopper() {}

    static void place(BuildColumns c, Palette palette, int floor, int x, int z) {
        int side = Math.abs(x);
        if (side <= 6 && Math.abs(z) <= 6 && (side == 6 || Math.abs(z) == 6)) {
            wall(c, floor, x, z);
        }
        if (side <= 7 && Math.abs(z) <= 7) mainRoof(c, floor, x, z);
        if (x >= -8 && x <= -2 && z >= 3 && z <= 8) gable(c, floor, x, z, -5, 3, 14, 8);
        if (x >= 0 && x <= 4 && z >= 2 && z <= 6) gable(c, floor, x, z, 2, 2, 16, 6);

        if (z >= 7 && z <= 8) front(c, palette, floor, x, z);
        if (x >= 7 && x <= 8 && z >= -4 && z <= 4) porch(c, palette, floor, x, z);
        if ((x == 4 || x == 5) && (z == -4 || z == -3)) chimney(c, floor, x, z);
        greenery(c, floor, x, z);
    }

    private static void wall(BuildColumns c, int floor, int x, int z) {
        boolean end = Math.abs(z) == 6;
        int along = end ? x : z;
        BlockState beam = end ? CROSSBEAM : LONG_BEAM;
        c.put(floor, STONE);
        if (z == 6 && x == 0) {
            c.put(floor + 3, beam);
            c.put(floor + 4, PLASTER);
            c.put(floor + 5, beam);
            c.put(floor + 6, beam);
            c.put(floor + 9, beam);
            c.put(floor + 10, PLASTER);
            c.put(floor + 11, beam);
            return;
        }
        c.fill(floor + 1, floor + 5, STONE);
        c.put(floor + 1, ANDESITE);
        c.put(floor + 6, beam);
        c.fill(floor + 7, floor + 10, PLASTER);
        c.put(floor + 11, beam);
        int col = Math.abs(along);
        if (col == 6 || col == 1 || along == 0) {
            c.fill(floor + 2, floor + 5, TIMBER);
            c.fill(floor + 7, floor + 11, TIMBER);
        } else if (col == 3 || col == 4) {
            c.put(floor + 2, ANDESITE);
            c.fill(floor + 3, floor + 4, GLASS);
            c.put(floor + 5, beam);
            c.put(floor + 7, beam);
            c.fill(floor + 8, floor + 9, GLASS);
        } else {
            int brace = col == 5 ? 8 : 9;
            c.put(floor + brace, stairs(Blocks.DARK_OAK_STAIRS.defaultBlockState(), end
                    ? (along > 0 ? Direction.EAST : Direction.WEST) : (along > 0 ? Direction.SOUTH : Direction.NORTH)));
        }
    }

    private static void mainRoof(BuildColumns c, int floor, int x, int z) {
        int peak = 19 - Math.abs(z);
        if (Math.abs(x) == 6) {
            c.fill(floor + 12, floor + peak - 1, PLASTER);
            if (z % 3 == 0) c.fill(floor + 12, floor + peak - 1, TIMBER);
            if (Math.abs(z) == 1) c.fill(floor + 14, floor + 15, GLASS);
        } else if (Math.abs(x) < 6 && Math.abs(z) < 7) {
            // The two inhabited floors end below the roof. Filling the pitched cap keeps it weather-tight.
            c.fill(floor + 12, floor + peak - 1, BOARD);
        }
        if (z == 0) {
            c.put(floor + peak, CROSSBEAM);
            c.put(floor + peak + 1, SLAB);
            if (Math.abs(x) == 7) c.put(floor + peak + 1, LANTERN);
        } else {
            Direction rise = z > 0 ? Direction.NORTH : Direction.SOUTH;
            BlockState tile = Math.abs(x) == 7 ? Blocks.DARK_OAK_STAIRS.defaultBlockState() : copperTile(x, z);
            c.put(floor + peak, stairs(tile, rise));
            if (Math.abs(z) == 7 || Math.abs(x) == 7) {
                c.put(floor + peak - 1, Math.abs(z) == 7 ? CROSSBEAM : LONG_BEAM);
            }
        }
    }

    private static void gable(BuildColumns c, int floor, int x, int z, int center, int halfWidth, int eaves, int front) {
        int offset = x - center;
        int peak = eaves + halfWidth - Math.abs(offset);
        int main = Math.abs(z) <= 7 && Math.abs(x) <= 7 ? 19 - Math.abs(z) : 11;
        if (peak <= main) return;
        boolean fascia = z == front;
        boolean face = z == front - 1;
        if (!fascia) {
            int bottom = Math.max(12, main);
            c.fill(floor + bottom, floor + peak - 1, face ? PLASTER : BOARD);
            if (face && offset == 0 && peak - 2 >= bottom) {
                c.put(floor + peak - 3, CROSSBEAM);
                c.put(floor + peak - 2, GLASS);
                c.put(floor + peak - 1, CROSSBEAM);
            } else if (face && Math.abs(offset) == 1) {
                c.put(floor + peak - 1, TIMBER);
            }
        } else {
            c.put(floor + peak - 1, LONG_BEAM);
        }
        if (offset == 0) {
            c.put(floor + peak, LONG_BEAM);
            c.put(floor + peak + 1, SLAB);
        } else {
            BlockState tile = fascia ? Blocks.DARK_OAK_STAIRS.defaultBlockState() : copperTile(x, z);
            c.put(floor + peak, stairs(tile, offset > 0 ? Direction.WEST : Direction.EAST));
        }
    }

    private static void front(BuildColumns c, Palette palette, int floor, int x, int z) {
        int side = Math.abs(x);
        if (side > 6) return;
        c.put(floor, side <= 1 ? palette.road() : ANDESITE);
        if (side <= 3) {
            c.put(floor + 6, CROSSBEAM);
            if (z == 8 || side == 3) {
                c.put(floor + 7, RAIL.setValue(BlockStateProperties.EAST, z == 8 && x < 3)
                        .setValue(BlockStateProperties.WEST, z == 8 && x > -3)
                        .setValue(BlockStateProperties.NORTH, side == 3)
                        .setValue(BlockStateProperties.SOUTH, side == 3 && z == 7));
            }
            if (side == 2 && z == 7) c.put(floor + 5, HANGING_LANTERN);
        }
        if (x >= -6 && x <= -4 && z == 7) {
            c.put(floor + 6, CROSSBEAM);
            c.fill(floor + 7, floor + 10, x == -5 ? GLASS : TIMBER);
            c.put(floor + 11, CROSSBEAM);
        }
        if (side == 5 && z == 8) c.put(floor + 1, Blocks.POTTED_FLOWERING_AZALEA.defaultBlockState());
    }

    private static void porch(BuildColumns c, Palette palette, int floor, int x, int z) {
        c.put(floor - 1, palette.trim());
        c.put(floor, BOARD);
        c.put(floor + 4, x == 7 ? BOARD : SLAB.setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP));
        if (x == 8 && Math.abs(z) == 4) {
            c.put(floor + 1, ANDESITE);
            c.fill(floor + 2, floor + 3, TIMBER);
        }
        if (x == 7 && Math.abs(z) == 2) c.put(floor + 3, HANGING_LANTERN);
    }

    private static void chimney(BuildColumns c, int floor, int x, int z) {
        c.fill(floor + 17, floor + 21, x == 4 && z == -4 ? Blocks.COBBLESTONE.defaultBlockState() : STONE);
        c.put(floor + 22, ANDESITE);
        c.put(floor + 23, STONE);
        if (x == 4 && z == -3) c.put(floor + 24, Blocks.CAMPFIRE.defaultBlockState());
    }

    private static void greenery(BuildColumns c, int floor, int x, int z) {
        if (x == -2 && z == 7) {
            c.fill(floor + 9, floor + 13, LEAVES);
            c.put(floor + 14, FLOWERS);
        } else if (x == -3 && z == 7 || x == -2 && z == 6) {
            c.put(floor + 13, FLOWERS);
        } else if (x == 6 && z == 7) {
            c.fill(floor + 10, floor + 13, LEAVES);
        } else if (x == 5 && z == 7 || x == 6 && z == 8) {
            c.put(floor + 12, FLOWERS);
        }
    }

    private static BlockState copperTile(int x, int z) {
        var copper = Blocks.CUT_COPPER_STAIRS.waxed();
        int pattern = Math.floorMod(x * 3 + z * 7, 11);
        return (pattern < 3 ? copper.weathered() : copper.oxidized()).defaultBlockState();
    }

    private static BlockState stairs(BlockState block, Direction rise) {
        return block.setValue(StairBlock.FACING, rise);
    }
}
