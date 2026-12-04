package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

/** Loaded-water access to a block, with an air break before the same work can resume. */
final class BuilderWaterAccess {
    private static final int SEARCH_NODES = 560;
    private static final int MAX_STEPS = 44;
    private static final int AIR_FOR_WORK = 75;
    private static final int AIR_TO_RETURN = 225;
    private static final int RETRY_TICKS = 34;
    private static final int STALL_TICKS = 32;
    private static final int SHORE_RADIUS = 6;
    private static final double ARRIVAL_SQUARED = .035D;
    // Leave room for the last movement step before the worker's actual reach is checked.
    private static final double WORK_REACH_SQUARED = 2.85D * 2.85D;
    private static final Direction[] NEIGHBORS = Direction.values();
    private final Map<UUID, Route> routes = new HashMap<>();
    private final Map<UUID, Entry> entries = new HashMap<>();
    private final Map<UUID, Long> retryAt = new HashMap<>();

    private record Point(BlockPos cell, Vec3 feet, boolean water) {}
    private record Node(Point point, Node previous, int steps, double score) {}
    private record Entry(BlockPos work, boolean clearing, List<BlockPos> required, WalkTarget order, long expiresAt) {}

    private static final class Route {
        final ArrayDeque<Point> remaining;
        final Point end;
        final BlockPos work;
        final boolean clearing;
        final List<BlockPos> required;
        final int airReserve;
        Vec3 position;
        long lastProgress;
        boolean settled;

        Route(List<Point> points, BlockPos work, boolean clearing, List<BlockPos> required, int airReserve,
              Villager worker, long now) {
            remaining = new ArrayDeque<>(points);
            end = points.getLast();
            this.work = work;
            this.clearing = clearing;
            this.required = required;
            this.airReserve = airReserve;
            position = worker.position();
            lastProgress = now;
        }
    }

    boolean request(ServerLevel level, Villager worker, BlockPos work, boolean clearing, long now) {
        return request(level, worker, work, clearing, List.of(work), now);
    }

    boolean request(ServerLevel level, Villager worker, BlockPos work, boolean clearing, List<BlockPos> required,
                    long now) {
        if (entries.containsKey(worker.getUUID())) return true;
        var route = routes.get(worker.getUUID());
        if (route != null) {
            if (route.work == null && (!route.settled || worker.getAirSupply() < AIR_TO_RETURN)) return true;
            if (work.equals(route.work) && clearing == route.clearing && required.equals(route.required)) return true;
        }
        if (worker.getAirSupply() < AIR_FOR_WORK) return recover(level, worker, now);
        if (!usable(level, worker) || now < retryAt.getOrDefault(worker.getUUID(), Long.MIN_VALUE)) return false;
        var start = start(level, worker);
        if (start == null) return false;
        if (!start.water() && !adjacentWater(level, worker, start.cell())) {
            return approachShore(level, worker, start, work, clearing, required, now);
        }
        if (!plan(level, worker, start, work, clearing, required, null, now)) return false;
        return tick(level, worker, now);
    }

    boolean recover(ServerLevel level, Villager worker, long now) {
        return recover(level, worker, null, now);
    }

    boolean recover(ServerLevel level, Villager worker, BlockPos footing, long now) {
        if (!usable(level, worker)) return false;
        stopEntry(worker);
        var route = routes.get(worker.getUUID());
        if (route != null && route.work == null) return tick(level, worker, now);
        boolean eyesInWater = worker.isEyeInFluid(FluidTags.WATER);
        if (!eyesInWater && (worker.onGround() || !worker.isInWater() && !water(level, worker.blockPosition()))) return false;
        var start = start(level, worker);
        if (start == null || !start.water()) return false;
        if (route == null && now < retryAt.getOrDefault(worker.getUUID(), Long.MIN_VALUE)) return false;
        stop(worker);
        if (!plan(level, worker, start, null, false, List.of(), footing, now)) return false;
        return tick(level, worker, now);
    }

