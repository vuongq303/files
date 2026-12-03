package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Reclaims owned, temporary access only after the people using it have reached permanent ground. */
final class BuilderScaffoldCleanup {
    private static final int PROBE_INTERVAL = 10;
    private static final int ACTIVE_COOLDOWN = 100;
    private static final int KEEP_RADIUS = 12;
    private static final int MAX_REMOVALS = 3;
    private static final int WINDUP = 5;
    private static final int TIMEOUT = 50;
    private static final int EGRESS_RETRY = 28;
    private static final int MAX_EGRESS_RETRY = 144;
    private static final int EGRESS_SEARCH_LIMIT = BuilderScaffoldAccess.MAX_BLOCKS * 2;
    private static final double MOVEMENT = 0.14;
    private static final double ARRIVAL = 0.09;
    private static final Comparator<BlockPos> TOP_FIRST = Comparator.comparingInt((BlockPos pos) -> pos.getY()).reversed()
            .thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ);
    private static final Direction[] NEIGHBORS = Direction.values();

    private final Map<UUID, Egress> departures = new HashMap<>();
    private final Map<UUID, Retry> retries = new HashMap<>();
    private final Map<BlockPos, Long> coolSince = new HashMap<>();
    private Pending pending;
    private long nextProbe;

    private record Egress(ArrayDeque<BlockPos> route, BlockPos landing, long lastProgress, double remaining) {}
    private record Retry(BlockPos rejected, long retryAt, int failures) {}
    private record Pending(UUID worker, BlockPos target, long impactAt) {}

    boolean controls(Villager worker) {
        UUID id = worker.getUUID();
        return departures.containsKey(id) || pending != null && pending.worker().equals(id);
    }

    boolean descending(Villager worker) {
        return departures.containsKey(worker.getUUID());
    }

    boolean backoff(Villager worker, long now) {
        Retry retry = retries.get(worker.getUUID());
        return retry != null && now < retry.retryAt();
    }

    int tick(ServerLevel level, Set<BlockPos> owned, List<Villager> workers, BlockPos target, Set<BlockPos> activeRoute,
             long now, boolean finalCleanup) {
        return tick(level, owned, workers, target, activeRoute, now, finalCleanup, List.of());
    }

    int tick(ServerLevel level, Set<BlockPos> owned, List<Villager> workers, BlockPos target, Set<BlockPos> activeRoute,
             long now, boolean finalCleanup, List<Villager> departing) {
        return tick(level, owned, owned, workers, target, activeRoute, now, finalCleanup, departing);
    }

    int tick(ServerLevel level, Set<BlockPos> owned, Set<BlockPos> available, List<Villager> workers,
             BlockPos target, Set<BlockPos> activeRoute, long now, boolean finalCleanup, List<Villager> departing) {
        List<Villager> evacuating = finalCleanup ? workers : departing;
        for (Villager worker : workers) {
            if (!available.isEmpty() && evacuating.contains(worker)) {
                if (!descending(worker)) BuilderScaffoldAccess.waitOnScaffold(worker, available);
                leave(level, available, worker, now);
            } else stopDeparture(worker);
        }
        departures.keySet().removeIf(id -> evacuating.stream().noneMatch(worker -> id.equals(worker.getUUID())));
        retries.keySet().removeIf(id -> evacuating.stream().noneMatch(worker -> id.equals(worker.getUUID())));
        if (owned.isEmpty()) {
            if (!available.isEmpty() && now >= nextProbe && !evacuating.isEmpty()) {
                nextProbe = now + PROBE_INTERVAL;
                directOccupantsToGround(level, available, evacuating, now);
            }
            coolSince.clear();
            pending = null;
            return 0;
        }
        if (now < nextProbe && (pending == null || now < pending.impactAt())) return 0;
        nextProbe = now + PROBE_INTERVAL;
        if (pending != null && (now - pending.impactAt() > TIMEOUT || !level.isPositionEntityTicking(pending.target())
                || workers.stream().noneMatch(worker -> worker.getUUID().equals(pending.worker())))) pending = null;
        int stale = pruneStale(level, owned);
        if (pending != null && !owned.contains(pending.target())) pending = null;
        if (owned.isEmpty()) return stale;
        coolSince.keySet().retainAll(owned);
        for (Set<BlockPos> component : components(owned)) {
            // Treat an unloaded part of this component as occupied. Separate platforms can still
            // be reclaimed without observing or force-loading an unrelated chunk.
            if (component.stream().anyMatch(pos -> !level.isPositionEntityTicking(pos))) continue;
            if (!evacuating.isEmpty()) directOccupantsToGround(level, component, evacuating, now);
            if (component.stream().anyMatch(activeRoute::contains)) {
                if (pending != null && component.contains(pending.target())) pending = null;
                continue;
            }
            if (!finalCleanup && keepForWork(component, activeRoute, target, now)) continue;
            if (hasOccupants(level, component)) {
                if (pending != null && component.contains(pending.target())) pending = null;
                continue;
            }
            int removed = removeTop(level, owned, component, workers, now, finalCleanup);
            if (removed != 0 || pending != null) return stale + removed;
        }
        return stale;
    }

    private static int pruneStale(ServerLevel level, Set<BlockPos> owned) {
        int before = owned.size();
        owned.removeIf(pos -> level.isPositionEntityTicking(pos) && !BuilderScaffolding.isScaffold(level.getBlockState(pos)));
        return before - owned.size();
    }

    private boolean keepForWork(Set<BlockPos> component, Set<BlockPos> activeRoute, BlockPos target, long now) {
        boolean needed = target == null || component.stream().anyMatch(pos -> activeRoute.contains(pos)
                || Math.abs(pos.getX() - target.getX()) <= KEEP_RADIUS && Math.abs(pos.getZ() - target.getZ()) <= KEEP_RADIUS);
        if (needed) {
            component.forEach(coolSince::remove);
            return true;
        }
        BlockPos anchor = component.stream().min(TOP_FIRST.reversed()).orElseThrow();
        return now - coolSince.computeIfAbsent(anchor, ignored -> now) < ACTIVE_COOLDOWN;
    }

    private static List<Set<BlockPos>> components(Set<BlockPos> owned) {
        List<Set<BlockPos>> found = new ArrayList<>();
        Set<BlockPos> remaining = new HashSet<>(owned);
        while (!remaining.isEmpty()) {
            BlockPos first = remaining.iterator().next();
            remaining.remove(first);
            Set<BlockPos> component = new HashSet<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            queue.add(first);
            while (!queue.isEmpty()) {
                BlockPos pos = queue.removeFirst();
                component.add(pos);
                for (Direction direction : NEIGHBORS) {
                    BlockPos next = pos.relative(direction);
                    if (remaining.remove(next)) queue.add(next);
                }
            }
            found.add(component);
        }
        return found;
    }

    private static boolean hasOccupants(ServerLevel level, Set<BlockPos> component) {
        return level.hasEntities(EntityTypeTest.forClass(Entity.class), componentBounds(component),
                actor -> !actor.isSpectator() && dependsOnScaffold(actor, component));
    }

    private static AABB componentBounds(Set<BlockPos> component) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos pos : component) {
            minX = Math.min(minX, pos.getX()); minY = Math.min(minY, pos.getY()); minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX()); maxY = Math.max(maxY, pos.getY()); maxZ = Math.max(maxZ, pos.getZ());
        }
        return new AABB(minX - 0.05, minY - 0.1, minZ - 0.05, maxX + 1.05, maxY + 2.4, maxZ + 1.05);
    }

    static boolean dependsOnScaffold(Entity actor, Set<BlockPos> component) {
        if (component.isEmpty()) return false;
        AABB body = actor.getBoundingBox();
        double support = actor.onGround() ? 1.05 : 2.4;
        // An actor flush with the side of a scaffold can already be on permanent ground.
        BlockPos min = BlockPos.containing(body.minX, body.minY - support, body.minZ);
        BlockPos max = BlockPos.containing(Math.nextDown(body.maxX), body.minY + 0.05, Math.nextDown(body.maxZ));
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (component.contains(pos) && body.minY <= pos.getY() + support) return true;
        }
        return false;
    }

    private void directOccupantsToGround(ServerLevel level, Set<BlockPos> component, List<Villager> workers, long now) {
        var reserved = new HashSet<BlockPos>();
        for (Egress active : departures.values()) {
            reserved.add(active.landing());
            reserved.addAll(active.route());
        }
        // The lower worker has priority where both workers need the same narrow column.
        for (Villager worker : workers.stream().sorted(Comparator.comparingDouble(Villager::getY)).toList()) {
            UUID id = worker.getUUID();
            if (departures.containsKey(id) || backoff(worker, now) || !worker.isAlive() || worker.isSleeping()
                    || worker.isPassenger() || !dependsOnScaffold(worker, component)) continue;
            Retry retry = retries.get(id);
            Egress route = findGround(level, worker, component, reserved, retry == null ? null : retry.rejected(), now);
            if (route == null) {
                // Retry later without permanently excluding the only exit.
                retry(worker, null, now);
                continue;
            }
            departures.put(id, route);
            reserved.add(route.landing());
            reserved.addAll(route.route());
        }
    }

    private static Egress findGround(ServerLevel level, Villager worker, Set<BlockPos> component, Set<BlockPos> reserved,
                                     BlockPos rejected, long now) {
        BlockPos start = startOnScaffold(level, worker, component, reserved);
        if (start == null) return null;
        Map<BlockPos, BlockPos> previous = new HashMap<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        previous.put(start, start);
        open.add(start);
        BlockPos exit = null;
        BlockPos approach = null;
        while (!open.isEmpty()) {
            BlockPos node = open.removeFirst();
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos candidate = node.relative(direction);
                if ((exit == null || candidate.getY() < exit.getY()) && !reserved.contains(candidate)
                        && !candidate.equals(rejected) && isLanding(level, worker, candidate)
                        && !blocksWorker(level, worker, Vec3.atBottomCenterOf(candidate))) {
                    exit = candidate;
                    approach = node;
                }
            }
            if (previous.size() >= EGRESS_SEARCH_LIMIT) continue;
            for (Direction direction : NEIGHBORS) {
                BlockPos next = node.relative(direction);
                if (!previous.containsKey(next) && !reserved.contains(next)
                        && atScaffold(next, component) && terrainClear(level, worker, Vec3.atBottomCenterOf(next))) {
                    previous.put(next, node);
                    open.addLast(next);
                }
            }
        }
        if (exit == null) return null;
        ArrayDeque<BlockPos> route = new ArrayDeque<>();
        for (BlockPos next = approach; !next.equals(start); next = previous.get(next)) route.addFirst(next);
        route.addFirst(start);
        return new Egress(route, exit, now, Double.POSITIVE_INFINITY);
    }

    private static BlockPos startOnScaffold(ServerLevel level, Villager worker, Set<BlockPos> component, Set<BlockPos> reserved) {
        BlockPos cell = worker.blockPosition();
        BlockPos start = null;
        double nearest = 2.25D;
        for (BlockPos pos : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
            double distance = Vec3.atBottomCenterOf(pos).distanceToSqr(worker.position());
            if (distance < nearest && atScaffold(pos, component) && !reserved.contains(pos)
                    && terrainClear(level, worker, Vec3.atBottomCenterOf(pos))) {
                start = pos.immutable();
                nearest = distance;
            }
        }
        return start;
    }

    private static boolean atScaffold(BlockPos feet, Set<BlockPos> component) {
        return component.contains(feet) || component.contains(feet.below());
    }

    private static boolean isLanding(ServerLevel level, Villager worker, BlockPos stand) {
        if (!level.isPositionEntityTicking(stand) || !level.isInsideBuildHeight(stand.above())
                || !level.getFluidState(stand).isEmpty()) return false;
        BlockPos below = stand.below();
        var floor = level.getBlockState(below);
        if (BuilderScaffolding.isScaffold(level.getBlockState(stand)) || BuilderScaffolding.isScaffold(floor)
                || BuilderRescue.isTemporary(floor) || !floor.isFaceSturdy(level, below, Direction.UP)) return false;
        return terrainClear(level, worker, Vec3.atBottomCenterOf(stand));
    }

    private static boolean terrainClear(ServerLevel level, Villager worker, Vec3 position) {
        AABB body = worker.getBoundingBox().move(position.subtract(worker.position()));
        if (!level.noBorderCollision(worker, body)) return false;
        var min = BlockPos.containing(body.minX, body.minY, body.minZ);
        var max = BlockPos.containing(Math.nextDown(body.maxX), Math.nextDown(body.maxY), Math.nextDown(body.maxZ));
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (!level.isPositionEntityTicking(pos)) return false;
            var state = level.getBlockState(pos);
            if (state.isAir() || BuilderScaffolding.isScaffold(state)) continue;
            var collision = state.getCollisionShape(level, pos, CollisionContext.of(worker));
            if (Shapes.joinIsNotEmpty(collision, Shapes.create(body.move(-pos.getX(), -pos.getY(), -pos.getZ())),
                    BooleanOp.AND)) return false;
        }
        return true;
    }

    private static boolean blocksWorker(ServerLevel level, Villager worker, Vec3 position) {
        AABB current = worker.getBoundingBox();
        AABB next = current.move(position.subtract(worker.position()));
        return level.hasEntities(EntityTypeTest.forClass(Entity.class), next, other -> other != worker
                && other.isAlive() && !other.isSpectator() && (other instanceof LivingEntity || other.canBeCollidedWith(worker))
                && (!other.getBoundingBox().intersects(current)
                || other.position().distanceToSqr(position) < other.position().distanceToSqr(worker.position())));
    }

    private void leave(ServerLevel level, Set<BlockPos> owned, Villager worker, long now) {
        UUID id = worker.getUUID();
        Egress egress = departures.get(id);
        if (egress == null) return;
        if (!worker.isAlive() || worker.isSleeping() || worker.isPassenger()) {
            stopDeparture(worker);
            return;
        }
        if (!isLanding(level, worker, egress.landing())) {
            retry(worker, egress.landing(), now);
            return;
        }
        Vec3 here = worker.position();
        BlockPos next = egress.route().peekFirst();
        if (next != null && !scaffoldAt(level, owned, next) && !scaffoldAt(level, owned, next.below())) {
            retry(worker, egress.landing(), now);
            return;
        }
        Vec3 goal = Vec3.atBottomCenterOf(next == null ? egress.landing() : next);
        double remaining = here.distanceToSqr(goal);
        if (remaining <= ARRIVAL * ARRIVAL) {
            if (next == null) {
                retries.remove(id);
                stopDeparture(worker);
            } else {
                egress.route().removeFirst();
                departures.put(id, new Egress(egress.route(), egress.landing(), now, Double.POSITIVE_INFINITY));
            }
            return;
        }
        if (remaining + 0.006D < egress.remaining()) {
            departures.put(id, new Egress(egress.route(), egress.landing(), now, remaining));
        } else if (now - egress.lastProgress() >= TIMEOUT) {
            retry(worker, egress.landing(), now);
            return;
        }

        if (worker.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)) worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (worker.getNavigation().isInProgress()) worker.getNavigation().stop();
        BuilderFocus.clear(worker);
        Vec3 delta = goal.subtract(here);
        boolean vertical = Math.abs(delta.y) > ARRIVAL;
        Vec3 movement = new Vec3(Mth.clamp(delta.x, -MOVEMENT, MOVEMENT),
                vertical ? Mth.clamp(delta.y, -MOVEMENT, MOVEMENT) : worker.getDeltaMovement().y,
                Mth.clamp(delta.z, -MOVEMENT, MOVEMENT));
        boolean blocked = blocksWorker(level, worker, here.add(movement));
        BlockPos anchor = worker.blockPosition();
        if (!scaffoldAt(level, owned, anchor)) anchor = anchor.below();
        if (scaffoldAt(level, owned, anchor)) {
            BuilderMotion.move(worker, blocked ? here : goal, anchor, "leaving scaffold");
        } else if (!blocked) {
            worker.setDeltaMovement(movement);
        }
    }

    private static boolean scaffoldAt(ServerLevel level, Set<BlockPos> owned, BlockPos pos) {
        return owned.contains(pos) && level.isPositionEntityTicking(pos) && BuilderScaffolding.isScaffold(level.getBlockState(pos));
    }

    private void retry(Villager worker, BlockPos rejected, long now) {
        stopDeparture(worker);
        UUID id = worker.getUUID();
        Retry previous = retries.get(id);
        int failures = previous == null ? 1 : Math.min(previous.failures() + 1, 5);
        retries.put(id, new Retry(rejected, now + Math.min(EGRESS_RETRY * failures, MAX_EGRESS_RETRY)
                + Math.floorMod(id.hashCode(), 7), failures));
    }

    private void stopDeparture(Villager worker) {
        if (departures.remove(worker.getUUID()) != null) {
            worker.setShiftKeyDown(false);
            BuilderMotion.release(worker);
        }
    }

    private int removeTop(ServerLevel level, Set<BlockPos> owned, Set<BlockPos> component, List<Villager> workers,
                          long now, boolean finalCleanup) {
        if (pending != null && !component.contains(pending.target())) return 0;
        int count = 0;
        var candidates = pending == null ? component.stream().sorted(TOP_FIRST).limit(MAX_REMOVALS).toList()
                : List.of(pending.target());
        for (BlockPos pos : candidates) {
            var state = level.getBlockState(pos);
            if (!BuilderScaffolding.isScaffold(state)) continue;
            if (finalCleanup && count == 0 && scheduleRemoval(level, workers, owned, pos, now)) return 0;
            if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) return count;
            state.getBlock().spawnDestroyParticles(level, pos, state);
            owned.remove(pos);
            if (pending != null && pending.target().equals(pos)) {
                if (level.getEntity(pending.worker()) instanceof Villager worker && BlueprintConstruction.canWorkAt(worker, pos)) {
                    ProfessionActions.playBuildImpact(worker, ProfessionActions.Action.BUILD_CLEAR, pos, Items.AIR);
                }
                pending = null;
                return count + 1;
            }
            count++;
        }
        return count;
    }

    /** Uses the ordinary bare-hand work cue on dismantling a segment reachable from the landing. */
    private boolean scheduleRemoval(ServerLevel level, List<Villager> workers, Set<BlockPos> owned, BlockPos pos, long now) {
        if (pending != null) {
            if (now < pending.impactAt()) return true;
            if (level.getEntity(pending.worker()) instanceof Villager worker && BlueprintConstruction.canWorkAt(worker, pos)) {
                BuilderFocus.lookAt(worker, pos);
                return !BuilderFocus.facing(worker, pos) && now - pending.impactAt() < WINDUP;
            }
            return false;
        }
        for (Villager worker : workers) {
            if (!worker.isAlive() || worker.isSleeping() || worker.isPassenger() || descending(worker)
                    || dependsOnScaffold(worker, owned)
                    || ProfessionActions.cue(worker) != null || !BlueprintConstruction.canWorkAt(worker, pos)) continue;
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            worker.getNavigation().stop();
            BuilderFocus.lookAt(worker, pos);
            ProfessionActions.playBuildStroke(worker, ProfessionActions.Action.BUILD_CLEAR, WINDUP, pos, Items.AIR);
            pending = new Pending(worker.getUUID(), pos, now + WINDUP);
            return true;
        }
        return false;
    }
}
