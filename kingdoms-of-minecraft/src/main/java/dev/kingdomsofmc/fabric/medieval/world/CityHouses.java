package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;

/** Furnishes each reference house around the same two accessible stairways. */
final class CityHouses {
    static final int CELLAR_FLOOR = -7;
    static final int UPPER_FLOOR = 6;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState LIGHT = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
    private static final BlockState CHEST = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
    private static final BlockState BOOKS = Blocks.BOOKSHELF.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE_BRICKS.defaultBlockState();

    private record Finish(Block boards, Block slab, Block stairs, Block door, Block fence, DyeColor cloth) {}

    private static final Finish TERRACE = new Finish(Blocks.OAK_PLANKS, Blocks.OAK_SLAB, Blocks.OAK_STAIRS,
            Blocks.ACACIA_DOOR, Blocks.DARK_OAK_FENCE, DyeColor.RED);
    private static final Finish CHALET = new Finish(Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_STAIRS,
            Blocks.SPRUCE_DOOR, Blocks.SPRUCE_FENCE, DyeColor.YELLOW);
    private static final Finish COPPER = new Finish(Blocks.BIRCH_PLANKS, Blocks.BIRCH_SLAB, Blocks.DARK_OAK_STAIRS,
            Blocks.DARK_OAK_DOOR, Blocks.DARK_OAK_FENCE, DyeColor.CYAN);

    private CityHouses() {}

