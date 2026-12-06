package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only survey of the authored underground footprint and nearby connected terrain. */
final class UndergroundSurvey {
    private static final int CACHED_LAYOUTS = 24;
    private static final int LATERAL_REACH = 4;
    private static final int STRIKE_WATER_SAMPLES = 32;
    private static final Direction[] SIDES = Direction.values();
    private static final Result SAFE = new Result(null, null);
    private static final Map<Blueprint, Layout> LAYOUTS = new IdentityHashMap<>();
    private static final Map<Blueprint, Layout> BURIED_LAYOUTS = new IdentityHashMap<>();

    record Limits(int maxCavityCells, int maxWaterCells, int minimumFloorThickness, int floorProbeDepth) {
        Limits {
            if (maxCavityCells < 0 || maxCavityCells > 4096 || maxWaterCells < 0 || maxWaterCells > 4096
                    || minimumFloorThickness < 1 || minimumFloorThickness > 8
                    || floorProbeDepth < minimumFloorThickness || floorProbeDepth > 24) {
                throw new IllegalArgumentException("Invalid underground survey limits");
            }
        }

        static Limits defaults() { return new Limits(32, 4, 2, 8); }
    }

    record Result(String issue, BlockPos position) {}
    private record Column(int x, int z, int bottom, int top, int floor) {}
    private record Layout(List<Column> columns, List<Blueprint.Block> blocks, Map<Long, Column> footprint,
                          Set<BlockPos> authored, Set<BlockPos> openings,
                          Set<BlockPos> plannedWater, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {}

    private UndergroundSurvey() {}

    static boolean applies(Blueprint blueprint) {
        // A below-grade footing alone does not make a surface building an underground excavation.
        return blueprint.id().getPath().equals(KingdomMine.ID) || blueprint.bounds().minY() < 0
                && blueprint.clearance().stream().anyMatch(position -> position.getY() < 0);
    }

    static Scan begin(Blueprint blueprint, BlockPos origin, Limits limits) {
        return begin(blueprint, origin, limits, false);
    }

    static Scan begin(Blueprint blueprint, BlockPos origin, Limits limits, boolean buried) {
        return new Scan(layout(blueprint, buried), origin, limits, false);
    }

    static Scan beginRuntime(Blueprint blueprint, BlockPos origin, Limits limits) {
        return beginRuntime(blueprint, origin, limits, false);
    }

    static Scan beginRuntime(Blueprint blueprint, BlockPos origin, Limits limits, boolean buried) {
        return new Scan(layout(blueprint, buried), origin, limits, true);
    }

    static boolean buried(ServerLevel level, Blueprint blueprint, BlockPos origin) {
        var bounds = blueprint.bounds();
        int roof = origin.getY() + bounds.maxY();
        if (!level.isInsideBuildHeight(roof + 2)) return false;
        int offsetX = (bounds.maxX() - bounds.minX()) / 4;
        int offsetZ = (bounds.maxZ() - bounds.minZ()) / 4;
        int lowX = origin.getX() + bounds.minX() + offsetX;
        int highX = origin.getX() + bounds.maxX() - offsetX;
        int lowZ = origin.getZ() + bounds.minZ() + offsetZ;
        int highZ = origin.getZ() + bounds.maxZ() - offsetZ;
        int covered = 0;
        if (overburden(level, lowX, lowZ, roof)) covered++;
        if (overburden(level, lowX, highZ, roof)) covered++;
        if (overburden(level, highX, lowZ, roof)) covered++;
        if (overburden(level, highX, highZ, roof)) covered++;
        if (overburden(level, (lowX + highX) / 2, (lowZ + highZ) / 2, roof)) covered++;
        return covered >= 3;
    }

    private static boolean overburden(ServerLevel level, int x, int z, int roof) {
        var sample = new BlockPos.MutableBlockPos(x, roof, z);
        if (!level.hasChunkAt(sample)) return false;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        if (top <= roof + 1) return false;
        int consecutive = 0;
        for (int y = roof + 1; y <= Math.min(top, roof + 4); y++) {
            if (naturalCover(level.getBlockState(sample.set(x, y, z)))) {
                if (++consecutive >= 2) return true;
            } else {
                consecutive = 0;
            }
        }
        // A tall underground chamber can have its natural ceiling well above this design.
        return top > roof + 4 && naturalCover(level.getBlockState(sample.set(x, top, z)))
                && naturalCover(level.getBlockState(sample.set(x, top - 1, z)));
    }

    private static boolean naturalCover(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.END_STONE);
    }