    boolean tick(ServerLevel level, Villager worker, long now) {
        var entry = entries.get(worker.getUUID());
        if (entry != null) return tickEntry(level, worker, entry, now);
        var route = routes.get(worker.getUUID());
        if (route == null) return false;
        if (!usable(level, worker)) return fail(worker, now);
        if (route.work != null && worker.isEyeInFluid(FluidTags.WATER)
                && worker.getAirSupply() < route.airReserve) return recover(level, worker, now);

        while (!route.remaining.isEmpty()
                && route.remaining.getFirst().feet().distanceToSqr(worker.position()) <= ARRIVAL_SQUARED) {
            route.remaining.removeFirst();
            route.lastProgress = now;
            route.position = worker.position();
        }
        if (route.position.distanceToSqr(worker.position()) >= .025D * .025D) {
            route.position = worker.position();
            route.lastProgress = now;
        }
        if (route.remaining.isEmpty()) {
            if (route.work == null && !route.end.water()) {
                stop(worker);
                return false;
            }
            if (point(level, worker, route.end.cell(), route.end.water()) == null) return fail(worker, now);
            route.settled = true;
            BuilderMotion.swim(worker, route.end.feet(), route.work != null);
            return true;
        }

        Point next = route.remaining.getFirst();
        if (now - route.lastProgress >= STALL_TICKS || point(level, worker, next.cell(), next.water()) == null) {
            return fail(worker, now);
        }
        Vec3 destination = next.feet();
        if (next.water() && !worker.isInWater() && destination.y < worker.getY() - .1D
                && lateralDistance(worker.position(), destination) > .12D) {
            destination = new Vec3(destination.x, worker.getY(), destination.z);
        } else if (!next.water() && destination.y > worker.getY() + .07D) {
            destination = new Vec3(worker.getX(), destination.y, worker.getZ());
        }
        BuilderMotion.swim(worker, destination, false);
        return true;
    }

    boolean controls(Villager worker) {
        return entries.containsKey(worker.getUUID()) || routes.containsKey(worker.getUUID());
    }

    boolean active() {
        return !entries.isEmpty() || !routes.isEmpty();
    }

    boolean safeAtSurface(Villager worker) {
        var route = routes.get(worker.getUUID());
        return route != null && route.work == null && route.settled && worker.isInWater()
                && !worker.isEyeInFluid(FluidTags.WATER) && worker.getAirSupply() >= AIR_TO_RETURN;
    }

    boolean traveling(Villager worker) {
        var route = routes.get(worker.getUUID());
        return entries.containsKey(worker.getUUID()) || route != null
                && (!route.settled || route.work == null && !safeAtSurface(worker));
    }

    void stop(Villager worker) {
        stopEntry(worker);
        if (routes.remove(worker.getUUID()) != null) BuilderMotion.releaseSwim(worker);
    }

    void stop() {
        entries.clear();
        routes.clear();
        retryAt.clear();
    }

    void forget(UUID worker) {
        entries.remove(worker);
        routes.remove(worker);
        retryAt.remove(worker);
    }

    private boolean fail(Villager worker, long now) {
        stop(worker);
        retryAt.put(worker.getUUID(), now + RETRY_TICKS);
        return false;
    }

    private boolean approachShore(ServerLevel level, Villager worker, Point start, BlockPos work,
                                  boolean clearing, List<BlockPos> required, long now) {
        if (!level.isPositionEntityTicking(work) || !water(level, work) && !water(level, work.below())) return false;
        retryAt.put(worker.getUUID(), now + RETRY_TICKS);
        var shores = new ArrayList<BlockPos>();
        BlockPos from = start.cell();
        for (BlockPos pos : BlockPos.betweenClosed(from.offset(-SHORE_RADIUS, -1, -SHORE_RADIUS),
                from.offset(SHORE_RADIUS, 1, SHORE_RADIUS))) {
            if (point(level, worker, pos, false) != null && adjacentWater(level, worker, pos)) {
                shores.add(pos.immutable());
            }
        }
        if (shores.isEmpty()) return false;
        var path = worker.getNavigation().createPath(shores.stream()
                .sorted(Comparator.comparingDouble(pos -> pos.distToCenterSqr(worker.position())
                        + .25D * pos.distSqr(work)))
                .limit(8), 0);
        if (path == null || !path.canReach() || !BlueprintConstruction.safeWalkingPath(worker, path)) return false;
        stop(worker);
        var order = new WalkTarget(path.getTarget(), .75F, 0);
        worker.getNavigation().moveTo(path, .75D);
        worker.getBrain().setMemory(MemoryModuleType.WALK_TARGET, order);
        entries.put(worker.getUUID(), new Entry(work.immutable(), clearing, immutableCells(required), order,
                now + Math.max(70, path.getNodeCount() * 14)));
        return true;
    }

