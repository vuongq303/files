package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Terrain preparation starts after a complete server-side founding survey. */
public final class FoundingTerrain extends SavedData {
    static final String WORKING = "kingdomsofmc.founding_terrain.working";
    static final String PAUSED = "kingdomsofmc.founding_terrain.paused";
    private static final String PROTECTED = "kingdomsofmc.founding_terrain.protected";
    private static final String UNSAFE = "kingdomsofmc.founding_terrain.unsafe";
    private static final String OVERLAP = "kingdomsofmc.founding_terrain.overlap";
    private static final String PERMISSION = "kingdomsofmc.founding_terrain.permission";
    private static final int COLUMNS_PER_TICK = 12;
    private static final int WRITES_PER_TICK = 72;
    private static final int UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final AttachmentType<BitSet> PLAYER_PLACED = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "founding_placed_terrain"),
            Codec.LONG.listOf(0, 16_384).xmap(words -> BitSet.valueOf(words.stream().mapToLong(Long::longValue).toArray()),
                    bits -> Arrays.stream(bits.toLongArray()).boxed().toList()));

    private record Progress(UUID owner, Identifier dimension, BlockPos first, BlockPos second, BlockState surface,
                            int inspected, int applied, String issue, List<Long> surveyedLogs) {
        private static final Codec<Progress> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Progress::owner),
                Identifier.CODEC.fieldOf("dimension").forGetter(Progress::dimension),
                BlockPos.CODEC.fieldOf("first").forGetter(Progress::first),
                BlockPos.CODEC.fieldOf("second").forGetter(Progress::second),
                BlockState.CODEC.fieldOf("surface").forGetter(Progress::surface),
                Codec.intRange(0, 1_048_576).fieldOf("inspected").forGetter(Progress::inspected),
                Codec.intRange(0, 1_048_576).fieldOf("applied").forGetter(Progress::applied),
                Codec.STRING.optionalFieldOf("issue", "").forGetter(Progress::issue),
                Codec.LONG.listOf().optionalFieldOf("surveyed_logs", List.of()).forGetter(Progress::surveyedLogs)
        ).apply(instance, Progress::new));
    }

    static final SavedDataType<FoundingTerrain> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "founding_terrain"), FoundingTerrain::new,
            Progress.CODEC.listOf().fieldOf("surveys").xmap(FoundingTerrain::new, FoundingTerrain::snapshot).codec(),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private static final class Work {
        final UUID owner;
        final BlockPos first;
        final BlockPos second;
        final TerritoryBounds bounds;
        final BlockState surface;
        final Set<Long> surveyedLogs;
        int inspected;
        int applied;
        String issue;
        boolean paused;
        long territoryRevision = Long.MIN_VALUE;
        long checkedChunk = Long.MIN_VALUE;
        List<BoundingBox> structures = List.of();

        Work(Progress saved) {
            owner = saved.owner();
            first = saved.first();
            second = saved.second();
            bounds = TerritoryBounds.between(saved.dimension(), first, second, false);
            surface = saved.surface();
            surveyedLogs = new HashSet<>(saved.surveyedLogs());
            int columns = Math.toIntExact(bounds.area());
            if (saved.inspected() > columns || saved.applied() > columns || saved.applied() > 0 && saved.inspected() != columns) {
                throw new IllegalArgumentException("Invalid founding terrain cursor.");
            }
            inspected = saved.inspected();
            applied = saved.applied();
            issue = saved.issue();
        }

        boolean done() { return applied == bounds.area(); }

        Progress snapshot() {
            return new Progress(owner, bounds.dimension(), first, second, surface, inspected, applied, issue, List.copyOf(surveyedLogs));
        }
    }

    private record Column(int support, int top, String issue) {}

    private final LinkedHashMap<UUID, Work> surveys = new LinkedHashMap<>();

    FoundingTerrain() {}

    private FoundingTerrain(List<Progress> saved) {
        for (var progress : saved) surveys.put(progress.owner(), new Work(progress));
    }

    private List<Progress> snapshot() {
        return surveys.values().stream().map(Work::snapshot).toList();
    }

    static void initialize() {
        PlayerBlockBreakEvents.AFTER.register((level, player, position, state, entity) -> {
            if (level instanceof ServerLevel serverLevel) forgetPlacement(serverLevel, position);
        });
    }

    void start(Session session, ServerPlayer founder, BlockPos first, BlockPos second) {
        var level = founder.level();
        var owner = founder.getUUID();
        var bounds = TerritoryBounds.between(level.dimension().identifier(), first, second, false);
        if (session.territories.realmOf(owner).isPresent() || session.territories.member(owner).isPresent()
                || !founder.isAlive() || founder.isSpectator() || !founder.mayBuild() || !founder.mayInteract(level, first)
                || !founder.mayInteract(level, second) || !level.isInsideBuildHeight(first)
                || !level.isInsideBuildHeight(first.above()) || !level.isInsideBuildHeight(second)) throw new IllegalStateException(PERMISSION);
        session.territories.validate(level, null, bounds);
        if (surveys.values().stream().anyMatch(work -> !owner.equals(work.owner) && work.issue.isEmpty()
                && !work.done() && work.bounds.overlaps(bounds))) throw new IllegalStateException(OVERLAP);
        var chunk = loaded(level, first.getX(), first.getZ());
        var chosen = chunk == null ? Blocks.GRASS_BLOCK.defaultBlockState() : chunk.getBlockState(first);
        var surface = chosen.is(Blocks.SAND) || chosen.is(Blocks.RED_SAND) || chosen.is(Blocks.PODZOL)
                || chosen.is(Blocks.MYCELIUM) || chosen.is(Blocks.SNOW_BLOCK)
                ? chosen.getBlock().defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
        surveys.put(owner, new Work(new Progress(owner, bounds.dimension(), first, second, surface, 0, 0, "", List.of())));
        setDirty();
    }

    String status(ServerPlayer player, BlockPos first, BlockPos second) {
        Work work = surveys.get(player.getUUID());
        if (work == null || !work.first.equals(first) || !work.second.equals(second)
                || !work.bounds.dimension().equals(player.level().dimension().identifier())) return null;
        if (!work.issue.isEmpty()) return work.issue;
        return work.done() ? "" : work.paused ? PAUSED : WORKING;
    }

    void remove(UUID owner) {
        if (surveys.remove(owner) != null) setDirty();
    }

    void tick(Session session) {
        int checks = Math.min(8, surveys.size());
        for (int attempt = 0; attempt < checks; attempt++) {
            var entry = surveys.pollFirstEntry();
            var work = entry.getValue();
            surveys.putLast(entry.getKey(), work);
            if (work.done() || !work.issue.isEmpty()) continue;
            var founder = session.server.getPlayerList().getPlayer(work.owner);
            if (founder == null || !founder.isAlive() || founder.isSpectator()
                    || !work.bounds.dimension().equals(founder.level().dimension().identifier())) {
                work.paused = true;
                continue;
            }
            if (prepare(session, founder, work)) break;
        }
    }

    private boolean prepare(Session session, ServerPlayer founder, Work work) {
        var level = founder.level();
        if (!founder.mayBuild() || session.territories.realmOf(work.owner).isPresent()
                || session.territories.member(work.owner).isPresent()) {
            fail(work, PERMISSION);
            return false;
        }
        long revision = session.territories.revision();
        if (work.territoryRevision != revision) {
            try {
                session.territories.validate(level, null, work.bounds);
                work.territoryRevision = revision;
            } catch (IllegalArgumentException | IllegalStateException invalid) {
                fail(work, PERMISSION);
                return false;
            }
        }

        int columns = Math.toIntExact(work.bounds.area());
        int width = Math.toIntExact(work.bounds.width());
        boolean scanning = work.inspected < columns;
        int writes = WRITES_PER_TICK;
        work.paused = false;
        for (int count = 0; count < COLUMNS_PER_TICK && writes > 0; count++) {
            int index = scanning ? work.inspected : work.applied;
            if (index == columns) break;
            int x = work.bounds.minX() + index % width;
            int z = work.bounds.minZ() + index / width;
            int y = work.first.getY();
            var ground = new BlockPos(x, y, z);
            var chunk = loaded(level, x, z);
            if (chunk == null) {
                work.paused = true;
                return count > 0;
            }
            long chunkKey = chunk.getPos().pack();
            if (work.checkedChunk != chunkKey && Castles.isFortChunk(level, ground)) {
                fail(work, PROTECTED);
                break;
            }
            if (work.checkedChunk != chunkKey) {
                var structures = loadedStructureBounds(level, chunk);
                if (structures == null) {
                    work.paused = true;
                    return count > 0;
                }
                work.structures = structures;
                work.checkedChunk = chunkKey;
            }
            if (!level.getWorldBorder().isWithinBounds(ground) || !founder.mayInteract(level, ground)
                    || !level.isInsideBuildHeight(ground) || !level.isInsideBuildHeight(ground.above())) {
                fail(work, PERMISSION);
                break;
            }
            var column = inspect(session, level, chunk, ground, work, scanning);
            if (!column.issue().isEmpty()) {
                fail(work, column.issue());
                break;
            }
            int highestEdit = Math.max(y, column.top());
            if ((highestEdit > y || column.support() < y) && work.structures.stream().anyMatch(bounds ->
                    bounds.intersects(x, Math.min(y + 1, column.support() + 1), z, x, highestEdit, z))) {
                fail(work, PROTECTED);
                break;
            }
            if (scanning) {
                work.inspected++;
                if (work.inspected == columns) work.checkedChunk = Long.MIN_VALUE;
                setDirty();
                continue;
            }
            if (column.support() < y && !level.getEntitiesOfClass(LivingEntity.class,
                    new AABB(x, column.support() + 1, z, x + 1, y + 1, z + 1), entity -> !entity.isSpectator()).isEmpty()) {
                work.paused = true;
                break;
            }
            writes = apply(level, work, ground, column, writes);
            if (writes < 0) break;
            work.applied++;
            setDirty();
        }
        if (work.done()) {
            work.surveyedLogs.clear();
            founder.sendSystemMessage(ManagementPayloads.text("founding_terrain.ready", work.first.getY()), true);
        }
        return true;
    }

    /** Before a cut, check every occupied cell and distinguish terrain from later construction. */
    private static Column inspect(Session session, ServerLevel level, LevelChunk chunk, BlockPos ground, Work work, boolean scanning) {
        int x = ground.getX(), y = ground.getY(), z = ground.getZ();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        var point = new BlockPos.MutableBlockPos();
        int naturalGround = Integer.MIN_VALUE;
        var placed = chunk.getAttached(PLAYER_PLACED);
        for (int cut = top; cut > y; cut--) {
            point.set(x, cut, z);
            BlockState state = chunk.getBlockState(point);
            if (state.isAir()) continue;
            if (protectedBlock(session, level, placed, point, state)) return new Column(y, top, PROTECTED);
            if (!state.getFluidState().isEmpty() || state.is(Blocks.BEDROCK)) return new Column(y, top, UNSAFE);
            if (foliage(state)) continue;
            if (state.is(BlockTags.OVERWORLD_NATURAL_LOGS)) {
                if (scanning && naturalTree(level, point)) work.surveyedLogs.add(point.asLong());
                if (work.surveyedLogs.contains(point.asLong())) continue;
            }
            if (!substrate(state)) return new Column(y, top, PROTECTED);
            if (naturalGround == Integer.MIN_VALUE) {
                var source = level.getChunkSource();
                naturalGround = source.getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG,
                        level, source.randomState());
            }
            if (cut >= naturalGround) return new Column(y, top, PROTECTED);
        }
        for (int below = y; below >= level.getMinY(); below--) {
            point.set(x, below, z);
            BlockState state = chunk.getBlockState(point);
            if (state.isFaceSturdy(level, point, Direction.UP) && state.getFluidState().isEmpty()) {
                if (below < y && (protectedBlock(session, level, placed, point, state)
                        || !substrate(state) && !state.is(Blocks.BEDROCK))) return new Column(y, top, PROTECTED);
                return new Column(below, top, "");
            }
            if (state.isAir()) continue;
            if (protectedBlock(session, level, placed, point, state)) return new Column(y, top, PROTECTED);
            if (!state.is(Blocks.WATER) && !foliage(state)) return new Column(y, top, UNSAFE);
        }
        return new Column(y, top, UNSAFE);
    }

    private static boolean protectedBlock(Session session, ServerLevel level, BitSet placed, BlockPos pos, BlockState state) {
        return state.hasBlockEntity() || placed != null && placed.get(placementIndex(level, pos))
                || level.getPoiManager().getType(pos).isPresent() || session.gates.managed(level, pos);
    }

    private int apply(ServerLevel level, Work work, BlockPos ground, Column column, int budget) {
        var point = new BlockPos.MutableBlockPos();
        for (int y = column.top(); y > ground.getY(); y--) {
            point.set(ground.getX(), y, ground.getZ());
            if (level.getBlockState(point).isAir()) continue;
            if (budget == 0) return -1;
            if (!level.setBlock(point, Blocks.AIR.defaultBlockState(), UPDATE_FLAGS)) {
                fail(work, UNSAFE);
                return -1;
            }
            budget--;
        }
        BlockState fill = work.surface.is(Blocks.SAND) ? Blocks.SANDSTONE.defaultBlockState()
                : work.surface.is(Blocks.RED_SAND) ? Blocks.RED_SANDSTONE.defaultBlockState() : Blocks.DIRT.defaultBlockState();
        for (int y = column.support() + 1; y <= ground.getY(); y++) {
            if (budget == 0) return -1;
            point.set(ground.getX(), y, ground.getZ());
            if (!level.setBlock(point, y == ground.getY() ? work.surface : fill, UPDATE_FLAGS)) {
                fail(work, UNSAFE);
                return -1;
            }
            budget--;
        }
        return budget;
    }

    private void fail(Work work, String issue) {
        work.issue = issue;
        work.surveyedLogs.clear();
        setDirty();
    }

    /** Successful native player placements disambiguate natural-looking building blocks. */
    public static void rememberPlacement(ServerLevel level, BlockPos position, BlockState state) {
        if (!level.isInsideBuildHeight(position)
                || !substrate(state) && !foliage(state) && !state.is(BlockTags.LOGS) && !state.is(BlockTags.SAPLINGS)) return;
        var chunk = loaded(level, position.getX(), position.getZ());
        if (chunk == null) return;
        BitSet current = chunk.getAttached(PLAYER_PLACED);
        int index = placementIndex(level, position);
        if (current != null && current.get(index)) return;
        var next = current == null ? new BitSet() : (BitSet) current.clone();
        next.set(index);
        chunk.setAttached(PLAYER_PLACED, next);
    }

    private static void forgetPlacement(ServerLevel level, BlockPos position) {
        var chunk = loaded(level, position.getX(), position.getZ());
        if (chunk == null) return;
        BitSet current = chunk.getAttached(PLAYER_PLACED);
        int index = placementIndex(level, position);
        if (current == null || !current.get(index)) return;
        var next = (BitSet) current.clone();
        next.clear(index);
        if (next.isEmpty()) chunk.removeAttached(PLAYER_PLACED);
        else chunk.setAttached(PLAYER_PLACED, next);
    }

    private static int placementIndex(ServerLevel level, BlockPos pos) {
        return (pos.getY() - level.getMinY()) * 256 + (pos.getZ() & 15) * 16 + (pos.getX() & 15);
    }

    private static LevelChunk loaded(ServerLevel level, int x, int z) {
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4);
    }

    private static List<BoundingBox> loadedStructureBounds(ServerLevel level, LevelChunk chunk) {
        var bounds = new ArrayList<BoundingBox>();
        for (var references : chunk.getAllReferences().entrySet()) {
            for (var position : references.getValue()) {
                var origin = level.getChunkSource().getChunkNow(ChunkPos.getX(position), ChunkPos.getZ(position));
                if (origin == null) return null;
                var start = origin.getStartForStructure(references.getKey());
                if (start != null && start.isValid()) bounds.add(start.getBoundingBox());
            }
        }
        return bounds;
    }

    private static boolean foliage(BlockState state) {
        return state.is(BlockTags.LEAVES) && state.hasProperty(LeavesBlock.PERSISTENT) && !state.getValue(LeavesBlock.PERSISTENT)
                || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS) || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN) || state.is(BlockTags.FLOWERS) || state.is(Blocks.VINE);
    }

    private static boolean substrate(BlockState state) {
        return BlueprintSite.terrain(state) || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(BlockTags.DIRT);
    }

    private static boolean naturalTree(ServerLevel level, BlockPos log) {
        var point = new BlockPos.MutableBlockPos();
        int ceiling = Math.min(log.getY() + 12, level.getMaxY());
        for (int z = log.getZ() - 1; z <= log.getZ() + 1; z++) for (int x = log.getX() - 1; x <= log.getX() + 1; x++) {
            // A canopy can straddle the selection boundary. Looking for it never adds a chunk ticket.
            var chunk = loaded(level, x, z);
            if (chunk == null) continue;
            for (int y = log.getY(); y <= ceiling; y++) {
                BlockState block = chunk.getBlockState(point.set(x, y, z));
                if (block.is(BlockTags.LEAVES) && block.hasProperty(LeavesBlock.PERSISTENT)
                        && !block.getValue(LeavesBlock.PERSISTENT)) return true;
            }
        }
        return false;
    }
}
