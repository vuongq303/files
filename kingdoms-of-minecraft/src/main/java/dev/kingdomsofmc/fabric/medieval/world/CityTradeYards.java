package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.CityLayout.Job;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

/** Open work yards and street-facing food trades for the compact city lots. */
final class CityTradeYards {
    private static final BlockState TIMBER = Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
    private static final BlockState OAK = Blocks.OAK_PLANKS.defaultBlockState();
    private static final BlockState SPRUCE = Blocks.SPRUCE_PLANKS.defaultBlockState();
    private static final BlockState GLASS = Blocks.GLASS.defaultBlockState();
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState HANGING = LANTERN.setValue(BlockStateProperties.HANGING, true);
    private static final BlockState SHELF = Blocks.OAK_SHELF.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
    private static final BlockState FENCE = Blocks.SPRUCE_FENCE.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();

    private CityTradeYards() {}

    static void place(BuildColumns c, Palette palette, Job job, int floor, int x, int z) {
        switch (job) {
            case FARMER -> farm(c, palette, floor, x, z);
            case FISHERMAN -> fishery(c, palette, floor, x, z);
            case SHEPHERD -> shepherd(c, floor, x, z);
            case RANCHER -> stable(c, palette, floor, x, z);
            case BUTCHER -> butcher(c, palette, floor, x, z);
            case COOK -> kitchen(c, palette, floor, x, z);
            case HUNTER -> lodge(c, palette, floor, x, z);
            case MERCHANT -> market(c, palette, floor, x, z);
            default -> throw new IllegalArgumentException("Not a city yard: " + job);
        }
    }

    private static void farm(BuildColumns c, Palette m, int y, int x, int z) {
        if (z >= -1 && z <= 2 && Math.abs(x) <= 2) {
            if (x == 0) {
                c.put(y - 1, m.trim());
                c.put(y, WATER);
                if (z == 2) c.put(y + 1, Blocks.OAK_TRAPDOOR.defaultBlockState());
                return;
            }
            c.put(y, Blocks.FARMLAND.defaultBlockState().setValue(FarmlandBlock.MOISTURE, 7));
            var crop = (CropBlock) (x < 0 ? Blocks.WHEAT : Blocks.CARROTS);
            c.put(y + 1, crop.getStateForAge(crop.getMaxAge()));
        }
        if (x <= -2 && z <= -2) {
            boolean corner = x != -3 && z != -3;
            c.put(y, m.trim());
            if (x == -3 && z == -2) {
                c.put(y + 1, m.trim());
                c.put(y + 2, Blocks.HAY_BLOCK.defaultBlockState());
                c.display(y + 3, SHELF, Items.WHEAT, Items.WHEAT_SEEDS, Items.STONE_HOE);
                c.put(y + 4, TIMBER);
            } else c.fill(y + 1, y + 4, corner ? TIMBER : OAK);
            c.put(y + 5, Blocks.SPRUCE_SLAB.defaultBlockState());
            if (x == -3 && z == -3) c.put(y + 6, LANTERN);
        }
        if (x >= 2 && z == -3) c.put(y + 1, Blocks.HAY_BLOCK.defaultBlockState());
        if (x == 4 && z == 2) {
            c.put(y + 1, FENCE);
            c.put(y + 2, LANTERN);
        }
    }

