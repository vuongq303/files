package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.CityLayout.Job;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.ShelfBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BellAttachType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;

/** Street-facing trade buildings. Every design leaves the registered workstation in its original column. */
final class CityWorkshops {
    private static final BlockState TIMBER = Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
    private static final BlockState OAK = Blocks.OAK_LOG.defaultBlockState();
    private static final BlockState BRICKS = Blocks.BRICKS.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE_BRICKS.defaultBlockState();
    private static final BlockState DARK = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    private static final BlockState FRAMING = Blocks.DARK_OAK_PLANKS.defaultBlockState();
    private static final BlockState CLASSIC = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState GLASS = Blocks.GLASS_PANE.defaultBlockState();
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState HANGING = LANTERN.setValue(LanternBlock.HANGING, true);

    private CityWorkshops() {}

    static void place(BuildColumns c, Palette palette, Job job, int y, int x, int z) {
        switch (job) {
            case LEATHERWORKER -> tannery(c, palette, y, x, z);
            case ARMORER -> armory(c, palette, y, x, z);
            case TOOLSMITH -> toolhouse(c, y, x, z);
            case WEAPONSMITH -> weaponHall(c, y, x, z);
            case SMITH -> forge(c, y, x, z);
            case MASON -> stoneworks(c, palette, y, x, z);
            case CARTOGRAPHER -> surveyHouse(c, y, x, z);
            case CLERIC -> chapel(c, y, x, z);
            case LIBRARIAN -> library(c, y, x, z);
            case FLETCHER -> archery(c, palette, y, x, z);
            case CARPENTER -> sawmill(c, y, x, z);
            case MINER -> mine(c, y, x, z);
            case BUILDER -> buildersYard(c, y, x, z);
            case PORTER -> dispatch(c, y, x, z);
            case STOREKEEPER -> storehouse(c, palette, y, x, z);
            case HEALER -> apothecary(c, y, x, z);
            default -> throw new IllegalArgumentException("No workshop for " + job);
        }
    }

    private static void tannery(BuildColumns c, Palette palette, int y, int x, int z) {
        if (z == -4 || x == -4 && z <= 2) c.fill(y + 1, y + 2, palette.brick());
        if (x >= 1 && z <= 0) {
            if (x == 4 || z == -4) c.fill(y + 1, y + 3, TIMBER);
            c.put(y + 6 - x, stair(Blocks.DARK_OAK_STAIRS, Direction.WEST));
        }
        if ((x == -3 || x == -1) && z == -2) {
            c.put(y + 1, Blocks.OAK_FENCE.defaultBlockState());
            c.put(y + 2, Blocks.WOOL.brown().defaultBlockState());
            if (x == -3) c.put(y + 3, Blocks.CARPET.brown().defaultBlockState());
        }
        if (x == -2 && z == -2) c.put(y + 2, Blocks.WOOL.orange().defaultBlockState());
        if (x == 2 && (z == -2 || z == -1)) c.put(y + 1, Blocks.WATER_CAULDRON.defaultBlockState());
        if (x == -3 && z == 1) c.put(y + 3, Blocks.SPRUCE_SLAB.defaultBlockState());
        if (x == 3 && z == 1) rack(c, y + 1, Items.LEATHER, Items.RABBIT_HIDE, Items.LEATHER_BOOTS);
    }

    private static void armory(BuildColumns c, Palette palette, int y, int x, int z) {
        int side = Math.abs(x);
        if (side <= 3 && z <= 0) {
            boolean edge = side == 3 || z == -4 || z == 0;
            if (edge) {
                c.fill(y + (z == 0 && side <= 1 ? 4 : x == 2 && z == 0 ? 3 : 1), y + 6, palette.brick());
                if (x == 2 && z == 0) c.put(y + 1, palette.brick());
                if (z == 0 && side == 2) c.fill(y + 3, y + 4, Blocks.IRON_BARS.defaultBlockState());
                if (((x - z) & 1) == 0) c.put(y + 8, palette.trim());
            }
            c.put(y + 7, palette.trim());
        }
        if (x == 2 && z == -3) {
            c.put(y + 1, Blocks.FURNACE.defaultBlockState());
            c.fill(y + 2, y + 9, BRICKS);
            c.put(y + 10, Blocks.CAMPFIRE.defaultBlockState());
        }
        if (x == 2 && z == 0) rack(c, y + 2, Items.IRON_CHESTPLATE, Items.SHIELD, Items.CHAINMAIL_HELMET);
        if (side == 3 && z == 1) c.put(y + 4, palette.trim());
        if (x == -2 && z == -1) c.put(y + 1, Blocks.FURNACE.defaultBlockState());
        if (x == 2 && z == 2) c.put(y + 1, Blocks.ANVIL.defaultBlockState());
    }

