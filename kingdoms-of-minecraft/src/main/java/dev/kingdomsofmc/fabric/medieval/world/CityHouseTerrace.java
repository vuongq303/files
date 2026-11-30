package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** A modern timber and stone terrace house with a stepped flat roof. */
final class CityHouseTerrace {
    private static final BlockState ACACIA = Blocks.ACACIA_PLANKS.defaultBlockState();
    private static final BlockState BOARD = Blocks.ACACIA_SLAB.defaultBlockState();
    private static final BlockState POST = Blocks.STRIPPED_ACACIA_WOOD.defaultBlockState();
    private static final BlockState CHARCOAL = Blocks.DYED_TERRACOTTA.gray().defaultBlockState();
    private static final BlockState COBBLE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState ASHLAR = Blocks.STONE_BRICKS.defaultBlockState();
    private static final BlockState BLACK_CAP = Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState();
    private static final BlockState GLASS_EW = Blocks.GLASS_PANE.defaultBlockState()
            .setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true);
    private static final BlockState GLASS_NS = Blocks.GLASS_PANE.defaultBlockState()
            .setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true);
    private static final BlockState RAIL_EW = Blocks.ACACIA_FENCE.defaultBlockState()
            .setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true);
    private static final BlockState RAIL_NS = Blocks.ACACIA_FENCE.defaultBlockState()
            .setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true);
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState HANGING_LANTERN = LANTERN.setValue(BlockStateProperties.HANGING, true);
    private static final BlockState SHRUB = Blocks.AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);

    private CityHouseTerrace() {}

    static void place(BuildColumns c, Palette palette, int floor, int x, int z) {
        int side = Math.abs(x);
        if (side <= 6 && z == 6) {
            facade(c, palette, floor, x);
        } else if ((side == 6 && Math.abs(z) <= 6) || (side < 6 && z == -6)) {
            otherWall(c, palette, floor, x, z);
        } else if (side <= 7 && (z == 7 || z == 8)) {
            veranda(c, floor, x, z);
        }
        roof(c, floor, x, z);
    }

    private static void facade(BuildColumns c, Palette palette, int floor, int x) {
        int side = Math.abs(x);
        c.put(floor, palette.trim());
        c.put(floor + 6, ACACIA);

        boolean lowerGlass = (x >= -5 && x <= -3) || (x >= 2 && x <= 4);
        BlockState siding = x < 0 ? COBBLE : CHARCOAL;
        BlockState lowerFrame = side == 6 || x == 5 ? POST : side == 1 ? ASHLAR : siding;
        for (int y = x == 0 ? 3 : 1; y <= 5; y++) {
            BlockState material = lowerGlass && y >= 2 && y <= 4 ? GLASS_EW : lowerFrame;
            c.put(floor + y, material);
        }

        boolean leftWindow = x == -5 || x == -3;
        boolean rightWindow = x >= 3 && x <= 5;
        BlockState upperFrame = side == 1 || x == -4 ? POST : siding;
        for (int y = x == 0 ? 9 : 7; y <= 11; y++) {
            boolean glass = (leftWindow && y >= 8 && y <= 10) || (rightWindow && y <= 10);
            c.put(floor + y, glass ? GLASS_EW : upperFrame);
        }
    }

    private static void otherWall(BuildColumns c, Palette palette, int floor, int x, int z) {
        boolean sideWall = Math.abs(x) == 6;
        int offset = sideWall ? z : x;
        int lateral = Math.abs(offset);
        BlockState glass = sideWall ? GLASS_NS : GLASS_EW;
        BlockState siding = x < 0 ? COBBLE : CHARCOAL;
        c.put(floor, palette.trim());
        c.put(floor + 6, ACACIA);
        for (int y = 1; y <= 11; y++) {
            if (y == 6) continue;
            BlockState material = siding;
            if (lateral == 6 || lateral == 1 || offset == 4) {
                material = POST;
            } else if ((lateral == 2 || lateral == 3) && (y >= 2 && y <= 4 || y >= 8 && y <= 10)) {
                material = glass;
            } else if (y == 1 || y == 7) {
                material = ASHLAR;
            }
            c.put(floor + y, material);
        }
    }

    private static void veranda(BuildColumns c, int floor, int x, int z) {
        int side = Math.abs(x);
        c.put(floor, side == 7 ? ASHLAR : ACACIA);
        c.put(floor + 6, ACACIA);
        if (z == 8) {
            c.put(floor + 5, ACACIA);
            c.put(floor + 7, side == 7 || x == -2 ? ASHLAR : RAIL_EW);
            if (side == 7) {
                c.fill(floor + 1, floor + 4, POST);
                c.put(floor + 8, LANTERN);
            } else if (side == 1 || side == 4 || side == 6) {
                c.put(floor + 4, HANGING_LANTERN);
            } else if (side == 2 || side == 5) {
                c.put(floor + 1, Blocks.TERRACOTTA.defaultBlockState());
                c.fill(floor + 2, floor + (side == 5 ? 3 : 2), SHRUB);
            } else if (side == 3) {
                c.put(floor + 1, Blocks.POTTED_AZALEA.defaultBlockState());
            }
        } else if (side == 7) {
            c.put(floor + 7, RAIL_NS);
        }
    }

    private static void roof(BuildColumns c, int floor, int x, int z) {
        int side = Math.abs(x);
        if (side > 8 || z < -8 || z > 7) return;
        boolean eave = side == 8 || z == -8 || z == 7;
        if (side >= 6 || Math.abs(z) >= 6) c.put(floor + 12, eave ? ACACIA : CHARCOAL);
        c.put(floor + 13, CHARCOAL);
        c.put(floor + 14, eave ? BOARD : BLACK_CAP);

        if (x >= -5 && x <= 6 && z >= -6 && z <= 3) {
            boolean rim = x == -5 || x == 6 || z == -6 || z == 3;
            c.put(floor + 14, rim ? ACACIA : CHARCOAL);
            c.put(floor + 15, rim ? BOARD : BLACK_CAP);
        }
        if (x >= 1 && x <= 3 && z >= -7 && z <= 1) {
            c.put(floor + 14, ACACIA);
            c.put(floor + 15, ACACIA);
            c.put(floor + 16, x == 1 ? BOARD : BLACK_CAP);
        }
    }
}
