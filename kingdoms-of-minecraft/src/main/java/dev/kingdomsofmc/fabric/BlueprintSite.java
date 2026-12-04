package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class BlueprintSite {
    private static final int MAX_ENVELOPE_VOLUME = 450_000;

    record Cut(BlockPos position, BlockState previous) {}
    record Survey(String issue, List<Cut> cuts) {}
    enum CellWork { COMPLETE, PLACE, EXCAVATE }

    private BlueprintSite() {}

    static BoundingBox envelope(Blueprint model, BlockPos origin) {
        BoundingBox bounds = model.bounds();
        return new BoundingBox(origin.getX() + bounds.minX(), origin.getY() + bounds.minY(),
                origin.getZ() + bounds.minZ(), origin.getX() + bounds.maxX(), origin.getY() + bounds.maxY(),
                origin.getZ() + bounds.maxZ());
    }

    static Survey inspect(Session session, ServerPlayer player, Blueprint model, BlockPos origin,
                          Rotation rotation, Map<BlockPos, BlockState> blocks, Set<BlockPos> clearance) {
        ServerLevel level = player.level();
        boolean mine = model.id().getPath().equals(KingdomMine.ID);
        if (!player.isAlive() || player.isSpectator()
                || origin.distToCenterSqr(player.position()) > 96D * 96D) return issue("out_of_reach");
        BoundingBox bounds = envelope(model, origin);
        long volume = (long) bounds.getXSpan() * bounds.getYSpan() * bounds.getZSpan();
        if (volume > MAX_ENVELOPE_VOLUME) return issue("invalid_blueprint");
        var point = new BlockPos.MutableBlockPos();
        if (!withinWorld(level, point.set(bounds.minX(), bounds.minY(), bounds.minZ()))
                || !withinWorld(level, point.set(bounds.maxX(), bounds.maxY(), bounds.maxZ()))) {
            return issue("outside_world");
        }
        for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
            for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++) {
                if (!level.hasChunk(x, z)) return issue("unloaded");
            }
        }

        var cuts = new ArrayList<Cut>();
        for (var cell : blocks.entrySet()) {
            BlockPos pos = origin.offset(cell.getKey());
            String problem = collectCut(session, level, pos, cell.getValue(), cuts);
            if (problem != null) return issue(problem);
        }
        for (BlockPos local : clearance) {
            String problem = collectCut(session, level, origin.offset(local), null, cuts);
            if (problem != null) return issue(problem);
        }
        var topFirst = Comparator.comparingInt((Cut cut) -> cut.position().getY()).reversed()
                .thenComparingInt(cut -> cut.position().getX()).thenComparingInt(cut -> cut.position().getZ());
        cuts.sort(mine ? Comparator.comparingInt((Cut cut) ->
                KingdomMine.depthAlong(cut.position().subtract(origin), rotation)).thenComparing(topFirst) : topFirst);
        return new Survey(null, List.copyOf(cuts));
    }

    private static String collectCut(Session session, ServerLevel level, BlockPos pos, BlockState expected,
                                     List<Cut> cuts) {
        if (session.gates.managed(level, pos)) return "occupied";
        BlockState current = level.getBlockState(pos);
        if (BuilderScaffolding.isScaffold(current) || BuilderRescue.isTemporary(current)) return "occupied";
        CellWork work = classify(current, expected);
        if (work == CellWork.COMPLETE) return null;
        if (current.getDestroySpeed(level, pos) < 0) return "unbreakable";
        if (work == CellWork.EXCAVATE) cuts.add(new Cut(pos, current));
        return null;
    }

    static boolean obstructs(BlockState current, BlockState expected) {
        return classify(current, expected) == CellWork.EXCAVATE;
    }

    static CellWork classify(BlockState current, BlockState expected) {
        if (expected == null || expected.isAir()) {
            return current.isAir() || ambientWater(current) ? CellWork.COMPLETE : CellWork.EXCAVATE;
        }
        if (BlueprintConstruction.matches(current, expected)) return CellWork.COMPLETE;
        return replaceable(current, expected) ? CellWork.PLACE : CellWork.EXCAVATE;
    }

    static boolean replaceable(BlockState current, BlockState expected) {
        if (current.isAir() || ambientWater(current)) return true;
        if (current.getBlock() instanceof LiquidBlock) {
            // A source already placed by this design may flow into the next source cell.
            return current.is(expected.getBlock()) && expected.getFluidState().isSource()
                    && !current.getFluidState().isSource();
        }
        if (current.is(Blocks.SNOW)) return current.getValue(BlockStateProperties.LAYERS) == 1;
        return !current.hasBlockEntity() && current.canBeReplaced();
    }

    static BlockState placementState(BlockState current, BlockState expected) {
        var fluid = current.getFluidState();
        if (fluid.isSource() && fluid.is(FluidTags.WATER) && expected.hasProperty(BlockStateProperties.WATERLOGGED)
                && !(expected.getBlock() instanceof SlabBlock && expected.getValue(SlabBlock.TYPE) == SlabType.DOUBLE)) {
            return expected.setValue(BlockStateProperties.WATERLOGGED, true);
        }
        return expected;
    }

    static BlockState afterExcavation(BlockState current) {
        // A waterlogged obstacle drops its block while the surrounding water stays in place.
        return current.getFluidState().is(FluidTags.WATER) ? current.getFluidState().createLegacyBlock()
                : Blocks.AIR.defaultBlockState();
    }

    private static boolean ambientWater(BlockState state) {
        return (state.getBlock() instanceof LiquidBlock || state.is(Blocks.BUBBLE_COLUMN))
                && state.getFluidState().is(FluidTags.WATER);
    }

    static String placementIssue(Session session, ServerLevel level, BlockPos pos) {
        if (!withinWorld(level, pos)) return "outside_world";
        if (!level.hasChunkAt(pos)) return "unloaded";
        return session.gates.managed(level, pos) ? "occupied" : null;
    }

    private static boolean withinWorld(ServerLevel level, BlockPos pos) {
        return Level.isInSpawnableBounds(pos) && level.isInsideBuildHeight(pos)
                && level.getWorldBorder().isWithinBounds(pos);
    }

    private static Survey issue(String reason) {
        return new Survey(reason, List.of());
    }
}
