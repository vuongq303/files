package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Levels a founding rectangle to the first corner's height in resumable server batches. */
public final class FoundingTerrain extends SavedData {
    static final String WORKING = "kingdomsofmc.founding_terrain.working";
    static final String PAUSED = "kingdomsofmc.founding_terrain.paused";
    private static final String PROTECTED = "kingdomsofmc.founding_terrain.protected";
    private static final String UNSAFE = "kingdomsofmc.founding_terrain.unsafe";
    private static final String OVERLAP = "kingdomsofmc.founding_terrain.overlap";
    private static final String PERMISSION = "kingdomsofmc.founding_terrain.permission";
    private static final int CURRENT_FORMAT = 1;
    private static final int MAX_COLUMNS = 1_048_576;
    private static final int UNSTARTED_Y = Integer.MIN_VALUE;
    private static final int COLUMNS_PER_TICK = 12;
    private static final int READS_PER_TICK = 192;
    private static final int WRITES_PER_TICK = 72;
    // Notify tracking clients, but suppress neighbor cascades and drops from removed block entities.
    private static final int UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    record ViewProgress(int groundY, int processedColumns, int totalColumns) {}

    private record Progress(UUID owner, Identifier dimension, BlockPos first, BlockPos second,
                            int format, int applied, int nextY, String issue) {
        private static final Codec<Progress> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Progress::owner),
                Identifier.CODEC.fieldOf("dimension").forGetter(Progress::dimension),
                BlockPos.CODEC.fieldOf("first").forGetter(Progress::first),
                BlockPos.CODEC.fieldOf("second").forGetter(Progress::second),
                Codec.intRange(0, CURRENT_FORMAT).optionalFieldOf("format", 0).forGetter(Progress::format),
                Codec.intRange(0, MAX_COLUMNS).fieldOf("applied").forGetter(Progress::applied),
                Codec.INT.optionalFieldOf("next_y", UNSTARTED_Y).forGetter(Progress::nextY),
                Codec.STRING.optionalFieldOf("issue", "").forGetter(Progress::issue)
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
        final int width;
        final int columns;
        final int format;
        int applied;
        int nextY;
        String issue;
        boolean paused;
        long territoryRevision = Long.MIN_VALUE;

        Work(Progress saved) {
            owner = saved.owner();
            first = saved.first();
            second = saved.second();
            bounds = TerritoryBounds.between(saved.dimension(), first, second, false);
            width = Math.toIntExact(bounds.width());
            columns = Math.toIntExact(bounds.area());
            format = saved.format();
            if (saved.applied() > columns || columns > MAX_COLUMNS) {
                throw new IllegalArgumentException("Invalid founding terrain cursor.");
            }
            applied = saved.applied();
            nextY = saved.nextY();
            issue = saved.issue();
        }

        boolean done() {
            return applied == columns;
        }

        boolean active() {
            return format == CURRENT_FORMAT && issue.isEmpty() && !done();
        }

        boolean matches(ServerPlayer player, BlockPos first, BlockPos second) {
            return this.first.equals(first) && this.second.equals(second)
                    && bounds.dimension().equals(player.level().dimension().identifier());
        }

        void nextColumn(BlockPos.MutableBlockPos point) {
            // Locate the current chunk row by its accumulated area, then step across the chunks within it.
            int startZ = chunkStart(bounds.minZ(), applied / width);
            int chunkDepth = Math.min(bounds.maxZ() - startZ + 1, 16 - (startZ & 15));
            int inChunkRow = applied - (startZ - bounds.minZ()) * width;
            int startX = chunkStart(bounds.minX(), inChunkRow / chunkDepth);
            int chunkWidth = Math.min(bounds.maxX() - startX + 1, 16 - (startX & 15));
            int inChunk = inChunkRow - (startX - bounds.minX()) * chunkDepth;
            point.set(startX + inChunk % chunkWidth, first.getY(), startZ + inChunk / chunkWidth);
        }