    /** Last check before striking a cell. Full connected-volume checks use the incremental survey. */
    static Result hazardAt(ServerLevel level, Blueprint blueprint, BlockPos origin, BlockPos target, Limits limits) {
        return hazardAt(level, blueprint, origin, target, limits, false);
    }

    static Result hazardAt(ServerLevel level, Blueprint blueprint, BlockPos origin, BlockPos target, Limits limits,
                           boolean buried) {
        if (target.getY() > origin.getY() + (buried ? blueprint.bounds().maxY() : 0)) return SAFE;
        var layout = layout(blueprint, buried);
        var column = layout.footprint().get(columnKey(target.getX() - origin.getX(), target.getZ() - origin.getZ()));
        if (column == null || target.getY() < origin.getY() + column.floor()) return SAFE;
        List<BlockPos> wet = null;
        for (int index = -1; index < SIDES.length; index++) {
            BlockPos position = index < 0 ? target : target.relative(SIDES[index]);
            if (!level.isInsideBuildHeight(position)) continue;
            if (!level.hasChunkAt(position)) return issue("underground_unloaded", position);
            BlockState state = level.getBlockState(position);
            if (state.getFluidState().is(FluidTags.LAVA)) return issue("underground_lava", position);
            if (state.getFluidState().is(FluidTags.WATER) && !layout.plannedWater().contains(position.subtract(origin))) {
                if (wet == null) wet = new ArrayList<>();
                wet.add(position);
            }
            if (state.getBlock() instanceof FallingBlock && index >= 0 && SIDES[index] == Direction.UP
                    && layout.openings().contains(target.subtract(origin))) return issue("underground_unstable", position);
        }
        if (target.getY() != origin.getY() + column.floor()) {
            return wet == null ? SAFE : connectedWaterHazard(level, layout, origin, target, wet, limits);
        }
        var footing = new Footing(limits);
        for (int depth = 1; depth <= limits.floorProbeDepth(); depth++) {
            BlockPos position = target.below(depth);
            if (!level.isInsideBuildHeight(position)) break;
            BlockState state = level.getBlockState(position);
            if (state.getFluidState().is(FluidTags.LAVA)) return issue("underground_lava", position);
            if (state.getFluidState().is(FluidTags.WATER)) {
                if (wet == null) wet = new ArrayList<>();
                if (!wet.contains(position)) wet.add(position);
            }
            footing.sample(level, position, state);
            if (footing.supported()) break;
        }
        Result flood = wet == null ? SAFE : connectedWaterHazard(level, layout, origin, target, wet, limits);
        return flood.issue() != null || footing.supported() ? flood : issue("underground_floor", target.below());
    }

    private static Result connectedWaterHazard(ServerLevel level, Layout layout, BlockPos origin, BlockPos target,
                                               List<BlockPos> sources, Limits limits) {
        if (sources.size() > limits.maxWaterCells()) return issue("underground_water", sources.getLast());
        var queue = new LongArrayFIFOQueue();
        var visited = new LongOpenHashSet();
        for (BlockPos source : sources) {
            if (visited.add(source.asLong())) queue.enqueue(source.asLong());
        }
        var position = new BlockPos.MutableBlockPos();
        int wet = 0;
        for (int sampled = 0; sampled < STRIKE_WATER_SAMPLES && !queue.isEmpty(); sampled++) {
            position.set(queue.dequeueLong());
            if (!level.isInsideBuildHeight(position)) continue;
            if (!level.hasChunkAt(position)) return issue("underground_unloaded", position);
            var fluid = level.getFluidState(position);
            if (fluid.is(FluidTags.LAVA)) return issue("underground_lava", position);
            if (!fluid.is(FluidTags.WATER) || layout.plannedWater().contains(position.subtract(origin))) continue;
            if (++wet > limits.maxWaterCells()) return issue("underground_water", position);
            for (Direction side : SIDES) {
                long neighbor = BlockPos.asLong(position.getX() + side.getStepX(), position.getY() + side.getStepY(),
                        position.getZ() + side.getStepZ());
                if (visited.add(neighbor)) queue.enqueue(neighbor);
            }
        }
        return queue.isEmpty() ? SAFE : issue("underground_scanning", target);
    }

    static final class Scan {
        private final Layout layout;
        private final BlockPos origin;
        private final Limits limits;
        private final boolean runtime;
        private final LongOpenHashSet visitedAir = new LongOpenHashSet();
        private final LongOpenHashSet visitedWater = new LongOpenHashSet();
        private final LongOpenHashSet queued = new LongOpenHashSet();
        private final LongArrayFIFOQueue connected = new LongArrayFIFOQueue();
        private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        private int knownPlacements;
        private boolean checkingPrebuilt;
        private boolean prebuilt;
        private int columnIndex = -1;
        private int y;
        private Footing footing;
        private BlockPos unstableAbove;
        private Result result;
        private boolean waterComponent;
        private int connectedSize;

