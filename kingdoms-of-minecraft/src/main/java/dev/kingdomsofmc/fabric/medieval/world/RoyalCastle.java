package dev.kingdomsofmc.fabric.medieval.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;

/** Chunk-local geometry for the royal residence and guarded vault. */
public final class RoyalCastle {
    static final int ORNATE_VERSION = 3;
    static final int KEEP_VERSION = 4;
    public static final int KEEP_HALF_WIDTH = 19;
    public static final int KEEP_NORTH = -38;
    public static final int KEEP_SOUTH = 4;
    private static final int KEEP_FRONT = -8;
    private static final int KEEP_HALL_HALF = 13;
    private static final int KEEP_HALL_REAR = -36;
    private static final int HALL_HALF = 18;
    private static final int REAR = -50;
    private static final int FRONT = -10;
    private static final int BASEMENT = -9;
    private static final int GROUND = -1;
    private static final int THRONE = 8;
    private static final int UPPER_CEILING = 16;
    private static final int TOWER_CROWN = 18;
    private static final int QUARTERS = 16;
    private static final int ARMORY = 24;
    private static final int TOWER_DECK = 32;
    private static final int DOME_DRUM = 19;
    private static final int FLAG_HEAD = 33;
    private static final int[] TREASURE_ROWS = {-43, -39, -35, -31, -27, -23};
    private static final int[] KEEP_TREASURE_ROWS = {-33, -30, -27, -24, -21, -18};

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();
    private static final BlockState HANGING_CANDLE_LAMP = LANTERN.setValue(LanternBlock.HANGING, true);

    private record StairRun(int low, int high, int left, int startZ, Direction direction) {
        int stepAt(int x, int z) {
            int step = (z - startZ) * direction.getStepZ();
            return x >= left && x <= left + 1 && step >= 0 && step < high - low ? low + step + 1 : Integer.MIN_VALUE;
        }
    }

    private static final List<StairRun> STAIRS = List.of(
            new StairRun(BASEMENT, GROUND, 12, -31, Direction.SOUTH),
            new StairRun(GROUND, THRONE, -10, -16, Direction.NORTH));

    private static final List<StairRun> KEEP_STAIRS = List.of(
            new StairRun(BASEMENT, GROUND, 10, -31, Direction.SOUTH),
            STAIRS.getLast());

    private static final List<StairRun> ORIGINAL_STAIRS = List.of(
            new StairRun(BASEMENT, GROUND, 15, -36, Direction.SOUTH),
            new StairRun(GROUND, THRONE, 12, -28, Direction.NORTH),
            new StairRun(THRONE, QUARTERS, 15, -36, Direction.SOUTH),
            new StairRun(QUARTERS, ARMORY, 12, -28, Direction.NORTH));

    private enum Finish {
        PLAINS(DyeColor.BLUE, Blocks.SPRUCE_STAIRS, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.OAK_FENCE),
        DESERT(DyeColor.ORANGE, Blocks.BIRCH_STAIRS, Blocks.SMOOTH_SANDSTONE_STAIRS, Blocks.SMOOTH_SANDSTONE_SLAB, Blocks.BIRCH_FENCE),
        TAIGA(DyeColor.GREEN, Blocks.SPRUCE_STAIRS, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.SPRUCE_FENCE),
        SNOW(DyeColor.LIGHT_BLUE, Blocks.SPRUCE_STAIRS, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, Blocks.SPRUCE_FENCE),
        SAVANNA(DyeColor.RED, Blocks.ACACIA_STAIRS, Blocks.SMOOTH_RED_SANDSTONE_STAIRS, Blocks.SMOOTH_RED_SANDSTONE_SLAB, Blocks.ACACIA_FENCE),
        SWAMP(DyeColor.PURPLE, Blocks.MANGROVE_STAIRS, Blocks.MUD_BRICK_STAIRS, Blocks.MUD_BRICK_SLAB, Blocks.MANGROVE_FENCE),
        JUNGLE(DyeColor.LIME, Blocks.JUNGLE_STAIRS, Blocks.COBBLESTONE_STAIRS, Blocks.COBBLESTONE_SLAB, Blocks.JUNGLE_FENCE);

        final DyeColor color;
        final Block stairs;
        final Block roofStairs;
        final Block roofSlab;
        final Block fence;

        Finish(DyeColor color, Block stairs, Block roofStairs, Block roofSlab, Block fence) {
            this.color = color;
            this.stairs = stairs;
            this.roofStairs = roofStairs;
            this.roofSlab = roofSlab;
            this.fence = fence;
        }

        static Finish forProvince(String province) {
            return switch (province) {
                case "desert" -> DESERT;
                case "taiga" -> TAIGA;
                case "snow" -> SNOW;
                case "savanna" -> SAVANNA;
                case "swamp" -> SWAMP;
                case "jungle" -> JUNGLE;
                default -> PLAINS;
            };
        }
    }

    private RoyalCastle() {}

    /** Open walking positions around the throne, entrance and vault. */
    public static List<BlockPos> royalPosts(CityLayout layout) {
        BlockPos center = layout.center();
        var posts = new ArrayList<BlockPos>(12);
        for (int z : new int[] {-32, -28, -23}) {
            posts.add(center.offset(-6, THRONE + 1, z));
            posts.add(center.offset(6, THRONE + 1, z));
        }
        posts.add(center.offset(-5, GROUND + 1, -12));
        posts.add(center.offset(5, GROUND + 1, -12));
        for (int z : new int[] {-22, -30}) {
            posts.add(center.offset(-5, BASEMENT + 1, z));
            posts.add(center.offset(5, BASEMENT + 1, z));
        }
        return List.copyOf(posts);
    }

