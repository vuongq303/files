package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** Deterministic fortification columns, routes and evidence markers shared by generated city sections. */
public final class CityFortifications {
    public static final String GRAND_GATE_TAG = "kingdomsofmc.medieval_station.gate.grand";
    public static final String PORTCULLIS_GATE_TAG = "kingdomsofmc.medieval_station.gate.portcullis";
    public static final int GATE_WIDTH = 11;
    public static final int GATE_CLEARANCE = 12;
    public static final int PORTCULLIS_HEIGHT = 6;
    public static final int PORTCULLIS_LIFT = 7;
    public static final int WALL_HEIGHT = 13;
    static final int FENCE_GATEHOUSE = 1;
    static final int PORTCULLIS_GATEHOUSE = 2;
    private static final int THICKNESS = 6;
    private static final int TOWER_RADIUS = 6;
    private static final int TOWER_DEPTH = 12;
    private static final int CORNER_DEPTH = 17;
    private static final int GATEHOUSE_RADIUS = 16;
    private static final int GATEHOUSE_DEPTH = 16;
    private static final int[] GATE_ARCH_RISE = {20, 20, 19, 19, 18, 17, 15};
    private static final int[] BRIDGE_ARCH_RISE = {12, 12, 11, 10, 9, 8};
    private static final int TOWER_ROOF = 23;
    private static final int GATE_EAVES = 28;
    private static final int SWEEP_TOP = PORTCULLIS_HEIGHT + PORTCULLIS_LIFT;
    private static final int WALL_MARKER_SPAN = 8;
    private static final int LIGHT_INTERVAL = 8;
    private static final int PATROL_INSET = 2;
    private static final int PATROL_STEP = 8;
    private static final int MIDDLE_LANDING = 6;
    private static final int STAIR_RUN = WALL_HEIGHT + 1;
    private static final int NONE = Integer.MIN_VALUE;
    private static final String DEFENSE_WALL = "kingdomsofmc.border_wall";
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState HANGING_LANTERN = LANTERN.setValue(LanternBlock.HANGING, true);
    private static final BlockState DARK_MASONRY = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    private static final BlockState ROOF_TILE = Blocks.DEEPSLATE_TILES.defaultBlockState();
    private static final BlockState SLIT_LINTEL = Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState()
            .setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP);
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.EAST,
            Direction.SOUTH, Direction.WEST);

    @FunctionalInterface
    interface MarkerSink {
        void accept(BlockPos position, String... tags);
    }

    private record Edge(Direction face, int along, int inset) {
        boolean alongX() { return face.getAxis() == Direction.Axis.Z; }

        Direction increase() { return alongX() ? Direction.EAST : Direction.SOUTH; }
    }

    private CityFortifications() {}

    public static int floor(CityLayout layout) {
        return layout.center().getY() - 1;
    }

    public static int wallWalkY(CityLayout layout) {
        return floor(layout) + WALL_HEIGHT + 1;
    }

    static boolean place(BuildColumns column, CityLayout layout, Palette material, int gatehouseVersion) {
        int west = column.x - layout.minX();
        int east = layout.maxX() - column.x;
        int north = column.z - layout.minZ();
        int south = layout.maxZ() - column.z;
        int inset = Math.min(Math.min(west, east), Math.min(north, south));
        if (inset < 0 || inset > CORNER_DEPTH) return false;
        int floor = floor(layout);
        int cornerX = Math.min(west, east);
        int cornerZ = Math.min(north, south);
        if (cornerX <= CORNER_DEPTH && cornerZ <= CORNER_DEPTH) {
            corner(column, material, floor, cornerX, cornerZ, west < east ? Direction.EAST : Direction.WEST);
            return true;
        }

        Edge edge = inset == north ? new Edge(Direction.NORTH, column.x, inset)
                : inset == east ? new Edge(Direction.EAST, column.z, inset)
                : inset == south ? new Edge(Direction.SOUTH, column.x, inset)
                : new Edge(Direction.WEST, column.z, inset);
        var gate = gate(layout, edge.face());
        int gateOffset = gate == null ? NONE : edge.along() - along(gate);
        if (gateOffset != NONE && Math.abs(gateOffset) <= GATEHOUSE_RADIUS && inset <= GATEHOUSE_DEPTH) {
            gatehouse(column, edge, material, floor, gateOffset, gatehouseVersion >= PORTCULLIS_GATEHOUSE);
            return true;
        }
        int tower = nearestTower(layout, edge.face(), edge.along());
        int offset = edge.along() - tower;
        if (insideTower(layout, edge.face(), tower) && Math.abs(offset) <= TOWER_RADIUS && inset <= TOWER_DEPTH) {
            watchtower(column, edge, material, floor, offset);
            return true;
        }
        if (inset > 10) return false;

        int stair = stairNear(layout, edge.face(), edge.along());
        wall(column, edge, material, floor, stair);
        return true;
    }

    private static void wall(BuildColumns column, Edge edge, Palette material, int floor, int stair) {
        int inset = edge.inset();
        boolean landing = stair != NONE && Math.abs(edge.along() - stair) <= 1;
        pad(column, material, floor, inset < THICKNESS ? material.trim() : material.road(), WALL_HEIGHT + 3);
        if (inset < THICKNESS) {
            column.fill(floor + 1, floor + WALL_HEIGHT, material.brick());
            rails(column, edge, material, floor, landing);
        }
        if (inset >= THICKNESS && inset <= THICKNESS + 2 && stair != NONE) {
            int fromLanding = edge.along() - stair;
            if (fromLanding == -1) column.fill(floor + 1, floor + WALL_HEIGHT, material.trim());
            if (fromLanding == MIDDLE_LANDING) column.fill(floor + 1, floor + WALL_HEIGHT - MIDDLE_LANDING, material.trim());
            else if (fromLanding >= 0 && fromLanding < STAIR_RUN) {
                int rise = rise(fromLanding);
                column.fill(floor + 1, floor + rise - 1, material.brick());
                column.put(floor + rise, stairs(material, edge.increase().getOpposite()));
            }
        }
        if (inset == THICKNESS + 3 && stair != NONE) {
            int fromLanding = edge.along() - stair;
            if (fromLanding >= 0 && fromLanding < STAIR_RUN) {
                int rise = rise(fromLanding);
                column.fill(floor + 1, floor + rise + 1, material.trim());
                if (fromLanding % 4 == 0) column.put(floor + rise + 2, LANTERN);
            }
        }
        if (inset == 10 && lightInterval(edge.along())) column.put(floor + 1, Blocks.TORCH.defaultBlockState());
    }

    enum BlueprintPart { WALL, STAIR_WALL, GATE, FENCE_GATE, TOWER, CORNER }

    static BlockPos blueprint(BuildColumns column, Palette material, BlueprintPart part) {
        int halfWidth = switch (part) {
            case WALL, STAIR_WALL -> LIGHT_INTERVAL;
            case GATE, FENCE_GATE -> GATEHOUSE_RADIUS;
            case TOWER -> TOWER_RADIUS;
            case CORNER -> CORNER_DEPTH / 2;
        };
        int depth = switch (part) {
            case WALL, STAIR_WALL -> 10;
            case TOWER -> TOWER_DEPTH;
            case CORNER -> CORNER_DEPTH;
            case GATE, FENCE_GATE -> GATEHOUSE_DEPTH;
        };
        int frontage = part == BlueprintPart.GATE ? 4 : 0;
        int minX = part == BlueprintPart.CORNER ? 0 : -halfWidth;
        int maxX = part == BlueprintPart.CORNER ? CORNER_DEPTH : halfWidth;
        for (int z = -depth; z <= frontage; z++) {
            for (int x = minX; x <= maxX; x++) {
                column.x = x;
                column.z = z;
                var edge = new Edge(Direction.SOUTH, x, -z);
                switch (part) {
                    case WALL -> wall(column, edge, material, 0, NONE);
                    case STAIR_WALL -> wall(column, edge, material, 0, minX + 1);
                    case TOWER -> watchtower(column, edge, material, 0, x);
                    case CORNER -> corner(column, material, 0, x, -z, Direction.EAST);
                    case FENCE_GATE -> gatehouse(column, edge, material, 0, x, false);
                    case GATE -> {
                        if (z <= 0) gatehouse(column, edge, material, 0, x, true);
                        else portcullisBridge(column, material, 0, z, x);
                    }
                }
            }
        }
        return new BlockPos(part == BlueprintPart.CORNER ? halfWidth : 0, 0, frontage);
    }

    private static void rails(BuildColumns column, Edge edge, Palette material, int floor, boolean landing) {
        if (edge.inset() == 0) {
            boolean firingSlit = (edge.along() & 1) != 0;
            // Upper bars stop a standing guard while leaving the lower opening clear for downward shots.
            if (firingSlit) {
                column.put(floor + WALL_HEIGHT, stairs(material, edge.face().getOpposite()));
                column.put(floor + WALL_HEIGHT + 2, Blocks.IRON_BARS.defaultBlockState());
            } else column.put(floor + WALL_HEIGHT + 1, material.brick());
        } else if (edge.inset() == THICKNESS - 1 && !landing) {
            column.put(floor + WALL_HEIGHT + 1, material.trim());
            if (lightInterval(edge.along())) column.put(floor + WALL_HEIGHT + 2, LANTERN);
        }
    }

    private static boolean lightInterval(int along) {
        return Math.floorMod(along, LIGHT_INTERVAL) == 0;
    }

    private static void watchtower(BuildColumns column, Edge edge, Palette material, int floor, int offset) {
        int inset = edge.inset();
        pad(column, material, floor, material.trim(), TOWER_ROOF + 3);
        boolean shell = inset == 0 || inset == TOWER_DEPTH || Math.abs(offset) == TOWER_RADIUS;
        boolean entrance = inset == TOWER_DEPTH && Math.abs(offset) <= 1;
        boolean wallWalk = Math.abs(offset) == TOWER_RADIUS && inset >= 1 && inset <= 4;
        // Keep the wall-walk connected through both sides of the tower.
        if (shell) shell(column, material, floor, entrance, wallWalk);
        else if (inset < THICKNESS) column.fill(floor + 1, floor + WALL_HEIGHT, material.brick());
        towerFloor(column, material, floor);
        int step = offset + 5;
        boolean stair = inset >= 8 && inset <= 10 && step >= 0 && step < 10;
        if (stair) upperStair(column, material, floor, step, edge.increase());
        else towerRoof(column, material, floor, shell || (inset == 7 || inset == 11) && step >= 0 && step < 9);
        if (offset == -3 && inset == 10) loot(column, floor + 1, edge.face(), "watchtower");
        if ((offset == 3 && inset == 10) || (offset == -3 && inset == 7)) column.put(floor + 1, LANTERN);
        if (offset == 0 && inset == 5) column.put(floor + WALL_HEIGHT + 1, LANTERN);
        if ((Math.abs(offset) == 3 && inset == 5) || (offset == 5 && inset == 11)) {
            column.put(floor + TOWER_ROOF + 1, LANTERN);
        }
        if (inset == 7) upperStairLight(column, material, floor, step);
    }

    private static void corner(BuildColumns column, Palette material, int floor, int x, int z, Direction stairUp) {
        pad(column, material, floor, material.trim(), TOWER_ROOF + 3);
        boolean shell = x == 0 || z == 0 || x == CORNER_DEPTH || z == CORNER_DEPTH;
        boolean route = x == CORNER_DEPTH && z >= 1 && z <= 4
                || z == CORNER_DEPTH && x >= 1 && x <= 4;
        boolean entrance = x == CORNER_DEPTH && z >= 9 && z <= 11
                || z == CORNER_DEPTH && x >= 9 && x <= 11;
        if (shell) shell(column, material, floor, entrance, route);
        else if (x < THICKNESS || z < THICKNESS) column.fill(floor + 1, floor + WALL_HEIGHT, material.brick());
        towerFloor(column, material, floor);
        if (x >= 6 && x <= 15 && z >= 8 && z <= 10) upperStair(column, material, floor, x - 6, stairUp);
        else towerRoof(column, material, floor, shell || (z == 7 || z == 11) && x >= 6 && x < 15);
        if (x == 12 && z == 12) loot(column, floor + 1, stairUp, "watchtower");
        if ((x == 13 && z == 12) || (x == 8 && z == 14)) column.put(floor + 1, LANTERN);
        if (x == 5 && z == 5) column.put(floor + WALL_HEIGHT + 1, LANTERN);
        if ((x == 4 && z == 4) || (x == 13 && z == 13)) column.put(floor + TOWER_ROOF + 1, LANTERN);
        if (z == 7) upperStairLight(column, material, floor, x - 6);
    }

    private static void gatehouse(BuildColumns column, Edge edge, Palette material, int floor, int signedOffset, boolean portcullis) {
        int inset = edge.inset();
        int lateral = Math.abs(signedOffset);
        boolean inOpening = lateral <= GATE_WIDTH / 2;
        pad(column, material, floor, inOpening ? material.road() : material.trim(), portcullis ? GATE_EAVES + 12 : TOWER_ROOF + 3);
        if (inOpening) {
            if (portcullis) {
                portcullisPassage(column, edge, material, floor, lateral);
                return;
            }
            if (inset == 0) column.put(floor + 1, material.gate().defaultBlockState()
                    .setValue(FenceGateBlock.FACING, edge.face()).setValue(FenceGateBlock.OPEN, false));
            if (inset <= 12) {
                column.put(floor + GATE_CLEARANCE + 1, material.trim());
                if (inset <= 5) rails(column, edge, material, floor, false);
            }
            if (inset == 0) gateArch(column, material, floor, lateral);
            return;
        }

        boolean shell = lateral == GATE_WIDTH / 2 + 1 || lateral == GATEHOUSE_RADIUS
                || inset == 0 || inset == GATEHOUSE_DEPTH;
        boolean entrance = inset == GATEHOUSE_DEPTH && lateral >= 9 && lateral <= 11;
        boolean wallWalk = (lateral == GATE_WIDTH / 2 + 1 || lateral == GATEHOUSE_RADIUS)
                && inset >= 1 && inset <= 4;
        if (shell) shell(column, material, floor, entrance, wallWalk);
        towerFloor(column, material, floor);
        if (inset >= 5 && inset <= 14 && lateral >= 9 && lateral <= 11) {
            upperStair(column, material, floor, inset - 5, edge.face().getOpposite());
        } else {
            towerRoof(column, material, floor, shell || (lateral == 8 || lateral == 12) && inset >= 5 && inset < 14);
        }
        if (lateral == 14 && inset == 9) loot(column, floor + 1, edge.face(), "gatehouse");
        if (lateral == 7 && (inset == 3 || inset == 9 || inset == 14)) {
            column.put(floor + 1, material.trim());
            column.put(floor + 2, LANTERN);
        }
        if (lateral == GATE_WIDTH / 2 + 1 && (inset == 2 || inset == 7 || inset == 12)) {
            column.put(floor + 3, LANTERN);
        }
        if (lateral == 15 && inset == 5) column.put(floor + WALL_HEIGHT + 1, LANTERN);
        if (lateral == 13 && (inset == 3 || inset == 12)) column.put(floor + TOWER_ROOF + 1, LANTERN);
        if (lateral == 8) upperStairLight(column, material, floor, inset - 5);
        if (portcullis) portcullisTower(column, edge, material, floor, signedOffset);
        else if (inset == 0) gateTowerFace(column, edge.face(), material, floor, lateral);
        if (!portcullis && inset == 1 && (lateral >= 10 && lateral <= 12)) {
            column.fill(floor + 5, floor + 9, material.brick());
            if (lateral == 11) column.fill(floor + 17, floor + 20, Blocks.IRON_BARS.defaultBlockState());
        }
    }

    private static void portcullisPassage(BuildColumns column, Edge edge, Palette material, int floor, int lateral) {
        int inset = edge.inset();
        if (inset == 0) {
            // The moving panel owns every cell from the sill to the top of its lift.
            column.put(floor + SWEEP_TOP + 1, paleStone(material));
            column.fill(floor + SWEEP_TOP + 2, floor + SWEEP_TOP + 4, material.brick());
            if (lateral == 3) {
                column.put(floor + SWEEP_TOP + 1, AIR);
                column.put(floor + SWEEP_TOP + 2, SLIT_LINTEL);
            }
            if (((column.x + column.z) & 1) == 0) column.put(floor + SWEEP_TOP + 5, material.trim());
            return;
        }
        if (inset <= 12) {
            column.put(floor + WALL_HEIGHT, material.trim());
            if (inset == 1) column.fill(floor + PORTCULLIS_HEIGHT + 1, floor + SWEEP_TOP - 1, DARK_MASONRY);
            if (inset <= 5) rails(column, edge, material, floor, false);
        }
        if (lateral == 4 && (inset == 6 || inset == 10)) {
            column.put(floor + 12, material.wood());
            column.put(floor + 11, HANGING_LANTERN);
        }
    }

    /** The visible bridge and arch sit outside the vertical track that the panel traverses. */
    static void portcullisBridge(BuildColumns column, Palette material, int floor, int outward, int offset) {
        int lateral = Math.abs(offset);
        if (outward < 1 || outward > 4 || lateral > 8) return;
        if (lateral <= GATE_WIDTH / 2) {
            column.pad(floor, material.wood(), 22);
            // Combined with the inner lintel, this prevents crossing above a closed panel.
            if (outward == 1) column.fill(floor + PORTCULLIS_HEIGHT + 1, floor + SWEEP_TOP, DARK_MASONRY);
        }

        if (outward == 2 && lateral >= 6) {
            column.fill(floor + 1, floor + (lateral == 8 ? 9 : 15), paleStone(material));
            if (lateral == 7) {
                column.put(floor + 2, material.trim());
                column.put(floor + 10, material.trim());
            }
        }
        if (outward == 2 && lateral <= GATE_WIDTH / 2) {
            int spring = floor + BRIDGE_ARCH_RISE[lateral];
            column.fill(spring, floor + 15, paleStone(material));
            column.put(spring + 1, material.trim());
            if (lateral == 0) column.put(spring, gateKeystone(material));
            if (lateral == 3) {
                column.fill(floor + 13, floor + 14, AIR);
                column.put(floor + 15, SLIT_LINTEL);
            }
        }
        if (outward >= 2 && lateral <= 7) {
            int roof = floor + 16 + (7 - lateral) / 2;
            column.put(roof - 1, lateral == 7 ? paleStone(material) : material.wood());
            column.put(roof, lateral == 0 ? Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState()
                    : stairs(Blocks.DEEPSLATE_TILE_STAIRS, offset < 0 ? Direction.EAST : Direction.WEST));
        }
        if (outward >= 3 && lateral == 6) {
            column.put(floor + 1, Blocks.STONE_BRICK_WALL.defaultBlockState());
            if (outward == 4) {
                column.put(floor + 1, paleStone(material));
                column.put(floor + 2, LANTERN);
            }
        }
    }

    private static void portcullisTower(BuildColumns column, Edge edge, Palette material, int floor, int signedOffset) {
        int lateral = Math.abs(signedOffset);
        int inset = edge.inset();
        int bay = Math.abs(lateral - 11);
        if (inset == 0) {
            if (lateral == 6 || lateral == 8 || lateral == 14 || lateral == 16) {
                column.fill(floor + 1, floor + TOWER_ROOF, paleStone(material));
                column.put(floor + 10, material.trim());
            }
            if (bay <= 2) {
                lancet(column, material, floor + 3, bay);
                lancet(column, material, floor + 17, bay);
            }
        } else if (bay <= 1 && inset == 2) {
            column.fill(floor + 4, floor + 10, DARK_MASONRY);
            column.fill(floor + 18, floor + 23, DARK_MASONRY);
        } else if (bay == 0 && inset == 1) {
            column.put(floor + 4, paleStone(material));
            column.put(floor + 5, LANTERN);
            column.put(floor + 18, paleStone(material));
            column.put(floor + 19, LANTERN);
        }

        boolean outside = lateral == 6 || lateral == GATEHOUSE_RADIUS || inset == 0 || inset == GATEHOUSE_DEPTH;
        if (outside) {
            boolean end = inset == 0 || inset == GATEHOUSE_DEPTH;
            int bayIndex = Math.floorMod(end ? lateral : inset, 3);
            column.put(floor + TOWER_ROOF + 1, paleStone(material));
            if (bayIndex == 1) {
                column.put(floor + TOWER_ROOF + 2, towerBars(edge));
            } else {
                column.fill(floor + TOWER_ROOF + 2, floor + GATE_EAVES - 2, towerTimber(material));
                if (bayIndex == 0) column.put(floor + GATE_EAVES - 2, stairs(material, edge.face().getOpposite()));
            }
            column.put(floor + GATE_EAVES - 1, paleStone(material));
        } else if (lateral == 12 && (inset == 6 || inset == 11)) {
            column.put(floor + GATE_EAVES - 1, material.wood());
            column.put(floor + GATE_EAVES - 2, HANGING_LANTERN);
        }
        hipRoof(column, edge, floor, signedOffset);
    }

    private static void lancet(BuildColumns column, Palette material, int base, int distance) {
        column.put(base, paleStone(material));
        if (distance == 2) {
            column.fill(base + 1, base + 7, paleStone(material));
            return;
        }
        int top = distance == 0 ? 7 : 5;
        column.fill(base + 1, base + top, AIR);
        column.fill(base + top + 1, base + 8, paleStone(material));
    }

    private static void hipRoof(BuildColumns column, Edge edge, int floor, int signedOffset) {
        int lateral = Math.abs(signedOffset);
        int fromSide = Math.min(lateral - 6, GATEHOUSE_RADIUS - lateral);
        int fromEnd = Math.min(edge.inset(), GATEHOUSE_DEPTH - edge.inset());
        int rise = Math.min(fromSide, fromEnd);
        int height = floor + GATE_EAVES + rise * 2;
        column.fill(floor + GATE_EAVES, height - 1, ROOF_TILE);
        Direction uphill = fromEnd < fromSide
                ? edge.inset() <= GATEHOUSE_DEPTH / 2 ? edge.face().getOpposite() : edge.face()
                : (lateral < 11) == (signedOffset > 0) ? edge.increase() : edge.increase().getOpposite();
        column.put(height, rise == 5 ? Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState()
                : stairs(Blocks.DEEPSLATE_TILE_STAIRS, uphill));
        if (rise == 5 && edge.inset() == GATEHOUSE_DEPTH / 2) column.put(height + 1, Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
    }

    private static BlockState towerBars(Edge edge) {
        return Blocks.IRON_BARS.defaultBlockState()
                .setValue(BlockStateProperties.EAST, edge.alongX()).setValue(BlockStateProperties.WEST, edge.alongX())
                .setValue(BlockStateProperties.NORTH, !edge.alongX()).setValue(BlockStateProperties.SOUTH, !edge.alongX());
    }

    private static BlockState towerTimber(Palette material) {
        return switch (material.province()) {
            case "desert" -> Blocks.STRIPPED_BIRCH_LOG.defaultBlockState();
            case "savanna" -> Blocks.STRIPPED_ACACIA_LOG.defaultBlockState();
            case "swamp" -> Blocks.STRIPPED_MANGROVE_LOG.defaultBlockState();
            case "jungle" -> Blocks.STRIPPED_JUNGLE_LOG.defaultBlockState();
            default -> Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
        };
    }

    private static BlockState paleStone(Palette material) {
        return "plains".equals(material.province()) ? Blocks.SMOOTH_STONE.defaultBlockState() : material.trim();
    }

    private static void gateArch(BuildColumns column, Palette material, int floor, int lateral) {
        int spring = GATE_ARCH_RISE[lateral];
        int next = lateral == 0 ? spring : GATE_ARCH_RISE[lateral - 1];
        column.fill(floor + spring, floor + next + 1, material.trim());
        if (lateral == 0) {
            column.fill(floor + spring, floor + next + 2, gateKeystone(material));
        }
    }

    private static BlockState gateKeystone(Palette material) {
        return switch (material.province()) {
            case "desert" -> Blocks.CHISELED_SANDSTONE.defaultBlockState();
            case "savanna" -> Blocks.CHISELED_RED_SANDSTONE.defaultBlockState();
            default -> Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
        };
    }

    private static void gateTowerFace(BuildColumns column, Direction outward, Palette material, int floor, int lateral) {
        if (lateral == GATE_WIDTH / 2 + 1) {
            column.fill(floor + 2, floor + GATE_ARCH_RISE[lateral], material.trim());
            gateArch(column, material, floor, lateral);
        }
        if (lateral == 8 || lateral == 15) column.fill(floor + 2, floor + 22, material.trim());
        column.put(floor + 11, material.trim());
        column.put(floor + 22, material.trim());
        if (lateral >= 10 && lateral <= 12) {
            column.fill(floor + 5, floor + 9, Blocks.AIR.defaultBlockState());
            column.put(floor + 10, material.trim());
            column.put(floor + 21, material.trim());
        }
        if (lateral == 11) {
            column.fill(floor + 17, floor + 20, Blocks.AIR.defaultBlockState());
            DyeColor color = switch (material.province()) {
                case "desert" -> DyeColor.ORANGE;
                case "taiga" -> DyeColor.GREEN;
                case "snow" -> DyeColor.LIGHT_BLUE;
                case "savanna" -> DyeColor.RED;
                case "swamp" -> DyeColor.PURPLE;
                case "jungle" -> DyeColor.LIME;
                default -> DyeColor.BLUE;
            };
            column.put(floor + 9, Blocks.WALL_BANNER.pick(color).defaultBlockState()
                    .setValue(WallBannerBlock.FACING, outward));
        }
    }

    private static void shell(BuildColumns column, Palette material, int floor, boolean entry, boolean wallWalk) {
        column.fill(floor + (entry ? 4 : 1), floor + WALL_HEIGHT, material.brick());
        column.fill(floor + WALL_HEIGHT + (wallWalk ? 4 : 1), floor + TOWER_ROOF, material.brick());
    }

    private static void pad(BuildColumns column, Palette material, int floor, BlockState surface, int clearance) {
        int terrain = column.grade(column.x, column.z);
        if (terrain < floor - 12) column.fill(terrain + 1, floor - 12, material.trim());
        column.pad(floor, surface, clearance);
    }

    private static void towerFloor(BuildColumns column, Palette material, int floor) {
        column.put(floor + WALL_HEIGHT, material.wood());
    }

    private static void towerRoof(BuildColumns column, Palette material, int floor, boolean rim) {
        column.put(floor + TOWER_ROOF, material.roof());
        if (rim) column.put(floor + TOWER_ROOF + 1, material.trim());
    }

    private static void upperStair(BuildColumns column, Palette material, int floor, int step, Direction rise) {
        int y = floor + WALL_HEIGHT + step + 1;
        column.fill(floor + WALL_HEIGHT + 1, y - 1, material.trim());
        column.put(y, stairs(material, rise));
    }

    private static void upperStairLight(BuildColumns column, Palette material, int floor, int step) {
        if (step != 1 && step != 4 && step != 7) return;
        int support = floor + WALL_HEIGHT + step;
        column.fill(floor + WALL_HEIGHT + 1, support, material.trim());
        column.put(support + 1, LANTERN);
    }

    private static void loot(BuildColumns column, int y, Direction facing, String table) {
        column.loot(y, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing), table);
    }

    private static BlockState stairs(Palette material, Direction facing) {
        Block block = switch (material.province()) {
            case "desert" -> Blocks.SANDSTONE_STAIRS;
            case "taiga" -> Blocks.COBBLESTONE_STAIRS;
            case "snow" -> Blocks.POLISHED_ANDESITE_STAIRS;
            case "savanna" -> Blocks.RED_SANDSTONE_STAIRS;
            case "swamp" -> Blocks.MUD_BRICK_STAIRS;
            case "jungle" -> Blocks.MOSSY_COBBLESTONE_STAIRS;
            default -> Blocks.STONE_BRICK_STAIRS;
        };
        return stairs(block, facing);
    }

    private static BlockState stairs(Block block, Direction facing) {
        return block.defaultBlockState().setValue(StairBlock.FACING, facing);
    }

    public static List<BlockPos> wallPosts(CityLayout layout) {
        var posts = new ArrayList<BlockPos>(20);
        for (int index = 0; index < 20; index++) posts.add(wallPost(layout, index));
        return List.copyOf(posts);
    }

    private static BlockPos wallPost(CityLayout layout, int index) {
        Direction side = SIDES.get(index / 5);
        int start = minimum(layout, side);
        int span = maximum(layout, side) - start;
        int along = openFiringPost(layout, side, start + (span * (index % 5 + 1) + 3) / 6);
        return position(layout, side, along, 1, wallWalkY(layout));
    }

    public static List<BlockPos> wallPatrol(CityLayout layout, int index) {
        var station = wallPost(layout, index);
        Direction face = SIDES.get(index / 5);
        Direction across = face.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        // Keep the active patrol centered in the protected lanes, including across bastion entrances.
        var inner = station.relative(face.getOpposite());
        return List.of(inner.relative(across, -5), station, inner.relative(across, 5));
    }

    /** Clockwise deck waypoints, including every corner and a short final segment back to the start. */
    public static List<BlockPos> wallCircuit(CityLayout layout) {
        int west = layout.minX() + PATROL_INSET;
        int east = layout.maxX() - PATROL_INSET;
        int north = layout.minZ() + PATROL_INSET;
        int south = layout.maxZ() - PATROL_INSET;
        int y = wallWalkY(layout);
        var corners = List.of(new BlockPos(west, y, north), new BlockPos(east, y, north),
                new BlockPos(east, y, south), new BlockPos(west, y, south));
        var route = new ArrayList<BlockPos>();
        for (int side = 0; side < corners.size(); side++) {
            var from = corners.get(side);
            var to = corners.get((side + 1) % corners.size());
            int dx = to.getX() - from.getX();
            int dz = to.getZ() - from.getZ();
            for (int offset = 0; offset < Math.abs(dx) + Math.abs(dz); offset += PATROL_STEP) {
                route.add(from.offset(Integer.signum(dx) * offset, 0, Integer.signum(dz) * offset));
            }
        }
        return List.copyOf(route);
    }

    public static BlockPos wallStairWaypoint(CityLayout layout, int index) {
        return wallStairRoute(layout, index).getLast();
    }

    /** Three landings per stair, covering all four walls for guards returning from below. */
    public static List<BlockPos> wallAccess(CityLayout layout) {
        return IntStream.range(0, 20).mapToObj(index -> wallStairRoute(layout, index)).distinct()
                .flatMap(List::stream).toList();
    }

    /** Ground, intermediate and top landings support ordinary 16-block mob searches. */
    public static List<BlockPos> wallStairRoute(CityLayout layout, int index) {
        Direction face = SIDES.get(index / 5);
        var station = wallPost(layout, index);
        int along = face.getAxis() == Direction.Axis.Z ? station.getX() : station.getZ();
        int nearest = NONE;
        for (int n = 1; n < towerIntervals(layout, face); n++) {
            int tower = tower(layout, face, n);
            if (insideTower(layout, face, tower)) nearest = nearer(along, nearest, tower + TOWER_RADIUS + 2);
        }
        var gate = gate(layout, face);
        if (gate != null) nearest = nearer(along, nearest, along(gate) + GATEHOUSE_RADIUS + 2);
        if (nearest == NONE) throw new IllegalStateException("City wall has no access stair.");
        return List.of(position(layout, face, nearest + STAIR_RUN, THICKNESS, floor(layout) + 1),
                position(layout, face, nearest + MIDDLE_LANDING, THICKNESS, floor(layout) + WALL_HEIGHT - MIDDLE_LANDING + 1),
                position(layout, face, nearest - 1, THICKNESS, wallWalkY(layout)));
    }

    public static List<BlockPos> gatePosts(CityLayout layout) {
        var gate = gate(layout, Direction.SOUTH);
        if (gate == null) return List.of();
        var posts = new ArrayList<BlockPos>(8);
        for (int side : new int[]{-1, 1}) {
            int center = along(gate);
            Direction outward = gate.outward();
            posts.add(position(layout, outward, center + side * 4, 5, floor(layout) + 1));
            posts.add(position(layout, outward, center + side * 11, 10, floor(layout) + 1));
            posts.add(position(layout, outward, center + side * 3, 1, wallWalkY(layout)));
            posts.add(position(layout, outward, center + side * 13, 5, floor(layout) + TOWER_ROOF + 1));
        }
        return List.copyOf(posts);
    }

    private static int rise(int fromLanding) {
        return fromLanding <= MIDDLE_LANDING ? WALL_HEIGHT - fromLanding : STAIR_RUN - fromLanding;
    }

    private static int nearer(int from, int first, int second) {
        return first == NONE || Math.abs(from - second) < Math.abs(from - first) ? second : first;
    }

    private static int openFiringPost(CityLayout layout, Direction side, int desired) {
        for (int step = 0; step <= 24; step++) {
            int before = desired - step;
            int after = desired + step;
            if (firingLane(layout, side, before)) return before;
            if (firingLane(layout, side, after)) return after;
        }
        throw new IllegalStateException("City wall has no clear firing position.");
    }

    private static boolean firingLane(CityLayout layout, Direction side, int along) {
        if ((along & 1) == 0 || along - minimum(layout, side) <= CORNER_DEPTH + 4
                || maximum(layout, side) - along <= CORNER_DEPTH + 4) return false;
        var gate = gate(layout, side);
        if (gate != null && Math.abs(along(gate) - along) <= GATEHOUSE_RADIUS + 4) return false;
        int tower = nearestTower(layout, side, along);
        return !insideTower(layout, side, tower) || Math.abs(along - tower) > TOWER_RADIUS + 4;
    }

    private static int stairNear(CityLayout layout, Direction side, int along) {
        var gate = gate(layout, side);
        if (gate != null) {
            int top = along(gate) + GATEHOUSE_RADIUS + 2;
            if (along >= top - 1 && along < top + STAIR_RUN) return top;
        }
        int span = maximum(layout, side) - minimum(layout, side);
        int intervals = towerIntervals(layout, side);
        int index = (along - minimum(layout, side)) * intervals / span;
        for (int n = Math.max(1, index - 1); n <= Math.min(intervals - 1, index + 1); n++) {
            int anchor = tower(layout, side, n);
            int top = anchor + TOWER_RADIUS + 2;
            if (along >= top - 1 && along < top + STAIR_RUN && insideTower(layout, side, anchor)) return top;
        }
        return NONE;
    }

    private static boolean insideTower(CityLayout layout, Direction side, int along) {
        if (along == minimum(layout, side) || along == maximum(layout, side)) return false;
        var gate = gate(layout, side);
        return gate == null || Math.abs(along(gate) - along) > GATEHOUSE_RADIUS + TOWER_RADIUS + 2;
    }

    private static int nearestTower(CityLayout layout, Direction side, int along) {
        int length = maximum(layout, side) - minimum(layout, side);
        int index = ((along - minimum(layout, side)) * towerIntervals(layout, side) + length / 2) / length;
        return tower(layout, side, index);
    }

    private static int towerIntervals(CityLayout layout, Direction face) {
        return Math.max(1, (maximum(layout, face) - minimum(layout, face) + 20) / 40);
    }

    private static int tower(CityLayout layout, Direction face, int index) {
        int start = minimum(layout, face);
        int span = maximum(layout, face) - start;
        int intervals = towerIntervals(layout, face);
        return start + (span * index + intervals / 2) / intervals;
    }

    private static CityLayout.Gate gate(CityLayout layout, Direction side) {
        for (var gate : layout.gates()) if (gate.outward() == side) return gate;
        return null;
    }

    private static int along(CityLayout.Gate gate) {
        return gate.outward().getAxis() == Direction.Axis.Z ? gate.x() : gate.z();
    }

    private static int minimum(CityLayout layout, Direction side) {
        return side.getAxis() == Direction.Axis.Z ? layout.minX() : layout.minZ();
    }

    private static int maximum(CityLayout layout, Direction side) {
        return side.getAxis() == Direction.Axis.Z ? layout.maxX() : layout.maxZ();
    }

    private static BlockPos position(CityLayout layout, Direction face, int along, int inset, int y) {
        return switch (face) {
            case NORTH -> new BlockPos(along, y, layout.minZ() + inset);
            case SOUTH -> new BlockPos(along, y, layout.maxZ() - inset);
            case WEST -> new BlockPos(layout.minX() + inset, y, along);
            case EAST -> new BlockPos(layout.maxX() - inset, y, along);
            default -> throw new IllegalArgumentException("A fortification side must be horizontal.");
        };
    }

    static void wallMarkers(CityLayout layout, Direction side, BoundingBox clip, MarkerSink sink) {
        boolean alongX = side.getAxis() == Direction.Axis.Z;
        int start = minimum(layout, side);
        int end = maximum(layout, side);
        int lower = Math.max(start, alongX ? clip.minX() : clip.minZ());
        int upper = Math.min(end, alongX ? clip.maxX() : clip.maxZ());
        if (lower > upper) return;

        var gate = gate(layout, side);
        int gateCenter = gate == null ? NONE : along(gate);
        for (int block = start + (lower - start) / WALL_MARKER_SPAN * WALL_MARKER_SPAN;
             block <= upper; block += WALL_MARKER_SPAN) {
            int last = Math.min(end, block + WALL_MARKER_SPAN - 1);
            if (gate == null || last < gateCenter - GATE_WIDTH / 2 || block > gateCenter + GATE_WIDTH / 2) {
                marker(layout, side, clip, sink, block, last, WALL_HEIGHT + 1);
            } else {
                marker(layout, side, clip, sink, block, Math.min(last, gateCenter - GATE_WIDTH / 2 - 1), WALL_HEIGHT + 1);
                marker(layout, side, clip, sink, Math.max(block, gateCenter + GATE_WIDTH / 2 + 1), last, WALL_HEIGHT + 1);
            }
        }
        marker(layout, side, clip, sink, start, start + CORNER_DEPTH, TOWER_ROOF);
        marker(layout, side, clip, sink, end - CORNER_DEPTH, end, TOWER_ROOF);
        for (int index = 1; index < towerIntervals(layout, side); index++) {
            int center = tower(layout, side, index);
            if (insideTower(layout, side, center)) {
                marker(layout, side, clip, sink, center - TOWER_RADIUS, center + TOWER_RADIUS, TOWER_ROOF);
            }
        }
        if (gate != null) {
            marker(layout, side, clip, sink, gateCenter - GATEHOUSE_RADIUS, gateCenter - GATE_WIDTH / 2 - 1, TOWER_ROOF);
            marker(layout, side, clip, sink, gateCenter + GATE_WIDTH / 2 + 1, gateCenter + GATEHOUSE_RADIUS, TOWER_ROOF);
        }
    }

    private static void marker(CityLayout layout, Direction side, BoundingBox clip, MarkerSink sink,
                               int first, int end, int height) {
        if (end <= first) return;
        var position = position(layout, side, first, 0, floor(layout) + 1);
        if (!clip.isInside(position)) return;
        String direction = side.getAxis() == Direction.Axis.Z ? "east" : "south";
        sink.accept(position, DEFENSE_WALL, DEFENSE_WALL + ".span." + direction + "." + (end - first + 1) + "." + height);
    }
}