    private static void toolhouse(BuildColumns c, int y, int x, int z) {
        if (z <= -1 && x >= -3 && x <= 3) {
            int roof = x < 0 ? y + 5 : y + 4;
            c.put(roof, Blocks.POLISHED_ANDESITE_SLAB.defaultBlockState());
            if (z == -4 || (x == -3 || x == 3) && (z == -3 || z == -1)) {
                c.fill(y + 1, roof - 1, z == -4 ? DARK : TIMBER);
            }
            if (x == 0 && z == -2) c.put(y + 3, HANGING);
        }
        if (z == 1 && (x == -3 || x == 3)) c.fill(y + (x == -3 ? 3 : 1), y + 6, TIMBER);
        if (z == 1 && Math.abs(x) <= 4) c.put(y + 7, beam(TIMBER, Direction.Axis.X));
        if (x == 1 && z == 1) {
            c.fill(y + 4, y + 6, Blocks.IRON_CHAIN.defaultBlockState());
            c.put(y + 3, Blocks.IRON_BARS.defaultBlockState());
        }
        if (x == 2 && z == -2) rack(c, y + 1, Items.IRON_PICKAXE, Items.IRON_AXE, Items.IRON_SHOVEL);
        if ((x == -2 || x == 2) && z == 0) c.put(y + 1, Blocks.ANVIL.defaultBlockState());
        if (x == 3 && z == 3) c.put(y + 1, Blocks.WATER_CAULDRON.defaultBlockState());
    }

    private static void weaponHall(BuildColumns c, int y, int x, int z) {
        int side = Math.abs(x);
        if (side <= 4 && z <= 1) {
            int roof = y + 9 - side;
            if (z == -4 || side == 4 && (z == -3 || z == 0) || z == 0 && side == 3) {
                c.fill(y + 1, roof - 1, DARK);
            }
            c.put(roof, side == 0 ? Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState()
                    : stair(Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, towardCenter(x)));
        }
        if (z == 1 && side == 3) c.put(y + 4, Blocks.WALL_BANNER.red().defaultBlockState()
                .setValue(WallBannerBlock.FACING, Direction.SOUTH));
        if (x == 0 && z == 1) c.put(y + 8, HANGING);
        if (x == -3 && z == -3) {
            c.fill(y + 1, y + 7, BRICKS);
            c.put(y + 8, Blocks.CAMPFIRE.defaultBlockState());
        }
        if (x == 2 && z == 0) rack(c, y + 2, Items.IRON_SWORD, Items.CROSSBOW, Items.SHIELD);
        if (x == -2 && z == 2) c.put(y + 1, Blocks.ANVIL.defaultBlockState());
        if (x == 3 && z == 3) {
            c.put(y + 1, TIMBER);
            c.put(y + 2, Blocks.TARGET.defaultBlockState());
        }
    }

    private static void forge(BuildColumns c, int y, int x, int z) {
        int side = Math.abs(x);
        if (side <= 4 && z <= 0) {
            int arch = y + (side == 4 ? 3 : side == 3 ? 4 : side == 2 ? 5 : 6);
            if (side == 4 || z == -4) c.fill(y + 1, arch, BRICKS);
            else if (z == 0) c.fill(arch, y + 6, BRICKS);
            c.put(y + 7, Blocks.BRICK_SLAB.defaultBlockState());
        }
        if (side == 2 && z == -3) {
            c.put(y + 1, Blocks.FURNACE.defaultBlockState());
            c.fill(y + 2, y + (x < 0 ? 9 : 10), DARK);
            c.put(y + (x < 0 ? 10 : 11), Blocks.CAMPFIRE.defaultBlockState());
        }
        if (x == 0 && z == -1) c.put(y + 6, HANGING);
        if (x == 2 && z == 0) rack(c, y + 2, Items.IRON_INGOT, Items.IRON_NUGGET, Items.IRON_PICKAXE);
        if (x == 2 && z == 2) c.put(y + 1, Blocks.ANVIL.defaultBlockState());
        if (x == -2 && z == 2) c.put(y + 1, Blocks.WATER_CAULDRON.defaultBlockState());
        if (x == -3 && z == 1) c.put(y + 4, Blocks.BRICK_SLAB.defaultBlockState());
    }

