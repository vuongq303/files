package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure.GenerationContext;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class MedievalCityPiece extends StructurePiece {
    private static final int CASTLES = 1;
    private static final int WALLS = 2;
    private static final int HOMES = 4;
    private static final int PROFESSIONS = 8;
    private static final int FORGE = 16;
    private static final int MILITARY = 32;
    private static final int WALL_SEGMENT = 8;
    private static final String DEFENSE_WALL = "kingdomsofmc.border_wall";
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private record Palette(BlockState brick, BlockState trim, BlockState road, BlockState wood,
                           BlockState roof, BlockState cloth, Block gate) {
        static Palette forProvince(String province) {
            return switch (province) {
                case "desert" -> materials(Blocks.SANDSTONE, Blocks.CUT_SANDSTONE, Blocks.SMOOTH_SANDSTONE,
                        Blocks.BIRCH_PLANKS, Blocks.TERRACOTTA, DyeColor.ORANGE, Blocks.BIRCH_FENCE_GATE);
                case "taiga" -> materials(Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.COARSE_DIRT,
                        Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS, DyeColor.GREEN, Blocks.SPRUCE_FENCE_GATE);
                case "snow" -> materials(Blocks.POLISHED_ANDESITE, Blocks.STONE_BRICKS, Blocks.STONE,
                        Blocks.SPRUCE_PLANKS, Blocks.DEEPSLATE_TILES, DyeColor.LIGHT_BLUE, Blocks.SPRUCE_FENCE_GATE);
                case "savanna" -> materials(Blocks.TERRACOTTA, Blocks.CUT_RED_SANDSTONE, Blocks.RED_SANDSTONE,
                        Blocks.ACACIA_PLANKS, Blocks.ACACIA_PLANKS, DyeColor.RED, Blocks.ACACIA_FENCE_GATE);
                case "swamp" -> materials(Blocks.MOSSY_STONE_BRICKS, Blocks.MUD_BRICKS, Blocks.DARK_OAK_PLANKS,
                        Blocks.MANGROVE_PLANKS, Blocks.DARK_OAK_PLANKS, DyeColor.PURPLE, Blocks.MANGROVE_FENCE_GATE);
                case "jungle" -> materials(Blocks.MOSSY_COBBLESTONE, Blocks.MOSSY_STONE_BRICKS, Blocks.PACKED_MUD,
                        Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_PLANKS, DyeColor.LIME, Blocks.JUNGLE_FENCE_GATE);
                default -> materials(Blocks.STONE_BRICKS, Blocks.COBBLESTONE, Blocks.COARSE_DIRT,
                        Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, DyeColor.BLUE, Blocks.OAK_FENCE_GATE);
            };
        }

        private static Palette materials(Block brick, Block trim, Block road, Block wood, Block roof, DyeColor cloth, Block gate) {
            return new Palette(brick.defaultBlockState(), trim.defaultBlockState(), road.defaultBlockState(),
                    wood.defaultBlockState(), roof.defaultBlockState(), Blocks.WOOL.pick(cloth).defaultBlockState(), gate);
        }
    }

    private final CityLayout layout;
    private final KingdomOptions.Scale scale;
    private final String province;
    private final String materialProvince;
    private final int features;
    private final int[] grades;
    private final int gradeColumns;
    private final int gradeRows;
    private final Palette palette;

    MedievalCityPiece(GenerationContext context, MedievalCityPlacement.Section section, CityLayout layout,
                       String province, KingdomOptions options) {
        super(MedievalVillageWorld.CITY_PIECE_TYPE, 0, new BoundingBox(section.x() * 16,
                context.heightAccessor().getMinY(), section.z() * 16, (section.x() + section.width()) * 16 - 1,
                context.heightAccessor().getMaxY(), (section.z() + section.depth()) * 16 - 1));
        this.layout = layout;
        scale = options.scale();
        this.province = province;
        materialProvince = options.biomeSpecificArchitecture() ? province : "plains";
        palette = Palette.forProvince(materialProvince);
        features = (options.generateCastles() ? CASTLES : 0) | (options.generateCityWalls() ? WALLS : 0)
                | (options.generateResidentialArea() ? HOMES : 0) | (options.generateProfessionBuildings() ? PROFESSIONS : 0)
                | (options.generateBlacksmith() ? FORGE : 0) | (options.generateMilitaryDistrict() ? MILITARY : 0);
        gradeColumns = samples(getBoundingBox().getXSpan());
        gradeRows = samples(getBoundingBox().getZSpan());
        grades = new int[gradeColumns * gradeRows];
        for (int row = 0; row < gradeRows; row++) {
            for (int column = 0; column < gradeColumns; column++) {
                int x = getBoundingBox().minX() + column * CityLayout.PLOT_SIZE;
                int z = getBoundingBox().minZ() + row * CityLayout.PLOT_SIZE;
                grades[row * gradeColumns + column] = height(context, x, z);
            }
        }
    }

    MedievalCityPiece(StructurePieceSerializationContext context, CompoundTag tag) {
        super(MedievalVillageWorld.CITY_PIECE_TYPE, tag);
        scale = KingdomOptions.Scale.valueOf(tag.getStringOr("Scale", "MEDIUM"));
        province = MedievalVillageWorld.normalizeProvince(tag.getStringOr("Province", "plains"));
        materialProvince = MedievalVillageWorld.normalizeProvince(tag.getStringOr("Palette", province));
        palette = Palette.forProvince(materialProvince);
        features = tag.getIntOr("Features", 0);
        layout = new CityLayout(new BlockPos(tag.getIntOr("X", 0), tag.getIntOr("Y", 64), tag.getIntOr("Z", 0)),
                tag.getIntOr("Width", scale.defaults().width()), scale);
        gradeColumns = samples(getBoundingBox().getXSpan());
        gradeRows = samples(getBoundingBox().getZSpan());
        grades = tag.getIntArray("Grades").filter(values -> values.length == gradeColumns * gradeRows)
                .orElseThrow(() -> new IllegalArgumentException("City section terrain samples are missing."));
    }

    private static int height(GenerationContext context, int x, int z) {
        return context.chunkGenerator().getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG,
                context.heightAccessor(), context.randomState()) - 1;
    }

    private static int samples(int blocks) { return (blocks + CityLayout.PLOT_SIZE - 1) / CityLayout.PLOT_SIZE + 1; }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putString("Scale", scale.name());
        tag.putString("Province", province);
        tag.putString("Palette", materialProvince);
        tag.putInt("X", layout.center().getX());
        tag.putInt("Y", layout.center().getY());
        tag.putInt("Z", layout.center().getZ());
        tag.putInt("Width", layout.width());
        tag.putInt("Features", features);
        tag.putIntArray("Grades", grades);
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
                            RandomSource random, BoundingBox clip, ChunkPos chunk, BlockPos pivot) {
        BoundingBox bounds = getBoundingBox();
        var work = new Columns(level);
        for (int z = Math.max(clip.minZ(), bounds.minZ()); z <= Math.min(clip.maxZ(), bounds.maxZ()); z++) {
            for (int x = Math.max(clip.minX(), bounds.minX()); x <= Math.min(clip.maxX(), bounds.maxX()); x++) {
                work.x = x;
                work.z = z;
                if (!perimeter(work) && !central(work)) district(work);
            }
        }
        placeMarkers(level, clip);
    }

    private int grade(int x, int z) {
        int offsetX = Math.clamp(x - getBoundingBox().minX(), 0, (gradeColumns - 1) * CityLayout.PLOT_SIZE);
        int offsetZ = Math.clamp(z - getBoundingBox().minZ(), 0, (gradeRows - 1) * CityLayout.PLOT_SIZE);
        int column = Math.min(gradeColumns - 2, offsetX / CityLayout.PLOT_SIZE);
        int row = Math.min(gradeRows - 2, offsetZ / CityLayout.PLOT_SIZE);
        int dx = offsetX - column * CityLayout.PLOT_SIZE;
        int dz = offsetZ - row * CityLayout.PLOT_SIZE;
        int i = row * gradeColumns + column;
        int north = grades[i] * (CityLayout.PLOT_SIZE - dx) + grades[i + 1] * dx;
        int south = grades[i + gradeColumns] * (CityLayout.PLOT_SIZE - dx) + grades[i + gradeColumns + 1] * dx;
        return Math.floorDiv(north * (CityLayout.PLOT_SIZE - dz) + south * dz + 512, 1024);
    }

    private boolean central(Columns c) {
        int x = c.x - layout.center().getX();
        int z = c.z - layout.center().getZ();
        int radius = layout.keepRadius();
        if (Math.abs(x) <= 22 && z >= -3 && z <= 23) {
            c.pad(layout.center().getY() - 1, palette.trim, 4);
            if (Math.abs(x + 10) <= 3 && Math.abs(z - 12) <= 3) {
                int y = layout.center().getY();
                c.put(y, Math.abs(x + 10) == 3 || Math.abs(z - 12) == 3 ? palette.brick : Blocks.WATER.defaultBlockState());
                if (x == -10 && z == 12) c.put(y + 1, palette.trim);
            }
            return true;
        }
        if (!enabled(CASTLES) || Math.abs(x) > radius || c.z < layout.northKeep() || c.z > layout.southKeep()) return false;
        int floor = layout.center().getY() - 1;
        c.pad(floor, palette.trim, 5);
        int side = Math.abs(x);
        if (side >= radius - 2 || c.z <= layout.northKeep() + 2 || c.z >= layout.southKeep() - 2) {
            boolean frontOpening = c.z >= layout.southKeep() - 2 && side <= 3;
            int height = side >= radius - 5 && (c.z <= layout.northKeep() + 5 || c.z >= layout.southKeep() - 5) ? 13 : 8;
            c.fill(floor + (frontOpening ? 5 : 1), floor + height, palette.brick);
            if ((c.x + c.z) % 2 == 0) c.put(floor + height + 1, palette.trim);
            return true;
        }
        int palaceHalf = radius - 9;
        int palaceCenter = -(radius + 9);
        int depth = radius - 2;
        int localZ = z - palaceCenter;
        if (side <= palaceHalf && Math.abs(localZ) <= depth) {
            building(c, floor, x, localZ, palaceHalf, depth, 11, true);
            if (c.z == layout.throne().getZ() - 3 && Math.abs(x) <= 2) c.put(floor + 1, Blocks.GOLD_BLOCK.defaultBlockState());
            if (x == 0 && c.z > layout.throne().getZ() - 3) c.put(floor, palette.cloth);
        }
        return true;
    }

    private void district(Columns c) {
        CityLayout.Plot plot = layout.plot(c.x, c.z);
        int dx = c.x - plot.x();
        int dz = c.z - plot.z();
        int x = Math.abs(dx);
        int z = Math.abs(dz);
        if (x >= 13 || z >= 13) {
            int y = grade(c.x, c.z);
            c.pad(y, x >= 14 || z >= 14 ? palette.road : palette.trim, 4);
            if (dx == -13 && dz == -13) {
                c.put(y + 1, palette.trim);
                c.put(y + 2, Blocks.LANTERN.defaultBlockState());
            }
            return;
        }
        int floor = grade(plot.x(), plot.z());
        var district = plot.district();
        if (!allows(district)) return;
        if (district == CityLayout.District.FARM) {
            if (x > 11 || z > 10) return;
            c.pad(floor, palette.wood, 2);
            if (x == 11 || z == 10) return;
            boolean canal = Math.floorMod(dx, 5) == 0;
            c.put(floor, canal ? Blocks.WATER.defaultBlockState()
                    : Blocks.FARMLAND.defaultBlockState().setValue(FarmlandBlock.MOISTURE, 7));
            if (!canal) c.put(floor + 1, Blocks.WHEAT.defaultBlockState());
            return;
        }
        if (district == CityLayout.District.MARKET) {
            c.pad(floor, palette.trim, 5);
            if (x == 2 || x == 10) {
                if (z == 8 || z == 2) c.fill(floor + 1, floor + 4, palette.wood);
            }
            if (x >= 2 && x <= 10 && z >= 2 && z <= 8) {
                c.put(floor + 4, palette.cloth);
                if (z == 2 && x % 2 == 1) c.put(floor + 1, Blocks.BARREL.defaultBlockState());
            }
            return;
        }
        boolean stone = district == CityLayout.District.MILITARY || district == CityLayout.District.WAREHOUSE
                || district == CityLayout.District.FORGE || district == CityLayout.District.REPAIR;
        int half = stone ? 10 : 8;
        int depth = stone ? 9 : 7;
        if (x <= half && z <= depth) {
            building(c, floor, dx, dz, half, depth, stone ? 7 : 5, stone);
            if (dx == 2 && dz == -depth + 2) c.put(floor + 1, furniture(district));
            if (dx == -2 && dz == -depth + 2 && stone) c.put(floor + 1, Blocks.BARREL.defaultBlockState());
            if ((district == CityLayout.District.RESIDENTIAL || district == CityLayout.District.MILITARY)
                    && (dx == -4 || dx == 4) && (dz == -3 || dz == -2)) {
                c.put(floor + 1, Blocks.BED.white().defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, dz == -3 ? BedPart.HEAD : BedPart.FOOT));
            }
        } else if (x <= 2 && dz > depth) c.pad(floor, palette.road, 3);
        if (dz == 11 && (dx == -3 || dx == 3)) {
            if (district == CityLayout.District.FORGE || district == CityLayout.District.REPAIR) {
                c.pad(floor, palette.trim, 3);
                c.put(floor + 1, dx < 0 ? Blocks.SMITHING_TABLE.defaultBlockState() : Blocks.ANVIL.defaultBlockState());
            } else if (district == CityLayout.District.WAREHOUSE || district == CityLayout.District.CRAFT) {
                c.pad(floor, palette.trim, 3);
                c.put(floor + 1, district == CityLayout.District.WAREHOUSE ? Blocks.BARREL.defaultBlockState()
                        : dx < 0 ? Blocks.OAK_LOG.defaultBlockState() : Blocks.STONE.defaultBlockState());
            }
        }
    }

    private void building(Columns c, int floor, int dx, int dz, int width, int depth, int height, boolean stone) {
        int x = Math.abs(dx);
        int z = Math.abs(dz);
        int roof = height + (width - x) / 3;
        c.pad(floor, palette.wood, roof + 1);
        if (x == width || z == depth) {
            boolean entrance = dz == depth && x <= (height >= 10 ? 3 : 1);
            c.fill(floor + (entrance ? 4 : 1), floor + (z == depth ? roof : height), stone ? palette.brick : palette.wood);
            if (!entrance && (x == width ? z : x) % 4 == 2) {
                c.fill(floor + 2, floor + 3, Blocks.GLASS.defaultBlockState());
            }
        }
        c.put(floor + roof + 1, palette.roof);
    }

    private static BlockState furniture(CityLayout.District district) {
        return switch (district) {
            case CRAFT -> Blocks.CRAFTING_TABLE.defaultBlockState();
            case FORGE -> Blocks.BLAST_FURNACE.defaultBlockState();
            case REPAIR -> Blocks.ANVIL.defaultBlockState();
            case MILITARY -> Blocks.GRINDSTONE.defaultBlockState();
            case RESIDENTIAL -> Blocks.COMPOSTER.defaultBlockState();
            default -> Blocks.BARREL.defaultBlockState();
        };
    }

    private boolean allows(CityLayout.District district) {
        return switch (district) {
            case RESIDENTIAL -> enabled(HOMES);
            case CRAFT, MARKET, FARM, WAREHOUSE -> enabled(PROFESSIONS);
            case FORGE, REPAIR -> enabled(FORGE);
            case MILITARY -> enabled(MILITARY);
            case PARK -> false;
        };
    }

    private boolean perimeter(Columns c) {
        if (!enabled(WALLS)) return false;
        Direction side;
        int inset;
        if (c.z <= layout.minZ() + 8) {
            side = Direction.NORTH;
            inset = c.z - layout.minZ();
        } else if (c.z >= layout.maxZ() - 8) {
            side = Direction.SOUTH;
            inset = layout.maxZ() - c.z;
        } else if (c.x <= layout.minX() + 8) {
            side = Direction.WEST;
            inset = c.x - layout.minX();
        } else if (c.x >= layout.maxX() - 8) {
            side = Direction.EAST;
            inset = layout.maxX() - c.x;
        }
        else return false;
        int along = side.getAxis() == Direction.Axis.Z ? c.x : c.z;
        int center = side.getAxis() == Direction.Axis.Z ? layout.center().getX() : layout.center().getZ();
        boolean gate = hasGate(side) && Math.abs(along - center) <= 2;
        int start = side.getAxis() == Direction.Axis.Z ? layout.minX() : layout.minZ();
        int tower = start + Math.floorDiv(along - start + 32, 64) * 64;
        if (Math.abs(along - tower) <= 3 && Math.abs(along - center) > 7) {
            watchtower(c, side, tower, along - tower, inset);
            return true;
        }
        if (inset > 1 && (!gate || inset > 6)) return false;
        int floor = wallFloor(side, gate ? center : along);
        c.pad(floor, palette.brick, 6);
        if (gate) {
            if (inset == 0) c.put(floor + 1, palette.gate.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, side).setValue(FenceGateBlock.OPEN, true));
            if (inset <= 1) c.fill(floor + 4, floor + 7, palette.trim);
        } else {
            c.fill(floor + 1, floor + 6, palette.brick);
            if (Math.floorMod(along, 2) == 0) c.put(floor + 7, palette.trim);
        }
        return true;
    }

    private void watchtower(Columns c, Direction side, int tower, int offset, int inset) {
        int floor = wallFloor(side, tower);
        c.pad(floor, palette.trim, 12);
        boolean shell = Math.abs(offset) == 3 || inset == 0 || inset == 8;
        boolean door = inset == 8 && offset == 0;
        boolean ladder = inset == 7 && offset == 1;
        if (shell) {
            c.fill(floor + (door ? 4 : 1), floor + 10, palette.brick);
            if ((offset + inset) % 2 == 0) c.put(floor + 12, palette.trim);
        }
        if (inset == 0) {
            int wall = wallFloor(side, tower + offset);
            c.fill(Math.min(floor, wall), Math.max(floor + 10, wall + 6), palette.brick);
        }
        if (ladder) c.fill(floor + 1, floor + 11, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, side));
        else c.put(floor + 11, palette.trim);
    }

    private int wallFloor(Direction side, int along) {
        boolean alongX = side.getAxis() == Direction.Axis.Z;
        int low = alongX ? layout.minX() : layout.minZ();
        int high = alongX ? layout.maxX() : layout.maxZ();
        int center = alongX ? layout.center().getX() : layout.center().getZ();
        int coord = hasGate(side) && Math.abs(along - center) <= 2 ? center
                : Math.min(high, low + Math.floorDiv(along - low, WALL_SEGMENT) * WALL_SEGMENT + WALL_SEGMENT / 2);
        return alongX ? grade(coord, side == Direction.NORTH ? layout.minZ() : layout.maxZ())
                : grade(side == Direction.WEST ? layout.minX() : layout.maxX(), coord);
    }

    private boolean hasGate(Direction side) { return side.getAxis() == Direction.Axis.Z || scale != KingdomOptions.Scale.SMALL; }
    private boolean enabled(int feature) { return (features & feature) != 0; }

    private void placeMarkers(WorldGenLevel level, BoundingBox clip) {
        BlockPos center = layout.center();
        if (clip.isInside(center)) {
            marker(level, center, MedievalVillageWorld.CENTER_TAG, CityLayout.WIDTH_TAG + layout.width(),
                    MedievalVillageWorld.BIOME_TAG + province, MedievalVillageWorld.SCALE_TAG + scale.name().toLowerCase(Locale.ROOT));
            if (enabled(CASTLES) && clip.isInside(layout.throne())) marker(level, layout.throne(), MedievalVillageWorld.KEEP_TAG);
        } else if (enabled(CASTLES) && getBoundingBox().isInside(layout.throne()) && clip.isInside(layout.throne())) {
            marker(level, layout.throne(), MedievalVillageWorld.KEEP_TAG);
        }
        BoundingBox bounds = getBoundingBox();
        int x = (bounds.minX() + bounds.maxX()) / 2;
        int z = (bounds.minZ() + bounds.maxZ()) / 2;
        var point = new BlockPos(x, grade(x, z) + 1, z);
        if (clip.isInside(point)) marker(level, point, CityLayout.SECTION_TAG, layout.siteTag(),
                CityLayout.WIDTH_TAG + layout.width(), MedievalVillageWorld.BIOME_TAG + province,
                MedievalVillageWorld.SCALE_TAG + scale.name().toLowerCase(Locale.ROOT));
        if (!enabled(WALLS)) return;
        for (var gate : layout.gates()) {
            int along = gate.outward().getAxis() == Direction.Axis.Z ? gate.x() : gate.z();
            BlockPos feet = gate.outsideWall(wallFloor(gate.outward(), along) + 1);
            if (!bounds.isInside(feet) || !clip.isInside(feet)) continue;
            var tags = new ArrayList<>(List.of("kingdomsofmc.medieval_station.gate", CityLayout.CITY_GATE_TAG,
                    CityLayout.SECTION_TAG, layout.siteTag(), CityLayout.WIDTH_TAG + layout.width(),
                    MedievalVillageWorld.BIOME_TAG + province, MedievalVillageWorld.SCALE_TAG + scale.name().toLowerCase(Locale.ROOT)));
            if (gate.outward().getAxis() == Direction.Axis.X) tags.add(CityLayout.GATE_ALONG_Z_TAG);
            marker(level, feet, tags.toArray(String[]::new));
        }
        wallMarkers(level, clip, Direction.NORTH);
        wallMarkers(level, clip, Direction.SOUTH);
        wallMarkers(level, clip, Direction.WEST);
        wallMarkers(level, clip, Direction.EAST);
    }

    private void wallMarkers(WorldGenLevel level, BoundingBox clip, Direction side) {
        boolean alongX = side.getAxis() == Direction.Axis.Z;
        int across = switch (side) {
            case NORTH -> layout.minZ();
            case SOUTH -> layout.maxZ();
            case WEST -> layout.minX();
            default -> layout.maxX();
        };
        if (alongX && (across < clip.minZ() || across > clip.maxZ())
                || !alongX && (across < clip.minX() || across > clip.maxX())) return;
        int min = alongX ? layout.minX() : layout.minZ();
        int max = alongX ? layout.maxX() : layout.maxZ();
        int clipMin = alongX ? clip.minX() : clip.minZ();
        int clipMax = alongX ? clip.maxX() : clip.maxZ();
        int center = alongX ? layout.center().getX() : layout.center().getZ();
        for (int start = Math.max(min, min + Math.floorDiv(clipMin - min, WALL_SEGMENT) * WALL_SEGMENT);
             start <= Math.min(max, clipMax); start += WALL_SEGMENT) {
            int from = start;
            int to = Math.min(max, start + WALL_SEGMENT - 1);
            if (hasGate(side)) {
                if (from < center && to >= center - 2) to = center - 3;
                if (from >= center && from <= center + 2) from = center + 3;
            }
            if (from > to) continue;
            int y = wallFloor(side, from) + 1;
            BlockPos pos = alongX ? new BlockPos(from, y, across) : new BlockPos(across, y, from);
            if (getBoundingBox().isInside(pos) && clip.isInside(pos)) marker(level, pos, DEFENSE_WALL,
                    DEFENSE_WALL + ".span." + (alongX ? "east" : "south") + "." + (to - from + 1) + ".6");
        }
        int firstTower = min + Math.max(0, Math.floorDiv(clipMin - min + 3, 64)) * 64;
        for (int tower = firstTower; tower <= Math.min(max + 3, clipMax + 3); tower += 64) {
            if (Math.abs(tower - center) <= 10) continue;
            int from = Math.max(min, tower - 3);
            int to = Math.min(max, tower + 3);
            int y = wallFloor(side, tower) + 1;
            BlockPos pos = alongX ? new BlockPos(from, y, across) : new BlockPos(across, y, from);
            if (getBoundingBox().isInside(pos) && clip.isInside(pos)) marker(level, pos, DEFENSE_WALL,
                    DEFENSE_WALL + ".span." + (alongX ? "east" : "south") + "." + (to - from + 1) + ".10");
        }
    }

    private static void marker(WorldGenLevel level, BlockPos point, String... tags) {
        var marker = EntityTypes.MARKER.create(level.getLevel(), EntitySpawnReason.STRUCTURE);
        if (marker == null) return;
        marker.snapTo(Vec3.atBottomCenterOf(point));
        for (String tag : tags) marker.addTag(tag);
        level.addFreshEntity(marker);
    }

    private final class Columns {
        final WorldGenLevel level;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int x;
        int z;

        Columns(WorldGenLevel level) { this.level = level; }

        void put(int y, BlockState material) {
            if (level.isInsideBuildHeight(y)) level.setBlock(cursor.set(x, y, z), material, Block.UPDATE_CLIENTS);
        }

        void fill(int bottom, int top, BlockState material) {
            for (int y = bottom; y <= top; y++) put(y, material);
        }

        void pad(int floor, BlockState surface, int clearance) {
            put(floor, surface);
            for (int y = floor - 1; y >= Math.max(level.getMinY(), floor - 12); y--) {
                cursor.set(x, y, z);
                BlockState state = level.getBlockState(cursor);
                if (state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(level, cursor)) break;
                put(y, palette.trim);
            }
            for (int y = floor + 1; y <= floor + clearance; y++) {
                if (!level.getBlockState(cursor.set(x, y, z)).isAir()) put(y, AIR);
            }
        }
    }
}
