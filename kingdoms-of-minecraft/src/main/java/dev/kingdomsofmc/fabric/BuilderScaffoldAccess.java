package dev.kingdomsofmc.fabric;

import com.google.common.collect.Sets;
import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Temporary work access. Only the actual, owned blocks are saved with the project. */
final class BuilderScaffoldAccess {
    static final int MAX_BLOCKS = 512;
    private static final int MAX_RISE = 56;
    private static final int BRIDGE_LENGTH = 12;
    private static final int BRIDGE_SEARCH_LIMIT = 160;
    private static final int PLACE_TICKS = 5;
    private static final int STALL_TICKS = 100;
    private static final int SURVEY_TICKS = 28;
    private static final int BASE_RETRY_TICKS = 180;
    private static final int MAX_REJECTED_BASES = 12;
    private static final int ENTRY_PATH_LIMIT = 16;
    private static final double REACH_SQUARED = 9D;
    private static final double ENTRY_HEIGHT_TOLERANCE = .65D;

    private enum Stage { APPROACHING, RAISING, CLIMBING, READY }

    private record Tower(BlockPos base, BlockPos entry, List<BlockPos> blocks, Path entryPath) { }
    private record Route(Tower tower, List<BlockPos> bridge, List<BlockPos> blocks, Set<BlockPos> reserved, int footOffset,
                         BlockPos landing) {
        BlockPos top() { return blocks.getLast(); }
        double feet() { return top().getY() + footOffset; }
    }
    private record Climb(BlockPos goal, double feet) { }
    private record WorkHold(Vec3 position, BlockPos support) { }
    private record Stroke(BlockPos pos, long impactAt) { }
    private record BridgeNode(BlockPos pos, BridgeNode parent, int length) { }
    private record Transfer(BlockPos base, BlockPos landing) { }

    private static final class Lease {
        final Villager worker;
        final Route route;
        final BlockPos destination;
        final boolean needsSight;
        Stage stage = Stage.APPROACHING;
        long stageDeadline;
        long lastProgress;
        long nextValidation;
        long retryEntryAt;
        int entryRetries;
        int installed;
        int pathNode = -1;
        int railIndex;
        double bestDistance = Double.MAX_VALUE;
        Vec3 waypoint;
        WalkTarget entryOrder;
        BlockPos approachFooting;
        Climb climb;
        Stroke stroke;

        Lease(Villager worker, Route route, BlockPos destination, boolean needsSight, long now) {
            this.worker = worker;
            this.route = route;
            this.destination = destination.immutable();
            this.needsSight = needsSight;
            lastProgress = now;
            stageDeadline = now + STALL_TICKS * 2L;
        }
    }

    private final Map<UUID, WorkHold> workHolds = new HashMap<>();
    private final LinkedHashMap<BlockPos, Long> rejectedBases = new LinkedHashMap<>();
    private Lease lease;
    private long nextSurvey;

    boolean tryReach(ServerLevel level, List<Villager> workers, BlockPos work, Set<BlockPos> owned,
                     Predicate<BlockPos> permitted, long now, Runnable markDirty) {
        return tryReach(level, workers, work, owned, permitted, now, false, markDirty);
    }

    boolean tryReach(ServerLevel level, List<Villager> workers, BlockPos work, Set<BlockPos> owned,
                     Predicate<BlockPos> permitted, long now, boolean elevated, Runnable markDirty) {
        return tryReach(level, workers, work, owned, permitted, now, elevated, true, markDirty);
    }

    boolean tryReach(ServerLevel level, List<Villager> workers, BlockPos work, Set<BlockPos> owned,
                     Predicate<BlockPos> permitted, long now, boolean elevated, boolean needsSight, Runnable markDirty) {
        return tryReach(level, workers, work, owned, Set.of(), pos -> true, permitted, now, elevated, needsSight, markDirty);
    }

