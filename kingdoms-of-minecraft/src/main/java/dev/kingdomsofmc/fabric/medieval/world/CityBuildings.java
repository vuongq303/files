package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.CityLayout.Job;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.Locale;

/** Building columns are written through the clipping and loot helpers of the active city section. */
final class CityBuildings {
    private static final int MAX_INTERIOR = 12;
    private static final int[] HOUSE_HALF_WIDTHS = {2, 3, 3, 4};
    private static final int[] HOUSE_HALF_DEPTHS = {3, 4, 5, 5};
    private static final int STAND_Z = 12;
    private static final int WORKSTATION_Z = 9;
    private static final int PROFESSION_HOUSE_VERSION = 2;
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState BARREL = Blocks.BARREL.defaultBlockState();
    private static final BlockState CHEST = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);

    private enum Style {
        PLAINS(Blocks.STRIPPED_OAK_LOG, Blocks.OAK_DOOR, Blocks.OAK_FENCE, Blocks.SPRUCE_STAIRS,
                Blocks.SPRUCE_SLAB, DyeColor.BLUE, false),
        DESERT(Blocks.CUT_SANDSTONE, Blocks.BIRCH_DOOR, Blocks.BIRCH_FENCE, Blocks.SANDSTONE_STAIRS,
                Blocks.SANDSTONE_SLAB, DyeColor.YELLOW, true),
        SAVANNA(Blocks.STRIPPED_ACACIA_LOG, Blocks.ACACIA_DOOR, Blocks.ACACIA_FENCE, Blocks.ACACIA_STAIRS,
                Blocks.ACACIA_SLAB, DyeColor.ORANGE, true),
        TAIGA(Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_DOOR, Blocks.SPRUCE_FENCE, Blocks.DARK_OAK_STAIRS,
                Blocks.DARK_OAK_SLAB, DyeColor.GREEN, false),
        SNOW(Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_DOOR, Blocks.SPRUCE_FENCE, Blocks.DEEPSLATE_TILE_STAIRS,
                Blocks.DEEPSLATE_TILE_SLAB, DyeColor.LIGHT_BLUE, false),
        SWAMP(Blocks.STRIPPED_MANGROVE_LOG, Blocks.MANGROVE_DOOR, Blocks.MANGROVE_FENCE, Blocks.DARK_OAK_STAIRS,
                Blocks.DARK_OAK_SLAB, DyeColor.PURPLE, false),
        JUNGLE(Blocks.STRIPPED_JUNGLE_LOG, Blocks.JUNGLE_DOOR, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_STAIRS,
                Blocks.JUNGLE_SLAB, DyeColor.LIME, false);

        final BlockState beam;
        final BlockState door;
        final BlockState fence;
        final BlockState stair;
        final BlockState slab;
        final DyeColor bedding;
        final boolean flatRoof;

        Style(Block beam, Block door, Block fence, Block stair, Block slab, DyeColor bedding, boolean flatRoof) {
            this.beam = beam.defaultBlockState();
            this.door = door.defaultBlockState();
            this.fence = fence.defaultBlockState();
            this.stair = stair.defaultBlockState();
            this.slab = slab.defaultBlockState();
            this.bedding = bedding;
            this.flatRoof = flatRoof;
        }

        static Style fromProvince(String province) {
            return switch (province) {
                case "desert" -> DESERT;
                case "savanna" -> SAVANNA;
                case "taiga" -> TAIGA;
                case "snow" -> SNOW;
                case "swamp" -> SWAMP;
                case "jungle" -> JUNGLE;
                default -> PLAINS;
            };
        }
    }

    private CityBuildings() {}

    static void place(BuildColumns c, CityLayout layout, CityLayout.Plot plot, Palette m, int floor) {
        int x = c.x - plot.x();
        int z = c.z - plot.z();
        if (layout.houseVersion() >= PROFESSION_HOUSE_VERSION && plot.job() != Job.NONE) {
            trade(c, plot, m, floor, x, z);
            return;
        }
        if (plot.compact()) {
            compact(c, plot, m, Style.fromProvince(m.province()), floor, x, z);
            return;
        }
        if (Math.abs(x) > MAX_INTERIOR || Math.abs(z) > MAX_INTERIOR) return;
        Style style = Style.fromProvince(m.province());
        int tileX = Math.floorDiv(plot.x(), CityLayout.PLOT_SIZE);
        int tileZ = Math.floorDiv(plot.z(), CityLayout.PLOT_SIZE);
        int plotVariant = Math.floorMod(tileX * 19 ^ tileZ * 23 ^ Math.floorDiv(layout.center().getX(), 16), 4);
        switch (plot.district()) {
            case RESIDENTIAL -> residential(c, m, style, floor, x, z, plotVariant);
            case FARM -> farm(c, m, style, floor, x, z, plot.job());
            case MARKET -> market(c, m, style, floor, x, z, plot.job());
            case CRAFT -> workshop(c, m, style, floor, x, z, plot.job());
            case WAREHOUSE -> warehouse(c, m, style, floor, x, z, plot.job());
            case FORGE -> forge(c, m, style, floor, x, z, plot.job(), false);
            case REPAIR -> forge(c, m, style, floor, x, z, plot.job(), true);
            case MILITARY -> barracks(c, m, style, floor, x, z);
            case PARK -> { }
        }
    }

    private static void trade(BuildColumns c, CityLayout.Plot plot, Palette m, int floor, int x, int z) {
        int frontage = plot.compact() ? 0 : WORKSTATION_Z - 3;
        int localZ = z - frontage;
        if (Math.abs(x) > 4 || localZ < -4 || localZ > 4) {
            if (plot.compact() || localZ < 5 || z > STAND_Z) return;
            if (Math.abs(x) <= 1) c.tradePad(floor, m.road(), true);
            if (localZ == 5 && Math.abs(x) == 3) {
                if (plot.job() == Job.CARPENTER && x < 0) {
                    c.tradePad(floor, m.trim(), true);
                    c.put(floor + 1, Blocks.OAK_LOG.defaultBlockState());
                } else if (plot.job() == Job.MINER && x > 0) {
                    c.tradePad(floor, m.trim(), true);
                    c.put(floor + 1, Blocks.STONE.defaultBlockState());
                }
            }
            return;
        }
        c.tradePad(floor, x == 0 ? m.road() : m.trim(), !plot.compact());
        Job job = plot.job();
        // Keep the recorded work post open to the sky for the population heightmap lookup.
        if (x == 0 && localZ >= 3) {
            if (localZ == 3) c.put(floor + 1, workplace(job));
            return;
        }
        switch (job) {
            case FARMER, FISHERMAN, SHEPHERD, RANCHER, BUTCHER, COOK, HUNTER, MERCHANT ->
                    CityTradeYards.place(c, m, job, floor, x, localZ);
            default -> CityWorkshops.place(c, m, job, floor, x, localZ);
        }
        if (x == -3 && localZ == 1) c.loot(floor + 1, CHEST, loot(job, "city_workshop"));
        if (x == -4 && localZ == 3) c.put(floor + 1, LANTERN);
    }

    private static void compact(BuildColumns c, CityLayout.Plot plot, Palette m, Style style, int floor, int x, int z) {
        if (Math.abs(x) > 4 || z < -5 || z > 4) return;
        var job = plot.job();
        c.pad(floor, x == 0 ? m.road() : m.trim(), 5);
        if (plot.district() == CityLayout.District.FARM) {
            compactFarm(c, job, style, m, floor, x, z);
        } else if (plot.district() == CityLayout.District.MARKET) {
            if (Math.abs(x) >= 1 && Math.abs(x) <= 4 && z >= -4 && z <= 0) {
                c.put(floor + 4, ((x + z) & 1) == 0 ? m.cloth() : Blocks.WOOL.white().defaultBlockState());
                if (Math.abs(x) == 4 && (z == -4 || z == 0)) c.fill(floor + 1, floor + 3, style.beam);
                if (Math.abs(x) == 2 && z == -2) c.loot(floor + 1, BARREL, loot(job, "city_market"));
            }
        } else if (plot.district() != CityLayout.District.PARK) {
            boolean quarters = plot.district() == CityLayout.District.RESIDENTIAL || plot.district() == CityLayout.District.MILITARY;
            if (Math.abs(x) <= 3 && z >= -4 && z <= 2) {
                shell(c, m, style, floor, x, z + 1, 3, 3, 4,
                        plot.district() != CityLayout.District.RESIDENTIAL, true);
                if (quarters) {
                    if (Math.abs(x) == 2) {
                        bed(c, style, floor, z, -3);
                        bed(c, style, floor, z, 0);
                    }
                    if (x == -1 && z == -3) c.loot(floor + 1, CHEST,
                            plot.district() == CityLayout.District.MILITARY ? "city_barracks" : "city_home");
                } else if (plot.district() == CityLayout.District.WAREHOUSE) {
                    if (Math.abs(x) == 2 && z >= -3 && z <= -1) c.loot(floor + 1, BARREL, loot(job, "city_warehouse"));
                } else {
                    if (x == -2 && z == -3) c.loot(floor + 1, CHEST, loot(job, "city_workshop"));
                    if (x == 2 && z == -3) c.put(floor + 1, prop(job));
                }
                if (x == 1 && z == 0) c.put(floor + 1, LANTERN);
            }
            if (plot.district() == CityLayout.District.MILITARY && Math.abs(x) == 3 && z == 3) {
                c.put(floor + 1, style.beam);
                c.put(floor + 2, Blocks.TARGET.defaultBlockState());
            }
            if (plot.district() == CityLayout.District.FORGE || plot.district() == CityLayout.District.REPAIR) {
                if (x == -2 && z == 3) c.put(floor + 1, Blocks.ANVIL.defaultBlockState());
                if (x == 2 && z == 3) c.put(floor + 1, Blocks.WATER_CAULDRON.defaultBlockState());
                if (plot.district() == CityLayout.District.REPAIR && z >= 2 && Math.abs(x) <= 3) {
                    c.put(floor + 5, m.roof());
                    if (Math.abs(x) == 3 && z == 4) c.fill(floor + 1, floor + 4, style.beam);
                }
            }
        }
        if (x == 0 && z == 3 && job != Job.NONE) c.put(floor + 1, workplace(job));
        if (x == -4 && z == 3) c.put(floor + 1, LANTERN);
    }

    private static void compactFarm(BuildColumns c, Job job, Style style, Palette m, int floor, int x, int z) {
        if (Math.abs(x) > 3 || z < -4 || z > 1) return;
        if (job == Job.FISHERMAN) {
            if (Math.abs(x) <= 2 && z >= -3 && z <= 0) {
                c.put(floor - 2, m.brick());
                c.fill(floor - 1, floor, Blocks.WATER.defaultBlockState());
            }
            return;
        }
        if (job == Job.RANCHER || job == Job.SHEPHERD) {
            c.put(floor, Blocks.GRASS_BLOCK.defaultBlockState());
            boolean end = z == -4 || z == 1;
            boolean side = Math.abs(x) == 3;
            if (x == 0 && z == 1) {
                c.put(floor + 1, m.gate().defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH));
            } else if (end || side) {
                c.put(floor + 1, style.fence.setValue(BlockStateProperties.NORTH, side && z > -4)
                        .setValue(BlockStateProperties.SOUTH, side && z < 1)
                        .setValue(BlockStateProperties.WEST, end && x > -3)
                        .setValue(BlockStateProperties.EAST, end && x < 3));
            } else if (x == -2 && z == -3) c.put(floor + 1, Blocks.HAY_BLOCK.defaultBlockState());
            return;
        }
        if (x == 0 && z >= -4 && z <= 0) {
            c.put(floor - 1, m.brick());
            c.put(floor, Blocks.WATER.defaultBlockState());
        } else if (x != 0 && z >= -4 && z <= 0) {
            c.put(floor, Blocks.FARMLAND.defaultBlockState().setValue(FarmlandBlock.MOISTURE, 7));
            var crop = (CropBlock) (x < 0 ? Blocks.WHEAT : Blocks.CARROTS);
            c.put(floor + 1, crop.getStateForAge(crop.getMaxAge()));
        }
    }

    private static void residential(BuildColumns c, Palette m, Style style, int floor, int x, int z, int variant) {
        if (Math.abs(x) <= 1 || z == 0 || z == STAND_Z) {
            c.pad(floor, m.road(), 3);
            if (Math.abs(x) == 2 && z == 0) c.put(floor + 1, LANTERN);
            return;
        }
        int quadrant = (x < 0 ? 0 : 1) + (z < 0 ? 0 : 2);
        int shape = (variant + quadrant) % HOUSE_HALF_WIDTHS.length;
        int width = HOUSE_HALF_WIDTHS[shape];
        int depth = HOUSE_HALF_DEPTHS[shape];
        int localX = x - (x < 0 ? -6 : 6);
        int localZ = z - (z < 0 ? -6 : 6);
        if (Math.abs(localX) > width || Math.abs(localZ) > depth) {
            if (Math.abs(localX) <= 1 && localZ > depth) c.pad(floor, m.trim(), 3);
            return;
        }
        shell(c, m, style, floor, localX, localZ, width, depth, shape >= 2 ? 4 : 3, false, true);
        if (Math.abs(localX) == width || Math.abs(localZ) == depth) return;
        if (localX == -width + 1) bed(c, style, floor, localZ, -depth + 1);
        if (width >= 3 && localX == width - 1) bed(c, style, floor, localZ, -depth + 1);
        if (width >= 3 && localX == 0 && localZ <= -2) c.fill(floor + 1, floor + 3, m.wood());
        if (localX == width - 1 && localZ == depth - 1) c.loot(floor + 1, CHEST, "city_home");
        if (localX == -width + 1 && localZ == depth - 1) c.put(floor + 1, LANTERN);
        if (localX == 1 && localZ == 0) c.put(floor + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
        if (localX == 0 && localZ >= 0 && localZ <= 1) c.put(floor + 1, Blocks.CARPET.pick(style.bedding).defaultBlockState());
        if (localX == width - 1 && localZ == (width >= 3 ? -1 : -2)) {
            c.put(floor + 1, Blocks.FURNACE.defaultBlockState());
            if (width >= 3 && shape % 2 == 0) chimney(c, m, floor, width, localX, 4);
        }
    }

    private static void workshop(BuildColumns c, Palette m, Style style, int floor, int x, int z, Job job) {
        if (Math.abs(x) <= 4 && z >= -8 && z <= 2) {
            int localZ = z + 3;
            shell(c, m, style, floor, x, localZ, 4, 5, 4, false, true);
            if (x == -2 && z == -6) c.loot(floor + 1, CHEST, loot(job, "city_workshop"));
            if (x == 2 && z == -6) {
                c.put(floor + 1, job == Job.CARPENTER ? Blocks.CRAFTING_TABLE.defaultBlockState() : prop(job));
            }
            if (x == 3 && z >= -5 && z <= -3) {
                if (job == Job.LIBRARIAN || job == Job.CARTOGRAPHER || job == Job.CLERIC || job == Job.HEALER) {
                    c.fill(floor + 1, floor + 2, Blocks.BOOKSHELF.defaultBlockState());
                } else if (z == -5 || z == -3) c.put(floor + 1, prop(job));
            }
            if (x == -3 && z == 1) c.put(floor + 1, LANTERN);
            return;
        }
        if (Math.abs(x) <= 8 && z >= 3) courtyard(c, m, style, floor, x, z, job);
        if ((x == -3 || x == 3) && z == 11) {
            BlockState timber = style == Style.DESERT ? Blocks.BIRCH_LOG.defaultBlockState() : style.beam;
            c.put(floor + 1, x < 0 ? timber : Blocks.STONE.defaultBlockState());
        }
    }

    private static void warehouse(BuildColumns c, Palette m, Style style, int floor, int x, int z, Job job) {
        if (Math.abs(x) <= 4 && z >= -8 && z <= 2) {
            shell(c, m, style, floor, x, z + 3, 4, 5, 5, true, false);
            if (Math.abs(x) == 3 && z >= -6 && z <= 0 && z % 2 == 0) {
                c.loot(floor + 1, BARREL, "city_warehouse");
                if (z != 0) c.put(floor + 2, BARREL);
            }
            if (x == -2 && z == 1) c.put(floor + 1, LANTERN);
            return;
        }
        if (Math.abs(x) <= 8 && z >= 3) courtyard(c, m, style, floor, x, z, job);
        if ((x == -3 || x == 3) && z == 11) c.loot(floor + 1, BARREL, loot(job, "city_warehouse"));
    }

    private static void forge(BuildColumns c, Palette m, Style style, int floor, int x, int z, Job job, boolean repair) {
        if (Math.abs(x) <= 4 && z >= -8 && z <= 2) {
            shell(c, m, style, floor, x, z + 3, 4, 5, 5, true, true);
            if (x == -2 && z == -6) c.loot(floor + 1, CHEST, repair ? "city_repair" : loot(job, "city_forge"));
            if (x == 3 && z == -6) {
                c.put(floor + 1, Blocks.BLAST_FURNACE.defaultBlockState());
                chimney(c, m, floor, 4, x, 5);
            }
            if (x == -3 && z == 1) c.put(floor + 1, LANTERN);
            return;
        }
        if (Math.abs(x) > 9 || z < 3) return;
        courtyard(c, m, style, floor, x, z, job == Job.NONE ? Job.SMITH : job);
        if ((x == -3 || x == 3) && z == 11) {
            c.put(floor + 1, x < 0 ? Blocks.SMITHING_TABLE.defaultBlockState() : Blocks.ANVIL.defaultBlockState());
        }
        if (x == 7 && z == 7) c.put(floor + 1, Blocks.WATER_CAULDRON.defaultBlockState());
        if (x == -7 && z == 7) c.loot(floor + 1, BARREL, repair ? "city_repair" : "city_forge");
        if (repair && Math.abs(x) <= 8 && z >= 4 && z <= 8) {
            if (Math.abs(x) == 8 && (z == 4 || z == 8)) c.fill(floor + 1, floor + 5, style.beam);
            c.put(floor + 5, (z == 4 || z == 8) ? style.slab : m.roof());
        }
    }

    private static void courtyard(BuildColumns c, Palette m, Style style, int floor, int x, int z, Job job) {
        c.pad(floor, Math.abs(x) <= 2 ? m.road() : m.trim(), 5);
        if ((x == -7 || x == 7) && z == 10) {
            c.put(floor + 1, style.fence);
            c.put(floor + 2, LANTERN);
        }
        if (x == 0 && z == WORKSTATION_Z && job != Job.NONE) c.put(floor + 1, workplace(job));
    }

    private static void farm(BuildColumns c, Palette m, Style style, int floor, int x, int z, Job job) {
        if (x >= 5 && x <= 9 && z >= -11 && z <= -5) {
            shell(c, m, style, floor, x - 7, z + 8, 2, 3, 3, false, true);
            if (x == 6 && z == -9) c.loot(floor + 1, CHEST, loot(job, "city_farm"));
            if (x == 8 && z == -6) c.put(floor + 1, LANTERN);
            return;
        }
        if (Math.abs(x) <= 10 && z <= -4 && job == Job.FISHERMAN && x < -2) {
            pond(c, m, floor, x, z);
            return;
        }
        if (x >= -11 && x <= -3 && z >= -11 && z <= -4 && (job == Job.RANCHER || job == Job.SHEPHERD)) {
            pen(c, m, style, floor, x, z);
            return;
        }
        if (Math.abs(x) > 11 || z < -8) return;
        if (Math.abs(x) <= 2 || z >= 11 || z == -8 || Math.abs(x) == 11) {
            c.pad(floor, m.road(), 3);
            if (x == 0 && z == WORKSTATION_Z) c.put(floor + 1, workplace(job == Job.NONE ? Job.FARMER : job));
            if ((x == -3 || x == 3) && z == 11) c.loot(floor + 1, BARREL, "city_farm");
            return;
        }
        c.pad(floor, m.wood(), 2);
        boolean canal = (Math.abs(x) == 5 || Math.abs(x) == 9) && z < 10;
        if (canal) {
            c.put(floor, Blocks.WATER.defaultBlockState());
        } else {
            c.put(floor, Blocks.FARMLAND.defaultBlockState().setValue(FarmlandBlock.MOISTURE, 7));
            Block plant = z >= 6 ? Blocks.WHEAT : switch (Math.floorMod(x, 4)) {
                case 1 -> Blocks.CARROTS;
                case 2 -> Blocks.POTATOES;
                case 3 -> Blocks.BEETROOTS;
                default -> Blocks.WHEAT;
            };
            CropBlock crop = (CropBlock) plant;
            c.put(floor + 1, crop.getStateForAge((x + 2 * z) % 4 == 0 ? crop.getMaxAge() : crop.getMaxAge() - 1));
        }
    }

    private static void pond(BuildColumns c, Palette m, int floor, int x, int z) {
        boolean shore = x == -10 || x == -3 || z == -12 || z == -4;
        c.pad(floor, m.trim(), 3);
        if (shore) {
            if (x == -3 && z == -6) c.put(floor + 1, LANTERN);
        } else {
            c.put(floor - 1, m.brick());
            c.put(floor, Blocks.WATER.defaultBlockState());
        }
    }

    private static void pen(BuildColumns c, Palette m, Style style, int floor, int x, int z) {
        boolean across = z == -11 || z == -4;
        boolean down = x == -11 || x == -3;
        c.pad(floor, across || down ? m.trim() : Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        if (x == -7 && z == -4) {
            c.put(floor + 1, m.gate().defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH));
            return;
        }
        if (across || down) c.put(floor + 1, style.fence
                .setValue(BlockStateProperties.NORTH, down && z > -11).setValue(BlockStateProperties.SOUTH, down && z < -4)
                .setValue(BlockStateProperties.WEST, across && x > -11).setValue(BlockStateProperties.EAST, across && x < -3));
        if (x == -9 && z == -8) c.put(floor + 1, Blocks.HAY_BLOCK.defaultBlockState());
    }

    private static void market(BuildColumns c, Palette m, Style style, int floor, int x, int z, Job job) {
        c.pad(floor, Math.abs(x) <= 2 || Math.abs(z) <= 2 || z >= 11 ? m.road() : m.trim(), 5);
        if (x == 0 && z == WORKSTATION_Z) c.put(floor + 1, workplace(job == Job.NONE ? Job.MERCHANT : job));
        int stallX = Math.abs(x) - 7;
        int stallZ = Math.abs(z) - 6;
        if (Math.abs(stallX) > 3 || Math.abs(stallZ) > 3) return;
        if (Math.abs(stallX) == 3 && Math.abs(stallZ) == 3) c.fill(floor + 1, floor + 4, style.beam);
        c.put(floor + 4, (x + z) % 3 == 0 ? Blocks.WOOL.white().defaultBlockState() : m.cloth());
        if (stallZ == 2 && Math.abs(stallX) <= 2) c.put(floor + 1, m.wood());
        if (stallZ == -2 && stallX == 2) c.loot(floor + 1, BARREL, loot(job, "city_market"));
        if (stallZ == -2 && stallX == -2) c.put(floor + 1, LANTERN);
    }

    private static void barracks(BuildColumns c, Palette m, Style style, int floor, int x, int z) {
        if (Math.abs(x) <= 4 && z >= -8 && z <= 2) {
            shell(c, m, style, floor, x, z + 3, 4, 5, 5, true, false);
            if (Math.abs(x) == 3 || Math.abs(x) == 1) bed(c, style, floor, z, -7);
            if (x == -3 && z == -3) c.loot(floor + 1, CHEST, "city_barracks");
            if (x == 3 && z == -3) c.put(floor + 1, Blocks.GRINDSTONE.defaultBlockState());
            if (Math.abs(x) == 2 && z == 1) c.put(floor + 1, LANTERN);
            return;
        }
        if (Math.abs(x) <= 8 && z >= 3) courtyard(c, m, style, floor, x, z, Job.NONE);
        if (Math.abs(x) == 5 && (z == 6 || z == 9)) {
            c.fill(floor + 1, floor + 2, style.beam);
            c.put(floor + 3, Blocks.TARGET.defaultBlockState());
        }
    }

    private static void shell(BuildColumns c, Palette m, Style style, int floor, int x, int z,
                              int width, int depth, int height, boolean brick, boolean doors) {
        int side = Math.abs(x);
        int end = Math.abs(z);
        int roof = roofY(floor, style, width, x, height);
        c.pad(floor, side == width || end == depth ? m.trim() : m.wood(), roof - floor + 2);
        boolean doorway = z == depth && x == 0;
        if (side == width || end == depth) {
            if (doorway) {
                if (doors) {
                    BlockState state = style.door.setValue(DoorBlock.FACING, Direction.SOUTH);
                    c.put(floor + 1, state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
                    c.put(floor + 2, state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
                }
                c.fill(floor + 3, roof - 1, m.trim());
            } else {
                BlockState wall = side == width && end == depth ? style.beam : brick ? m.brick() : m.wood();
                c.fill(floor + 1, end == depth ? roof - 1 : floor + height, wall);
                if (side == width && (z == -2 || z == 2) || end == depth && (x == -1 || x == 1)) {
                    c.put(floor + 2, Blocks.GLASS_PANE.defaultBlockState());
                }
            }
        }
        if (style.flatRoof) {
            c.put(roof, m.roof());
            if (side == width || end == depth) c.put(roof + 1, style.slab);
        } else if (x == 0) {
            c.put(roof, style.slab);
        } else {
            c.put(roof, style.stair.setValue(StairBlock.FACING, x < 0 ? Direction.EAST : Direction.WEST));
        }
    }

    private static int roofY(int floor, Style style, int width, int x, int height) {
        return floor + height + 1 + (style.flatRoof ? 0 : width - Math.abs(x));
    }

    private static void chimney(BuildColumns c, Palette m, int floor, int width, int x, int height) {
        int roof = roofY(floor, Style.fromProvince(m.province()), width, x, height);
        c.fill(floor + 2, roof + 1, m.brick());
        c.put(roof + 2, Blocks.CAMPFIRE.defaultBlockState());
    }

    private static void bed(BuildColumns c, Style style, int floor, int z, int head) {
        if (z == head || z == head + 1) c.put(floor + 1, Blocks.BED.pick(style.bedding).defaultBlockState()
                .setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, z == head ? BedPart.HEAD : BedPart.FOOT));
    }

    static BlockState workplace(Job job) {
        return (switch (job) {
            case FARMER -> Blocks.COMPOSTER;
            case FISHERMAN, PORTER, STOREKEEPER -> Blocks.BARREL;
            case SHEPHERD, RANCHER -> Blocks.LOOM;
            case BUTCHER, COOK -> Blocks.SMOKER;
            case LEATHERWORKER -> Blocks.CAULDRON;
            case ARMORER, MINER -> Blocks.BLAST_FURNACE;
            case TOOLSMITH, SMITH -> Blocks.SMITHING_TABLE;
            case WEAPONSMITH -> Blocks.GRINDSTONE;
            case MASON, BUILDER -> Blocks.STONECUTTER;
            case CARTOGRAPHER, MERCHANT -> Blocks.CARTOGRAPHY_TABLE;
            case CLERIC, HEALER -> Blocks.BREWING_STAND;
            case LIBRARIAN -> Blocks.LECTERN;
            case FLETCHER, HUNTER, CARPENTER -> Blocks.FLETCHING_TABLE;
            case NONE -> Blocks.CRAFTING_TABLE;
        }).defaultBlockState();
    }

    private static BlockState prop(Job job) {
        return (switch (job) {
            case ARMORER, WEAPONSMITH, TOOLSMITH, SMITH, MINER -> Blocks.ANVIL;
            case LIBRARIAN, CARTOGRAPHER, CLERIC, HEALER -> Blocks.BOOKSHELF;
            case FARMER, RANCHER, SHEPHERD -> Blocks.HAY_BLOCK;
            case BUTCHER, COOK, FISHERMAN -> Blocks.SMOKER;
            case LEATHERWORKER -> Blocks.WATER_CAULDRON;
            case CARPENTER, HUNTER, FLETCHER -> Blocks.OAK_LOG;
            case BUILDER, MASON -> Blocks.TUFF_BRICKS;
            default -> Blocks.BARREL;
        }).defaultBlockState();
    }

    private static String loot(Job job, String fallback) {
        return job == Job.NONE ? fallback : "city_" + job.name().toLowerCase(Locale.ROOT);
    }
}
