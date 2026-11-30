package dev.kingdomsofmc.fabric.territory.gate;

import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** One portcullis spanning the full passage. */
final class GatePanel {
    static final int WIDTH = 7;
    static final int HEIGHT = 5;
    static final int LARGE_WIDTH = CityFortifications.GATE_WIDTH;
    static final int LARGE_HEIGHT = CityFortifications.PORTCULLIS_HEIGHT;
    static final int LIFT = CityFortifications.PORTCULLIS_LIFT;
    private static final int UPDATE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private record Change(BlockPos position, BlockState previous) {}

    private GatePanel() {}

    static GateShape above(BlockPos support, Direction face, boolean large) {
        boolean alongX = face.getAxis() == Direction.Axis.Z;
        int width = large ? LARGE_WIDTH : WIDTH;
        return new GateShape(support.above().relative(alongX ? Direction.WEST : Direction.NORTH, width / 2),
                alongX, width, large ? LARGE_HEIGHT : HEIGHT);
    }

    private static boolean usable(ServerLevel level, GateShape shape, boolean large) {
        if (!shape.loaded(level) || !level.isInsideBuildHeight(shape.base().below())
                || !level.isInsideBuildHeight(shape.end().above(large ? LIFT : 0))
                || !level.getWorldBorder().isWithinBounds(swept(shape, large))) {
            return false;
        }
        for (int column = 0; column < shape.width(); column++) {
            BlockPos sill = shape.at(column).below();
            if (!level.getBlockState(sill).isFaceSturdy(level, sill, Direction.UP)) return false;
        }
        return true;
    }

    static boolean canBuild(ServerLevel level, GateShape shape, boolean large, GateData.Entry replacing) {
        return canBuild(level, shape, large, replacing, false);
    }

    private static boolean canBuild(ServerLevel level, GateShape shape, boolean large, GateData.Entry replacing,
                                    boolean clearNaturalGrowth) {
        if (!usable(level, shape, large) || occupied(level, shape.opening())) return false;
        for (int column = 0; column < shape.width(); column++) {
            for (int row = 0; row < rows(shape, large); row++) {
                var state = level.getBlockState(shape.at(column).above(row));
                if (state.isAir() || clearNaturalGrowth && shortGrowth(state)) continue;
                if (replacing == null || !matches(replacing, state, column, row)) return false;
            }
        }
        return true;
    }

    /** Generated terrain may decorate the otherwise clear opening after its structure runs. */
    static boolean initializeNatural(ServerLevel level, GateShape shape) {
        if (!canBuild(level, shape, true, null, true)) return false;
        var changes = new ArrayList<Change>(shape.width() * rows(shape, true));
        for (int column = 0; column < shape.width(); column++) {
            BlockPos base = shape.at(column);
            for (int row = 0; row < rows(shape, true); row++) {
                var state = row < shape.height() ? segment(shape, column, row) : Blocks.AIR.defaultBlockState();
                if (!replace(level, changes, base.above(row), state)) return false;
            }
        }
        return true;
    }