    boolean tryReach(ServerLevel level, List<Villager> workers, BlockPos work, Set<BlockPos> owned,
                     Set<BlockPos> shared, Predicate<BlockPos> freeColumn, Predicate<BlockPos> permitted,
                     long now, boolean elevated, boolean needsSight, Runnable markDirty) {
        Set<BlockPos> accessible = available(owned, shared);
        if (lease != null && !workers.contains(lease.worker)) releaseTarget();
        if (lease == null && !survey(level, workers, work, accessible, permitted, freeColumn, now, elevated, needsSight)) {
            return false;
        }
        Lease task = lease;
        if (!valid(level, task, accessible, now)) {
            retry(task, now);
            return false;
        }
        if (task.approachFooting != null) return true;
        Villager worker = task.worker;
        Route route = task.route;
        if (onLanding(worker, route.landing())) {
            releaseTarget();
            return false;
        }
        while (task.installed < route.blocks().size() && ownedAt(level, accessible, route.blocks().get(task.installed))) {
            task.installed++;
            task.lastProgress = now;
        }
        if (task.installed == route.blocks().size()) {
            if (atWorkPosition(task)) {
                changeStage(task, Stage.READY, now);
                hold(level, worker, accessible);
                return true;
            }
            return moveTo(level, task, route.top(), route.feet(), accessible, now);
        }
        BlockPos next = route.blocks().get(task.installed);
        if (owned.size() >= MAX_BLOCKS || !canAdd(level, next, accessible, permitted, freeColumn)
                || !hasSupport(level, next, accessible)) {
            retry(task, now);
            return false;
        }
        if (!BlueprintConstruction.canWorkAt(worker, next) || occupied(level, next)) {
            cancelStroke(task);
            BuilderFocus.clear(worker);
            return moveForInstall(level, task, accessible, now);
        }
        task.climb = null;
        changeStage(task, Stage.RAISING, now);
        hold(level, worker, accessible);
        stopApproach(task);
        BuilderFocus.lookAt(worker, next);
        if (task.stroke == null || !task.stroke.pos().equals(next)) {
            task.stroke = new Stroke(next, now + PLACE_TICKS);
            ProfessionActions.playBuildStroke(worker, Action.BUILD_PLACE, PLACE_TICKS, next, Items.SCAFFOLDING);
            return true;
        }
        if (now < task.stroke.impactAt() || !BuilderFocus.facing(worker, next)) return true;
        task.stroke = null;
        if (level.setBlock(next, BuilderScaffolding.state(), Block.UPDATE_ALL)) {
            owned.add(next);
            task.installed++;
            markDirty.run();
            task.lastProgress = now;
            ProfessionActions.playBuildImpact(worker, Action.BUILD_PLACE, next, Items.SCAFFOLDING);
            var sound = BuilderScaffolding.state().getSoundType();
            level.playSound(null, next, sound.getPlaceSound(), SoundSource.BLOCKS,
                    (sound.getVolume() + 1F) / 2F, sound.getPitch() * 0.8F);
        }
        return true;
    }

    private static Set<BlockPos> available(Set<BlockPos> owned, Set<BlockPos> shared) {
        return shared.isEmpty() ? owned : Sets.union(owned, shared);
    }

    private boolean survey(ServerLevel level, List<Villager> workers, BlockPos work, Set<BlockPos> owned,
                           Predicate<BlockPos> permitted, Predicate<BlockPos> freeColumn, long now,
                           boolean elevated, boolean needsSight) {
        if (now < nextSurvey || workers.isEmpty()) return false;
        rejectedBases.values().removeIf(retryAt -> retryAt <= now);
        nextSurvey = now + SURVEY_TICKS;
        boolean noFloor = unsupported(level, work);
        var candidates = workers.stream().filter(worker -> worker.onGround() || withinScaffold(worker))
                .filter(worker -> work.getY() > worker.getBlockY()
                        || elevated && work.getY() >= worker.getBlockY() - 2 || onPlatform(worker) || noFloor)
                .sorted(Comparator.comparingDouble(worker -> work.distToCenterSqr(worker.position()))).toList();
        for (Villager worker : candidates) {
            var columns = new HashMap<BlockPos, Boolean>();
            Predicate<BlockPos> free = pos -> columns.computeIfAbsent(pos.atY(0), freeColumn::test);
            Route route = findRoute(level, worker, work, owned, permitted, free, rejectedBases.keySet(), needsSight);
            if (route != null) {
                lease = new Lease(worker, route, work, needsSight, now);
                workHolds.remove(worker.getUUID());
                return true;
            }
        }
        return false;
    }

    private static boolean valid(ServerLevel level, Lease task, Set<BlockPos> owned, long now) {
        if (now - task.lastProgress >= STALL_TICKS || now >= task.stageDeadline) return false;
        if (now < task.nextValidation) return true;
        task.nextValidation = now + 8;
        for (int i = 0; i < task.installed; i++) {
            BlockPos installed = task.route.blocks().get(i);
            if (!ownedAt(level, owned, installed) || !hasSupport(level, installed, owned)) return false;
        }
        return true;
    }

    private void retry(Lease task, long now) {
        rejectedBases.put(task.route.tower().base().atY(0), now + BASE_RETRY_TICKS);
        if (rejectedBases.size() > MAX_REJECTED_BASES) rejectedBases.pollFirstEntry();
        nextSurvey = Math.max(nextSurvey, now + SURVEY_TICKS);
        releaseTarget();
    }

    private static void changeStage(Lease task, Stage stage, long now) {
        if (task.stage == stage) return;
        task.stage = stage;
        task.stageDeadline = now + (stage == Stage.READY ? STALL_TICKS : 180L + task.route.blocks().size() * 8L);
    }

    private static void cancelStroke(Lease task) {
        if (task.stroke == null) return;
        task.stroke = null;
        ProfessionActions.stop(task.worker);
    }