    private static void stoneworks(BuildColumns c, Palette palette, int y, int x, int z) {
        if (Math.abs(x) <= 4 && z <= -2) {
            if (z == -4 || Math.abs(x) == 4) c.fill(y + 1, y + 3, palette.brick());
            c.put(y + 5 + z + 4, stair(Blocks.STONE_BRICK_STAIRS, Direction.SOUTH));
        }
        if ((x == -3 || x == 3) && z == -1) c.fill(y + 1, y + 5, Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
        if (Math.abs(x) <= 3 && z == -1) c.put(y + 6, palette.trim());
        if ((x == -3 || x == 3) && (z == 2 || z == 3)) {
            c.put(y + 1, x > 0 ? Blocks.POLISHED_DIORITE.defaultBlockState() : Blocks.TUFF_BRICKS.defaultBlockState());
            if (z == 3) c.put(y + 2, Blocks.CHISELED_TUFF_BRICKS.defaultBlockState());
        }
        if (x == 2 && z == -2) rack(c, y + 2, Items.STONE_PICKAXE, Items.STONE_BRICKS, Items.CHISELED_STONE_BRICKS);
        if (x == -3 && z == 1) c.put(y + 4, palette.trim());
    }

    private static void surveyHouse(BuildColumns c, int y, int x, int z) {
        boolean tower = x >= 0 && x <= 4 && z <= -1;
        if (tower) {
            boolean outside = (x == 0 || x == 4) && (z == -4 || z == -1);
            if (outside) c.fill(y + 1, y + 8, CLASSIC);
            if (x == 4 || z == -4) {
                c.fill(y + 1, y + 4, CLASSIC);
                if (!outside) c.fill(y + 5, y + 7, Blocks.STAINED_GLASS_PANE.cyan().defaultBlockState());
            }
            if (x < 4 || z < -1) c.put(y + 9, Blocks.PRISMARINE_BRICKS.defaultBlockState());
            if (x >= 1 && x <= 3 && z >= -3 && z <= -2) c.put(y + 10, Blocks.DARK_PRISMARINE_SLAB.defaultBlockState());
            if (x == 2 && z == -2) {
                c.put(y + 11, Blocks.STONE_BRICK_WALL.defaultBlockState());
                c.put(y + 12, LANTERN);
            }
        }
        if (x >= -4 && x <= -1 && z <= 1) {
            if (x == -4 && (z == -4 || z == 1)) c.fill(y + 1, y + 4, TIMBER);
            c.put(y + 4, Blocks.SPRUCE_SLAB.defaultBlockState());
            if (x == -2 && z == -1) c.put(y + 1, Blocks.BOOKSHELF.defaultBlockState());
        }
        if (x == 1 && z == 0) rack(c, y + 2, Items.MAP, Items.COMPASS, Items.SPYGLASS);
        if (x == 2 && z == -1) c.put(y + 8, HANGING);
    }

    private static void chapel(BuildColumns c, int y, int x, int z) {
        int side = Math.abs(x);
        boolean nave = side <= 2 && z <= 1;
        boolean transept = side <= 4 && z >= -3 && z <= -2;
        if (nave || transept) {
            int roof = y + (nave ? 8 - side : 5);
            if (z == -4 || nave && side == 2 && !transept || transept && (side == 4 || !nave && z == -3)) {
                c.fill(y + (x == 2 && z == 0 ? 3 : 1), roof - 1, CLASSIC);
                if (x == 2 && z == 0) c.put(y + 1, CLASSIC);
                if (z == -3 && side == 3 || side == 2 && z == -1) c.fill(y + 2, y + 4, gospel(x, z));
            }
            if (z == 1 && side <= 2) {
                c.fill(y + (side <= 1 ? 4 : 1), roof - 1, CLASSIC);
                if (side <= 1) c.put(y + 5, gospel(x, z));
                if (x == 0) c.put(y + 6, gospel(x, z));
            }
            c.put(roof, x == 0 ? Blocks.NETHER_BRICK_SLAB.defaultBlockState()
                    : stair(Blocks.NETHER_BRICK_STAIRS, towardCenter(x)));
        }
        if (side <= 1 && z <= -3) {
            if (side == 1 || z == -4) c.fill(y + 8, y + 10, CLASSIC);
            c.put(y + 11, Blocks.NETHER_BRICKS.defaultBlockState());
            if (x == 0 && z == -3) {
                c.put(y + 10, Blocks.BELL.defaultBlockState().setValue(BellBlock.ATTACHMENT, BellAttachType.CEILING));
                c.put(y + 12, Blocks.STONE_BRICK_WALL.defaultBlockState());
            }
        }
        if (x == 0 && z == -2) c.put(y + 7, HANGING);
        if (x == 1 && z == -3) c.put(y + 1, Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.LIT, true));
        if (x == -3 && z == 1) c.put(y + 4, Blocks.NETHER_BRICK_SLAB.defaultBlockState());
        if (x == 2 && z == 0) rack(c, y + 2, Items.GLASS_BOTTLE, Items.REDSTONE, Items.NETHER_WART);
    }