    static void place(BuildColumns c, Palette palette, int floor, int x, int z, int variant) {
        Finish finish = switch (variant) {
            case 0 -> TERRACE;
            case 1 -> CHALET;
            case 2 -> COPPER;
            default -> throw new IllegalArgumentException("Unknown house variant " + variant);
        };
        int side = Math.abs(x);
        int end = Math.abs(z);
        if (side > 8 || z < -9 || z > 8) return;

        if (side <= 6 && end <= 6) {
            boolean inside = side < 6 && end < 6;
            boolean domesticChest = x == -5 && z == -3;
            // The cellar supplies its own foundation. Do not fill through its room or chests.
            c.put(floor, inside ? finish.boards().defaultBlockState() : palette.trim());
            if (inside) {
                c.fill(floor + (domesticChest ? 2 : 1), floor + 11, AIR);
                // Leave the stairwell open across the upper floor.
                boolean well = x >= 3 && x <= 4 && z >= -3 && z <= 1;
                if (!well) c.put(floor + UPPER_FLOOR, finish.boards().defaultBlockState());
                c.put(floor + 12, finish.slab().defaultBlockState());
                rooms(c, floor, x, z, finish);
                steps(c, floor, x, z, finish);
            }
            cellar(c, palette, floor, x, z, inside);
        } else {
            BlockState paving = z >= 7 && side <= 6
                    ? (side <= 1 ? palette.road() : finish.boards().defaultBlockState())
                    : Blocks.GRASS_BLOCK.defaultBlockState();
            c.pad(floor, paving, 0);
        }

        switch (variant) {
            case 0 -> CityHouseTerrace.place(c, palette, floor, x, z);
            case 1 -> CityHouseChalet.place(c, palette, floor, x, z);
            case 2 -> CityHouseCopper.place(c, palette, floor, x, z);
        }
        if ((side == 2 || side == 4) && end == 3) c.put(floor + 12, LIGHT);
        if (x == 0 && z == 6) {
            BlockState door = finish.door().defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
            c.put(floor + 1, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
            c.put(floor + 2, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            c.put(floor + 7, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
            c.put(floor + 8, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        }
    }

    private static void steps(BuildColumns c, int floor, int x, int z, Finish finish) {
        // An open six-step flight leads south to the upper front landing.
        if (x >= 3 && x <= 4 && z >= -3 && z <= 2) {
            c.put(floor + 4 + z, stair(finish.stairs(), Direction.SOUTH));
        }
        if ((x == 2 || x == 5) && z >= -3 && z <= 1) {
            c.put(floor + 7, railing(finish.fence(), z > -3, z < 1));
        }
        if (x >= 3 && x <= 4 && z == -4) c.put(floor + 7, finish.fence().defaultBlockState());

        // This second flight has its own landing and runs below the opposite wing.
        if (x >= -4 && x <= -3 && z >= -2 && z <= 4) {
            if (z >= -1) c.put(floor, AIR);
            c.put(floor - 2 - z, stair(Blocks.STONE_BRICK_STAIRS, Direction.NORTH));
        }
        if ((x == -5 || x == -2) && z >= -1 && z <= 4) {
            c.put(floor + 1, railing(finish.fence(), z > -1, z < 4));
        }
        if (x >= -4 && x <= -3 && z == 5) c.put(floor + 1, finish.fence().defaultBlockState());
    }

    private static void rooms(BuildColumns c, int floor, int x, int z, Finish finish) {
        DyeColor color = finish.cloth();
        var carpet = Blocks.CARPET.pick(color).defaultBlockState();
        if (x == -5 && (z == -5 || z == -4)) c.fill(floor + 1, floor + 3, BOOKS);
        if (x == -5 && z == -3) c.loot(floor + 1, CHEST, "city_home");
        if (x == -1 && z == -5) c.put(floor + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
        if (x == 1 && z == -5) c.put(floor + 1, Blocks.FURNACE.defaultBlockState());
        if (x == 0 && z == -5) {
            c.put(floor + 1, finish.boards().defaultBlockState());
            c.put(floor + 2, Blocks.POTTED_FERN.defaultBlockState());
        }
        if (x >= 0 && x <= 1 && z == 0) {
            c.put(floor + 1, finish.fence().defaultBlockState());
            c.put(floor + 2, finish.slab().defaultBlockState());
        }
        if (x == 1 && (z == -1 || z == 1)) {
            c.put(floor + 1, stair(finish.stairs(), z < 0 ? Direction.NORTH : Direction.SOUTH));
        }
        if (x == 0 && z >= 2 && z <= 5) c.put(floor + 1, carpet);
        if ((x == -4 || x == -3) && (z == -5 || z == -4)) bed(c, floor + 1, color, z == -5, Direction.NORTH);
        if (x == 5 && z == -5 || x == -5 && z == 5) {
            c.put(floor + 1, finish.boards().defaultBlockState());
            c.put(floor + 2, Blocks.POTTED_AZALEA.defaultBlockState());
        }
        if (x == 0 && z == 0) {
            c.put(floor + 5, finish.fence().defaultBlockState());
            c.put(floor + 4, LANTERN);
        }
        if (Math.abs(x) == 2 && Math.abs(z) == 3 || x == -4 && z == 2 || x == 5 && z == -3) {
            c.put(floor + 5, LANTERN);
        }

        boolean westRoom = x == -5 || x == -4 || x == -2 || x == -1;
        if (westRoom && (z == -5 || z == -4)) bed(c, floor + 7, color, z == -5, Direction.NORTH);
        if (westRoom && (z == 0 || z == 1)) bed(c, floor + 7, color, z == 1, Direction.SOUTH);
        if ((x == -5 || x == -4) && (z == 4 || z == 5)) bed(c, floor + 7, color, z == 5, Direction.SOUTH);
        if ((x == 4 || x == 5) && (z == 4 || z == 5)) bed(c, floor + 7, color, z == 5, Direction.SOUTH);
        if (x == -3 && z == -5 || x == 2 && z == -5) c.fill(floor + 7, floor + 9, BOOKS);
        if ((x == -5 || x == -4 || x == -2) && z == 2) {
            c.put(floor + 7, finish.boards().defaultBlockState());
            c.put(floor + 8, finish.slab().defaultBlockState());
        }
        if (x == 3 && z == -5) {
            c.put(floor + 7, finish.stairs().defaultBlockState().setValue(StairBlock.HALF, Half.TOP)
                    .setValue(StairBlock.FACING, Direction.WEST));
            c.put(floor + 8, Blocks.POTTED_DANDELION.defaultBlockState());
        }
        if (x == 0 && z >= -3 && z <= 5) c.put(floor + 7, carpet);
        if ((x == -4 || x == 4) && (z == -3 || z == 3) || x == 0 && z == 0) c.put(floor + 11, LANTERN);
    }

    private static void cellar(BuildColumns c, Palette palette, int floor, int x, int z, boolean inside) {
        int base = floor + CELLAR_FLOOR;
        boolean chest = inside && (x == 1 || x == 4) && z == -5;
        BlockState paving = (Math.abs(x) == 5 || Math.abs(x) == 2) && Math.abs(z) == 3 ? LIGHT
                : ((x + z) & 1) == 0 ? STONE : Blocks.ANDESITE.defaultBlockState();
        c.pad(base, paving, 0);
        if (!inside) {
            c.fill(base + 1, floor - 1, palette.brick());
            return;
        }
        boolean stair = x >= -4 && x <= -3 && z >= -2 && z <= 4;
        if (!stair) c.fill(base + (chest ? 2 : 1), floor - 1, AIR);
        else {
            int stepY = floor - 2 - z;
            c.fill(base + 1, stepY - 1, AIR);
            c.fill(stepY + 1, floor - 1, AIR);
        }
        if (chest) c.loot(base + 1, CHEST, x == 1 ? "city_cellar_supplies" : "city_cellar_heirloom");
        if (x == 5 && (z == -5 || z == -4)) {
            c.put(base + 1, Blocks.HAY_BLOCK.defaultBlockState());
            if (z == -5) c.put(base + 2, Blocks.HAY_BLOCK.defaultBlockState());
        }
        if (x == -5 && (z == -5 || z == 5)) c.fill(base + 1, base + 2, palette.trim());
        if ((x == 0 || x == 4) && Math.abs(z) == 2 || x == -5 && z == -2) c.put(floor - 1, LANTERN);
    }

    private static BlockState stair(Block block, Direction uphill) {
        return block.defaultBlockState().setValue(StairBlock.FACING, uphill);
    }

    private static BlockState railing(Block block, boolean north, boolean south) {
        return block.defaultBlockState().setValue(BlockStateProperties.NORTH, north).setValue(BlockStateProperties.SOUTH, south);
    }

    private static void bed(BuildColumns c, int y, DyeColor color, boolean head, Direction facing) {
        c.put(y, Blocks.BED.pick(color).defaultBlockState().setValue(BedBlock.FACING, facing)
                .setValue(BedBlock.PART, head ? BedPart.HEAD : BedPart.FOOT));
    }
}
