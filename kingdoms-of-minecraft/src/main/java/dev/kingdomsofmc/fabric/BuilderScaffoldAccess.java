package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
    private static final double REACH_SQUARED = 9D;
    private static final double ENTRY_HEIGHT_TOLERANCE = .65D;

    private record Tower(BlockPos base, BlockPos entry, List<BlockPos> blocks) { }
    private record Route(Tower tower, List<BlockPos> bridge, List<BlockPos> blocks, Set<BlockPos> reserved, int footOffset,
                         BlockPos landing) {
        BlockPos top() { return blocks.getLast(); }
        double feet() { return top().getY() + footOffset; }
    }
    private record Climb(Route route, BlockPos goal, double feet, Vec3 holdPosition) { }
    private record Approach(Villager worker, WalkTarget order, long retryAt) { }
    private record Stroke(Villager worker, BlockPos pos, long impactAt) { }
    private record BridgeNode(BlockPos pos, BridgeNode parent, int length) { }
    private record Transfer(BlockPos base, BlockPos landing) { }

    private final Map<UUID, Climb> climbs = new HashMap<>();
    private final Map<UUID, Approach> approaches = new HashMap<>();
    private Route route;
    private BlockPos destination;
    private BlockPos failedBase;
    private UUID leader;
    private Stroke stroke;
    private Vec3 lastLeaderPosition;
    private long lastProgress;
    private long lastUse;
    private long nextSurvey;

    boolean tryReach(ServerLevel level, List<Villager> workers, BlockPos work, Set<BlockPos> owned,
                     Predicate<BlockPos> permitted, long now, Runnable markDirty) {
        return tryReach(level, workers, work, owned, permitted, now, false, markDirty);
    }

    boolean tryReach(ServerLevel level, List<Villager> workers, BlockPos work, Set<BlockPos> owned,
                     Predicate<BlockPos> permitted, long now, boolean elevated, Runnable markDirty) {
        if (workers.isEmpty()) return false;
        Villager worker = workers.stream().filter(actor -> actor.getUUID().equals(leader)).findFirst()
                .orElseGet(() -> workers.stream().min(Comparator.comparingDouble(actor -> work.distToCenterSqr(actor.position())))
                        .orElseThrow());
        if (route != null && onLanding(worker, route.landing())) {
            climbs.remove(worker.getUUID());
            stopApproach(worker);
            route = null;
            destination = null;
            nextSurvey = now + 30;
            return false;
        }
        int heightDifference = work.getY() - worker.blockPosition().getY();
        if (heightDifference <= 0 && !(elevated && heightDifference >= -2) && !onPlatform(worker)
                && !controlling(worker) && !unsupported(level, work)) return false;
        if (!worker.getUUID().equals(leader)) {
            if (stroke != null) ProfessionActions.stop(stroke.worker());
            stroke = null;
            leader = worker.getUUID();
            lastLeaderPosition = null;
            lastProgress = now;
        }
        if (lastLeaderPosition == null || worker.position().distanceToSqr(lastLeaderPosition) >= 0.20D) {
            lastLeaderPosition = worker.position();
            lastProgress = now;
        }
        lastUse = now;
        if (route != null && now - lastProgress >= STALL_TICKS) {
            failedBase = route.tower().base();
            abandon(worker);
        }
        if (route != null && !work.equals(destination) && !standCanReach(level, worker, route.top(), route.feet(), work)) {
            abandon(worker);
        }
        if (route == null) {
            if (now < nextSurvey || !worker.onGround() && !withinScaffold(worker)) return false;
            nextSurvey = now + 28;
            route = findRoute(level, worker, work, owned, permitted, failedBase);
            if (route == null) {
                failedBase = null;
                return false;
            }
            destination = work.immutable();
            lastProgress = now;
        }
        int index = 0;
        while (index < route.blocks().size() && ownedAt(level, owned, route.blocks().get(index))) index++;
        if (index == route.blocks().size()) {
            moveTo(workers, route, route.top(), route.feet(), owned, level, now);
            return true;
        }
        BlockPos next = route.blocks().get(index);
        if (owned.size() >= MAX_BLOCKS || !canAdd(level, next, owned, permitted) || !hasSupport(level, next, owned)) {
            abandon(worker);
            return false;
        }
        if (!BlueprintConstruction.canWorkAt(worker, next) || occupied(level, next)) {
            if (stroke != null) {
                ProfessionActions.stop(worker);
                stroke = null;
            }
            BuilderFocus.clear(worker);
            moveForInstall(level, worker, route, index, owned, now);
            return true;
        }
        pauseMotion(worker);
        stopApproach(worker);
        BuilderFocus.lookAt(worker, next);
        if (stroke == null || !stroke.pos().equals(next)) {
            stroke = new Stroke(worker, next, now + PLACE_TICKS);
            ProfessionActions.playBuildStroke(worker, Action.BUILD_PLACE, PLACE_TICKS, next, Items.SCAFFOLDING);
            return true;
        }
        if (now < stroke.impactAt() || !BuilderFocus.facing(worker, next)) return true;
        stroke = null;
        if (level.setBlock(next, BuilderScaffolding.state(), Block.UPDATE_ALL)) {
            owned.add(next);
            markDirty.run();
            lastProgress = now;
            ProfessionActions.playBuildImpact(worker, Action.BUILD_PLACE, next, Items.SCAFFOLDING);
            var sound = BuilderScaffolding.state().getSoundType();
            level.playSound(null, next, sound.getPlaceSound(), SoundSource.BLOCKS,
                    (sound.getVolume() + 1F) / 2F, sound.getPitch() * 0.8F);
        }
        return true;
    }

    private void abandon(Villager worker) {
        if (stroke != null) ProfessionActions.stop(stroke.worker());
        stroke = null;
        route = null;
        destination = null;
        stopApproach(worker);
        pauseMotion(worker);
    }

    private static Route findRoute(ServerLevel level, Villager worker, BlockPos work, Set<BlockPos> owned,
                                   Predicate<BlockPos> permitted, BlockPos excluded) {
        var bases = new ArrayList<BlockPos>();
        int actorY = worker.blockPosition().getY();
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int y = actorY - 2; y <= actorY + 1; y++) {
                    BlockPos base = new BlockPos(work.getX() + dx, y, work.getZ() + dz);
                    if (!base.equals(excluded) && canAdd(level, base, owned, permitted) && hasSupport(level, base, owned)) {
                        bases.add(base);
                    }
                }
            }
        }
        bases.sort(Comparator.<BlockPos>comparingInt(pos -> ownedAt(level, owned, pos) ? 0 : 1)
                .thenComparingInt(pos -> Math.abs(pos.getX() - work.getX()) + Math.abs(pos.getZ() - work.getZ()))
                .thenComparingDouble(pos -> pos.distToCenterSqr(worker.position())));
        for (int offset : new int[]{-3, -4, -2, -1, 0}) {
            int platform = work.getY() + offset;
            for (BlockPos base : bases) {
                BlockPos top = new BlockPos(base.getX(), platform, base.getZ());
                if (!standCanReach(level, worker, top, platform + 1D, work)) continue;
                Tower tower = tower(level, worker, base, platform, owned, permitted);
                if (tower != null) return route(tower, List.of(), 1, null);
            }
        }
        // Use a standing deck under low ceilings or a braced rail over a broad roof.
        for (int offset : new int[]{-3, -2, 1}) {
            int deck = work.getY() + offset;
            int footOffset = offset == -3 ? 1 : 0;
            int attempts = 0;
            for (BlockPos base : bases) {
                Tower tower = tower(level, worker, base, deck, owned, permitted);
                if (tower == null) continue;
                if (++attempts > 8) break;
                var bridge = bridge(level, worker, tower.blocks().getLast(), work, footOffset, owned, permitted);
                if (bridge != null) return route(tower, bridge, footOffset, null);
            }
        }
        return findLandingRoute(level, worker, work, owned, permitted, bases);
    }

    private static Route findLandingRoute(ServerLevel level, Villager worker, BlockPos work, Set<BlockPos> owned,
                                          Predicate<BlockPos> permitted, List<BlockPos> bases) {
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
                    if (horizontalDistance(Vec3.atBottomCenterOf(landing), work) + 1D < initialDistance
                            && landingAvailable(level, worker, landing)) transfers.add(new Transfer(base, landing));
                }
            }
        }
        transfers.sort(Comparator.<Transfer>comparingDouble(next -> next.landing().distSqr(work))
                .thenComparingDouble(next -> next.base().distToCenterSqr(worker.position())));
        for (var transfer : transfers.stream().limit(16).toList()) {
            Tower tower = tower(level, worker, transfer.base(), transfer.landing().getY() - 1, owned, permitted);
            if (tower != null) return route(tower, List.of(), 1, transfer.landing());
        }
        return null;
    }

    private static boolean landingAvailable(ServerLevel level, Villager worker, BlockPos landing) {
        return level.hasChunkAt(landing) && level.isInsideBuildHeight(landing.above())
                && floor(level, landing.below()) && comfortable(level, worker, Vec3.atBottomCenterOf(landing));
    }

    private static boolean onLanding(Villager worker, BlockPos landing) {
        return landing != null && worker.onGround() && worker.blockPosition().equals(landing);
    }

    private static Tower tower(ServerLevel level, Villager worker, BlockPos base, int top, Set<BlockPos> owned,
                               Predicate<BlockPos> permitted) {
        if (top < base.getY() || top - base.getY() >= MAX_RISE) return null;
        var blocks = new ArrayList<BlockPos>();
        for (int y = base.getY(); y <= top; y++) {
            BlockPos segment = new BlockPos(base.getX(), y, base.getZ());
            if (!canAdd(level, segment, owned, permitted)) return null;
            blocks.add(segment);
        }
        var starts = new ArrayList<BlockPos>();
        if (sameColumn(worker.blockPosition(), base) && onPlatform(worker)) starts.add(base);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos side = base.relative(direction);
            if (level.hasChunkAt(side) && (floor(level, side.below()) || ownedAt(level, owned, side)
                    || ownedAt(level, owned, side.below())) && comfortable(level, worker, Vec3.atBottomCenterOf(side))) {
                starts.add(side);
            }
        }
        if (starts.isEmpty()) return null;
        starts.sort(Comparator.comparingDouble(pos -> pos.distToCenterSqr(worker.position())));
        BlockPos entry = starts.getFirst();
        if (entry.distToCenterSqr(worker.position()) > 4D) {
            var path = worker.getNavigation().createPath(starts.stream(), 0);
            if (path == null || !path.canReach()) return null;
            entry = path.getTarget();
        }
        return new Tower(base, entry, List.copyOf(blocks));
    }

    private static List<BlockPos> bridge(ServerLevel level, Villager worker, BlockPos start, BlockPos work, int footOffset,
                                         Set<BlockPos> owned, Predicate<BlockPos> permitted) {
        var seen = new java.util.HashSet<BlockPos>();
        var pending = new ArrayDeque<BridgeNode>();
        pending.addLast(new BridgeNode(start, null, 0));
        seen.add(start);
        while (!pending.isEmpty()) {
            BridgeNode node = pending.removeFirst();
            if (node.length() > 0 && standCanReach(level, worker, node.pos(), node.pos().getY() + footOffset, work)) {
                var result = new ArrayList<BlockPos>();
                for (BridgeNode next = node; next.parent() != null; next = next.parent()) result.add(next.pos());
                return result.reversed();
            }
            if (node.length() >= BRIDGE_LENGTH || seen.size() >= BRIDGE_SEARCH_LIMIT) continue;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = node.pos().relative(direction);
                if (seen.add(next) && canAdd(level, next, owned, permitted)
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
        return new Route(tower, List.copyOf(bridge), List.copyOf(blocks), Set.copyOf(blocks), footOffset, landing);
    }

    private static boolean ownedAt(ServerLevel level, Set<BlockPos> owned, BlockPos position) {
        return owned.contains(position) && BuilderScaffolding.isScaffold(level.getBlockState(position));
    }

    private static boolean canAdd(ServerLevel level, BlockPos pos, Set<BlockPos> owned, Predicate<BlockPos> permitted) {
        if (!level.isInsideBuildHeight(pos) || !level.hasChunkAt(pos) || !permitted.test(pos)) return false;
        return ownedAt(level, owned, pos) || level.getBlockState(pos).isAir();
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

    private static boolean standCanReach(ServerLevel level, Villager worker, BlockPos scaffold, double y, BlockPos work) {
        Vec3 feet = new Vec3(scaffold.getX() + .5D, y, scaffold.getZ() + .5D);
        Vec3 eye = feet.add(0D, worker.getEyeHeight(), 0D);
        if (work.distToCenterSqr(eye) > REACH_SQUARED
                || worker.getBoundingBox().move(feet.subtract(worker.position())).intersects(new AABB(work))
                || !comfortable(level, worker, feet)) return false;
        var hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(work), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, worker));
        return hit.getType() == HitResult.Type.MISS || work.equals(hit.getBlockPos());
    }

    private void moveForInstall(ServerLevel level, Villager worker, Route plan, int index, Set<BlockPos> owned, long now) {
        if (index == 0) {
            approach(worker, plan.tower().entry(), now);
            return;
        }
        BlockPos next = plan.blocks().get(index);
        BlockPos previous = plan.blocks().get(index - 1);
        double feet = sameColumn(next, previous) ? next.getY() - 2D : previous.getY() + plan.footOffset();
        BlockPos station = previous;
        if (sameColumn(next, previous)) {
            feet = Math.max(feet, plan.tower().base().getY());
            station = new BlockPos(previous.getX(), Mth.floor(feet), previous.getZ());
        }
        moveTo(List.of(worker), plan, station, feet, owned, level, now);
    }

    private void moveTo(List<Villager> workers, Route plan, BlockPos station, double feet,
                        Set<BlockPos> owned, ServerLevel level, long now) {
        BlockPos base = plan.tower().base();
        for (Villager worker : workers) {
            if (!ownedAt(level, owned, base)) {
                approach(worker, plan.tower().entry(), now);
                continue;
            }
            climbs.put(worker.getUUID(), new Climb(plan, station, feet, null));
            if (!((withinScaffold(worker) || onPlatform(worker)) && sameColumn(worker.blockPosition(), base))
                    && !closeToEntry(worker, base)) {
                approach(worker, plan.tower().entry(), now);
            } else stopApproach(worker);
        }
    }

    private void approach(Villager worker, BlockPos stand, long now) {
        var previous = approaches.get(worker.getUUID());
        if (previous != null && now < previous.retryAt()) return;
        var order = new WalkTarget(stand, .75F, 0);
        approaches.put(worker.getUUID(), new Approach(worker, order, now + 25));
        worker.getBrain().setMemory(MemoryModuleType.WALK_TARGET, order);
    }

    private void stopApproach(Villager worker) {
        var previous = approaches.remove(worker.getUUID());
        if (previous != null && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == previous.order()) {
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            worker.getNavigation().stop();
        }
    }

    void tickMotion(ServerLevel level, List<Villager> workers, Set<BlockPos> owned) {
        for (Villager worker : workers) {
            Climb climb = climbs.get(worker.getUUID());
            if (climb != null) tickClimb(level, worker, climb, owned, workers);
        }
    }

    private void tickClimb(ServerLevel level, Villager worker, Climb climb, Set<BlockPos> owned, List<Villager> crew) {
        if (climb.holdPosition() != null) {
            if (withinScaffold(worker) || onPlatform(worker)) nudge(worker, climb.holdPosition());
            else climbs.remove(worker.getUUID());
            return;
        }
        BlockPos base = climb.route().tower().base();
        if (!ownedAt(level, owned, base)) {
            climbs.remove(worker.getUUID());
            return;
        }
        boolean inTower = sameColumn(worker.blockPosition(), base) && (withinScaffold(worker) || onPlatform(worker));
        BlockPos landing = climb.route().landing();
        if (landing != null && climb.goal().equals(climb.route().top())) {
            if (onLanding(worker, landing)) {
                climbs.remove(worker.getUUID());
                return;
            }
            boolean supported = worker.onGround() || ownedAt(level, owned, worker.blockPosition().below());
            if (supported && Math.abs(worker.getY() - climb.feet()) < .12D
                    && horizontalDistance(worker, climb.route().top()) < .85D && landingAvailable(level, worker, landing)) {
                nudge(worker, landing, worker.getY());
                return;
            }
        }
        double topFeet = climb.route().tower().blocks().getLast().getY() + climb.route().footOffset();
        if (!inTower && (worker.getY() < Math.min(topFeet, climb.feet()) - .18D || sameColumn(climb.goal(), base))) {
            if (closeToEntry(worker, base) && (worker.onGround() || withinScaffold(worker))) {
                stopApproach(worker);
                nudge(worker, base, worker.getY());
            }
            return;
        }
        if (sameColumn(climb.goal(), base) || worker.getY() < topFeet - .16D) {
            if (inTower) {
                double height = Math.min(climb.feet(), topFeet);
                if (height > worker.getY() && crew.stream().anyMatch(other -> other != worker
                        && sameColumn(other.blockPosition(), base) && other.getY() > worker.getY()
                        && other.getY() - worker.getY() < 2D)) height = worker.getY();
                nudge(worker, base, height);
            }
            return;
        }
        BlockPos rail = nextRailStep(worker, climb, base);
        if (ownedAt(level, owned, rail)) {
            if (onPlatform(worker) || withinScaffold(worker)) nudge(worker, rail, climb.feet());
            else if (worker.onGround() && horizontalDistance(worker, rail) < .85D) nudge(worker, rail, worker.getY());
        }
    }

    private static BlockPos nextRailStep(Villager worker, Climb climb, BlockPos base) {
        List<BlockPos> bridge = climb.route().bridge();
        int last = bridge.indexOf(climb.goal());
        BlockPos nearest = new BlockPos(base.getX(), climb.goal().getY(), base.getZ());
        int index = -1;
        for (int i = 0; i <= last; i++) {
            BlockPos rung = bridge.get(i);
            if (horizontalDistance(worker, rung) < horizontalDistance(worker, nearest)) {
                nearest = rung;
                index = i;
            }
        }
        return index == last || horizontalDistance(worker, nearest) >= .71D ? nearest : bridge.get(index + 1);
    }

    private static void nudge(Villager worker, BlockPos position, double y) {
        nudge(worker, new Vec3(position.getX() + .5D, y, position.getZ() + .5D));
    }

    private static void nudge(Villager worker, Vec3 position) {
        double dx = position.x - worker.getX();
        double dz = position.z - worker.getZ();
        double dy = position.y - worker.getY();
        worker.setDeltaMovement(Mth.clamp(dx, -.14D, .14D), Mth.clamp(dy, -.11D, .25D), Mth.clamp(dz, -.14D, .14D));
        if (withinScaffold(worker)) worker.resetFallDistance();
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

    boolean controlling(Villager worker) {
        Climb climb = climbs.get(worker.getUUID());
        return climb != null && climb.holdPosition() == null || approaches.containsKey(worker.getUUID())
                || stroke != null && stroke.worker() == worker;
    }

    void standAndWork(Villager worker) {
        if (stroke != null && stroke.worker() == worker) stroke = null;
        stopApproach(worker);
        pauseMotion(worker);
    }

    void allowOrdinaryWalk(Villager worker) {
        var climb = climbs.get(worker.getUUID());
        if (climb != null && climb.holdPosition() != null) climbs.remove(worker.getUUID());
    }

    private void pauseMotion(Villager worker) {
        Climb climb = climbs.remove(worker.getUUID());
        if (withinScaffold(worker) || onPlatform(worker)) {
            worker.setDeltaMovement(Vec3.ZERO);
            climbs.put(worker.getUUID(), new Climb(climb == null ? null : climb.route(), worker.blockPosition(),
                    worker.getY(), worker.position()));
        }
    }

    Set<BlockPos> protectedPositions(long now) {
        return route != null && now - lastUse < 80 ? route.reserved() : Set.of();
    }

    long nextImpact(long now, long fallback) {
        return stroke == null ? fallback : Math.min(fallback, Math.max(now + 1, stroke.impactAt()));
    }

    void forget(UUID worker) {
        climbs.remove(worker);
        Approach approach = approaches.get(worker);
        if (approach != null) stopApproach(approach.worker());
        if (stroke != null && stroke.worker().getUUID().equals(worker)) {
            ProfessionActions.stop(stroke.worker());
            stroke = null;
        }
        if (worker.equals(leader)) {
            leader = null;
            lastLeaderPosition = null;
        }
    }

    void stop() {
        if (stroke != null) ProfessionActions.stop(stroke.worker());
        climbs.clear();
        for (Approach approach : List.copyOf(approaches.values())) stopApproach(approach.worker());
        approaches.clear();
        route = null;
        destination = null;
        leader = null;
        stroke = null;
    }
}