    static boolean place(MedievalCityPiece.BuildColumns c, CityLayout layout, MedievalCityPiece.Palette m,
                         int treasureChests, int version) {
        BlockPos center = layout.center();
        int x = c.x - center.getX();
        int z = c.z - center.getZ();
        int y = center.getY();
        if (version >= KEEP_VERSION) return placeKeep(c, m, treasureChests, x, y, z);
        boolean twoStories = version >= 2;
        boolean ornate = version >= ORNATE_VERSION;
        boolean tower = isTower(x, z);
        boolean hall = isHall(x, z);
        int absX = Math.abs(x);
        if (ornate && !tower && !hall && absX == HALL_HALF + 1 && (z == -20 || z == -28 || z == -36)) {
            sideButtress(c, m, Finish.forProvince(m.province()), x, y);
            return true;
        }
        if (!tower && !hall && (absX > 23 || z <= FRONT || z > 6)) return false;
        Finish finish = Finish.forProvince(m.province());
        if (!tower && !hall) {
            forecourt(c, m, finish, x, y, z, twoStories ? THRONE : QUARTERS);
            if (ornate) balconyFront(c, m, finish, x, y, z);
            return true;
        }
        int treasureSlot = treasureSlot(x, z, treasureChests);
        if (treasureSlot >= 0 && c.state(y + BASEMENT + 1).is(Blocks.CHEST)) {
            return true;
        }
        int eaves = twoStories ? UPPER_CEILING : TOWER_DECK;
        int crown = twoStories ? TOWER_CROWN : TOWER_DECK;
        int roofHeight = ornate ? hipHeight(x, z) : eaves + (HALL_HALF - Math.min(HALL_HALF, absX)) / 3;
        int clearance = ornate ? FLAG_HEAD + 3
                : twoStories ? Math.max(roofHeight + 2, crown + 6) : Math.max(roofHeight + 1, 38);
        c.pad(y + GROUND, absX <= 4 ? m.trim() : m.road(), clearance);
        buildVault(c, m, x, y, z, hall, treasureSlot);

        c.put(y + THRONE, absX <= 5 ? m.trim() : m.wood());
        if (twoStories) {
            c.put(y + UPPER_CEILING, m.wood());
        } else {
            c.put(y + QUARTERS, m.wood());
            c.put(y + ARMORY, m.wood());
        }

        boolean outside = exterior(x, z);
        if (ornate) {
            if (outside) ornateWall(c, m, finish, x, y, z, tower, tower ? DOME_DRUM : roofHeight - 1);
            if (tower) domedTower(c, m, finish, x, y, z);
            else hipRoof(c, m, finish, x, y, z, roofHeight);
        } else {
            if (outside) wall(c, m, finish, x, y, z, tower, roofHeight, eaves, crown, twoStories);
            if (tower) crown(c, m, finish, x, y, z, crown, twoStories);
            else roof(c, m, finish, x, y, z, roofHeight);
        }

        if (!outside) {
            if (twoStories) residence(c, m, finish, x, y, z);
            else furnish(c, m, finish, x, y, z);
            if (ornate) ornateInteriors(c, m, finish, x, y, z);
        }
        staircase(c, finish, x, y, z, twoStories ? STAIRS : ORIGINAL_STAIRS);
        return true;
    }

    private record KeepTower(int dx, int dz, boolean rear) {
        boolean walled() { return Math.abs(dx) <= 3 && Math.abs(dz) <= 3 && Math.abs(dx) + Math.abs(dz) <= 5; }

        int radius() { return Math.max(Math.abs(dx), Math.abs(dz)); }
    }

    private static KeepTower keepTower(int x, int z) {
        boolean rear = z < -23;
        int dx = Math.abs(x) - (rear ? 10 : 15);
        if (x < 0) dx = -dx;
        int dz = z + (rear ? 34 : 12);
        if (Math.abs(dx) > 4 || Math.abs(dz) > 4 || Math.abs(dx) + Math.abs(dz) > 7) return null;
        return new KeepTower(dx, dz, rear);
    }

    private static boolean keepHall(int x, int z) {
        return Math.abs(x) <= KEEP_HALL_HALF && z >= KEEP_HALL_REAR && z <= -10;
    }

    private static boolean keepCore(int x, int z) {
        if (keepHall(x, z) || Math.abs(x) <= 5 && z >= -11 && z <= KEEP_FRONT) return true;
        KeepTower tower = keepTower(x, z);
        return tower != null && tower.walled();
    }

    private static boolean placeKeep(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m,
                                     int treasureChests, int x, int y, int z) {
        int side = Math.abs(x);
        if (side > KEEP_HALF_WIDTH || z < KEEP_NORTH || z > KEEP_SOUTH) return false;
        KeepTower tower = keepTower(x, z);
        boolean core = keepCore(x, z);
        Finish finish = Finish.forProvince(m.province());
        if (!core && tower == null) {
            if (z == KEEP_FRONT - 1 && side == 8) {
                c.pad(y + GROUND, m.trim(), 17);
                c.fill(y, y + 12, m.trim());
                c.put(y + 1, m.brick());
                c.put(y + 13, stairs(finish.roofStairs, Direction.NORTH));
                return true;
            }
            if (z <= KEEP_FRONT) return false;
            keepCourt(c, m, finish, x, y, z);
            return true;
        }

        int slot = treasureSlot(x, z, treasureChests, 8, KEEP_TREASURE_ROWS);
        if (slot >= 0 && c.state(y + BASEMENT + 1).is(Blocks.CHEST)) return true;
        c.pad(y + GROUND, side <= 3 ? m.trim() : m.road(), tower == null ? 22 : 37);
        if (core) {
            c.put(y + THRONE, side <= 3 ? m.trim() : m.wood());
            c.put(y + UPPER_CEILING, m.trim());
            keepVault(c, m, x, y, z, slot);
            boolean frontEdge = !keepCore(x, z + 1);
            boolean backEdge = !keepCore(x, z - 1);
            boolean sideEdge = !keepCore(x - 1, z) || !keepCore(x + 1, z);
            if (frontEdge || backEdge || sideEdge) keepWall(c, m, x, y, z, frontEdge || backEdge);
            else keepRooms(c, m, finish, x, y, z);
            if (z == KEEP_FRONT && side <= 5) keepGateCrown(c, m, x, y);
            staircase(c, finish, x, y, z, KEEP_STAIRS);
        }
        if (tower != null) keepTowerTop(c, m, finish, tower, y, core);
        return true;
    }

