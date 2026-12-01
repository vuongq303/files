package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import dev.kingdomsofmc.fabric.territory.Permission;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class BlueprintSite {
    private static final Set<Block> TERRAIN = Set.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT,
            Blocks.ROOTED_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL,
            Blocks.CLAY, Blocks.STONE, Blocks.DEEPSLATE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE,
            Blocks.SNOW, Blocks.SNOW_BLOCK, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.TERRACOTTA);
    private static final Set<Block> SURFACE_GRADING = Set.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT,
            Blocks.ROOTED_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL,
            Blocks.SNOW, Blocks.SNOW_BLOCK);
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

    static Survey inspect(Session session, ServerPlayer player, UUID realm, Blueprint model, BlockPos origin,
                          Rotation rotation, boolean grade) {
        ServerLevel level = player.level();
        boolean mine = model.id().getPath().equals(KingdomMine.ID);
        if (!player.isAlive() || player.isSpectator()
                || origin.distToCenterSqr(player.position()) > 96D * 96D) return issue("out_of_reach");
        BoundingBox bounds = envelope(model, origin);
        long volume = (long) bounds.getXSpan() * bounds.getYSpan() * bounds.getZSpan();
        if (volume > MAX_ENVELOPE_VOLUME) return issue("invalid_blueprint");
        if (!level.isInsideBuildHeight(bounds.minY() - 1) || !level.isInsideBuildHeight(bounds.maxY())) {
            return issue("outside_world");
        }

        var point = new BlockPos.MutableBlockPos();
        for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
            for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++) {
                if (!level.hasChunk(x, z)) return issue("unloaded");
            }
        }
        for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                var bottom = point.set(x, bounds.minY(), z);
                var territory = session.territories.at(level, bottom).orElse(null);
                if (territory == null || territory.legacy() || !realm.equals(territory.realmId())
                        || !territory.bounds().contains(new BlockPos(x, bounds.maxY(), z))
                        || !session.territories.may(player.getUUID(), territory, Permission.BUILD, bottom)) {
                    return issue("territory");
                }
                if (!player.mayInteract(level, point) || !level.getWorldBorder().isWithinBounds(point)) {
                    return issue("outside_world");
                }
            }
        }

        Set<BlockPos> changed = new HashSet<>(model.clearance());
        Map<Long, BlockPos> low = new HashMap<>();
        for (var cell : model.blocks()) {
            BlockPos pos = cell.position();
            changed.add(pos);
            if (pos.getY() > 0 || !cell.state().isCollisionShapeFullBlock(level, origin.offset(pos))) continue;
            long column = (long) pos.getX() << 32 | pos.getZ() & 0xffffffffL;
            low.merge(column, pos, (a, b) -> a.getY() <= b.getY() ? a : b);
        }

        var cuts = new ArrayList<Cut>();
        for (BlockPos local : changed) {
            BlockPos pos = origin.offset(local);
            if (!permitted(session, level, player.getUUID(), realm, pos) || !player.mayInteract(level, pos)) {
                return issue("territory");
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;
            if (!terrain(state, mine) || !mine && pos.getY() >= origin.getY() && !SURFACE_GRADING.contains(state.getBlock())
                    || state.hasBlockEntity() || !state.getFluidState().isEmpty()) return issue("occupied");
            if (!grade) return issue("needs_grading");
            cuts.add(new Cut(pos, state));
        }
        if (!mine) {
            for (BlockPos floor : low.values()) {
                BlockPos below = origin.offset(floor).below();
                if (changed.contains(floor.below())
                        || !level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)) {
                    return issue("foundation");
                }
            }
        }
        // An existing building within the above-ground envelope must not be boxed into the new structure.
        int lowestAboveGround = Math.max(origin.getY(), bounds.minY());
        for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                int top = Math.min(bounds.maxY(), level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
                for (int y = lowestAboveGround; y <= top; y++) {
                    BlockState state = level.getBlockState(point.set(x, y, z));
                    if (!state.isAir() && !changed.contains(point.subtract(origin))) return issue("occupied");
                }
            }
        }
        var topFirst = Comparator.comparingInt((Cut cut) -> cut.position().getY()).reversed()
                .thenComparingInt(cut -> cut.position().getX()).thenComparingInt(cut -> cut.position().getZ());
        cuts.sort(mine ? Comparator.comparingInt((Cut cut) ->
                KingdomMine.depthAlong(cut.position().subtract(origin), rotation)).thenComparing(topFirst) : topFirst);
        return new Survey(null, List.copyOf(cuts));
    }

    static boolean permitted(Session session, ServerLevel level, UUID actor, UUID realm, BlockPos pos) {
        if (!level.isInsideBuildHeight(pos) || !level.hasChunkAt(pos)
                || !level.getWorldBorder().isWithinBounds(pos) || session.gates.managed(level, pos)) return false;
        var territory = session.territories.at(level, pos).orElse(null);
        if (territory == null || territory.legacy() || !realm.equals(territory.realmId())
                || !session.territories.may(actor, territory, Permission.BUILD, pos)) return false;
        var online = session.server.getPlayerList().getPlayer(actor);
        return online == null || online.mayInteract(level, pos);
    }

    static boolean terrain(BlockState state, boolean mine) {
        return TERRAIN.contains(state.getBlock()) || mine && (state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.ORES)
                || state.is(Blocks.CALCITE) || state.is(Blocks.DRIPSTONE_BLOCK) || state.is(Blocks.ANCIENT_DEBRIS));
    }

    private static Survey issue(String reason) {
        return new Survey(reason, List.of());
    }
}
