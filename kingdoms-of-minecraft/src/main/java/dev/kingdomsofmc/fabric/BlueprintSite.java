package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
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
        if (!obstructs(current, expected)) return null;
        if (current.getDestroySpeed(level, pos) < 0) return "unbreakable";
        cuts.add(new Cut(pos, current));
        return null;
    }

    static boolean obstructs(BlockState current, BlockState expected) {
        return !current.isAir() && (expected == null
                || !BlueprintConstruction.matches(current, expected) && !BlueprintConstruction.replaceable(current, expected));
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