    private static void fishery(BuildColumns c, Palette m, int y, int x, int z) {
        if (x >= -3 && x <= 0 && z >= -4 && z <= -1) {
            c.put(y - 1, m.trim());
            c.put(y, WATER);
            if (x == 0 || z == -1) c.put(y + 1, Blocks.SPRUCE_SLAB.defaultBlockState()
                    .setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP));
            if (x == -3 && z == -3) c.put(y + 1, Blocks.LILY_PAD.defaultBlockState());
        }
        if (x >= 1 && z <= 0 && z >= -4) {
            c.put(y, SPRUCE);
            boolean post = (x == 1 || x == 4) && (z == -4 || z == 0);
            if (post) c.fill(y + 1, y + 3, TIMBER);
            if (z == -4 && x > 1 && x < 4) c.fill(y + 1, y + 2, SPRUCE);
            if (x == 4 && z < 0) c.put(y + 2, Blocks.COBWEB.defaultBlockState());
            int rise = Math.max(0, 3 - x);
            c.put(y + 4 + rise, x <= 3 ? stair(Blocks.SPRUCE_STAIRS, Direction.WEST) : Blocks.SPRUCE_SLAB.defaultBlockState());
            if (x == 3 && z == 0) c.put(y + 3, HANGING);
            if (x == 2 && z == -3) c.display(y + 1, SHELF, Items.COD, Items.SALMON, Items.FISHING_ROD);
        }
    }

    private static void shepherd(BuildColumns c, int y, int x, int z) {
        if (x < 0 && z >= -3 && z <= 0) {
            c.put(y, Blocks.GRASS_BLOCK.defaultBlockState());
            if (x == -4 || x == -1 || z == -3 || z == 0) {
                c.put(y + 1, x == -2 && z == 0 ? Blocks.SPRUCE_FENCE_GATE.defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.SOUTH) : FENCE
                        .setValue(BlockStateProperties.NORTH, z > -3 && (x == -4 || x == -1))
                        .setValue(BlockStateProperties.SOUTH, z < 0 && (x == -4 || x == -1))
                        .setValue(BlockStateProperties.WEST, x > -4 && (z == -3 || z == 0))
                        .setValue(BlockStateProperties.EAST, x < -1 && (z == -3 || z == 0)));
            }
        }
        if (x >= 0 && z >= -4 && z <= 1) {
            c.put(y, OAK);
            if (z == -4 || x == 4) {
                c.fill(y + 1, y + 3, ((z + x) & 1) == 0 ? TIMBER : Blocks.WOOL.white().defaultBlockState());
                if (x == 4 && z == -1) c.put(y + 2, GLASS);
            }
            if (z >= 0 && x == 0) c.fill(y + 1, y + 3, TIMBER);
            if (x == 2 && z == -3) c.display(y + 1, SHELF, Items.SHEARS, Blocks.WOOL.white().asItem(), Blocks.WOOL.yellow().asItem());
            int rise = 2 - Math.abs(x - 2);
            c.put(y + 4 + rise, z == 1 && (x & 1) != 0
                    ? Blocks.WOOL.yellow().defaultBlockState() : Blocks.WOOL.white().defaultBlockState());
            if (x == 2 && z == 0) c.put(y + 5, HANGING);
        }
    }

    private static void stable(BuildColumns c, Palette m, int y, int x, int z) {
        if (z <= 0) {
            c.put(y, Blocks.COARSE_DIRT.defaultBlockState());
            if (z == -4 || Math.abs(x) == 4) {
                c.put(y + 1, m.trim());
                c.fill(y + 2, y + 3, z == -4 ? Blocks.DYED_TERRACOTTA.red().defaultBlockState() : TIMBER);
            }
            if (z == 0 && x == 0) c.fill(y + 1, y + 3, TIMBER);
            if (z == 0 && Math.abs(x) == 2) c.put(y + 1, Blocks.SPRUCE_FENCE_GATE.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, Direction.SOUTH));
            if (z == -3 && Math.abs(x) == 3) c.put(y + 1, Blocks.HAY_BLOCK.defaultBlockState());
            int rise = (4 - Math.abs(x)) / 2;
            c.put(y + 4 + rise, x == 0 ? Blocks.RED_NETHER_BRICK_SLAB.defaultBlockState()
                    : stair(Blocks.RED_NETHER_BRICK_STAIRS, x < 0 ? Direction.EAST : Direction.WEST));
            if (z == -1 && Math.abs(x) == 2) c.put(y + 4, HANGING);
        }
        if (x == 4 && z >= 1 && z <= 2) {
            c.put(y - 1, m.trim());
            c.put(y, WATER);
        }
        if (x == 3 && z == -2) c.display(y + 1, SHELF, Items.WHEAT, Items.SADDLE, Items.LEAD);
    }

    private static void butcher(BuildColumns c, Palette m, int y, int x, int z) {
        if (Math.abs(x) <= 3 && z >= -4 && z <= 1) {
            c.put(y, m.trim());
            boolean post = Math.abs(x) == 3 && (z == -4 || z == 0);
            if (post) c.fill(y + 1, y + 4, Blocks.DARK_OAK_LOG.defaultBlockState());
            if (z == -4) c.fill(y + 1, y + 3, m.brick());
            if (z >= 0) c.put(y + 4, (x & 1) == 0 ? Blocks.WOOL.red().defaultBlockState() : Blocks.WOOL.white().defaultBlockState());
            else c.put(y + 5, Blocks.DARK_OAK_SLAB.defaultBlockState());
            if (z == -1 && Math.abs(x) >= 2) c.put(y + 1, Blocks.POLISHED_ANDESITE.defaultBlockState());
            if (x == 2 && z == -1) c.display(y + 2, SHELF, Items.BEEF, Items.PORKCHOP, Items.COOKED_BEEF);
            if (x == 0 && z == 0) c.put(y + 3, HANGING);
        }
    }

    private static void kitchen(BuildColumns c, Palette m, int y, int x, int z) {
        if (x >= -1 && z <= 1) {
            c.put(y, Blocks.BRICKS.defaultBlockState());
            if (x == 4 || z == -4) {
                c.fill(y + 1, y + 3, Blocks.BRICKS.defaultBlockState());
                if (x == 4 && z == -1) c.put(y + 2, GLASS);
            }
            int ring = Math.max(Math.abs(x - 1), Math.abs(z + 2));
            c.put(y + Math.max(4, 7 - ring), Blocks.BRICK_SLAB.defaultBlockState());
            if (x == 2 && z == -3) {
                c.put(y + 1, Blocks.FURNACE.defaultBlockState());
                c.fill(y + 2, y + 8, Blocks.BRICKS.defaultBlockState());
                c.put(y + 9, Blocks.CAMPFIRE.defaultBlockState());
            }
            if (x == 0 && z == 0) c.put(y + 4, HANGING);
            if (x == 3 && z == 0) c.display(y + 1, SHELF, Items.BREAD, Items.PUMPKIN_PIE, Items.BOWL);
        }
        if (x == -3 && z == -1) c.put(y + 1, m.trim());
    }

    private static void lodge(BuildColumns c, Palette m, int y, int x, int z) {
        if (Math.abs(x) <= 3 && z <= 0) {
            boolean corner = Math.abs(x) == 3 && (z == 0 || z == -4);
            c.put(y, m.trim());
            if (corner) c.fill(y + 1, y + 5, TIMBER);
            if (z == -4 && Math.abs(x) < 3) c.fill(y + 1, y + 4, SPRUCE);
            if (z >= -3) {
                c.put(y + 5, SPRUCE);
                if (z == 0 && x != 0) c.put(y + 6, FENCE);
            }
            if (x == 0 && z == 0) c.put(y + 4, HANGING);
            if (x == -2 && z == -2) c.display(y + 1, SHELF, Items.BOW, Items.ARROW, Items.RABBIT_HIDE);
        }
        if (x == 4 && z == -2) {
            c.put(y + 1, TIMBER);
            c.put(y + 2, Blocks.TARGET.defaultBlockState());
        }
    }

    private static void market(BuildColumns c, Palette m, int y, int x, int z) {
        if (z >= -3 && z <= 2) {
            c.put(y, x == 0 ? m.road() : OAK);
            int roof = z > 0 ? 4 : 5;
            if (Math.abs(x) == 4 && (z == -3 || z == 2)) c.fill(y + 1, y + roof - 1, TIMBER);
            c.put(y + roof, (x & 1) == 0 ? m.cloth() : Blocks.WOOL.white().defaultBlockState());
            if (z == 0 && Math.abs(x) == 3) c.put(y + 1, Blocks.SMOOTH_SANDSTONE.defaultBlockState());
            if (z == 0 && x == 3) c.display(y + 2, SHELF, Items.APPLE, Items.EMERALD, Items.BREAD);
            if (z == -2 && x == -3) c.display(y + 1, SHELF, Items.CLOCK, Items.PAPER, Items.HONEY_BOTTLE);
            if (z == 2 && Math.abs(x) == 2) c.put(y + 3, HANGING);
        }
    }

    private static BlockState stair(Block material, Direction uphill) {
        return material.defaultBlockState().setValue(StairBlock.FACING, uphill);
    }
}