        private Scan(Layout layout, BlockPos origin, Limits limits, boolean runtime) {
            this.layout = layout;
            this.origin = origin.immutable();
            this.limits = limits;
            this.runtime = runtime;
            if (layout.columns().isEmpty()) result = SAFE;
            checkingPrebuilt = !runtime && !layout.blocks().isEmpty();
        }

        Result result() { return result; }

        int advance(ServerLevel level, int budget) {
            int spent = 0;
            while (result == null && spent < budget) {
                if (checkingPrebuilt) {
                    advancePrebuilt(level);
                } else if (!connected.isEmpty()) {
                    advanceComponent(level);
                } else {
                    if (columnIndex < 0 || y < bottom(layout.columns().get(columnIndex))) {
                        if (footing != null && !footing.supported()) {
                            Column previous = layout.columns().get(columnIndex);
                            result = issue("underground_floor", origin.offset(previous.x(), previous.floor() - 1, previous.z()));
                            break;
                        }
                        if (++columnIndex == layout.columns().size()) {
                            result = SAFE;
                            break;
                        }
                        Column next = layout.columns().get(columnIndex);
                        y = next.top() + 1;
                        footing = next.floor() == Integer.MAX_VALUE ? null : new Footing(limits);
                        unstableAbove = null;
                    }
                    advanceColumn(level, layout.columns().get(columnIndex));
                }
                spent++;
            }
            return spent;
        }

        private void advancePrebuilt(ServerLevel level) {
            var placed = layout.blocks().get(knownPlacements);
            BlockPos target = origin.offset(placed.position());
            if (!level.hasChunkAt(target)) {
                result = issue("underground_unloaded", target);
            } else if (!BlueprintConstruction.matches(level.getBlockState(target), placed.state())) {
                checkingPrebuilt = false;
            } else if (++knownPlacements == layout.blocks().size()) {
                prebuilt = true;
                checkingPrebuilt = false;
            }
        }

        private int bottom(Column column) {
            return column.floor() == Integer.MAX_VALUE ? column.bottom() : Math.min(column.bottom(),
                    column.floor() - limits.floorProbeDepth());
        }

        private void advanceColumn(ServerLevel level, Column column) {
            int relativeY = y--;
            position.set(origin.getX() + column.x(), origin.getY() + relativeY, origin.getZ() + column.z());
            if (!level.isInsideBuildHeight(position)) return;
            if (!level.hasChunkAt(position)) {
                result = issue("underground_unloaded", position);
                return;
            }
            BlockState state = level.getBlockState(position);
            if (state.getFluidState().is(FluidTags.LAVA)) {
                result = issue("underground_lava", position);
                return;
            }
            if (unstableAbove != null && FallingBlock.isFree(state)) {
                result = issue("underground_unstable", unstableAbove);
                return;
            }
            unstableAbove = null;
            if (state.getBlock() instanceof FallingBlock && !willExcavate(position)) {
                if (layout.openings().contains(position.subtract(origin).below())) {
                    result = issue("underground_unstable", position);
                    return;
                }
                unstableAbove = position.immutable();
            }
            if (footing != null && relativeY < column.floor()) footing.sample(level, position, state);
            if (waterRisk(state, position)) {
                startComponent(true, visitedWater);
            } else if (relativeY <= column.top() && state.isAir() && !expectedOpening(position)) {
                startComponent(false, visitedAir);
            }
        }

        private boolean willExcavate(BlockPos block) {
            return layout.authored().contains(block.subtract(origin));
        }

        private boolean expectedOpening(BlockPos block) {
            // A block destined to be replaced also becomes deliberately empty between the two strikes.
            return (runtime || prebuilt) && willExcavate(block);
        }

        private boolean waterRisk(BlockState state, BlockPos block) {
            return state.getFluidState().is(FluidTags.WATER)
                    && (!runtime || !layout.plannedWater().contains(block.subtract(origin)));
        }

        private void startComponent(boolean water, LongOpenHashSet visited) {
            long packed = position.asLong();
            if (visited.contains(packed)) return;
            queued.clear();
            connectedSize = 0;
            waterComponent = water;
            queued.add(packed);
            connected.enqueue(packed);
        }