    private static Route findRoute(ServerLevel level, Villager worker, BlockPos work, Set<BlockPos> owned,
                                   Predicate<BlockPos> permitted, Predicate<BlockPos> freeColumn,
                                   Set<BlockPos> excluded, boolean needsSight) {
        BlockPos rung = currentRung(level, worker, owned);
        if (rung != null && !excluded.contains(rung.atY(0)) && freeColumn.test(rung) && hasSupport(level, rung, owned)) {
            // The continuous deck under the worker is already reachable, unlike a distant
            // tower that requires handing the worker back to ground navigation.
            int footOffset = worker.getY() - rung.getY() >= .85D ? 1 : 0;
            var extension = bridge(level, worker, rung, work, footOffset, owned, permitted, freeColumn, needsSight);
            if (extension != null) return route(new Tower(rung, rung, List.of(rung), null), extension, footOffset, null);
        }
        var bases = new ArrayList<BlockPos>();
        int actorY = worker.blockPosition().getY();
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int y = actorY - 2; y <= actorY + 1; y++) {
                    BlockPos base = new BlockPos(work.getX() + dx, y, work.getZ() + dz);
                    if (!excluded.contains(base.atY(0)) && canAdd(level, base, owned, permitted, freeColumn)
                            && hasSupport(level, base, owned)) {
                        bases.add(base);
                    }
                }
            }
        }
        bases.sort(Comparator.<BlockPos>comparingInt(pos -> ownedAt(level, owned, pos) ? 0 : 1)
                .thenComparingInt(pos -> Math.abs(pos.getX() - work.getX()) + Math.abs(pos.getZ() - work.getZ()))
                .thenComparingDouble(pos -> pos.distToCenterSqr(worker.position())));
        var entries = new EntrySurvey();
        for (int offset : new int[]{-3, -4, -2, -1, 0}) {
            int platform = work.getY() + offset;
            for (BlockPos base : bases) {
                BlockPos top = new BlockPos(base.getX(), platform, base.getZ());
                if (!standCanReach(level, worker, top, platform + 1D, work, needsSight)) continue;
                Tower tower = tower(level, worker, base, platform, owned, permitted, freeColumn, entries);
                if (tower != null) return route(tower, List.of(), 1, null);
            }
        }
        // Use a standing deck under low ceilings or a braced rail over a broad roof.
        for (int offset : new int[]{-3, -2, 1}) {
            int deck = work.getY() + offset;
            int footOffset = offset == -3 ? 1 : 0;
            int attempts = 0;
            for (BlockPos base : bases) {
                Tower tower = tower(level, worker, base, deck, owned, permitted, freeColumn, entries);
                if (tower == null) continue;
                if (++attempts > 8) break;
                var bridge = bridge(level, worker, tower.blocks().getLast(), work, footOffset, owned,
                        permitted, freeColumn, needsSight);
                if (bridge != null) return route(tower, bridge, footOffset, null);
            }
        }
        return findLandingRoute(level, worker, work, owned, permitted, freeColumn, bases, entries);
    }

    private static Route findLandingRoute(ServerLevel level, Villager worker, BlockPos work, Set<BlockPos> owned,
                                          Predicate<BlockPos> permitted, Predicate<BlockPos> freeColumn,
                                          List<BlockPos> bases, EntrySurvey entries) {
        var transfers = new ArrayList<Transfer>();
        double initialDistance = horizontalDistance(worker.position(), work);
        int lowest = worker.blockPosition().getY() + 1;
        int highest = Math.min(lowest + 3, work.getY() + 1);
        for (BlockPos base : bases) {
            for (int y = Math.max(lowest, base.getY() + 1); y <= highest; y++) {
                BlockPos top = new BlockPos(base.getX(), y, base.getZ());
                if (!comfortable(level, worker, Vec3.atBottomCenterOf(top))) continue;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos landing = top.relative(side);
                    if (freeColumn.test(landing) && horizontalDistance(Vec3.atBottomCenterOf(landing), work) + 1D < initialDistance
                            && landingAvailable(level, worker, landing)) transfers.add(new Transfer(base, landing));
                }
            }
        }
        transfers.sort(Comparator.<Transfer>comparingDouble(next -> next.landing().distSqr(work))
                .thenComparingDouble(next -> next.base().distToCenterSqr(worker.position())));
        for (var transfer : transfers.stream().limit(16).toList()) {
            Tower tower = tower(level, worker, transfer.base(), transfer.landing().getY() - 1,
                    owned, permitted, freeColumn, entries);
            if (tower != null) return route(tower, List.of(), 1, transfer.landing());
        }
        return null;
    }

    private static boolean landingAvailable(ServerLevel level, Villager worker, BlockPos landing) {
        return level.hasChunkAt(landing) && level.isInsideBuildHeight(landing.above())
                && !BuilderRescue.isTemporary(level.getBlockState(landing.below()))
                && floor(level, landing.below()) && comfortable(level, worker, Vec3.atBottomCenterOf(landing));
    }

    private static boolean onLanding(Villager worker, BlockPos landing) {
        return landing != null && worker.onGround() && worker.blockPosition().equals(landing);
    }

    private static Tower tower(ServerLevel level, Villager worker, BlockPos base, int top, Set<BlockPos> owned,
                               Predicate<BlockPos> permitted, Predicate<BlockPos> freeColumn, EntrySurvey entries) {
        if (top < base.getY() || top - base.getY() >= MAX_RISE) return null;
        var blocks = new ArrayList<BlockPos>();
        for (int y = base.getY(); y <= top; y++) {
            BlockPos segment = new BlockPos(base.getX(), y, base.getZ());
            if (!canAdd(level, segment, owned, permitted, freeColumn)) return null;
            blocks.add(segment);
        }
        Entry entry = entries.entry(level, worker, base, owned, freeColumn);
        return entry == null ? null : new Tower(base, entry.position(), List.copyOf(blocks), entry.path());
    }

    private record Entry(BlockPos position, Path path) {}

    private static final class EntrySurvey {
        private final Map<BlockPos, Entry> entries = new HashMap<>();
        private int remainingPaths = ENTRY_PATH_LIMIT;

        Entry entry(ServerLevel level, Villager worker, BlockPos base, Set<BlockPos> owned, Predicate<BlockPos> freeColumn) {
            if (!entries.containsKey(base)) entries.put(base, findEntry(level, worker, base, owned, freeColumn));
            return entries.get(base);
        }

        private Entry findEntry(ServerLevel level, Villager worker, BlockPos base, Set<BlockPos> owned,
                                Predicate<BlockPos> freeColumn) {
            var starts = new ArrayList<BlockPos>();
            if (sameColumn(worker.blockPosition(), base) && onPlatform(worker)) starts.add(base);
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos side = base.relative(direction);
                if (freeColumn.test(side) && level.hasChunkAt(side) && (floor(level, side.below()) || ownedAt(level, owned, side)
                        || ownedAt(level, owned, side.below())) && comfortable(level, worker, Vec3.atBottomCenterOf(side))) {
                    starts.add(side);
                }
            }
            if (starts.isEmpty()) return null;
            starts.sort(Comparator.comparingDouble(pos -> pos.distToCenterSqr(worker.position())));
            BlockPos entry = starts.getFirst();
            if (entry.distToCenterSqr(worker.position()) <= 4D) return new Entry(entry, null);
            if (remainingPaths <= 0) return null;
            remainingPaths--;
            Path path = worker.getNavigation().createPath(starts.stream(), 0);
            return path == null || !path.canReach() || !BlueprintConstruction.safeWalkingPath(worker, path)
                    ? null : new Entry(path.getTarget(), path);
        }
    }

    private static List<BlockPos> bridge(ServerLevel level, Villager worker, BlockPos start, BlockPos work, int footOffset,
                                         Set<BlockPos> owned, Predicate<BlockPos> permitted,
                                         Predicate<BlockPos> freeColumn, boolean needsSight) {
        var seen = new java.util.HashSet<BlockPos>();
        var pending = new ArrayDeque<BridgeNode>();
        pending.addLast(new BridgeNode(start, null, 0));
        seen.add(start);
        while (!pending.isEmpty()) {
            BridgeNode node = pending.removeFirst();
            if (node.length() > 0 && standCanReach(level, worker, node.pos(), node.pos().getY() + footOffset, work, needsSight)) {
                var result = new ArrayList<BlockPos>();
                for (BridgeNode next = node; next.parent() != null; next = next.parent()) result.add(next.pos());
                return result.reversed();
            }
            if (node.length() >= BRIDGE_LENGTH || seen.size() >= BRIDGE_SEARCH_LIMIT) continue;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = node.pos().relative(direction);
                if (seen.add(next) && canAdd(level, next, owned, permitted, freeColumn)
                        && comfortable(level, worker, Vec3.atBottomCenterOf(next.above(footOffset)))) {
                    pending.addLast(new BridgeNode(next, node, node.length() + 1));
                }
            }
        }
        return null;
    }

    private static Route route(Tower tower, List<BlockPos> bridge, int footOffset, BlockPos landing) {
        var blocks = new ArrayList<>(tower.blocks());
        blocks.addAll(bridge);
        var reserved = new java.util.HashSet<>(blocks);
        reserved.add(tower.entry());
        if (landing != null) reserved.add(landing);
        return new Route(tower, List.copyOf(bridge), List.copyOf(blocks), Set.copyOf(reserved), footOffset, landing);
    }

    private static boolean ownedAt(ServerLevel level, Set<BlockPos> owned, BlockPos position) {
        return owned.contains(position) && level.hasChunkAt(position)
                && BuilderScaffolding.isScaffold(level.getBlockState(position));
    }

    private static boolean canAdd(ServerLevel level, BlockPos pos, Set<BlockPos> owned, Predicate<BlockPos> permitted,
                                  Predicate<BlockPos> freeColumn) {
        if (!level.isInsideBuildHeight(pos) || !level.hasChunkAt(pos) || !freeColumn.test(pos)) return false;
        return ownedAt(level, owned, pos) || permitted.test(pos) && level.getBlockState(pos).isAir();
    }

    private static boolean hasSupport(ServerLevel level, BlockPos pos, Set<BlockPos> owned) {
        if (ownedAt(level, owned, pos.below()) || floor(level, pos.below())) return true;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (ownedAt(level, owned, pos.relative(direction))) return true;
        }
        return false;
    }

    private static boolean floor(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getBlockState(pos).isFaceSturdy(level, pos, Direction.UP);
    }

    private static boolean unsupported(ServerLevel level, BlockPos work) {
        if (!level.hasChunkAt(work)) return false;
        for (int depth = 1; depth <= 4; depth++) {
            BlockPos below = work.below(depth);
            if (!level.isInsideBuildHeight(below) || !level.getBlockState(below).isAir()) return false;
        }
        return true;
    }

    private static boolean occupied(ServerLevel level, BlockPos pos) {
        return BlueprintConstruction.occupied(level, new AABB(pos), null);
    }

    private static boolean comfortable(ServerLevel level, Villager worker, Vec3 feet) {
        AABB body = worker.getBoundingBox().move(feet.subtract(worker.position()));
        return level.noBlockCollision(worker, body) && level.noBorderCollision(worker, body);
    }

    private static boolean standCanReach(ServerLevel level, Villager worker, BlockPos scaffold, double y, BlockPos work,
                                         boolean needsSight) {
        Vec3 feet = new Vec3(scaffold.getX() + .5D, y, scaffold.getZ() + .5D);
        Vec3 eye = feet.add(0D, worker.getEyeHeight(), 0D);
        if (work.distToCenterSqr(eye) > REACH_SQUARED
                || worker.getBoundingBox().move(feet.subtract(worker.position())).intersects(new AABB(work))
                || !comfortable(level, worker, feet)) return false;
        if (!needsSight) return true;
        var hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(work), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, worker));
        return hit.getType() == HitResult.Type.MISS || work.equals(hit.getBlockPos());
    }

    private boolean moveForInstall(ServerLevel level, Lease task, Set<BlockPos> owned, long now) {
        int index = task.installed;
        Route plan = task.route;
        if (index == 0) {
            return approach(level, task, owned, now);
        }
        BlockPos next = plan.blocks().get(index);
        BlockPos previous = plan.blocks().get(index - 1);
        double feet = sameColumn(next, previous) ? next.getY() - 2D : previous.getY() + plan.footOffset();
        BlockPos station = previous;
        if (sameColumn(next, previous)) {
            feet = Math.max(feet, plan.tower().base().getY());
            station = new BlockPos(previous.getX(), Mth.floor(feet), previous.getZ());
        }
        return moveTo(level, task, station, feet, owned, now);
    }

    private boolean moveTo(ServerLevel level, Lease task, BlockPos station, double feet, Set<BlockPos> owned, long now) {
        BlockPos base = task.route.tower().base();
        Villager worker = task.worker;
        if (!ownedAt(level, owned, base)) return approach(level, task, owned, now);
        workHolds.remove(worker.getUUID());
        var climb = new Climb(station, feet);
        if (!climb.equals(task.climb)) task.climb = climb;
        if (!nearCurrentAccess(level, worker, task.route, owned)) return approach(level, task, owned, now);
        stopApproach(task);
        changeStage(task, Stage.CLIMBING, now);
        return true;
    }

    private static boolean nearCurrentAccess(ServerLevel level, Villager worker, Route route, Set<BlockPos> owned) {
        if (closeToEntry(worker, route.tower().base())) return true;
        if (!hasClimbContact(level, worker, owned)) return false;
        if (sameColumn(worker.blockPosition(), route.tower().base())) return true;
        return route.bridge().stream().anyMatch(pos -> sameColumn(worker.blockPosition(), pos)
                && Math.abs(worker.getY() - pos.getY()) <= 1.15D);
    }

    private boolean approach(ServerLevel level, Lease task, Set<BlockPos> owned, long now) {
        if (task.approachFooting != null) return true;
        Villager worker = task.worker;
        var navigation = worker.getNavigation();
        var brain = worker.getBrain();
        var tower = task.route.tower();
        changeStage(task, Stage.APPROACHING, now);
        trackDistance(task, Vec3.atBottomCenterOf(tower.entry()), now);
        Path route = navigation.getPath();
        if (route != null && navigation.isInProgress() && !navigation.isStuck()
                && brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == task.entryOrder) {
            int node = route.getNextNodeIndex();
            if (node > task.pathNode) task.lastProgress = now;
            task.pathNode = node;
            return true;
        }
        if (now < task.retryEntryAt || task.entryRetries >= 3) return true;
        task.retryEntryAt = now + SURVEY_TICKS;
        BlockPos rung = currentRung(level, worker, owned);
        Path prepared = task.entryRetries++ == 0 && rung == null ? tower.entryPath() : null;
        if (prepared == null) prepared = navigation.createPath(tower.entry(), 0);
        task.pathNode = -1;
        boolean safe = BlueprintConstruction.safeWalkingPath(worker, prepared) && prepared.canReach();
        if (rung != null && (!safe || !safeDeparture(level, worker, prepared))) {
            // Exit on a real floor via intact rungs before handing off to ground navigation.
            BlockPos footing = approachFooting(level, rung, owned);
            if (footing != null && worker.getY() > footing.getY() + .05D) {
                stopApproach(task);
                task.climb = null;
                task.approachFooting = footing;
                workHolds.remove(worker.getUUID());
                return lowerToFooting(level, task, owned, now);
            }
            retry(task, now);
            worker.setDeltaMovement(Vec3.ZERO);
            return false;
        }
        BuilderMotion.release(worker);
        if (!safe) {
            stopApproach(task);
            return true;
        }
        task.entryOrder = new WalkTarget(tower.entry(), .75F, 0);
        navigation.moveTo(prepared, .75D);
        brain.setMemory(MemoryModuleType.WALK_TARGET, task.entryOrder);
        return true;
    }

    private static boolean safeDeparture(ServerLevel level, Villager worker, Path path) {
        BlockPos here = worker.blockPosition();
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            BlockPos step = path.getNodePos(i);
            if (step.equals(here)) continue;
            if (BlueprintConstruction.safeScaffoldStep(worker, step)) return true;
            int x = step.getX() - here.getX();
            int z = step.getZ() - here.getZ();
            return step.getY() == here.getY() && Math.abs(x) == 1 && Math.abs(z) == 1
                    && permanentFloor(level, step.below())
                    && BlueprintConstruction.safeScaffoldStep(worker, here.offset(x, 0, 0))
                    && BlueprintConstruction.safeScaffoldStep(worker, here.offset(0, 0, z));
        }
        return false;
    }

    private static BlockPos approachFooting(ServerLevel level, BlockPos rung, Set<BlockPos> owned) {
        BlockPos next = rung;
        for (int depth = 0; depth < MAX_RISE; depth++) {
            BlockPos lower = next.below();
            if (!ownedAt(level, owned, lower)) return permanentFloor(level, lower) ? next : null;
            next = lower;
        }
        return null;
    }

    private static boolean permanentFloor(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        return !BuilderScaffolding.isScaffold(state) && !BuilderRescue.isTemporary(state)
                && state.isFaceSturdy(level, pos, Direction.UP);
    }

    private boolean lowerToFooting(ServerLevel level, Lease task, Set<BlockPos> owned, long now) {
        Villager worker = task.worker;
        BlockPos footing = task.approachFooting;
        var goal = Vec3.atBottomCenterOf(footing);
        if (worker.position().distanceToSqr(goal) <= .0025D) {
            task.approachFooting = null;
            task.entryRetries = 0;
            task.retryEntryAt = now + 2;
            task.lastProgress = now;
            BuilderMotion.release(worker);
            return true;
        }
        BlockPos rung = currentRung(level, worker, owned);
        if (rung == null || !sameColumn(rung, footing)
                || rung.getY() > footing.getY() && !ownedAt(level, owned, rung.below())
                || !permanentFloor(level, footing.below())) {
            retry(task, now);
            return false;
        }
        move(level, task, footing, footing.getY(), rung, owned, now);
        return true;
    }

    private static void stopApproach(Lease task) {
        Villager worker = task.worker;
        if (task.entryOrder != null && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == task.entryOrder) {
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            worker.getNavigation().stop();
        } else if (task.entryOrder != null && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).isEmpty()
                && task.route.tower().entry().equals(worker.getNavigation().getTargetPos())) {
            worker.getNavigation().stop();
        }
        task.entryOrder = null;
    }

    void tickMotion(ServerLevel level, List<Villager> workers, Set<BlockPos> owned) {
        tickMotion(level, workers, owned, Set.of());
    }

    void tickMotion(ServerLevel level, List<Villager> workers, Set<BlockPos> owned, Set<BlockPos> shared) {
        Set<BlockPos> accessible = available(owned, shared);
        Lease task = lease;
        long now = level.getGameTime();
        if (task != null && !workers.contains(task.worker)) releaseTarget();
        else if (task != null && !valid(level, task, accessible, now)) retry(task, now);
        else if (task != null && task.approachFooting != null) lowerToFooting(level, task, accessible, now);
        else if (task != null && task.climb != null) tickClimb(level, task, accessible, now);
        workHolds.keySet().removeIf(id -> workers.stream().noneMatch(worker -> worker.getUUID().equals(id)));
        for (Villager worker : workers) {
            WorkHold hold = workHolds.get(worker.getUUID());
            if (hold == null) continue;
            if (ownedAt(level, accessible, hold.support()) && worker.position().distanceToSqr(hold.position()) < 1D) {
                BuilderMotion.move(worker, hold.position(), hold.support(), "holding scaffold");
            } else allowOrdinaryWalk(worker);
        }
    }

    private void tickClimb(ServerLevel level, Lease task, Set<BlockPos> owned, long now) {
        Villager worker = task.worker;
        Climb climb = task.climb;
        Route route = task.route;
        BlockPos base = route.tower().base();
        boolean inTower = sameColumn(worker.blockPosition(), base) && hasClimbContact(level, worker, owned);
        if (task.installed == route.blocks().size() && atWorkPosition(task)) {
            task.climb = null;
            changeStage(task, Stage.READY, now);
            hold(level, worker, owned);
            return;
        }
        BlockPos landing = route.landing();
        if (landing != null && climb.goal().equals(route.top())) {
            if (onLanding(worker, landing)) {
                releaseTarget();
                return;
            }
            boolean supported = worker.onGround() || onPlatform(worker);
            if (supported && Math.abs(worker.getY() - climb.feet()) < .12D
                    && horizontalDistance(worker, route.top()) < .85D && landingAvailable(level, worker, landing)) {
                move(level, task, landing, climb.feet(), route.top(), owned, now);
                return;
            }
        }
        double topFeet = route.tower().blocks().getLast().getY() + route.footOffset();
        if (!inTower && (worker.getY() < Math.min(topFeet, climb.feet()) - .18D || sameColumn(climb.goal(), base))) {
            if (closeToEntry(worker, base) && (worker.onGround() || withinScaffold(worker))) {
                stopApproach(task);
                changeStage(task, Stage.CLIMBING, now);
                move(level, task, base, base.getY(), base, owned, now);
            }
            return;
        }
        if (sameColumn(climb.goal(), base) || worker.getY() < topFeet - .16D) {
            if (inTower) {
                double height = Math.min(climb.feet(), topFeet);
                move(level, task, base, height, base, owned, now);
            }
            return;
        }
        BlockPos rail = nextRailStep(task, base);
        if (ownedAt(level, owned, rail)) {
            if (hasClimbContact(level, worker, owned)) move(level, task, rail, climb.feet(), rail, owned, now);
            else if (worker.onGround() && horizontalDistance(worker, rail) < .85D) {
                move(level, task, rail, worker.getY(), rail, owned, now);
            }
        }
    }

    private static BlockPos nextRailStep(Lease task, BlockPos base) {
        List<BlockPos> bridge = task.route.bridge();
        int last = bridge.indexOf(task.climb.goal()) + 1;
        task.railIndex = Math.min(task.railIndex, last);
        BlockPos current = task.railIndex == 0 ? new BlockPos(base.getX(), task.climb.goal().getY(), base.getZ())
                : bridge.get(task.railIndex - 1);
        if (task.railIndex < last && horizontalDistance(task.worker, current) <= .47D) {
            current = bridge.get(task.railIndex++);
        }
        return current;
    }

    private static void move(ServerLevel level, Lease task, BlockPos aim, double feet, BlockPos anchor,
                             Set<BlockPos> owned, long now) {
        var goal = new Vec3(aim.getX() + .5D, feet, aim.getZ() + .5D);
        trackDistance(task, goal, now);
        BlockPos currentRung = currentRung(level, task.worker, owned);
        if (currentRung != null || ownedAt(level, owned, anchor)) {
            Vec3 current = task.worker.position();
            Vec3 step = BuilderMotion.boundedStep(goal.subtract(current));
            AABB body = task.worker.getBoundingBox();
            Vec3 next = current.add(step);
            boolean occupied = step.lengthSqr() > 1.0E-6D && level.hasEntities(EntityTypeTest.forClass(LivingEntity.class),
                    body.move(step), other -> other != task.worker && other.isAlive() && !other.isSpectator()
                            && (!other.getBoundingBox().intersects(body)
                            || other.position().distanceToSqr(next) < other.position().distanceToSqr(current)));
            BuilderMotion.move(task.worker, occupied ? current : goal, currentRung != null ? currentRung : anchor,
                    occupied ? "waiting on an occupied scaffold rung" : "climbing scaffold");
        }
    }

    private static void trackDistance(Lease task, Vec3 goal, long now) {
        double distance = task.worker.position().distanceToSqr(goal);
        if (task.waypoint == null || task.waypoint.distanceToSqr(goal) > .12D) {
            task.waypoint = goal;
            task.bestDistance = distance;
        } else if (distance + .025D < task.bestDistance) {
            task.bestDistance = distance;
            task.lastProgress = now;
        }
    }

    private static BlockPos currentRung(ServerLevel level, Villager worker, Set<BlockPos> owned) {
        BlockPos feet = worker.blockPosition();
        if (ownedAt(level, owned, feet)) return feet;
        BlockPos below = feet.below();
        return ownedAt(level, owned, below) ? below : null;
    }

    private static boolean hasClimbContact(ServerLevel level, Villager worker, Set<BlockPos> owned) {
        if (withinScaffold(worker) || onPlatform(worker)) return true;
        BlockPos rung = currentRung(level, worker, owned);
        // Vanilla's onGround flag settles on the tick after the worker reaches a real rung's top.
        return rung != null && worker.getY() <= rung.getY() + 1.15D;
    }

    private static double horizontalDistance(Villager worker, BlockPos pos) {
        return horizontalDistance(worker.position(), pos);
    }

    private static double horizontalDistance(Vec3 position, BlockPos pos) {
        return Math.hypot(position.x - pos.getX() - .5D, position.z - pos.getZ() - .5D);
    }

    private static boolean closeToEntry(Villager worker, BlockPos base) {
        return horizontalDistance(worker, base) <= 1.45D && Math.abs(worker.getY() - base.getY()) < ENTRY_HEIGHT_TOLERANCE;
    }

    private static boolean sameColumn(BlockPos first, BlockPos second) {
        return first.getX() == second.getX() && first.getZ() == second.getZ();
    }

    private static boolean withinScaffold(Villager worker) {
        return BuilderScaffolding.isScaffold(worker.level().getBlockState(worker.blockPosition()));
    }

    static boolean onPlatform(Villager worker) {
        return withinScaffold(worker) && Math.abs(worker.getDeltaMovement().y) < .13D
                || worker.onGround() && BuilderScaffolding.isScaffold(worker.level().getBlockState(worker.blockPosition().below()));
    }

    static boolean suspendedOnScaffold(Villager worker, Set<BlockPos> owned) {
        BlockPos feet = worker.blockPosition();
        return !worker.onGround() && owned.contains(feet) && withinScaffold(worker)
                && worker.level().getBlockState(feet.below()).isAir();
    }

    boolean controlling(Villager worker) {
        return lease != null && lease.worker == worker;
    }

    UUID activeWorker() {
        return lease == null ? null : lease.worker.getUUID();
    }

    BlockPos activeDestination() {
        return lease == null ? null : lease.destination;
    }

    boolean readyToWork(Villager worker) {
        return !controlling(worker) || lease.stage == Stage.READY;
    }

    private static boolean atWorkPosition(Lease task) {
        return task.route.landing() == null && (task.needsSight
                ? BlueprintConstruction.canWorkAt(task.worker, task.destination)
                : BlueprintConstruction.inWorkRange(task.worker, task.destination));
    }

    void standAndWork(Villager worker, Set<BlockPos> owned) {
        standAndWork(worker, owned, Set.of());
    }

    void standAndWork(Villager worker, Set<BlockPos> owned, Set<BlockPos> shared) {
        if (controlling(worker)) releaseTarget();
        if (worker.level() instanceof ServerLevel level) hold(level, worker, available(owned, shared));
    }

    void allowOrdinaryWalk(Villager worker) {
        if (workHolds.remove(worker.getUUID()) != null) BuilderMotion.release(worker);
    }

    void releaseForDescent(Villager worker) {
        if (controlling(worker)) releaseTarget();
        allowOrdinaryWalk(worker);
    }

    void releaseTarget() {
        if (lease == null) return;
        Lease old = lease;
        lease = null;
        cancelStroke(old);
        stopApproach(old);
        workHolds.remove(old.worker.getUUID());
        if (old.worker.level() instanceof ServerLevel level && suspendedOnScaffold(old.worker, old.route.reserved())) {
            // A work route can expire while its real rung is still attached beside the worker.
            // Keep that contact until another route or a checked descent takes ownership.
            hold(level, old.worker, old.route.reserved());
        } else {
            BuilderMotion.release(old.worker);
        }
        BuilderFocus.clear(old.worker);
    }

    static void waitOnScaffold(Villager worker, Set<BlockPos> available) {
        if (!suspendedOnScaffold(worker, available)) return;
        worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (worker.getNavigation().isInProgress()) worker.getNavigation().stop();
        BuilderMotion.move(worker, worker.position(), worker.blockPosition(), "waiting on scaffold");
    }

    private void hold(ServerLevel level, Villager worker, Set<BlockPos> owned) {
        BlockPos rung = currentRung(level, worker, owned);
        if (rung != null) {
            WorkHold hold = workHolds.get(worker.getUUID());
            if (hold == null || !rung.equals(hold.support())) {
                hold = new WorkHold(worker.position(), rung);
                workHolds.put(worker.getUUID(), hold);
            }
            BuilderMotion.move(worker, hold.position(), hold.support(), "holding scaffold");
        }
    }

    Set<BlockPos> protectedPositions(long now) {
        Set<BlockPos> route = lease == null ? Set.of() : lease.route.reserved();
        BlockPos footing = lease == null ? null : lease.approachFooting;
        if (workHolds.isEmpty() && footing == null) return route;
        var reserved = new java.util.HashSet<>(route);
        if (footing != null) {
            int height = Math.min(MAX_RISE, lease.worker.getBlockY() - footing.getY());
            for (int level = 0; level <= height; level++) reserved.add(footing.above(level));
        }
        for (WorkHold hold : workHolds.values()) reserved.add(hold.support());
        return reserved;
    }

    long nextImpact(long now, long fallback) {
        return lease == null || lease.stroke == null ? fallback
                : Math.min(fallback, Math.max(now + 1, lease.stroke.impactAt()));
    }

    void forget(UUID worker) {
        if (worker.equals(activeWorker())) releaseTarget();
        workHolds.remove(worker);
    }

    void stop() {
        releaseTarget();
        workHolds.clear();
    }
}
