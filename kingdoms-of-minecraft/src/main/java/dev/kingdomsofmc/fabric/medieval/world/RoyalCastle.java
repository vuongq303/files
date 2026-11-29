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
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;

/** Chunk-local geometry for the royal residence and guarded vault. */
public final class RoyalCastle {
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
    private static final int[] TREASURE_ROWS = {-43, -39, -35, -31, -27, -23};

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

    private static final List<StairRun> ORIGINAL_STAIRS = List.of(
            new StairRun(BASEMENT, GROUND, 15, -36, Direction.SOUTH),
            new StairRun(GROUND, THRONE, 12, -28, Direction.NORTH),
            new StairRun(THRONE, QUARTERS, 15, -36, Direction.SOUTH),
            new StairRun(QUARTERS, ARMORY, 12, -28, Direction.NORTH));

    private enum Finish {
        PLAINS(DyeColor.BLUE, Blocks.SPRUCE_STAIRS, Blocks.STONE_BRICK_STAIRS, Blocks.OAK_FENCE),
        DESERT(DyeColor.ORANGE, Blocks.BIRCH_STAIRS, Blocks.SMOOTH_SANDSTONE_STAIRS, Blocks.BIRCH_FENCE),
        TAIGA(DyeColor.GREEN, Blocks.SPRUCE_STAIRS, Blocks.DARK_OAK_STAIRS, Blocks.SPRUCE_FENCE),
        SNOW(DyeColor.LIGHT_BLUE, Blocks.SPRUCE_STAIRS, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.SPRUCE_FENCE),
        SAVANNA(DyeColor.RED, Blocks.ACACIA_STAIRS, Blocks.SMOOTH_RED_SANDSTONE_STAIRS, Blocks.ACACIA_FENCE),
        SWAMP(DyeColor.PURPLE, Blocks.MANGROVE_STAIRS, Blocks.MUD_BRICK_STAIRS, Blocks.MANGROVE_FENCE),
        JUNGLE(DyeColor.LIME, Blocks.JUNGLE_STAIRS, Blocks.COBBLESTONE_STAIRS, Blocks.JUNGLE_FENCE);

        final DyeColor color;
        final Block stairs;
        final Block roofStairs;
        final Block fence;

        Finish(DyeColor color, Block stairs, Block roofStairs, Block fence) {
            this.color = color;
            this.stairs = stairs;
            this.roofStairs = roofStairs;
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

    static boolean place(MedievalCityPiece.Columns c, CityLayout layout, MedievalCityPiece.Palette m,
                         int treasureChests, boolean twoStories) {
        BlockPos center = layout.center();
        int x = c.x - center.getX();
        int z = c.z - center.getZ();
        int y = center.getY();
        boolean tower = isTower(x, z);
        boolean hall = isHall(x, z);
        int absX = Math.abs(x);
        if (!tower && !hall && (absX > 23 || z <= FRONT || z > 6)) return false;
        Finish finish = Finish.forProvince(m.province());
        if (!tower && !hall) {
            forecourt(c, m, finish, x, y, z, twoStories ? THRONE : QUARTERS);
            return true;
        }
        int treasureSlot = treasureSlot(x, z, treasureChests);
        if (treasureSlot >= 0 && c.level.getBlockState(new BlockPos(c.x, y + BASEMENT + 1, c.z)).is(Blocks.CHEST)) {
            return true;
        }
        int eaves = twoStories ? UPPER_CEILING : TOWER_DECK;
        int crown = twoStories ? TOWER_CROWN : TOWER_DECK;
        int roofHeight = eaves + (HALL_HALF - Math.min(HALL_HALF, absX)) / 3;
        int clearance = twoStories ? Math.max(roofHeight + 2, crown + 6) : Math.max(roofHeight + 1, 38);
        c.pad(y + GROUND, absX <= 4 ? m.trim() : m.road(), clearance);
        buildVault(c, m, x, y, z, hall, treasureSlot);

        c.put(y + THRONE, absX <= 5 ? m.trim() : m.wood());
        if (twoStories) {
            c.put(y + UPPER_CEILING, m.wood());
        } else {
            c.put(y + QUARTERS, m.wood());
            c.put(y + ARMORY, m.wood());
        }

        if (exterior(x, z)) wall(c, m, finish, x, y, z, tower, roofHeight, eaves, crown, twoStories);
        if (tower) crown(c, m, finish, x, y, z, crown, twoStories);
        else roof(c, m, finish, x, y, z, roofHeight);

        if (!exterior(x, z)) {
            if (twoStories) residence(c, m, finish, x, y, z);
            else furnish(c, m, finish, x, y, z);
        }
        staircase(c, finish, x, y, z, twoStories ? STAIRS : ORIGINAL_STAIRS);
        return true;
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

    private static void wall(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void roof(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void crown(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void forecourt(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void buildVault(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m,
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

        if (treasureSlot < 0) return;
        String table = treasureSlot == 0 || treasureSlot == 11 ? "royal_treasure_heirloom"
                : (treasureSlot % 3 == 1 ? "royal_treasure_supplies" : "royal_treasure");
        c.loot(y + BASEMENT + 1, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, x < 0 ? Direction.EAST : Direction.WEST), table);
    }

    private static int treasureSlot(int x, int z, int treasureChests) {
        if (Math.abs(x) != 10 || treasureChests <= 0) return -1;
        for (int i = 0; i < TREASURE_ROWS.length; i++) {
            if (z != TREASURE_ROWS[i]) continue;
            int slot = i * 2 + (x > 0 ? 1 : 0);
            return slot < Math.clamp(treasureChests, 6, 12) ? slot : -1;
        }
        return -1;
    }

    private static void residence(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void reception(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void throneRoom(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void royalBedroom(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void furnish(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void chandelier(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, int x, int y) {
        if (x == 0) {
            c.fill(y - 2, y, m.trim());
        } else {
            c.put(y - 2, Blocks.IRON_BARS.defaultBlockState()
                    .setValue(x < 0 ? BlockStateProperties.EAST : BlockStateProperties.WEST, true));
            c.put(y - 3, HANGING_CANDLE_LAMP);
        }
    }

    private static void governance(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void throne(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
                               int x, int floor, int z) {
        int side = Math.abs(x);
        if (side <= 2 && z <= -30 && z >= -33) c.put(floor, m.cloth());
        if (z == -31 && side <= 1) {
            c.put(floor + 1, x == 0 ? stairs(finish.stairs, Direction.NORTH) : Blocks.GOLD_BLOCK.defaultBlockState());
            if (x != 0) c.put(floor + 2, LANTERN);
        }
        if (z == -32 && x == 0) c.fill(floor + 1, floor + 3, m.trim());
    }

    private static void quarters(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void military(MedievalCityPiece.Columns c, MedievalCityPiece.Palette m, Finish finish,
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

    private static void staircase(MedievalCityPiece.Columns c, Finish finish, int x, int y, int z, List<StairRun> runs) {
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
