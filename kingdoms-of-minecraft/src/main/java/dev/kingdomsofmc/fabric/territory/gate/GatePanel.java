package dev.kingdomsofmc.fabric.territory.gate;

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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** One portcullis spanning the full passage. */
final class GatePanel {
    static final int WIDTH = 7;
    static final int HEIGHT = 5;
    private static final int UPDATE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private record Change(BlockPos position, BlockState previous) {}

    private GatePanel() {}

    static GateShape above(BlockPos support, Direction face) {
        boolean alongX = face.getAxis() == Direction.Axis.Z;
        return new GateShape(support.above().relative(alongX ? Direction.WEST : Direction.NORTH, WIDTH / 2),
                alongX, WIDTH, HEIGHT);
    }

    static boolean usable(ServerLevel level, GateShape shape) {
        if (!shape.loaded(level) || !level.isInsideBuildHeight(shape.base().below())
                || !level.isInsideBuildHeight(shape.end()) || !level.getWorldBorder().isWithinBounds(shape.opening())) {
            return false;
        }
        for (int column = 0; column < shape.width(); column++) {
            BlockPos sill = shape.at(column).below();
            if (!level.getBlockState(sill).isFaceSturdy(level, sill, Direction.UP)) return false;
        }
        return true;
    }

    static boolean canBuild(ServerLevel level, GateShape shape, GateData.Entry replacing) {
        if (!usable(level, shape) || occupied(level, shape)) return false;
        for (int column = 0; column < shape.width(); column++) {
            for (int row = 0; row < shape.height(); row++) {
                var state = level.getBlockState(shape.at(column).above(row));
                if (state.isAir()) continue;
                if (replacing == null || !matches(replacing, state, column, row)) return false;
            }
        }
        return true;
    }

    static boolean intact(ServerLevel level, GateData.Entry gate) {
        if (!usable(level, gate.shape)) return false;
        for (int column = 0; column < gate.shape.width(); column++) {
            for (int row = 0; row < gate.shape.height(); row++) {
                var state = level.getBlockState(gate.shape.at(column).above(row));
                if (gate.raised ? !state.isAir() : !matches(gate, state, column, row)) return false;
            }
        }
        return true;
    }

    static boolean occupied(ServerLevel level, GateShape shape) {
        return !level.getEntities((Entity) null, shape.opening().deflate(0.01),
                entity -> (entity instanceof LivingEntity || entity instanceof VehicleEntity)
                        && entity.isAlive() && !entity.noPhysics).isEmpty();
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
            for (int row = 0; row < (gate.panel ? gate.shape.height() : 1); row++) {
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
            for (int row = 0; row < (gate.panel ? gate.shape.height() : 1); row++) {
                consumer.accept(base.above(row));
            }
        }
    }

    private static boolean matches(GateData.Entry gate, BlockState state, int column, int row) {
        if (!state.getFluidState().isEmpty()) return false;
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