        private static int chunkStart(int minimum, int offset) {
            return Math.max(minimum, ((minimum + offset) >> 4) << 4);
        }

        Progress snapshot() {
            return new Progress(owner, bounds.dimension(), first, second, format, applied, nextY, issue);
        }
    }

    private final LinkedHashMap<UUID, Work> surveys = new LinkedHashMap<>();
    private final Map<Identifier, Set<Work>> activeSurveys = new HashMap<>();

    FoundingTerrain() {}

    private FoundingTerrain(List<Progress> saved) {
        for (var progress : saved) surveys.put(progress.owner(), new Work(progress));
        surveys.values().stream().filter(Work::active).forEach(this::activate);
    }

    private List<Progress> snapshot() {
        return surveys.values().stream().map(Work::snapshot).toList();
    }

    static void initialize() {
        // Older chunks may still hold placement history. Keep that attachment readable.
        AttachmentRegistry.createPersistent(Identifier.fromNamespaceAndPath("kingdomsofmc", "founding_placed_terrain"),
                Codec.LONG.listOf(0, 16_384));
    }

    void start(Session session, ServerPlayer founder, BlockPos first, BlockPos second) {
        var level = founder.level();
        var owner = founder.getUUID();
        var bounds = TerritoryBounds.between(level.dimension().identifier(), first, second, false);
        if (!mayPrepare(session, founder) || !founder.isAlive() || founder.isSpectator()
                || !mayEdit(founder, first) || !mayEdit(founder, second)) {
            throw new IllegalStateException(PERMISSION);
        }
        session.territories.validate(level, null, bounds);
        Work previous = surveys.get(owner);
        if (previous != null && previous.matches(founder, first, second)
                && (previous.format == CURRENT_FORMAT || previous.done() || !previous.issue.isEmpty())) {
            return;
        }
        if (surveys.values().stream().anyMatch(work -> !owner.equals(work.owner)
                && work.active() && work.bounds.overlaps(bounds))) {
            throw new IllegalStateException(OVERLAP);
        }
        var work = new Work(new Progress(owner, bounds.dimension(), first.immutable(), second.immutable(),
                CURRENT_FORMAT, 0, UNSTARTED_Y, ""));
        if (previous != null) deactivate(previous);
        surveys.put(owner, work);
        activate(work);
        setDirty();
    }

    String status(ServerPlayer player, BlockPos first, BlockPos second) {
        Work work = surveys.get(player.getUUID());
        if (work == null || !work.matches(player, first, second)) return null;
        if (!work.issue.isEmpty()) return work.issue;
        if (work.done()) return "";
        // Applying the new clearing rules to a pending survey from an older version needs a fresh action.
        if (!work.active()) return null;
        return work.paused ? PAUSED : WORKING;
    }

    ViewProgress progress(ServerPlayer player, BlockPos first, BlockPos second) {
        Work work = surveys.get(player.getUUID());
        if (work == null || !work.matches(player, first, second) || work.format != CURRENT_FORMAT) return null;
        return new ViewProgress(work.first.getY(), work.applied, work.columns);
    }

    void remove(UUID owner) {
        Work removed = surveys.remove(owner);
        if (removed == null) return;
        deactivate(removed);
        setDirty();
    }

    /** Prevent scheduled flow from filling a cleared column while its founding survey is pending. */
    public static boolean blocksFluidAt(ServerLevel level, BlockPos pos) {
        var session = KingdomsMod.active(level.getServer());
        if (session == null || session.foundingTerrain.activeSurveys.isEmpty()) return false;
        Set<Work> jobs = session.foundingTerrain.activeSurveys.get(level.dimension().identifier());
        if (jobs == null) return false;
        for (Work work : jobs) {
            if (pos.getY() >= work.first.getY() && work.bounds.contains(pos)) return true;
        }
        return false;
    }

    private void activate(Work work) {
        activeSurveys.computeIfAbsent(work.bounds.dimension(), ignored -> new HashSet<>()).add(work);
    }

    private void deactivate(Work work) {
        Set<Work> jobs = activeSurveys.get(work.bounds.dimension());
        if (jobs != null && jobs.remove(work) && jobs.isEmpty()) activeSurveys.remove(work.bounds.dimension());
    }

    void tick(Session session) {
        int checks = Math.min(8, surveys.size());
        for (int attempt = 0; attempt < checks; attempt++) {
            var entry = surveys.pollFirstEntry();
            var work = entry.getValue();
            surveys.putLast(entry.getKey(), work);
            if (!work.active()) continue;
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
        if (!mayPrepare(session, founder)) {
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

        int reads = READS_PER_TICK;
        int writes = WRITES_PER_TICK;
        int groundY = work.first.getY();
        int bottomY = Math.max(level.getMinY(), groundY - 4);
        var point = new BlockPos.MutableBlockPos();
        var checkedChunks = new HashSet<Long>();
        work.paused = false;
        for (int count = 0; count < COLUMNS_PER_TICK && !work.done() && reads > 0 && writes > 0; count++) {
            work.nextColumn(point);
            int x = point.getX();
            int z = point.getZ();
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) {
                work.paused = true;
                break;
            }
            if (!mayEdit(founder, point)) {
                fail(work, PERMISSION);
                break;
            }
            if (checkedChunks.add(chunk.getPos().pack()) && Castles.isFortChunk(level, point)) {
                fail(work, PROTECTED);
                break;
            }

            // Full chunks have a world-surface heightmap. Avoid a synchronous scan if it is absent.
            if (chunk.hasPrimedHeightmap(Heightmap.Types.WORLD_SURFACE)) {
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (work.nextY == UNSTARTED_Y || work.nextY >= groundY || top > groundY) {
                    work.nextY = Math.max(groundY, top);
                }
            } else if (work.nextY == UNSTARTED_Y) {
                work.nextY = level.getMaxY();
            }
            while (work.nextY >= bottomY && reads > 0 && writes > 0) {
                int y = work.nextY;
                point.set(x, y, z);
                BlockState state = chunk.getBlockState(point);
                reads--;
                BlockState replacement = replacement(state, y, groundY);
                if (replacement != null && replacement != state) {
                    if (!level.setBlock(point, replacement, UPDATE_FLAGS)) {
                        fail(work, UNSAFE);
                        return true;
                    }
                    writes--;
                }
                work.nextY--;
            }
            if (work.nextY < bottomY) {
                work.applied++;
                work.nextY = UNSTARTED_Y;
            }
        }
        if (reads != READS_PER_TICK) setDirty();
        if (work.done()) {
            deactivate(work);
            founder.sendSystemMessage(ManagementPayloads.text("founding_terrain.ready", groundY), true);
        }
        return reads != READS_PER_TICK;
    }

    private static BlockState replacement(BlockState state, int y, int groundY) {
        if (y > groundY) return state.isAir() ? null : Blocks.AIR.defaultBlockState();
        if (y == groundY) return Blocks.GRASS_BLOCK.defaultBlockState();
        if (state.isAir() || state.liquid() || state.canBeReplaced()) return Blocks.DIRT.defaultBlockState();
        return null;
    }

    private static boolean mayPrepare(Session session, ServerPlayer player) {
        return player.mayBuild() && session.territories.realmOf(player.getUUID()).isEmpty()
                && session.territories.member(player.getUUID()).isEmpty();
    }

    private static boolean mayEdit(ServerPlayer founder, BlockPos pos) {
        ServerLevel level = founder.level();
        return level.isInsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && founder.mayInteract(level, pos);
    }

    private void fail(Work work, String issue) {
        work.issue = issue;
        deactivate(work);
        setDirty();
    }
}