    private static boolean shortGrowth(BlockState state) {
        return state.getFluidState().isEmpty() && (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN));
    }

    static boolean intact(ServerLevel level, GateData.Entry gate) {
        if (!usable(level, gate.shape, gate.large)) return false;
        if (gate.large) return matchesLift(level, gate.shape, gate.lift);
        for (int column = 0; column < gate.shape.width(); column++) {
            for (int row = 0; row < gate.shape.height(); row++) {
                var state = level.getBlockState(gate.shape.at(column).above(row));
                if (gate.raised ? !state.isAir() : !matches(gate, state, column, row)) return false;
            }
        }
        return true;
    }

    static boolean occupied(ServerLevel level, GateShape shape) {
        return occupied(level, shape.opening());
    }

    private static boolean occupied(ServerLevel level, AABB area) {
        return !level.getEntities((Entity) null, area.deflate(0.01),
                entity -> (entity instanceof LivingEntity || entity instanceof VehicleEntity)
                        && entity.isAlive() && !entity.noPhysics).isEmpty();
    }

    static int rows(GateShape shape, boolean large) {
        return shape.height() + (large ? LIFT : 0);
    }

    static AABB swept(GateShape shape, boolean large) {
        return shape.opening().expandTowards(0, large ? LIFT : 0, 0);
    }

    private static boolean matchesLift(ServerLevel level, GateShape shape, int lift) {
        for (int column = 0; column < shape.width(); column++) {
            if (!matchesColumn(level, shape, column, lift)) return false;
        }
        return true;
    }

    private static boolean matchesColumn(ServerLevel level, GateShape shape, int column, int lift) {
        BlockPos base = shape.at(column);
        for (int row = 0; row < rows(shape, true); row++) {
            var state = level.getBlockState(base.above(row));
            int segment = row - lift;
            if (segment < 0 || segment >= shape.height()) {
                if (!state.isAir()) return false;
            } else if (!state.is(segment(shape, column, segment).getBlock()) || !state.getFluidState().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    static int observedLift(ServerLevel level, GateShape shape) {
        if (!usable(level, shape, true)) return -1;
        for (int lift = 0; lift <= LIFT; lift++) {
            if (matchesLift(level, shape, lift)) return lift;
        }
        return -1;
    }

    /** Chunk saves can retain different stages of one move. Match every column before changing any of them. */
    static boolean reconcile(ServerLevel level, GateData.Entry gate) {
        GateShape shape = gate.shape;
        if (gate.destroyed() || !usable(level, shape, true) || occupied(level, swept(shape, true))) return false;
        int[] observed = new int[shape.width()];
        for (int column = 0; column < shape.width(); column++) {
            int lift = 0;
            while (lift <= LIFT && !matchesColumn(level, shape, column, lift)) lift++;
            if (lift > LIFT) return false;
            observed[column] = lift;
        }
        var changes = new ArrayList<Change>();
        for (int column = 0; column < shape.width(); column++) {
            if (!shiftColumn(level, shape, observed[column], gate.lift, column, changes)) return false;
        }
        return true;
    }

    static boolean stepAvailable(ServerLevel level, GateData.Entry gate, int destination) {
        if (destination < gate.lift) return !occupied(level, swept(gate.shape, true));
        return !occupied(level, row(gate.shape, destination + gate.shape.height() - 1))
                && !occupied(level, row(gate.shape, destination + 1));
    }

    private static AABB row(GateShape shape, int offset) {
        return AABB.encapsulatingFullBlocks(shape.base().above(offset), shape.at(shape.width() - 1).above(offset));
    }

    static boolean shift(ServerLevel level, GateShape shape, int from, int to) {
        var changes = new ArrayList<Change>(shape.width() * (shape.height() + Math.abs(to - from)));
        for (int column = 0; column < shape.width(); column++) {
            if (!shiftColumn(level, shape, from, to, column, changes)) return false;
        }
        return true;
    }

    private static boolean shiftColumn(ServerLevel level, GateShape shape, int from, int to, int column,
                                       List<Change> changes) {
        int bottom = Math.min(from, to);
        int top = Math.max(from, to) + shape.height();
        BlockPos base = shape.at(column);
        for (int row = bottom; row < top; row++) {
            int relative = row - to;
            var state = relative < 0 || relative >= shape.height() ? Blocks.AIR.defaultBlockState()
                    : segment(shape, column, relative);
            if (!replace(level, changes, base.above(row), state)) return false;
        }
        return true;
    }

    static boolean write(ServerLevel level, GateShape shape, boolean open) {
        var changes = new ArrayList<Change>(shape.width() * shape.height());
        for (int column = 0; column < shape.width(); column++) {
            for (int row = 0; row < shape.height(); row++) {
                BlockPos pos = shape.at(column).above(row);
                var state = open ? Blocks.AIR.defaultBlockState() : segment(shape, column, row);
                if (!replace(level, changes, pos, state)) return false;
            }
        }
        return true;
    }

    static boolean clear(ServerLevel level, GateData.Entry gate) {
        if (!gate.shape.loaded(level)) return false;
        var changes = new ArrayList<Change>();
        for (int column = 0; column < gate.shape.width(); column++) {
            for (int row = 0; row < (gate.panel ? rows(gate.shape, gate.large) : 1); row++) {
                BlockPos pos = gate.shape.at(column).above(row);
                if (matches(gate, level.getBlockState(pos), column, row)
                        && !replace(level, changes, pos, Blocks.AIR.defaultBlockState())) return false;
            }
        }
        return true;
    }

    static boolean toggleFence(ServerLevel level, GateShape shape, boolean open) {
        var changes = new ArrayList<Change>(shape.width());
        for (int column = 0; column < shape.width(); column++) {
            var pos = shape.at(column);
            var state = level.getBlockState(pos);
            if (!replace(level, changes, pos, state.setValue(FenceGateBlock.OPEN, open))) return false;
        }
        return true;
    }

    private static boolean replace(ServerLevel level, List<Change> changes, BlockPos pos, BlockState state) {
        var before = level.getBlockState(pos);
        if (before == state) return true;
        changes.add(new Change(pos, before));
        level.setBlock(pos, state, UPDATE);
        if (level.getBlockState(pos) == state) return true;
        for (var change : changes.reversed()) level.setBlock(change.position(), change.previous(), UPDATE);
        return false;
    }

    static void eachLocked(GateData.Entry gate, Consumer<BlockPos> consumer) {
        for (int column = 0; column < gate.shape.width(); column++) {
            var base = gate.shape.at(column);
            consumer.accept(base.below());
            for (int row = 0; row < (gate.panel ? rows(gate.shape, gate.large) : 1); row++) {
                consumer.accept(base.above(row));
            }
        }
    }

    private static boolean matches(GateData.Entry gate, BlockState state, int column, int row) {
        if (!state.getFluidState().isEmpty()) return false;
        if (gate.large) {
            int relative = row - gate.lift;
            return relative >= 0 && relative < gate.shape.height()
                    && state.is(segment(gate.shape, column, relative).getBlock());
        }
        if (gate.panel) return state.is(segment(gate.shape, column, row).getBlock());
        return row == 0 && state.getBlock() instanceof FenceGateBlock
                && state.getValue(FenceGateBlock.FACING).getAxis() == gate.shape.normal();
    }

    private static BlockState segment(GateShape shape, int column, int row) {
        if (row == 0 || row == shape.height() - 1) return Blocks.DARK_OAK_PLANKS.defaultBlockState();
        if (column == 0 || column == shape.width() - 1 || row == 1) {
            return Blocks.STRIPPED_DARK_OAK_WOOD.defaultBlockState();
        }
        return Blocks.IRON_BARS.defaultBlockState()
                .setValue(BlockStateProperties.EAST, shape.alongX())
                .setValue(BlockStateProperties.WEST, shape.alongX())
                .setValue(BlockStateProperties.NORTH, !shape.alongX())
                .setValue(BlockStateProperties.SOUTH, !shape.alongX());
    }
}