    private static void library(BuildColumns c, int y, int x, int z) {
        int side = Math.abs(x);
        if (side <= 4 && z <= 1) {
            int roof = y + (side <= 2 ? 8 : 6);
            if (side == 4 || z == -4 || z == 1) {
                int base = z != 1 ? 1 : side <= 1 ? 4 : x == -3 ? 3 : x == 2 ? 2 : 1;
                c.fill(y + base, y + 4, FRAMING);
                if (side == 4 && (z == -2 || z == 0) || z == 1 && side == 2) c.fill(y + 2, y + 4, GLASS);
            }
            if (side == 2 && z != -4 && z != 1) c.fill(y + 6, y + 7, GLASS);
            c.put(roof, Blocks.DARK_PRISMARINE_SLAB.defaultBlockState());
            if (z == 1 && side <= 2) c.put(y + 6, Blocks.STAINED_GLASS_PANE.green().defaultBlockState());
        }
        if (z == -3 && Math.abs(x) <= 3 || Math.abs(x) == 3 && z >= -2 && z <= 0) {
            c.fill(y + 1, y + 3, Blocks.BOOKSHELF.defaultBlockState());
        }
        if (x == 0 && z == -1) {
            c.put(y + 1, Blocks.SPRUCE_STAIRS.defaultBlockState());
            c.put(y + 7, HANGING);
        }
        if (x == 2 && z == 1) rack(c, y + 1, Items.BOOK, Items.WRITABLE_BOOK, Items.PAPER);
    }

    private static void archery(BuildColumns c, Palette palette, int y, int x, int z) {
        if ((x <= -1 && z <= 0) || z == -4) {
            if ((x == -4 || x == -1) && (z == -3 || z == 0)) c.fill(y + 1, y + 4, TIMBER);
            c.put(y + (x <= -1 ? 5 : 4), Blocks.OAK_SLAB.defaultBlockState());
        }
        if (x == -3 && z == 1) c.put(y + 5, Blocks.OAK_SLAB.defaultBlockState());
        if (x == -2 && z == -2) rack(c, y + 2, Items.BOW, Items.CROSSBOW, Items.ARROW);
        if (x == 2 && z >= -3 && z <= 1) c.put(y, palette.road());
        if ((x == 1 || x == 3) && z == -3) {
            c.put(y + 1, Blocks.STRIPPED_OAK_LOG.defaultBlockState());
            c.put(y + 2, Blocks.TARGET.defaultBlockState());
        }
        if (x == 4 && (z == -2 || z == 0)) c.put(y + 1, Blocks.OAK_FENCE.defaultBlockState());
        if (x == -2 && z == 0) c.put(y + 4, HANGING);
    }