    private static void keepWall(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m,
                                  int x, int y, int z, boolean frontBack) {
        int side = Math.abs(x);
        int bay = Math.floorMod(frontBack ? x : z, 5);
        boolean gate = z == KEEP_FRONT && side <= 4;
        int lowerArch = side <= 1 ? 6 : side == 2 ? 5 : side == 3 ? 3 : 0;
        int upperArch = side <= 1 ? 6 : side == 2 ? 4 : side == 3 ? 2 : 0;
        for (int offset = 0; offset < UPPER_CEILING; offset++) {
            int floor = offset < THRONE ? GROUND : THRONE;
            int above = offset - floor;
            boolean groundDoor = offset < lowerArch;
            boolean balconyDoor = floor == THRONE && above >= 1 && above <= upperArch;
            if (gate && (groundDoor || balconyDoor)) {
                c.put(y + offset, AIR);
            } else if (gate && (offset == lowerArch || floor == THRONE && above == upperArch + 1)) {
                c.put(y + offset, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            } else if (bay == 2 && above >= 2 && above <= 5) {
                c.put(y + offset, slitBars(frontBack));
            } else {
                boolean ledge = offset == 0 || offset == 7 || offset == 8 || offset == 15;
                c.put(y + offset, ledge || bay == 0 || gate ? m.trim() : m.brick());
            }
        }
        c.put(y + UPPER_CEILING + 1, m.brick());
        if (Math.floorMod(x + z, 2) == 0) c.put(y + UPPER_CEILING + 2, m.trim());
    }

    private static BlockState slitBars(boolean frontBack) {
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        return frontBack ? bars.setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true)
                : bars.setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true);
    }

    private static void keepGateCrown(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, int x, int y) {
        c.fill(y + UPPER_CEILING + 1, y + UPPER_CEILING + 2, m.trim());
        if ((x & 1) == 0) c.put(y + UPPER_CEILING + 3, m.brick());
        if (Math.abs(x) == 4) c.put(y + THRONE + 5, Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState());
    }

    private static void keepTowerTop(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                     KeepTower tower, int y, boolean core) {
        int radius = tower.radius();
        if (tower.walled()) {
            BlockState timber = keepTimber(finish);
            c.put(y + 17, m.trim());
            boolean beam = tower.dx() == 0 || tower.dz() == 0 || Math.abs(tower.dx()) == Math.abs(tower.dz());
            c.fill(y + 18, y + 20, beam ? timber : m.wood());
            if (radius == 3 && !beam) {
                c.put(y + 19, slitBars(Math.abs(tower.dz()) >= Math.abs(tower.dx())));
                c.put(y + 20, slitBars(Math.abs(tower.dz()) >= Math.abs(tower.dx())));
            }
        } else if (!core && tower.dz() == 4 && Math.abs(tower.dx()) == 2) {
            c.fill(y, y + 8, m.trim());
            c.put(y + 9, stairs(finish.roofStairs, Direction.NORTH));
        }
        c.put(y + 21, Blocks.CUT_SANDSTONE.defaultBlockState());
        c.put(y + 22, radius == 4 ? Blocks.SMOOTH_SANDSTONE_SLAB.defaultBlockState() : m.trim());
        int peak = 23 + (4 - radius) * (tower.rear() ? 1 : 2);
        c.fill(y + 23, y + peak - 1, Blocks.DEEPSLATE_TILES.defaultBlockState());
        Direction uphill = Math.abs(tower.dx()) >= Math.abs(tower.dz())
                ? tower.dx() < 0 ? Direction.EAST : Direction.WEST
                : tower.dz() < 0 ? Direction.SOUTH : Direction.NORTH;
        c.put(y + peak, radius == 0 ? Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState()
                : stairs(Blocks.DEEPSLATE_TILE_STAIRS, uphill));
        int flag = y + (tower.rear() ? 30 : 34);
        if (radius == 0) {
            c.fill(y + peak + 1, flag + 1, finish.fence.defaultBlockState());
        } else if (tower.dz() == 0 && tower.dx() >= 1 && tower.dx() <= 2) {
            c.put(flag, Blocks.WOOL.red().defaultBlockState());
            if (tower.dx() == 1) c.put(flag - 1, Blocks.WOOL.brown().defaultBlockState());
        }
    }

    private static BlockState keepTimber(Finish finish) {
        return switch (finish) {
            case DESERT -> Blocks.STRIPPED_BIRCH_LOG.defaultBlockState();
            case SAVANNA -> Blocks.STRIPPED_ACACIA_LOG.defaultBlockState();
            case SWAMP -> Blocks.STRIPPED_MANGROVE_LOG.defaultBlockState();
            case JUNGLE -> Blocks.STRIPPED_JUNGLE_LOG.defaultBlockState();
            default -> Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
        };
    }

    private static void keepCourt(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                   int x, int y, int z) {
        int side = Math.abs(x);
        c.pad(y + GROUND, side <= 3 ? m.trim() : m.road(), z <= KEEP_FRONT + 2 && side <= 5 ? 14 : 5);
        if (z <= KEEP_FRONT + 2 && side <= 5) {
            c.put(y + THRONE, m.trim());
            if (side == 5 || z == KEEP_FRONT + 2) c.put(y + THRONE + 1, finish.fence.defaultBlockState());
            if (side == 4 && z == KEEP_FRONT + 1) c.fill(y, y + THRONE - 1, m.trim());
        }
        if (side >= 6 && side <= 13 && (z == KEEP_FRONT + 3 || z == 2)) {
            c.put(y, m.trim());
            c.put(y + 1, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        }
        if ((side == 4 && z == -4) || (side == 14 && z == -5)) {
            c.fill(y, y + 1, m.trim());
            c.put(y + 2, LANTERN);
        }
    }

    private static void keepVault(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m,
                                   int x, int y, int z, int slot) {
        c.put(y + BASEMENT, m.trim());
        int side = Math.abs(x);
        boolean inside = side < KEEP_HALL_HALF && z > KEEP_HALL_REAR && z < -10;
        c.fill(y + BASEMENT + 1, y + GROUND - 1, inside ? AIR : m.brick());
        if (!inside) return;
        if (side <= 2 && (z == -33 || z == -28 || z == -23 || z == -18 || z == -13)) {
            c.put(y + BASEMENT, side == 2 ? Blocks.OCHRE_FROGLIGHT.defaultBlockState() : Blocks.POLISHED_BLACKSTONE.defaultBlockState());
        }
        if (side == 4 && (z == -33 || z == -27 || z == -21 || z == -15)) c.put(y + GROUND - 1, HANGING_CANDLE_LAMP);
        if (side == 11 && (z == -34 || z == -17)) {
            c.fill(y + BASEMENT + 1, y + GROUND - 1, m.trim());
            c.put(y + BASEMENT + 3, Blocks.GILDED_BLACKSTONE.defaultBlockState());
        }
        if (x == 0 && z == -34) {
            c.put(y + BASEMENT + 1, Blocks.GILDED_BLACKSTONE.defaultBlockState());
            c.put(y + BASEMENT + 2, LANTERN);
        }
        putTreasure(c, x, y, slot);
    }

    private static void keepRooms(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                   int x, int y, int z) {
        int side = Math.abs(x);
        if (side <= 2 && z >= -34) {
            BlockState runner = side == 2 && Math.floorMod(z, 6) == 0
                    ? Blocks.OCHRE_FROGLIGHT.defaultBlockState() : m.cloth();
            c.put(y + GROUND, runner);
            c.put(y + THRONE, runner);
        }
        if (side <= 2 && (z == -16 || z == -24 || z == -32)) chandelier(c, m, x, y + THRONE - 1);
        if (side == 6 && (z == -19 || z == -26 || z == -34)) {
            c.put(y + THRONE - 1, HANGING_CANDLE_LAMP);
            c.put(y + UPPER_CEILING - 1, HANGING_CANDLE_LAMP);
        }
        if (x == -7 && z >= -20 && z <= -17) {
            c.put(y, z == -19 ? Blocks.LECTERN.defaultBlockState() : m.wood());
            if (z == -17) c.put(y + 1, LANTERN);
        }
        if (x == 8 && z >= -20 && z <= -16) {
            c.put(y, z == -18 ? Blocks.SMITHING_TABLE.defaultBlockState() : Blocks.BARREL.defaultBlockState());
        }
        if ((x == 12 && z == -25) || (x == -11 && z == -18)) c.put(y + THRONE - 1, HANGING_CANDLE_LAMP);
        if (side == 7 && z == -34) c.put(y, LANTERN);

        throne(c, m, finish, x, y + THRONE, z);
        if (side <= 3 && z == -33) {
            c.put(y + THRONE + 5, m.trim());
            if (side == 2) c.put(y + THRONE + 4, HANGING_CANDLE_LAMP);
        }
        keepPrivateRooms(c, m, finish, x, y + THRONE, z);
    }

    private static void keepPrivateRooms(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m,
                                          Finish finish, int x, int floor, int z) {
        int side = Math.abs(x);
        if (side < 7 || side >= KEEP_HALL_HALF || z < -35 || z > -26) return;
        if (z == -26) {
            boolean door = side == 9 || side == 10;
            c.fill(floor + (door ? 4 : 1), floor + 7, door ? m.trim() : m.wood());
        } else if (side == 7) {
            c.fill(floor + 1, floor + 7, m.wood());
        } else if (x < 0) {
            if (x == -10 && (z == -32 || z == -31)) {
                c.put(floor + 1, Blocks.BED.pick(finish.color).defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH)
                        .setValue(BedBlock.PART, z == -32 ? BedPart.HEAD : BedPart.FOOT));
            }
            if (side >= 9 && side <= 11 && z >= -33 && z <= -31) c.put(floor + 4, side == 10 ? m.cloth() : m.wood());
            if ((side == 9 || side == 11) && z == -33) c.fill(floor + 1, floor + 3, m.trim());
            if (side == 12 && (z == -34 || z == -32)) c.fill(floor + 1, floor + 3, Blocks.BOOKSHELF.defaultBlockState());
            if (side == 11 && z == -29) c.put(floor + 1, LANTERN);
        } else {
            if (x == 10 && z >= -33 && z <= -31) {
                c.put(floor + 1, z == -32 ? Blocks.CARTOGRAPHY_TABLE.defaultBlockState() : m.wood());
                if (z == -33) c.put(floor + 2, LANTERN);
            }
            if (x == 9 && (z == -31 || z == -33)) c.put(floor + 1, stairs(finish.stairs, Direction.WEST));
            if (x == 12 && z == -35) c.put(floor + 1, Blocks.GRINDSTONE.defaultBlockState());
            if (x == 12 && z == -34) c.put(floor + 1, Blocks.BARREL.defaultBlockState());
            if (x == 10 && z == -29) c.put(floor + 7, HANGING_CANDLE_LAMP);
        }
    }

    private static boolean isHall(int x, int z) {
        return Math.abs(x) <= HALL_HALF && z >= REAR && z <= FRONT;
    }

    private static boolean isTower(int x, int z) {
        int across = Math.abs(Math.abs(x) - 19);
        int along = Math.min(Math.abs(z + 47), Math.abs(z + 12));
        return across <= 4 && along <= 4 && across + along <= 7;
    }

    private static boolean contains(int x, int z) {
        return isHall(x, z) || isTower(x, z);
    }

    private static boolean exterior(int x, int z) {
        return !contains(x - 1, z) || !contains(x + 1, z) || !contains(x, z - 1) || !contains(x, z + 1);
    }

    private static int hipHeight(int x, int z) {
        int crossRise = Math.max(0, HALL_HALF - Math.abs(x)) * 2 / 5;
        int endRise = Math.min(z - REAR, FRONT - z);
        return 17 + Math.min(crossRise, endRise);
    }

    private static void hipRoof(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                int x, int y, int z, int height) {
        int eave = y + height - 1;
        c.put(eave, height == 17 ? m.trim() : m.roof());
        if (x == 0 && height >= 23) {
            c.put(y + height, m.trim());
            if (z == -39 || z == -21) c.put(y + height + 1, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState());
            return;
        }
        Direction uphill = Direction.NORTH;
        int rise = height;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            int newX = x + direction.getStepX();
            int newZ = z + direction.getStepZ();
            if (!isHall(newX, newZ)) continue;
            int next = hipHeight(newX, newZ);
            if (next > rise) {
                uphill = direction;
                rise = next;
            }
        }
        c.put(y + height, rise > height ? stairs(finish.roofStairs, uphill) : finish.roofSlab.defaultBlockState());
    }

    private static void domedTower(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                   int x, int y, int z) {
        int dx = x - (x < 0 ? -19 : 19);
        int dz = z - (z < -29 ? -47 : -12);
        int radius = dx * dx + dz * dz;
        int crest = radius <= 1 ? 28 : radius <= 5 ? 27 : radius <= 10 ? 26
                : radius <= 17 ? 24 : radius <= 24 ? 22 : 21;
        c.put(y + DOME_DRUM, m.trim());
        c.fill(y + DOME_DRUM + 1, y + crest - 1, m.roof());
        Direction towardCrown = Math.abs(dx) >= Math.abs(dz)
                ? dx < 0 ? Direction.EAST : Direction.WEST : dz < 0 ? Direction.SOUTH : Direction.NORTH;
        c.put(y + crest, radius <= 1 ? finish.roofSlab.defaultBlockState() : stairs(finish.roofStairs, towardCrown));
        if (dx == 0 && dz == 0) {
            c.put(y + crest, m.trim());
            c.fill(y + crest + 1, y + FLAG_HEAD + 1, finish.fence.defaultBlockState());
            c.put(y + FLAG_HEAD + 2, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState());
        }
        if (dx >= 1 && dx <= 3 && dz == 0) {
            c.put(y + FLAG_HEAD, m.cloth());
            if (dx < 3) c.put(y + FLAG_HEAD - 1, Blocks.WOOL.white().defaultBlockState());
        }
        if (dx == 3 && dz == 1) c.put(y + FLAG_HEAD, m.cloth());
    }

    private static void sideButtress(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                     int x, int y) {
        Direction inward = x < 0 ? Direction.EAST : Direction.WEST;
        c.pad(y + GROUND, m.trim(), 17);
        c.fill(y, y + 11, m.trim());
        c.put(y + 1, m.brick());
        c.put(y + 12, stairs(finish.roofStairs, inward));
    }

    private static void ornateWall(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                   int x, int y, int z, boolean tower, int limit) {
        int side = Math.abs(x);
        int window = windowDistance(x, z);
        boolean entrance = z == FRONT && side <= 3;
        int arch = side == 0 ? 6 : side <= 1 ? 5 : side == 2 ? 4 : 3;
        for (int offset = 0; offset <= limit; offset++) {
            int floor = offset < THRONE ? GROUND : THRONE;
            int above = offset - floor;
            boolean glazed = window >= 0 && windowOpening(window, above);
            boolean balconyDoor = entrance && side <= 2 && floor == THRONE && above >= 1 && above <= (side == 2 ? 3 : 4);
            if (glazed || balconyDoor || (entrance && offset < arch)) {
                c.put(y + offset, AIR);
            } else {
                boolean frame = window >= 0 && window <= 2 && above >= 2 && above <= 6;
                boolean plinth = offset == 0 || offset == 7 || offset == 8 || offset == 15 || offset == 16 || offset == limit;
                boolean pilaster = (z == FRONT || z == REAR) ? side == 4 || side == 15 : Math.floorMod(z, 8) == 4;
                boolean slit = tower && !plinth && !pilaster && (above == 3 || above == 4)
                        && Math.floorMod(x + z, 5) == 1;
                c.put(y + offset, slit ? Blocks.STAINED_GLASS.pick(finish.color).defaultBlockState()
                        : frame || plinth || pilaster || entrance ? m.trim() : m.brick());
            }
        }
    }

    private static int windowDistance(int x, int z) {
        int side = Math.abs(x);
        if (side == HALL_HALF && z >= -41 && z <= -19) {
            return Math.min(Math.abs(z + 39), Math.min(Math.abs(z + 31), Math.abs(z + 23)));
        }
        if ((z == FRONT || z == REAR) && side >= 5 && side <= 14) return Math.min(Math.abs(side - 7), Math.abs(side - 12));
        return -1;
    }

    private static boolean windowOpening(int distance, int above) {
        return distance <= 1 && above >= 3 && above <= 5 && (above < 5 || distance == 0);
    }

    private static void wall(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                             int x, int y, int z, boolean tower, int roofHeight, int eaves, int crown,
                             boolean twoStories) {
        int absX = Math.abs(x);
        int bay = Math.floorMod(z <= REAR || z >= FRONT ? x : z, 6);
        int limit = tower ? crown : z == FRONT || z == REAR ? roofHeight - 1 : eaves - 1;
        int balconyFloor = twoStories ? THRONE : QUARTERS;
        boolean gate = z == FRONT && absX <= 3;
        boolean balconyDoor = z == FRONT && absX <= 2;
        int gateHeight = absX <= 1 ? 5 : absX == 2 ? 4 : 3;
        for (int offset = 0; offset <= limit; offset++) {
            int story = offset < THRONE ? GROUND : twoStories || offset < QUARTERS ? THRONE
                    : offset < ARMORY ? QUARTERS : ARMORY;
            int above = offset - story;
            if (gate && offset < gateHeight || balconyDoor && above >= 1 && above <= 4 && story == balconyFloor) {
                c.put(y + offset, AIR);
                continue;
            }
            boolean arch = gate && offset == gateHeight || balconyDoor && story == balconyFloor && above == 5;
            boolean trim = above == 0 || bay == 0 || arch || offset == limit;
            boolean glazed = !trim && above >= 2 && above <= 5
                    && (above == 5 ? bay == 3 : bay == 2 || bay == 3)
                    && !(gate && offset < 7) && !(balconyDoor && story == balconyFloor);
            c.put(y + offset, glazed ? Blocks.STAINED_GLASS.pick(finish.color).defaultBlockState()
                    : trim ? m.trim() : m.brick());
        }
    }

    private static void roof(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                             int x, int y, int z, int roofHeight) {
        int absX = Math.abs(x);
        if (absX == 0) {
            c.put(y + roofHeight, m.trim());
            if (z == -30) c.put(y + roofHeight + 1, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState());
        } else {
            boolean rise = Math.floorMod(HALL_HALF - absX, 3) == 0;
            c.put(y + roofHeight, rise ? stairs(finish.roofStairs, x > 0 ? Direction.WEST : Direction.EAST) : m.roof());
        }
        if (z == FRONT || z == REAR) c.put(y + roofHeight - 1, m.trim());
    }

    private static void crown(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                              int x, int y, int z, int deck, boolean twoStories) {
        int absX = Math.abs(x);
        int towerZ = z < -29 ? -47 : -12;
        boolean rim = Math.abs(absX - 19) == 4 || Math.abs(z - towerZ) == 4;
        c.put(y + deck, m.trim());
        if (rim) {
            c.put(y + deck + 1, m.brick());
            if (Math.floorMod(x + z, 2) == 0) c.put(y + deck + 2, m.trim());
        }
        if (absX == 19 && z == towerZ) {
            c.fill(y + deck + 1, y + deck + 5, finish.fence.defaultBlockState());
            c.put(y + deck + 4, m.cloth());
            c.put(y + deck + 5, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState());
        }
        if (!twoStories && absX == 22 && z == towerZ) {
            Direction facing = x > 0 ? Direction.WEST : Direction.EAST;
            c.fill(y + ARMORY + 1, y + TOWER_DECK + 1,
                    Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, facing));
        }
        if (absX == 23 && z == towerZ) c.put(y + deck + 1, m.brick());
    }

    private static void forecourt(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                  int x, int y, int z, int balconyFloor) {
        int absX = Math.abs(x);
        boolean balcony = absX <= 9 && z <= FRONT + 4;
        c.pad(y + GROUND, absX <= 4 ? m.trim() : m.road(), balcony ? balconyFloor + 5 : 6);
        if (balcony) {
            c.put(y + balconyFloor, m.trim());
            if (absX == 9 || z == FRONT + 4) c.put(y + balconyFloor + 1, finish.fence.defaultBlockState());
            if (absX == 8 && z == FRONT + 3) c.fill(y, y + balconyFloor - 1, m.trim());
            if (z == FRONT + 3 && absX == 7) {
                c.put(y + balconyFloor + 1, LANTERN);
                c.put(y + balconyFloor - 1, HANGING_CANDLE_LAMP);
            }
        }
        if (absX >= 11 && absX <= 15 && z >= -5 && z <= 2) {
            boolean border = absX == 11 || absX == 15 || z == -5 || z == 2;
            c.put(y, border ? m.trim() : Blocks.WATER.defaultBlockState());
            if (absX == 13 && z == -2) {
                c.put(y, Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
                c.put(y + 1, LANTERN);
            }
        }
        if (absX == 7 && z == 4) {
            c.fill(y, y + 2, m.trim());
            c.put(y + 3, LANTERN);
        }
        if (z == FRONT + 1 && absX == 10) {
            c.put(y + 11, Blocks.WALL_BANNER.pick(finish.color).defaultBlockState()
                    .setValue(WallBannerBlock.FACING, Direction.SOUTH));
        }
    }

    private static void balconyFront(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                     int x, int y, int z) {
        int side = Math.abs(x);
        if (z == FRONT + 1 && (side == 4 || side == 11)) {
            c.fill(y, y + THRONE - 1, m.trim());
            c.put(y + 1, m.brick());
            c.put(y + THRONE - 1, stairs(finish.roofStairs, Direction.NORTH));
            c.fill(y + THRONE, y + THRONE + 1, m.trim());
            c.put(y + THRONE + 2, LANTERN);
        }
        if (z > FRONT + 4 && z <= FRONT + 5 && side <= 7) {
            c.put(y + THRONE, finish.roofSlab.defaultBlockState());
        }
        if (z == FRONT + 4 && (side == 0 || side == 4 || side == 8)) {
            c.put(y + THRONE + 1, m.trim());
            c.put(y + THRONE + 2, LANTERN);
        }
        if (z == FRONT + 1 && side == 4) {
            c.put(y + 13, Blocks.WALL_BANNER.pick(finish.color).defaultBlockState()
                    .setValue(WallBannerBlock.FACING, Direction.SOUTH));
        }
    }

    private static void buildVault(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m,
                                   int x, int y, int z, boolean hall, int treasureSlot) {
        int side = Math.abs(x);
        boolean vault = hall && side < HALL_HALF && z > REAR && z < FRONT;
        c.put(y + BASEMENT, m.trim());
        c.fill(y + BASEMENT + 1, y + GROUND - 1, vault ? AIR : m.brick());
        if (!vault) return;
        if (side == 15 && (z == -45 || z == -38 || z == -25 || z == -19)) {
            c.fill(y + BASEMENT + 1, y + GROUND - 1, m.trim());
        }
        if ((side == 6 || side == 14) && Math.floorMod(z, 7) == 0) c.put(y + GROUND - 1, HANGING_CANDLE_LAMP);
        if (side <= 2 && z <= -45 && z >= -47) c.put(y + BASEMENT, Blocks.GILDED_BLACKSTONE.defaultBlockState());
        if (side == 2 && z == -46) c.put(y + BASEMENT + 1, Blocks.RAW_GOLD_BLOCK.defaultBlockState());
        if (side == 14 && (z == -42 || z == -30 || z == -22)) c.put(y + BASEMENT + 1, Blocks.BARREL.defaultBlockState());

        putTreasure(c, x, y, treasureSlot);
    }

    private static void putTreasure(MedievalCityPiece.BuildColumns c, int x, int y, int treasureSlot) {
        if (treasureSlot < 0) return;
        String table = treasureSlot == 0 || treasureSlot == 11 ? "royal_treasure_heirloom"
                : (treasureSlot % 3 == 1 ? "royal_treasure_supplies" : "royal_treasure");
        c.loot(y + BASEMENT + 1, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, x < 0 ? Direction.EAST : Direction.WEST), table);
    }

    private static int treasureSlot(int x, int z, int treasureChests) {
        return treasureSlot(x, z, treasureChests, 10, TREASURE_ROWS);
    }

    private static int treasureSlot(int x, int z, int treasureChests, int side, int[] rows) {
        if (Math.abs(x) != side || treasureChests <= 0) return -1;
        for (int i = 0; i < rows.length; i++) {
            if (z != rows[i]) continue;
            int slot = i * 2 + (x > 0 ? 1 : 0);
            return slot < Math.clamp(treasureChests, 6, 12) ? slot : -1;
        }
        return -1;
    }

    private static void residence(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                  int x, int y, int z) {
        int side = Math.abs(x);
        if (side <= 2 && z > -44) {
            BlockState runner = side == 2 && Math.floorMod(z, 8) == 4
                    ? Blocks.OCHRE_FROGLIGHT.defaultBlockState() : m.cloth();
            c.put(y + GROUND, runner);
            c.put(y + THRONE, runner);
        }
        if (side == 10 && (z == -19 || z == -25 || z == -34 || z == -41)) {
            c.fill(y, y + THRONE - 1, m.trim());
        }
        if (side <= 2 && (z == -20 || z == -33 || z == -42)) chandelier(c, m, x, y + THRONE - 1);
        if ((side == 4 && z == -11) || (side == 7 && (z == -16 || z == -37 || z == -46))) c.put(y, LANTERN);
        if ((x == 14 && z == -26) || (x == -11 && z == -19)) c.put(y + THRONE - 1, HANGING_CANDLE_LAMP);
        if (x == -8 && z == -24) c.put(y + UPPER_CEILING - 1, HANGING_CANDLE_LAMP);

        reception(c, m, finish, x, y, z);
        throneRoom(c, m, finish, x, y + THRONE, z);
        royalBedroom(c, m, finish, x, y + THRONE, z);
    }

    private static void ornateInteriors(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                        int x, int y, int z) {
        int side = Math.abs(x);
        int window = side == HALL_HALF - 1 ? windowDistance(x < 0 ? -HALL_HALF : HALL_HALF, z)
                : z == FRONT - 1 ? windowDistance(x, FRONT) : z == REAR + 1 ? windowDistance(x, REAR) : -1;
        if (window == 0 || window == 1) {
            BlockState glass = Blocks.STAINED_GLASS.pick(finish.color).defaultBlockState();
            int top = window == 0 ? 5 : 4;
            c.fill(y + GROUND + 3, y + GROUND + top, glass);
            c.fill(y + THRONE + 3, y + THRONE + top, glass);
        }
        if (side >= 4 && side <= 14 && z >= -46 && z <= -13 && ((x + z) & 1) == 0) c.put(y + GROUND, m.trim());
        if (z == -20 || z == -33 || z == -42) {
            if (side >= 3 && side <= 10) {
                int rib = 7 - (side - 3) / 3;
                c.put(y + rib, side == 10 ? m.trim() : stairs(finish.roofStairs, x < 0 ? Direction.EAST : Direction.WEST));
            }
            if (side == 3) c.put(y + 6, HANGING_CANDLE_LAMP);
            if (x == 0) c.put(y + 6, Blocks.GOLD_BLOCK.defaultBlockState());
        }
        if (z == -34 && side <= 3) {
            c.fill(y + THRONE + 1, y + THRONE + 6, side == 2 ? m.cloth() : m.trim());
        }
        if (z == -32 && side <= 3) {
            c.put(y + THRONE + 5, side == 3 ? m.trim() : finish.roofSlab.defaultBlockState());
            if (side == 2) c.put(y + THRONE + 4, HANGING_CANDLE_LAMP);
        }
        if (side == 3 && z >= -32 && z <= -29) c.put(y + THRONE, Blocks.GILDED_BLACKSTONE.defaultBlockState());

        bedCanopy(c, m, x, y + THRONE, z);
        commandRoom(c, m, finish, x, y + THRONE, z);
        vaultDecoration(c, m, x, y, z);
    }

    private static void bedCanopy(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m,
                                  int x, int floor, int z) {
        if (x < -13 || x > -9 || z < -46 || z > -42) return;
        boolean corner = (x == -13 || x == -9) && (z == -46 || z == -42);
        if (corner) c.fill(floor + 1, floor + 4, m.trim());
        else c.put(floor + 4, x == -11 ? m.cloth() : m.wood());
        if ((x == -12 || x == -10) && z == -45) c.put(floor + 3, HANGING_CANDLE_LAMP);
    }

    private static void commandRoom(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                    int x, int floor, int z) {
        if (z == -38 && x >= 6 && x <= 17) {
            boolean doorway = x == 10 || x == 11;
            c.fill(floor + (doorway ? 4 : 1), floor + 7, doorway ? m.trim() : m.wood());
        }
        if (x == 6 && z >= -49 && z <= -39) c.fill(floor + 1, floor + 7, m.wood());
        if (x >= 10 && x <= 12 && z >= -45 && z <= -43) {
            c.put(floor + 1, x == 11 && z == -44 ? Blocks.CARTOGRAPHY_TABLE.defaultBlockState() : m.wood());
            if (z == -45 && (x == 10 || x == 12)) c.put(floor + 2, LANTERN);
        }
        if (x == 15 && z == -46) c.put(floor + 1, Blocks.GRINDSTONE.defaultBlockState());
        if (x == 15 && z == -45) c.put(floor + 1, Blocks.BARREL.defaultBlockState());
        if ((x == 9 || x == 13) && z >= -44 && z <= -43) {
            c.put(floor + 1, stairs(finish.stairs, x == 9 ? Direction.WEST : Direction.EAST));
        }
        if (x == 11 && z == -41) c.put(floor + 7, HANGING_CANDLE_LAMP);
    }

    private static void vaultDecoration(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m,
                                        int x, int y, int z) {
        if (Math.abs(x) <= 3 && z >= -42 && z <= -16 && Math.floorMod(x + z, 4) == 0) {
            c.put(y + BASEMENT, Blocks.POLISHED_BLACKSTONE.defaultBlockState());
        }
        if (Math.abs(x) == 12 && (z == -46 || z == -37)) {
            c.fill(y + BASEMENT + 1, y + GROUND - 1, m.trim());
            c.put(y + BASEMENT + 2, Blocks.GILDED_BLACKSTONE.defaultBlockState());
        }
        if (x == 0 && z == -46) {
            c.put(y + BASEMENT + 1, Blocks.GILDED_BLACKSTONE.defaultBlockState());
            c.put(y + BASEMENT + 2, LANTERN);
        }
    }

    private static void reception(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                  int x, int feet, int z) {
        if (x == -8 && z >= -25 && z <= -21) {
            c.put(feet, z == -23 ? Blocks.LECTERN.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST) : m.wood());
            if (z == -25 || z == -21) c.put(feet + 1, LANTERN);
        }
        if (x == -11 && z >= -27 && z <= -22) c.put(feet, stairs(finish.stairs, Direction.EAST));
        if (x == 9 && z >= -24 && z <= -21) c.put(feet, stairs(finish.stairs, Direction.WEST));
        if (x == 8 && z >= -30 && z <= -26) {
            c.put(feet, z == -29 ? Blocks.SMITHING_TABLE.defaultBlockState() : Blocks.BARREL.defaultBlockState());
            if (z == -30 || z == -26) c.put(feet + 1, LANTERN);
        }
        if (Math.abs(x) == 3 && (z == -47 || z == -46)) c.put(feet, stairs(finish.stairs, Direction.SOUTH));
    }

    private static void throneRoom(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                   int x, int floor, int z) {
        throne(c, m, finish, x, floor, z);
        if (x == 8 && z >= -25 && z <= -20) {
            c.put(floor + 1, z == -23 ? Blocks.CARTOGRAPHY_TABLE.defaultBlockState() : m.wood());
            if (z == -25 || z == -20) c.put(floor + 2, LANTERN);
        }
        if ((x == 7 || x == 9) && (z == -24 || z == -22 || z == -20)) {
            c.put(floor + 1, stairs(finish.stairs, x == 7 ? Direction.WEST : Direction.EAST));
        }
        if (x == 14 && z <= -43 && z >= -47) c.fill(floor + 1, floor + 3, Blocks.BOOKSHELF.defaultBlockState());
        if ((x == 11 && (z == -17 || z == -42)) || (x == -4 && (z == -18 || z == -26 || z == -41))) {
            c.put(floor + 7, HANGING_CANDLE_LAMP);
        }
    }

    private static void royalBedroom(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                     int x, int floor, int z) {
        if (z == -36 && x >= -17 && x <= -6) {
            boolean doorway = x == -10 || x == -9;
            c.fill(floor + (doorway ? 4 : 1), floor + 7, doorway ? m.trim() : m.wood());
        }
        if (x == -6 && z <= -37 && z >= -49) c.fill(floor + 1, floor + 7, m.wood());
        if (x == -11 && (z == -44 || z == -43)) {
            c.put(floor + 1, Blocks.BED.pick(finish.color).defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH)
                    .setValue(BedBlock.PART, z == -44 ? BedPart.HEAD : BedPart.FOOT));
        }
        if ((x == -9 || x == -13) && z == -44) {
            c.put(floor + 1, m.wood());
            c.put(floor + 2, LANTERN);
        }
        if (x == -15 && z >= -47 && z <= -44) c.fill(floor + 1, floor + 3, Blocks.BOOKSHELF.defaultBlockState());
        if (x == -14 && z == -41) {
            c.put(floor + 1, Blocks.BARREL.defaultBlockState());
            c.put(floor + 2, LANTERN);
        }
        if (x == -8 && z >= -41 && z <= -39) c.put(floor + 1, stairs(finish.stairs, Direction.EAST));
        if (x == -12 && z == -38) c.put(floor + 7, HANGING_CANDLE_LAMP);
    }

    private static void furnish(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                int x, int y, int z) {
        int side = Math.abs(x);
        if (side <= 2 && z > -43) {
            var carpet = Blocks.CARPET.pick(finish.color).defaultBlockState();
            c.put(y, carpet);
            if (z >= -30 && z < FRONT) c.put(y + THRONE, m.cloth());
        }
        if (side == 10 && (z == -19 || z == -25 || z == -34 || z == -41)) {
            c.fill(y, y + THRONE - 1, m.trim());
        }
        if (side <= 2 && (z == -20 || z == -33 || z == -42)) chandelier(c, m, x, y + THRONE - 1);
        if (side == 7 && (z == -16 || z == -37)) c.put(y, LANTERN);

        governance(c, m, finish, x, y + THRONE, z);
        quarters(c, m, finish, x, y + QUARTERS, z);
        military(c, m, finish, x, y + ARMORY, z);
    }

    private static void chandelier(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, int x, int y) {
        if (x == 0) {
            c.fill(y - 2, y, m.trim());
        } else {
            c.put(y - 2, Blocks.IRON_BARS.defaultBlockState()
                    .setValue(x < 0 ? BlockStateProperties.EAST : BlockStateProperties.WEST, true));
            c.put(y - 3, HANGING_CANDLE_LAMP);
        }
    }

    private static void governance(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                   int x, int floor, int z) {
        int side = Math.abs(x);
        throne(c, m, finish, x, floor, z);
        if (side == 9 && z >= -44 && z <= -38) {
            c.put(floor + 1, z == -41 && x > 0 ? Blocks.CARTOGRAPHY_TABLE.defaultBlockState() : m.wood());
        }
        if ((side == 8 || side == 10) && (z == -43 || z == -41 || z == -39)) {
            c.put(floor + 1, stairs(finish.stairs, Direction.NORTH));
        }
        if (side == 14 && z <= -43 && z >= -47) c.fill(floor + 1, floor + 3, Blocks.BOOKSHELF.defaultBlockState());
        if (side == 11 && (z == -42 || z == -37 || z == -17)) c.put(floor + 7, HANGING_CANDLE_LAMP);
        if (side == 4 && z <= -41 && z >= -48 && z != -44) c.fill(floor + 1, floor + 4, m.wood());
        if (side <= 2 && z == -46) {
            c.put(floor + 1, x == 0 ? Blocks.LECTERN.defaultBlockState() : m.wood());
            if (side == 2) c.put(floor + 2, LANTERN);
        }
        if (side == 2 && z == -45) c.put(floor + 1, stairs(finish.stairs, Direction.NORTH));
    }

    private static void throne(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                               int x, int floor, int z) {
        int side = Math.abs(x);
        if (side <= 2 && z <= -30 && z >= -33) c.put(floor, m.cloth());
        if (z == -31 && side <= 1) {
            c.put(floor + 1, x == 0 ? stairs(finish.stairs, Direction.NORTH) : Blocks.GOLD_BLOCK.defaultBlockState());
            if (x != 0) c.put(floor + 2, LANTERN);
        }
        if (z == -32 && x == 0) c.fill(floor + 1, floor + 3, m.trim());
    }

    private static void quarters(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                 int x, int floor, int z) {
        int side = Math.abs(x);
        if (z == -33 && side >= 6 && side != 10 && side < 17) c.fill(floor + 1, floor + 7, m.wood());
        if (z == -33 && side == 10) c.fill(floor + 4, floor + 7, m.trim());
        if (x < 0 && (side == 8 || side == 11) && (z == -44 || z == -43)) {
            c.put(floor + 1, Blocks.BED.pick(finish.color).defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH)
                    .setValue(BedBlock.PART, z == -44 ? BedPart.HEAD : BedPart.FOOT));
        }
        if (x > 0 && side == 8 && z <= -43 && z >= -47) c.fill(floor + 1, floor + 3, Blocks.BOOKSHELF.defaultBlockState());
        if (x > 0 && side == 6 && z == -44) c.put(floor + 1, Blocks.LECTERN.defaultBlockState());
        if (x < 0 && side == 12 && z <= -43 && z >= -45) c.put(floor + 1, Blocks.BARREL.defaultBlockState());
        if (z >= -25 && z <= -20 && x == -8) c.put(floor + 1, m.wood());
        if ((x == -9 || x == -7) && (z == -24 || z == -22 || z == -20)) {
            c.put(floor + 1, stairs(finish.stairs, x == -9 ? Direction.WEST : Direction.EAST));
        }
        if (x == 8 && z >= -24 && z <= -20) c.put(floor + 1, stairs(finish.stairs, Direction.EAST));
        if (x == 6 && z == -22) c.put(floor + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
        if (side == 5 && (z == -42 || z == -23 || z == -15)) c.put(floor + 7, HANGING_CANDLE_LAMP);
    }

    private static void military(MedievalCityPiece.BuildColumns c, MedievalCityPiece.Palette m, Finish finish,
                                 int x, int floor, int z) {
        if (x == -10 && z <= -31 && z >= -44) c.put(floor + 1, switch (Math.floorMod(z, 5)) {
            case 0 -> Blocks.SMITHING_TABLE.defaultBlockState();
            case 1 -> Blocks.GRINDSTONE.defaultBlockState();
            case 2 -> Blocks.ANVIL.defaultBlockState();
            default -> Blocks.BARREL.defaultBlockState();
        });
        if (x >= -2 && x <= 2 && z >= -35 && z <= -32) {
            c.put(floor + 1, z == -33 && x == 0 ? Blocks.CARTOGRAPHY_TABLE.defaultBlockState() : m.wood());
            if (x == -2 && z == -34) c.put(floor + 2, LANTERN);
        }
        if (z == -38 && (x == -2 || x == 2)) c.put(floor + 1, stairs(finish.stairs, Direction.NORTH));
        if (x >= 5 && x <= 8 && z >= -19 && z <= -16) c.put(floor, m.trim());
        if (x == 7 && z == -18) {
            c.put(floor + 1, Blocks.POLISHED_ANDESITE.defaultBlockState());
            c.put(floor + 2, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH));
        }
        if ((x == 5 || x == -5) && (z == -45 || z == -28 || z == -16)) c.put(floor + 1, LANTERN);
    }

    private static void staircase(MedievalCityPiece.BuildColumns c, Finish finish, int x, int y, int z, List<StairRun> runs) {
        for (var run : runs) {
            int step = run.stepAt(x, z);
            if (step == Integer.MIN_VALUE) continue;
            c.put(y + step, stairs(finish.stairs, run.direction()));
            c.fill(y + step + 1, y + step + 3, AIR);
        }
    }

    private static BlockState stairs(Block block, Direction rise) {
        return block.defaultBlockState().setValue(StairBlock.FACING, rise);
    }
}
