package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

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
    private static final double MOVEMENT = 0.14;
    private static final double ARRIVAL = 0.09;
    private static final Comparator<BlockPos> TOP_FIRST = Comparator.comparingInt((BlockPos pos) -> pos.getY()).reversed()
            .thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ);
    private static final Direction[] NEIGHBORS = Direction.values();

    private final Map<UUID, Egress> departures = new HashMap<>();
    private final Map<BlockPos, Long> coolSince = new HashMap<>();
    private Pending pending;
    private long nextProbe;

    private record Egress(ArrayDeque<BlockPos> route, BlockPos landing, long lastMovedAt, Vec3 checkedPosition) {}
    private record Pending(UUID worker, BlockPos target, long impactAt) {}

    boolean controls(Villager worker) {
        UUID id = worker.getUUID();
        return departures.containsKey(id) || pending != null && pending.worker().equals(id);
    }

    int tick(ServerLevel level, Set<BlockPos> owned, List<Villager> workers, BlockPos target, Set<BlockPos> activeRoute,
             long now, boolean finalCleanup) {
        return tick(level, owned, workers, target, activeRoute, now, finalCleanup, List.of());
    }

    int tick(ServerLevel level, Set<BlockPos> owned, List<Villager> workers, BlockPos target, Set<BlockPos> activeRoute,
             long now, boolean finalCleanup, List<Villager> departing) {
        List<Villager> evacuating = finalCleanup ? workers : departing;
        for (Villager worker : workers) {
            if (!owned.isEmpty() && evacuating.contains(worker)) leave(level, owned, worker, now);
            else stopDeparture(worker);
        }
        if (owned.isEmpty()) {
            departures.clear();
            coolSince.clear();
            pending = null;
            return 0;
        }
        if (now < nextProbe && (pending == null || now < pending.impactAt())) return 0;
        nextProbe = now + PROBE_INTERVAL;
        if (pending != null && now - pending.impactAt() > TIMEOUT) pending = null;

        // Don't traverse an unknown component while any of its chunks are absent. This also keeps
        // routes across chunk seams intact until an unloaded occupant can be observed again.
        if (owned.stream().anyMatch(pos -> !level.isPositionEntityTicking(pos))) return 0;
        int stale = pruneStale(level, owned);
        if (owned.isEmpty()) return stale;
        coolSince.keySet().retainAll(owned);
        for (Set<BlockPos> component : components(owned)) {
            if (!evacuating.isEmpty()) directOccupantsToGround(level, component, evacuating, now);
            if (!finalCleanup && keepForWork(component, activeRoute, target, now)) continue;
            var occupants = occupants(level, component);
            if (!occupants.isEmpty() && (!finalCleanup || occupants.stream()
                    .anyMatch(actor -> !departures.containsKey(actor.getUUID())))) continue;
            int removed = removeTop(level, owned, component, workers, occupants, now, finalCleanup);
            if (removed != 0 || pending != null) return stale + removed;
        }
        return stale;
    }

    private static int pruneStale(ServerLevel level, Set<BlockPos> owned) {
        int before = owned.size();
        owned.removeIf(pos -> !BuilderScaffolding.isScaffold(level.getBlockState(pos)));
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

    private static List<Entity> occupants(ServerLevel level, Set<BlockPos> component) {
        var bounds = componentBounds(component);
        return level.getEntitiesOfClass(Entity.class, bounds, actor -> !actor.isSpectator() && dependsOn(actor, component));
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

    private static boolean dependsOn(Entity actor, Set<BlockPos> component) {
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
        for (Villager worker : workers) {
            if (departures.containsKey(worker.getUUID()) || !worker.isAlive() || worker.isSleeping()
                    || worker.isPassenger() || !dependsOn(worker, component)) continue;
            BlockPos cell = worker.blockPosition();
            BlockPos start = component.contains(cell) ? cell : cell.below();
            if (!component.contains(start)) continue;
            Egress route = findGround(level, worker, component, start, now);
            if (route != null) departures.put(worker.getUUID(), route);
        }
    }

    private static Egress findGround(ServerLevel level, Villager worker, Set<BlockPos> component, BlockPos start,
                                     long now) {
        Map<BlockPos, BlockPos> previous = new HashMap<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        previous.put(start, start);
        open.add(start);
        BlockPos exit = null;
        BlockPos approach = null;
        while (!open.isEmpty()) {
            BlockPos node = open.removeFirst();
            // Ground next to the column's base can sit one step below its bottom platform.
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                for (int rise = 0; rise <= 1; rise++) {
                    BlockPos candidate = node.relative(direction).above(rise);
                    if ((exit == null || candidate.getY() < exit.getY()) && isLanding(level, worker, candidate)) {
                        exit = candidate;
                        approach = node;
                    }
                }
            }
            addStep(component, previous, open, node, node.below());
            for (Direction side : Direction.Plane.HORIZONTAL) {
                addStep(component, previous, open, node, node.relative(side));
            }
            addStep(component, previous, open, node, node.above());
        }
        if (exit == null) return null;
        ArrayDeque<BlockPos> route = new ArrayDeque<>();
        for (BlockPos next = approach; !next.equals(start); next = previous.get(next)) route.addFirst(next);
        if (exit.getY() == approach.getY()) route.addLast(approach);
        return new Egress(route, exit, now, worker.position());
    }

    private static void addStep(Set<BlockPos> component, Map<BlockPos, BlockPos> previous, ArrayDeque<BlockPos> open,
                                BlockPos node, BlockPos next) {
        if (component.contains(next) && previous.putIfAbsent(next, node) == null) open.addLast(next);
    }

    private static boolean isLanding(ServerLevel level, Villager worker, BlockPos stand) {
        if (!level.isPositionEntityTicking(stand) || !level.isInsideBuildHeight(stand.above())
                || !level.getFluidState(stand).isEmpty()) return false;
        BlockPos below = stand.below();
        if (BuilderScaffolding.isScaffold(level.getBlockState(below))
                || !level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        return level.noCollision(worker, worker.getBoundingBox().move(Vec3.atBottomCenterOf(stand).subtract(worker.position())));
    }

    private void leave(ServerLevel level, Set<BlockPos> owned, Villager worker, long now) {
        UUID id = worker.getUUID();
        Egress egress = departures.get(id);
        if (egress == null) return;
        if (pending != null && pending.worker().equals(id)) {
            worker.setShiftKeyDown(false);
            return;
        }
        if (!worker.isAlive() || worker.isSleeping() || worker.isPassenger() || !isLanding(level, worker, egress.landing())) {
            stopDeparture(worker);
            return;
        }
        Vec3 here = worker.position();
        if (here.distanceToSqr(egress.checkedPosition()) >= 0.08) {
            egress = new Egress(egress.route(), egress.landing(), now, here);
            departures.put(id, egress);
        } else if (now - egress.lastMovedAt() >= TIMEOUT) {
            stopDeparture(worker);
            return;
        }

        BlockPos next = egress.route().peekFirst();
        if (next != null && (!owned.contains(next) || !level.isPositionEntityTicking(next)
                || !BuilderScaffolding.isScaffold(level.getBlockState(next)))) {
            stopDeparture(worker);
            return;
        }
        Vec3 goal = Vec3.atBottomCenterOf(next == null ? egress.landing() : next.above());
        // At the base, descend within the last scaffold before stepping onto the adjacent ground.
        if (next != null && egress.route().size() == 1 && egress.landing().getY() == next.getY()) {
            goal = Vec3.atBottomCenterOf(next);
        }
        if (here.distanceToSqr(goal) <= ARRIVAL * ARRIVAL) {
            if (next == null) stopDeparture(worker);
            else {
                worker.setShiftKeyDown(false);
                egress.route().removeFirst();
            }
            return;
        }

        worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        worker.getNavigation().stop();
        BuilderFocus.clear(worker);
        Vec3 delta = goal.subtract(here);
        boolean vertical = Math.abs(delta.y) > ARRIVAL;
        worker.setShiftKeyDown(vertical && delta.y < 0);
        worker.setDeltaMovement(Mth.clamp(delta.x, -MOVEMENT, MOVEMENT),
                vertical ? Mth.clamp(delta.y, -MOVEMENT, MOVEMENT) : worker.getDeltaMovement().y,
                Mth.clamp(delta.z, -MOVEMENT, MOVEMENT));
    }

    private void stopDeparture(Villager worker) {
        if (departures.remove(worker.getUUID()) != null) worker.setShiftKeyDown(false);
    }

    private int removeTop(ServerLevel level, Set<BlockPos> owned, Set<BlockPos> component, List<Villager> workers,
                          List<Entity> occupants, long now, boolean finalCleanup) {
        if (pending != null && !component.contains(pending.target())) return 0;
        int count = 0;
        var candidates = pending == null ? component.stream().sorted(TOP_FIRST).limit(MAX_REMOVALS).toList()
                : List.of(pending.target());
        for (BlockPos pos : candidates) {
            var state = level.getBlockState(pos);
            if (!BuilderScaffolding.isScaffold(state) || !safeAfterRemoval(pos, occupants)) continue;
            if (finalCleanup && count == 0 && scheduleRemoval(level, workers, pos, now)) return 0;
            // Keep the physical climb and its spare exits until the crew is on stable ground.
            if (!occupants.isEmpty() && pending == null) continue;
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

    private boolean safeAfterRemoval(BlockPos target, List<Entity> occupants) {
        for (Entity actor : occupants) {
            Egress departure = departures.get(actor.getUUID());
            if (departure == null || departure.route().contains(target) || dependsOn(actor, Set.of(target))
                    || actor.getBoundingBox().intersects(new AABB(target))) return false;
        }
        return true;
    }

    /** Uses the ordinary bare-hand work cue on dismantling a segment reachable from the landing. */
    private boolean scheduleRemoval(ServerLevel level, List<Villager> workers, BlockPos pos, long now) {
        if (pending != null) {
            if (now < pending.impactAt()) return true;
            if (level.getEntity(pending.worker()) instanceof Villager worker && BlueprintConstruction.canWorkAt(worker, pos)) {
                BuilderFocus.lookAt(worker, pos);
                return !BuilderFocus.facing(worker, pos) && now - pending.impactAt() < WINDUP;
            }
            return false;
        }
        for (Villager worker : workers) {
            if (!worker.isAlive() || worker.isSleeping() || worker.isPassenger()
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