    private static void sawmill(BuildColumns c, int y, int x, int z) {
        if (z <= 1 && x >= -4 && x <= 3) {
            boolean high = z <= -2;
            if ((x == -4 || x == 3) && (z == -4 || z == -2 || z == 1)) c.fill(y + 1, y + (high ? 6 : 4), OAK);
            c.put(y + (high ? 7 : 5), stair(Blocks.SPRUCE_STAIRS, Direction.NORTH));
            if (z == -2) c.put(y + 6, beam(TIMBER, Direction.Axis.X));
        }
        if (x == 4 && z >= -3 && z <= 0) {
            c.put(y + 1, beam(OAK, Direction.Axis.Z));
            if (z <= -1) c.put(y + 2, beam(OAK, Direction.Axis.Z));
        }
        if (x == -3 && z == 4) c.put(y + 1, beam(OAK, Direction.Axis.X));
        if (x == -2 && z == -3) rack(c, y + 2, Items.IRON_AXE, Items.STICK, Items.OAK_PLANKS);
        if (x == 1 && z == -1) c.put(y + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
        if (x == -2 && z == 0) c.put(y + 4, HANGING);
    }

    private static void mine(BuildColumns c, int y, int x, int z) {
        if (z <= -2 && x >= -3 && x <= 3) {
            if (x == -3 || x == 3 || z == -4) c.fill(y + (x == 0 ? 3 : 1), y + 3, DARK);
            c.put(y + 4, Blocks.COBBLESTONE_SLAB.defaultBlockState());
        }
        if (z == -2 && Math.abs(x) == 2) c.fill(y + 5, y + 8, TIMBER);
        if (z == -2 && Math.abs(x) <= 2) c.put(y + 9, beam(TIMBER, Direction.Axis.X));
        if (x == 0 && z == -2) {
            c.fill(y + 5, y + 8, Blocks.IRON_CHAIN.defaultBlockState());
            c.put(y + 3, HANGING);
        }
        if (x == 0 && z >= -4 && z <= 1) c.put(y + 1, Blocks.RAIL.defaultBlockState()
                .setValue(BlockStateProperties.RAIL_SHAPE, RailShape.NORTH_SOUTH));
        if (x == 2 && z == -1) c.fill(y + 1, y + 2, Blocks.COAL_ORE.defaultBlockState());
        if (x == 3 && z == 4) c.put(y + 1, Blocks.IRON_ORE.defaultBlockState());
        if (x == 2 && z == 1) rack(c, y + 1, Items.MINECART, Items.IRON_PICKAXE, Items.RAW_IRON);
        if (x == -3 && z == 1) c.put(y + 4, Blocks.COBBLESTONE_SLAB.defaultBlockState());
    }

    private static void buildersYard(BuildColumns c, int y, int x, int z) {
        if (x <= -1 && z <= 1) {
            if (x == -4 || z == -4) c.fill(y + 1, y + 3, BRICKS);
            c.put(y + 5, Blocks.BRICK_SLAB.defaultBlockState());
        }
        if (x >= 3 && z >= -2 && z <= 1) {
            c.put(y + 1, STONE);
            c.put(y + 2, z == 1 ? BRICKS : STONE);
            if (z == -2) c.fill(y + 3, y + 5, TIMBER);
        }
        if (z == -2 && x >= 0) c.put(y + 6, beam(TIMBER, Direction.Axis.X));
        if (x == 1 && z == -2) {
            c.fill(y + 4, y + 5, Blocks.IRON_CHAIN.defaultBlockState());
            c.put(y + 3, Blocks.TUFF_BRICKS.defaultBlockState());
        }
        if (x == 3 && z == 2) c.fill(y + 1, y + 3, Blocks.SCAFFOLDING.defaultBlockState());
        if (x == -2 && z == -3) rack(c, y + 2, Items.BRICK, Items.STONE_BRICKS, Items.TERRACOTTA);
        if (x == -2 && z == 0) c.put(y + 4, HANGING);
    }

    private static void dispatch(BuildColumns c, int y, int x, int z) {
        int side = Math.abs(x);
        if (side <= 3 && z <= 2) {
            if (side == 3 && (z == -4 || z == -1 || z == 2)) c.fill(y + 1, y + 4, TIMBER);
            c.put(y + (side <= 1 ? 7 : 5), Blocks.DARK_OAK_SLAB.defaultBlockState());
            if (side == 2 && z >= -3 && z <= 1) c.put(y + 1, Blocks.SPRUCE_TRAPDOOR.defaultBlockState());
        }
        if (x == 3 && z == 0) rack(c, y + 2, Items.BUNDLE, Items.LEAD, Items.CHEST);
        if (x == -3 && z == -2) c.fill(y + 1, y + 2, Blocks.BARREL.defaultBlockState());
        if (x == 0 && (z == -2 || z == 2)) c.put(y + 6, HANGING);
        if (side == 3 && z == 3) c.put(y + 1, Blocks.STONE_BRICK_STAIRS.defaultBlockState());
    }

    private static void storehouse(BuildColumns c, Palette palette, int y, int x, int z) {
        int side = Math.abs(x);
        if (side <= 4 && z <= 1) {
            int roof = y + 11 - side;
            if (side == 4 || z == -4 || z == 1) {
                int base = z != 1 ? 1 : side <= 1 ? 4 : x == -3 || x == 2 ? 3 : 1;
                c.fill(y + base, roof - 1, side == 4 ? palette.brick() : FRAMING);
                if (x == 2 && z == 1) c.put(y + 1, FRAMING);
                if (z == 1 && side == 2) c.fill(y + 5, y + 6, Blocks.OAK_TRAPDOOR.defaultBlockState());
                if (side == 4 && (z == -4 || z == 1)) c.put(y + 5, TIMBER);
            }
            c.put(roof, x == 0 ? Blocks.SPRUCE_SLAB.defaultBlockState()
                    : stair(Blocks.SPRUCE_STAIRS, towardCenter(x)));
        }
        if (side == 3 && z >= -3 && z <= -1) c.fill(y + 1, y + 3, Blocks.BARREL.defaultBlockState());
        if (x == 0 && z == 1) {
            c.put(y + 8, Blocks.IRON_CHAIN.defaultBlockState());
            c.put(y + 7, HANGING);
        }
        if (x == 2 && z == 1) rack(c, y + 2, Items.WHEAT, Items.IRON_INGOT, Items.BARREL);
        if (x == 3 && z == 2) c.put(y + 1, Blocks.HAY_BLOCK.defaultBlockState());
    }

    private static void apothecary(BuildColumns c, int y, int x, int z) {
        int side = Math.abs(x);
        boolean inGlasshouse = side <= 4 && z <= 1 && (side < 4 || z >= -3 && z <= 0);
        if (inGlasshouse) {
            int roof = y + (side == 4 ? 4 : side == 3 ? 5 : 6);
            if (side == 4 || z == -4 || z == 1 && side > 1) {
                boolean supplyChest = x == -3 && z == 1;
                if (!supplyChest) c.put(y + 1, Blocks.MOSSY_STONE_BRICKS.defaultBlockState());
                c.fill(y + (supplyChest || x == 0 && z == -4 ? 3 : 2), roof - 1,
                        Blocks.STAINED_GLASS.lime().defaultBlockState());
            }
            c.put(roof, (x + z) % 3 == 0 ? Blocks.GLASS.defaultBlockState()
                    : Blocks.STAINED_GLASS.lime().defaultBlockState());
        }
        if (side == 2 && (z == -3 || z == -2 || z == 0)) {
            c.put(y + 1, Blocks.MOSS_BLOCK.defaultBlockState());
            c.put(y + 2, z == -2 ? Blocks.POTTED_AZURE_BLUET.defaultBlockState()
                    : Blocks.POTTED_RED_MUSHROOM.defaultBlockState());
        }
        if (x == 0 && z == -4) rack(c, y + 2, Items.GLASS_BOTTLE, Items.GLISTERING_MELON_SLICE, Items.GLOW_BERRIES);
        if (x == 0 && z == -2) c.put(y + 5, HANGING);
        if (x == 3 && z == 2) c.put(y + 1, Blocks.POTTED_OXEYE_DAISY.defaultBlockState());
    }

    private static BlockState gospel(int x, int z) {
        return switch (Math.floorMod(x + z, 3)) {
            case 0 -> Blocks.STAINED_GLASS_PANE.red().defaultBlockState();
            case 1 -> Blocks.STAINED_GLASS_PANE.yellow().defaultBlockState();
            default -> Blocks.STAINED_GLASS_PANE.purple().defaultBlockState();
        };
    }

    private static void rack(BuildColumns c, int y, Item first, Item second, Item third) {
        c.display(y, Blocks.SPRUCE_SHELF.defaultBlockState().setValue(ShelfBlock.FACING, Direction.SOUTH), first, second, third);
    }

    private static Direction towardCenter(int x) {
        return x < 0 ? Direction.EAST : Direction.WEST;
    }

    private static BlockState stair(Block block, Direction facing) {
        return block.defaultBlockState().setValue(StairBlock.FACING, facing);
    }

    private static BlockState beam(BlockState log, Direction.Axis axis) {
        return log.setValue(BlockStateProperties.AXIS, axis);
    }
}