        private void advanceComponent(ServerLevel level) {
            long packed = connected.dequeueLong();
            position.set(packed);
            if (!level.isInsideBuildHeight(position)) return;
            if (!level.hasChunkAt(position)) {
                result = issue("underground_unloaded", position);
                return;
            }
            BlockState state = level.getBlockState(position);
            if (state.getFluidState().is(FluidTags.LAVA)) {
                result = issue("underground_lava", position);
                return;
            }
            boolean part = waterComponent ? waterRisk(state, position) : state.isAir() && !expectedOpening(position);
            if (!part) return;
            var visited = waterComponent ? visitedWater : visitedAir;
            if (!visited.add(packed)) return;
            if (++connectedSize > (waterComponent ? limits.maxWaterCells() : limits.maxCavityCells())) {
                result = issue(waterComponent ? "underground_water" : "underground_cavity", position);
                return;
            }
            int roof = origin.getY() + layout.maxY() + (waterComponent ? 1 : 0);
            for (Direction side : SIDES) {
                int x = position.getX() + side.getStepX();
                int y = position.getY() + side.getStepY();
                int z = position.getZ() + side.getStepZ();
                if (y > roof || y < origin.getY() + layout.minY() - limits.floorProbeDepth()
                        || x < origin.getX() + layout.minX() - LATERAL_REACH || x > origin.getX() + layout.maxX() + LATERAL_REACH
                        || z < origin.getZ() + layout.minZ() - LATERAL_REACH || z > origin.getZ() + layout.maxZ() + LATERAL_REACH) continue;
                long neighbor = BlockPos.asLong(x, y, z);
                if (!visited.contains(neighbor) && queued.add(neighbor)) connected.enqueue(neighbor);
            }
        }
    }

    private static final class Footing {
        private final Limits limits;
        private int gap;
        private int stableRun;
        private boolean supported;
        private boolean fractured;

        private Footing(Limits limits) { this.limits = limits; }

        private void sample(ServerLevel level, BlockPos position, BlockState state) {
            if (supported || fractured || gap > (limits.maxCavityCells() == 0 ? 0 : 1)) return;
            if (!(state.getBlock() instanceof FallingBlock) && state.isCollisionShapeFullBlock(level, position)) {
                supported = ++stableRun >= limits.minimumFloorThickness();
            } else if (stableRun > 0) {
                // A thin crust over a pocket is not reinforced by deeper, disconnected rock.
                fractured = true;
            } else {
                gap++;
            }
        }

        private boolean supported() { return supported; }
    }

    private static synchronized Layout layout(Blueprint blueprint, boolean buried) {
        var cache = buried ? BURIED_LAYOUTS : LAYOUTS;
        var existing = cache.get(blueprint);
        if (existing != null) return existing;
        var footprint = new LinkedHashMap<Long, Column>();
        var openings = new HashSet<BlockPos>();
        var authored = new HashSet<BlockPos>();
        var water = new HashSet<BlockPos>();
        for (BlockPos position : blueprint.clearance()) {
            if (!buried && position.getY() >= 0) continue;
            openings.add(position);
            authored.add(position);
            addColumn(footprint, position.getX(), position.getZ(), position.getY(), position.getY(), position.getY());
        }
        if (buried || applies(blueprint)) {
            for (var block : blueprint.blocks()) {
                var position = block.position();
                if (!buried && position.getY() >= 0) continue;
                authored.add(position);
                if (block.state().getFluidState().is(FluidTags.WATER)) water.add(position);
                addColumn(footprint, position.getX(), position.getZ(), position.getY(), position.getY(), position.getY());
            }
        }
        var expanded = new LinkedHashMap<>(footprint);
        for (Column column : footprint.values()) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                addColumn(expanded, column.x() + side.getStepX(), column.z() + side.getStepZ(),
                        column.bottom(), column.top(), Integer.MAX_VALUE);
            }
        }
        var bounds = blueprint.bounds();
        var result = new Layout(List.copyOf(expanded.values()), blueprint.blocks(), Map.copyOf(footprint),
                Set.copyOf(authored), Set.copyOf(openings),
                Set.copyOf(water), bounds.minX(), bounds.maxX(), bounds.minY(), buried ? bounds.maxY() : -1,
                bounds.minZ(), bounds.maxZ());
        if (cache.size() >= CACHED_LAYOUTS) cache.clear();
        cache.put(blueprint, result);
        return result;
    }

    private static void addColumn(Map<Long, Column> columns, int x, int z, int bottom, int top, int floor) {
        columns.merge(columnKey(x, z), new Column(x, z, bottom, top, floor),
                (a, b) -> new Column(x, z, Math.min(a.bottom(), b.bottom()), Math.max(a.top(), b.top()),
                        Math.min(a.floor(), b.floor())));
    }

    private static long columnKey(int x, int z) { return BlockPos.asLong(x, 0, z); }

    private static Result issue(String issue, BlockPos at) { return new Result(issue, at.immutable()); }
}