    private boolean tickEntry(ServerLevel level, Villager worker, Entry entry, long now) {
        if (!usable(level, worker) || now >= entry.expiresAt()) return fail(worker, now);
        BlockPos stand = entry.order().getTarget().currentBlockPosition();
        if (worker.isInWater() || Vec3.atBottomCenterOf(stand).distanceToSqr(worker.position()) <= .65D
                && adjacentWater(level, worker, worker.blockPosition())) {
            stopEntry(worker);
            retryAt.remove(worker.getUUID());
            return request(level, worker, entry.work(), entry.clearing(), entry.required(), now);
        }
        return true;
    }

    private void stopEntry(Villager worker) {
        Entry entry = entries.remove(worker.getUUID());
        if (entry == null || worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) != entry.order()) return;
        worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        worker.getNavigation().stop();
    }

    private boolean plan(ServerLevel level, Villager worker, Point start, BlockPos work, boolean clearing,
                         List<BlockPos> required, BlockPos footing, long now) {
        retryAt.put(worker.getUUID(), now + RETRY_TICKS);
        Node result = survey(level, worker, start, work, clearing, required, footing);
        if (result == null) return false;
        var points = new ArrayDeque<Point>();
        for (Node node = result; node != null; node = node.previous()) points.addFirst(node.point());
        // The initial dry cell is a surveyed start, not a swim waypoint. Centering there
        // could cancel the swim command before it reaches the neighboring water cell.
        if (!start.water() && points.size() > 1) points.removeFirst();
        int submergedSteps = 0;
        for (Point point : points) {
            submergedSteps = breathing(level, worker, point) ? 0 : submergedSteps + 1;
        }
        int airReserve = work == null ? 0 : airReserve(level, worker, result.point(), submergedSteps);
        if (work != null && submergedSteps * 7 + airReserve > worker.getAirSupply()) return false;
        routes.put(worker.getUUID(), new Route(List.copyOf(points), work == null ? null : work.immutable(),
                clearing, immutableCells(required), airReserve, worker, now));
        return true;
    }

    private static int airReserve(ServerLevel level, Villager worker, Point end, int submergedSteps) {
        BlockPos eye = BlockPos.containing(end.feet().add(0D, worker.getEyeHeight(), 0D));
        int above = 0;
        while (above < MAX_STEPS && water(level, eye.above(above))) above++;
        int retreatSteps = submergedSteps == 0 ? above : Math.min(above, submergedSteps);
        return Math.max(AIR_FOR_WORK, retreatSteps * 7 + 26);
    }

    private static Node survey(ServerLevel level, Villager worker, Point start, BlockPos work, boolean clearing,
                               List<BlockPos> required, BlockPos footing) {
        var seen = new HashSet<BlockPos>();
        var queue = new PriorityQueue<Node>(Comparator.comparingDouble(Node::score).thenComparingInt(Node::steps));
        BlockPos destination = work != null ? work : worker.getAirSupply() < AIR_FOR_WORK ? null : footing;
        offer(queue, seen, start, null, destination);
        Node surface = null;
        Node bank = null;
        for (int visits = 0; visits < SEARCH_NODES && !queue.isEmpty(); visits++) {
            Node current = queue.remove();
            Point point = current.point();
            if (point.water()) {
                if (work != null && canWork(level, worker, point, work, clearing, required)) return current;
                if (work == null && breathing(level, worker, point) && surface == null) surface = current;
            } else if (current.previous() != null && work == null) {
                if (destination == null || point.cell().equals(destination)) return current;
                if (bank == null) bank = current;
                continue;
            }
            if (work == null && surface != null && (worker.getAirSupply() < AIR_FOR_WORK
                    || current.steps() > surface.steps() + 10)) return bank != null ? bank : surface;
            if (current.steps() >= MAX_STEPS) continue;
            for (Direction direction : NEIGHBORS) {
                BlockPos next = point.cell().relative(direction);
                offerWater(level, worker, queue, seen, next, current, destination);
                if (!direction.getAxis().isHorizontal()) continue;
                if (!point.water()) {
                    offerWater(level, worker, queue, seen, next.below(), current, destination);
                } else if (work == null && breathing(level, worker, point)) {
                    offerDry(level, worker, queue, seen, next, current, destination);
                    offerDry(level, worker, queue, seen, next.above(), current, destination);
                }
            }
        }
        return bank != null ? bank : surface;
    }

    private static void offerWater(ServerLevel level, Villager worker, PriorityQueue<Node> queue, HashSet<BlockPos> seen,
                                   BlockPos next, Node previous, BlockPos work) {
        if (!seen.contains(next)) offer(queue, seen, point(level, worker, next, true), previous, work);
    }

    private static void offerDry(ServerLevel level, Villager worker, PriorityQueue<Node> queue, HashSet<BlockPos> seen,
                                 BlockPos next, Node previous, BlockPos destination) {
        if (!seen.contains(next)) offer(queue, seen, point(level, worker, next, false), previous, destination);
    }

    private static void offer(PriorityQueue<Node> queue, HashSet<BlockPos> seen, Point point,
                              Node previous, BlockPos work) {
        if (point == null || !seen.add(point.cell())) return;
        int steps = previous == null ? 0 : previous.steps() + 1;
        double estimate = work == null ? -point.cell().getY() * .65D : point.cell().distManhattan(work) * 1.4D;
        queue.add(new Node(point, previous, steps, steps + estimate));
    }

    private static boolean canWork(ServerLevel level, Villager worker, Point point, BlockPos work, boolean clearing,
                                   List<BlockPos> required) {
        Vec3 eye = point.feet().add(0D, worker.getEyeHeight(), 0D);
        AABB body = body(worker, point.feet());
        for (BlockPos target : required) {
            AABB block = new AABB(target);
            if (clearing) block = block.expandTowards(0D, .15D, 0D);
            if (target.distToCenterSqr(eye) > WORK_REACH_SQUARED || block.intersects(body)) return false;
        }
        if (!clearing) return true;
        var hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(work), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, worker));
        return hit.getType() == HitResult.Type.MISS || work.equals(hit.getBlockPos());
    }

    private static List<BlockPos> immutableCells(List<BlockPos> positions) {
        return positions.stream().map(BlockPos::immutable).toList();
    }

    private static Point start(ServerLevel level, Villager worker) {
        BlockPos feet = worker.blockPosition();
        var wet = point(level, worker, feet, true);
        if (wet != null) return wet;
        if (worker.isInWater()) return point(level, worker, feet.below(), true);
        return worker.onGround() ? point(level, worker, feet, false) : null;
    }

    private static boolean adjacentWater(ServerLevel level, Villager worker, BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos next = pos.relative(direction);
            if (point(level, worker, next, true) != null || point(level, worker, next.below(), true) != null) return true;
        }
        return false;
    }

    private static Point point(ServerLevel level, Villager worker, BlockPos pos, boolean wet) {
        if (!level.isInsideBuildHeight(pos.below()) || !level.isInsideBuildHeight(pos.above(2))
                || !level.isPositionEntityTicking(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || water(level, pos) != wet) return null;
        double offset = 0D;
        if (wet) {
            var fluid = level.getFluidState(pos);
            double height = fluid.getHeight(level, pos);
            if (height <= .16D) return null;
            offset = water(level, pos.above()) ? .08D : Math.min(.5D, height - .1D);
        } else {
            if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) return null;
            var floor = level.getBlockState(pos.below());
            if (!BuilderScaffolding.isScaffold(floor) && !floor.isFaceSturdy(level, pos.below(), Direction.UP)) return null;
        }
        Vec3 feet = Vec3.atBottomCenterOf(pos).add(0D, offset, 0D);
        AABB bounds = body(worker, feet);
        return level.noBlockCollision(worker, bounds) && level.noBorderCollision(worker, bounds)
                ? new Point(pos.immutable(), feet, wet) : null;
    }

    private static AABB body(Villager worker, Vec3 feet) {
        return worker.getBoundingBox().move(feet.subtract(worker.position()));
    }

    private static boolean breathing(ServerLevel level, Villager worker, Point point) {
        Vec3 eye = point.feet().add(0D, worker.getEyeHeight(), 0D);
        BlockPos pos = BlockPos.containing(eye);
        var fluid = level.getFluidState(pos);
        return !fluid.is(FluidTags.WATER) || eye.y >= pos.getY() + fluid.getHeight(level, pos);
    }

    private static boolean water(ServerLevel level, BlockPos pos) {
        return level.getFluidState(pos).is(FluidTags.WATER);
    }

    private static boolean usable(ServerLevel level, Villager worker) {
        return worker.level() == level && worker.isAlive() && !worker.isSleeping() && !worker.isPassenger()
                && level.isPositionEntityTicking(worker.blockPosition());
    }

    private static double lateralDistance(Vec3 first, Vec3 second) {
        return first.subtract(second).horizontalDistance();
    }
}
