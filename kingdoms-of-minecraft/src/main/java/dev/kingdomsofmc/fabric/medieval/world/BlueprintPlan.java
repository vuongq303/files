package dev.kingdomsofmc.fabric.medieval.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.ShelfBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** The bill of materials and stable block groups derived from the final, server-authored snapshot. */
public final class BlueprintPlan {
    public enum Phase {
        GRADING, BASEMENT, FOUNDATION, FRAME, WALLS, FLOORS, ROOF, INTERIOR, LIGHTING
    }

    public record Cell(BlockPos offset, BlockState state, List<Item> shelfItems) {
        public Cell {
            offset = offset.immutable();
            shelfItems = List.copyOf(shelfItems);
        }
    }

    public record Step(Phase phase, List<Cell> cells, Map<Item, Integer> costs) {
        public Step {
            cells = List.copyOf(cells);
            costs = orderedItems(costs);
        }
    }

    public record Plan(List<Step> steps, Map<Item, Integer> required, String fingerprint) {
        public Plan {
            steps = List.copyOf(steps);
            required = orderedItems(required);
        }
    }

    private static final Comparator<BlockPos> POSITION = Comparator.comparingInt((BlockPos position) -> position.getY())
            .thenComparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getX);
    private static final Comparator<Group> PLAN_ORDER = Comparator.comparing((Group group) -> group.phase)
            .thenComparing(group -> group.cells.getFirst().offset(), POSITION);

    private static final class Group {
        final List<Cell> cells;
        final Map<Item, Integer> costs;
        final Set<Group> supports = new HashSet<>();
        final List<Group> dependents = new ArrayList<>();
        Phase phase;

        Group(List<Cell> cells, Map<Item, Integer> costs, Phase phase) {
            this.cells = cells;
            this.costs = costs;
            this.phase = phase;
        }
    }

    private BlueprintPlan() {}

    public static Plan compute(Blueprint blueprint) {
        var cells = new HashMap<BlockPos, Cell>();
        var roofline = new HashMap<BlockPos, Integer>();
        for (var block : blueprint.blocks()) {
            if (block.state().isAir()) continue;
            var cell = new Cell(block.position(), block.state(), block.shelfItems());
            if (!cell.shelfItems().isEmpty() && (!(cell.state().getBlock() instanceof ShelfBlock)
                    || cell.shelfItems().size() > ShelfBlockEntity.MAX_ITEMS)) {
                throw new IllegalArgumentException("Invalid shelf display at " + cell.offset());
            }
            if (cells.putIfAbsent(cell.offset(), cell) != null) {
                throw new IllegalArgumentException("Duplicate blueprint block at " + cell.offset());
            }
            if (shell(cell.state())) roofline.merge(cell.offset().atY(0), cell.offset().getY(), Math::max);
        }
        return assemble(blueprint, cells, roofline);
    }

    private static Plan assemble(Blueprint blueprint, Map<BlockPos, Cell> cells,
                                 Map<BlockPos, Integer> roofline) {
        var groups = new ArrayList<Group>();
        var membership = new HashMap<BlockPos, Group>();
        var required = new HashMap<Item, Integer>();
        for (BlockPos position : cells.keySet().stream().sorted(POSITION).toList()) {
            if (membership.containsKey(position)) continue;
            Cell cell = cells.get(position);
            List<Cell> paired = paired(cell, cells);
            List<Cell> placement = paired.isEmpty() ? List.of(cell) : paired;
            var costs = new HashMap<Item, Integer>();
            cost(placement.getFirst(), costs);
            for (Cell member : placement) {
                for (Item item : member.shelfItems()) add(costs, item, 1);
            }
            var group = new Group(placement, costs, classify(placement.getFirst(), cells, roofline));
            for (Cell member : placement) membership.put(member.offset(), group);
            costs.forEach((item, quantity) -> add(required, item, quantity));
            groups.add(group);
        }
        return order(blueprint, groups, membership, required);
    }

    private static Plan order(Blueprint blueprint, List<Group> groups, Map<BlockPos, Group> membership,
                              Map<Item, Integer> required) {
        var ready = new PriorityQueue<>(PLAN_ORDER);
        for (Group group : groups) {
            for (Cell cell : group.cells) {
                for (Direction side : supports(cell)) {
                    Group dependency = membership.get(cell.offset().relative(side));
                    if (dependency != null && dependency != group && group.supports.add(dependency)) {
                        dependency.dependents.add(group);
                    }
                }
            }
            if (group.supports.isEmpty()) ready.add(group);
        }
        var steps = new ArrayList<Step>(groups.size());
        while (!ready.isEmpty()) {
            Group group = ready.remove();
            steps.add(new Step(group.phase, group.cells, group.costs));
            for (Group next : group.dependents) {
                if (group.phase.ordinal() > next.phase.ordinal()) next.phase = group.phase;
                next.supports.remove(group);
                if (next.supports.isEmpty()) ready.add(next);
            }
        }
        if (steps.size() != groups.size()) {
            throw new IllegalArgumentException("Circular block support in blueprint " + blueprint.id());
        }
        return new Plan(steps, required, fingerprint(blueprint, steps));
    }

    private static List<Cell> paired(Cell cell, Map<BlockPos, Cell> cells) {
        BlockState state = cell.state();
        BlockPos position = cell.offset();
        if (state.getBlock() instanceof BedBlock) {
            boolean foot = state.getValue(BedBlock.PART) == BedPart.FOOT;
            Direction facing = state.getValue(BedBlock.FACING);
            Cell mate = cells.get(position.relative(foot ? facing : facing.getOpposite()));
            if (mate == null || !mate.state().is(state.getBlock()) || mate.state().getValue(BedBlock.FACING) != facing
                    || mate.state().getValue(BedBlock.PART) == state.getValue(BedBlock.PART)) {
                throw new IllegalArgumentException("Incomplete blueprint bed at " + position);
            }
            return foot ? List.of(cell, mate) : List.of(mate, cell);
        }
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            var half = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
            boolean lower = half == DoubleBlockHalf.LOWER;
            Cell mate = cells.get(lower ? position.above() : position.below());
            if (mate == null || !mate.state().is(state.getBlock())
                    || mate.state().getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == half) {
                throw new IllegalArgumentException("Incomplete two-block blueprint item at " + position);
            }
            return lower ? List.of(cell, mate) : List.of(mate, cell);
        }
        return List.of();
    }

    private static void cost(Cell cell, Map<Item, Integer> costs) {
        var state = cell.state();
        var block = state.getBlock();
        if (state.is(Blocks.WATER) || state.is(Blocks.LAVA)) {
            if (state.getValue(LiquidBlock.LEVEL) != 0) {
                throw new IllegalArgumentException("A blueprint fluid needs a source block at " + cell.offset());
            }
            add(costs, placementItem(state), 1);
            return;
        }
        if (state.is(Blocks.WATER_CAULDRON) || state.is(Blocks.LAVA_CAULDRON) || state.is(Blocks.POWDER_SNOW_CAULDRON)) {
            add(costs, placementItem(state), 1);
            var bucket = state.is(Blocks.WATER_CAULDRON) ? Items.WATER_BUCKET
                    : state.is(Blocks.LAVA_CAULDRON) ? Items.LAVA_BUCKET : Items.POWDER_SNOW_BUCKET;
            add(costs, bucket, 1);
            return;
        }
        if (block instanceof FlowerPotBlock pot) {
            add(costs, placementItem(state), 1);
            if (pot.getPotted() != Blocks.AIR) add(costs, pot.getPotted().asItem(), 1);
            return;
        }
        Item item = placementItem(state);
        if (item == Items.AIR) {
            throw new IllegalArgumentException("No survival material for " + state + " at " + cell.offset());
        }
        add(costs, item, quantity(state));
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
            add(costs, Items.WATER_BUCKET, 1);
        }
    }

    public static Item placementItem(BlockState state) {
        Block block = state.getBlock();
        if (state.is(Blocks.WATER)) return Items.WATER_BUCKET;
        if (state.is(Blocks.LAVA)) return Items.LAVA_BUCKET;
        if (state.is(Blocks.WATER_CAULDRON) || state.is(Blocks.LAVA_CAULDRON) || state.is(Blocks.POWDER_SNOW_CAULDRON)) {
            return Items.CAULDRON;
        }
        if (block instanceof FlowerPotBlock) return Items.FLOWER_POT;
        if (state.is(Blocks.FARMLAND) || state.is(Blocks.DIRT_PATH)) return Items.DIRT;
        if (state.is(Blocks.WHEAT)) return Items.WHEAT_SEEDS;
        if (state.is(Blocks.BEETROOTS)) return Items.BEETROOT_SEEDS;
        if (state.is(Blocks.CARROTS)) return Items.CARROT;
        if (state.is(Blocks.POTATOES)) return Items.POTATO;
        if (state.is(Blocks.PUMPKIN_STEM) || state.is(Blocks.ATTACHED_PUMPKIN_STEM)) return Items.PUMPKIN_SEEDS;
        if (state.is(Blocks.MELON_STEM) || state.is(Blocks.ATTACHED_MELON_STEM)) return Items.MELON_SEEDS;
        if (state.is(Blocks.TORCHFLOWER_CROP)) return Items.TORCHFLOWER_SEEDS;
        if (state.is(Blocks.PITCHER_CROP)) return Items.PITCHER_POD;
        if (state.is(Blocks.POWDER_SNOW)) return Items.POWDER_SNOW_BUCKET;
        if (block instanceof AbstractBannerBlock banner) return Blocks.BANNER.pick(banner.getColor()).asItem();
        return block.asItem();
    }

    private static int quantity(BlockState state) {
        if (state.getBlock() instanceof SlabBlock && state.getValue(SlabBlock.TYPE) == SlabType.DOUBLE) return 2;
        if (state.hasProperty(BlockStateProperties.CANDLES)) return state.getValue(BlockStateProperties.CANDLES);
        if (state.hasProperty(BlockStateProperties.LAYERS)) return state.getValue(BlockStateProperties.LAYERS);
        if (state.hasProperty(BlockStateProperties.PICKLES)) return state.getValue(BlockStateProperties.PICKLES);
        if (state.hasProperty(BlockStateProperties.FLOWER_AMOUNT)) return state.getValue(BlockStateProperties.FLOWER_AMOUNT);
        return 1;
    }

    private static Phase classify(Cell cell, Map<BlockPos, Cell> cells, Map<BlockPos, Integer> roofline) {
        var state = cell.state();
        var block = state.getBlock();
        var position = cell.offset();
        int height = position.getY();
        if (state.getLightEmission() > 0 || block instanceof LanternBlock) return Phase.LIGHTING;
        if (furnishing(state)) return Phase.INTERIOR;
        if (height < 0) return Phase.BASEMENT;
        if (height == 0) return Phase.FOUNDATION;
        if (shell(state) && exposedCover(cell, cells, roofline)) return Phase.ROOF;
        if (state.is(BlockTags.LOGS)) return Phase.FRAME;
        if (shell(state) && !shell(cells.get(position.above())) && !shell(cells.get(position.below()))
                && span(position, cells) >= 3) return Phase.FLOORS;
        return Phase.WALLS;
    }

    private static boolean furnishing(BlockState state) {
        var block = state.getBlock();
        return !(block instanceof DoorBlock) && (state.hasBlockEntity() || block instanceof TrapDoorBlock
                || block instanceof CarpetBlock || block instanceof VegetationBlock || block instanceof FlowerPotBlock
                || block instanceof LadderBlock || block instanceof BaseRailBlock || block instanceof LiquidBlock
                || state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.SMITHING_TABLE) || state.is(Blocks.FLETCHING_TABLE)
                || state.is(Blocks.STONECUTTER) || state.is(Blocks.GRINDSTONE) || state.is(Blocks.CARTOGRAPHY_TABLE)
                || state.is(Blocks.ANVIL) || state.is(Blocks.BOOKSHELF) || state.is(Blocks.LOOM)
                || state.is(Blocks.WATER_CAULDRON) || state.is(Blocks.LAVA_CAULDRON) || state.is(Blocks.CAULDRON));
    }

    private static boolean exposedCover(Cell cell, Map<BlockPos, Cell> cells, Map<BlockPos, Integer> roofline) {
        var position = cell.offset();
        int y = position.getY();
        if (y < 3 || roofline.getOrDefault(position.atY(0), 0) != y || shell(cells.get(position.above()))) return false;
        int neighbors = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            Integer adjacent = roofline.get(position.relative(side).atY(0));
            if (adjacent != null && Math.abs(y - adjacent) <= 1) neighbors++;
        }
        return neighbors >= (cell.state().getBlock() instanceof SlabBlock || cell.state().getBlock() instanceof StairBlock ? 1 : 2)
                && (span(position, cells) >= 2 || neighbors >= 3 || cell.state().getBlock() instanceof StairBlock);
    }

    private static int span(BlockPos position, Map<BlockPos, Cell> cells) {
        int neighbors = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) if (shell(cells.get(position.relative(side)))) neighbors++;
        return neighbors;
    }

    private static boolean shell(Cell cell) { return cell != null && shell(cell.state()); }

    private static boolean shell(BlockState state) {
        return !furnishing(state) && (state.isSolid() || state.getBlock() instanceof SlabBlock
                || state.getBlock() instanceof StairBlock);
    }

    private static List<Direction> supports(Cell cell) {
        BlockState state = cell.state();
        Block block = state.getBlock();
        if (block instanceof LanternBlock) return List.of(state.getValue(LanternBlock.HANGING) ? Direction.UP : Direction.DOWN);
        if (block instanceof WallTorchBlock || block instanceof LadderBlock || block instanceof WallBannerBlock) {
            return List.of(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
        }
        if (block instanceof BellBlock) {
            var facing = state.getValue(BellBlock.FACING);
            return switch (state.getValue(BellBlock.ATTACHMENT)) {
                case CEILING -> List.of(Direction.UP);
                case FLOOR -> List.of(Direction.DOWN);
                case SINGLE_WALL -> List.of(facing);
                case DOUBLE_WALL -> List.of(facing, facing.getOpposite());
            };
        }
        if (state.hasProperty(BlockStateProperties.ATTACH_FACE)) {
            return switch (state.getValue(BlockStateProperties.ATTACH_FACE)) {
                case CEILING -> List.of(Direction.UP);
                case FLOOR -> List.of(Direction.DOWN);
                case WALL -> List.of(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
            };
        }
        if (block instanceof BedBlock || block instanceof DoorBlock || block instanceof FallingBlock
                || block instanceof VegetationBlock || block instanceof BaseRailBlock || block instanceof FlowerPotBlock
                || block instanceof CarpetBlock || block instanceof AbstractBannerBlock || block instanceof TorchBlock
                || block instanceof CandleBlock || state.is(Blocks.SCAFFOLDING)) {
            return List.of(Direction.DOWN);
        }
        return List.of();
    }

    private static void add(Map<Item, Integer> costs, Item item, int count) {
        if (item == Items.AIR) throw new IllegalArgumentException("Blueprint materials cannot contain air");
        costs.merge(item, count, Math::addExact);
    }

    private static Map<Item, Integer> orderedItems(Map<Item, Integer> source) {
        var result = new LinkedHashMap<Item, Integer>();
        source.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(BuiltInRegistries.ITEM::getKey)))
                .forEach(entry -> result.put(entry.getKey(), entry.getValue()));
        return Collections.unmodifiableMap(result);
    }

    private static String fingerprint(Blueprint blueprint, List<Step> steps) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            hash(sha, blueprint.id().toString());
            var box = blueprint.bounds();
            hash(sha, box.minX() + "," + box.minY() + "," + box.minZ() + "," + box.maxX() + "," + box.maxY() + "," + box.maxZ());
            for (var position : blueprint.clearance().stream().sorted(POSITION).toList()) hash(sha, position.toShortString());
            for (Step step : steps) {
                hash(sha, step.phase().name());
                for (Cell cell : step.cells()) {
                    hash(sha, cell.offset().toShortString());
                    hash(sha, cell.state().toString());
                    for (Item item : cell.shelfItems()) hash(sha, BuiltInRegistries.ITEM.getKey(item).toString());
                }
                step.costs().forEach((item, count) -> hash(sha, BuiltInRegistries.ITEM.getKey(item) + "=" + count));
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable for blueprint identity", unavailable);
        }
    }

    private static void hash(MessageDigest digest, String value) {
        digest.update(value.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }
}
