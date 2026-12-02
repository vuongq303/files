package dev.kingdomsofmc.fabric.military;

import dev.kingdomsofmc.fabric.military.VillageDefense.GeneratedPatrol;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Runtime cursor and bounded path recovery for one generated soldier. */
final class GeneratedPatrolMovement {
    private static final double ARRIVAL_RADIUS_SQUARED = 2.25;
    private static final double WAYPOINT_UPDATE_RADIUS_SQUARED = 9.0;
    private static final int STEP_RETRY = 12;
    private static final int NO_PROGRESS = 50;
    private static final int PARTIAL_JOIN_DISTANCE = 12;
    private static final int SHORT_HOP = 20;

    private final GeneratedPatrol route;
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;
    private final int deckY;
    private int index;
    private int direction = 1;
    private int previousIndex = -1;
    private BlockPos anchor;
    private BlockPos destination;
    private Path path;
    private int destinationIndex;
    private long nextAttempt;
    private long lastProgress;
    private long avoidUntil;
    private int obstructedWaypoint = -1;
    private Vec3 lastPosition;
    private boolean onDeck;
    private boolean resuming;

    GeneratedPatrolMovement(GeneratedPatrol route, Villager guard) {
        this.route = route;
        minX = route.points().stream().mapToInt(BlockPos::getX).min().orElseThrow();
        maxX = route.points().stream().mapToInt(BlockPos::getX).max().orElseThrow();
        minZ = route.points().stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        maxZ = route.points().stream().mapToInt(BlockPos::getZ).max().orElseThrow();
        deckY = route.points().getFirst().getY();
        index = nearest(guard.blockPosition());
        onDeck = !route.wall() || onDeck(guard.blockPosition());
        anchor = route.wall() ? route.points().get(index) : guard.blockPosition();
    }

    BlockPos anchor() { return anchor; }
    boolean wall() { return route.wall(); }

    boolean approachingWaypoint(Villager guard) {
        return destination != null && guard.distanceToSqr(destination.getX() + 0.5D, destination.getY(),
                destination.getZ() + 0.5D) <= WAYPOINT_UPDATE_RADIUS_SQUARED;
    }

    boolean onDeck(BlockPos position) {
        if (position.getY() != deckY) return false;
        int x = position.getX();
        int z = position.getZ();
        if (x < minX - 2 || x > maxX + 2 || z < minZ - 2 || z > maxZ + 2) return false;
        return Math.abs(x - minX) <= 2 || Math.abs(x - maxX) <= 2
                || Math.abs(z - minZ) <= 2 || Math.abs(z - maxZ) <= 2;
    }

    boolean mayFightFrom(BlockPos position) {
        return !route.wall() || onDeck(position)
                || onDeck && position.getY() == deckY + 1 && onDeck(position.atY(deckY));
    }

    boolean safeDeck(ServerLevel level, BlockPos position) { return onDeck(position) && clearStandingSpace(level, position); }

    void pause() {
        if (destination != null) {
            resuming = true;
            nextAttempt = 0;
            clearLeg();
        }
    }

    private void clearLeg() {
        path = null;
        destination = null;
    }

    void tick(ServerLevel level, Villager guard, long now, float speed) {
        boolean reachedDeck = mayFightFrom(guard.blockPosition());
        if (reachedDeck != onDeck) {
            clearLeg();
            GuardCombat.stopMovement(guard);
            onDeck = reachedDeck;
            nextAttempt = now;
            if (onDeck) {
                index = nearest(guard.blockPosition());
                previousIndex = -1;
                anchor = route.points().get(index);
            }
        }

        if (destination != null) {
            var navigation = GuardCombat.navigation(guard);
            if (near(guard, destination)) {
                var finished = destination;
                int finishedIndex = destinationIndex;
                clearLeg();
                if (finishedIndex >= 0) {
                    resuming = false;
                    anchor = finished;
                    previousIndex = finishedIndex;
                    index = wrap(finishedIndex + direction);
                } else if (!route.wall()) {
                    anchor = finished;
                }
                nextAttempt = now;
            } else {
                if (guard.position().distanceToSqr(lastPosition) > 0.16) {
                    lastPosition = guard.position();
                    lastProgress = now;
                }
                var current = navigation.getPath();
                if (current != null && current != path && current.getTarget().equals(path.getTarget())) {
                    if (validPath(level, guard, current, route.wall() && onDeck, current.getNextNodeIndex())) {
                        path = current;
                    } else {
                        navigation.stop();
                        obstructedWaypoint = destinationIndex;
                        avoidUntil = now + NO_PROGRESS;
                    }
                }
                if (current == path) {
                    if (!navigation.isDone() && !navigation.isStuck() && now - lastProgress < NO_PROGRESS) return;
                    obstructedWaypoint = destinationIndex;
                    avoidUntil = now + NO_PROGRESS;
                    navigation.stop();
                }
                clearLeg();
            }
        }

        if (now < nextAttempt) return;
        nextAttempt = now + STEP_RETRY + Math.floorMod(guard.getUUID().hashCode(), 5);
        if (!onDeck) {
            climb(level, guard, now, speed);
            return;
        }
        if (walk(level, guard, index, now, speed)) {
            // Joining a circuit while already at its nearest waypoint should start the next leg immediately.
            if (destination == null) walk(level, guard, index, now, speed);
            return;
        }
        int alternate = wrap(index + direction);
        if (guard.blockPosition().distManhattan(route.points().get(alternate).atY(guard.blockPosition().getY())) <= SHORT_HOP
                && walk(level, guard, alternate, now, speed)) return;

        // A blocked or unloaded leg turns the soldier back along the same circuit.
        if (previousIndex >= 0) {
            direction = -direction;
            index = wrap(previousIndex + direction);
            walk(level, guard, index, now, speed);
        } else {
            walk(level, guard, wrap(index - direction), now, speed);
        }
    }

    private boolean walk(ServerLevel level, Villager guard, int waypoint, long now, float speed) {
        if (waypoint == obstructedWaypoint && now < avoidUntil) return false;
        BlockPos point = route.points().get(waypoint);
        if (!level.hasChunkAt(point)) return false;
        BlockPos goal = route.wall() ? point : point.atY(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                point.getX(), point.getZ()));
        if (!standable(level, goal)) return false;
        if (near(guard, goal)) {
            resuming = false;
            anchor = goal;
            previousIndex = waypoint;
            index = wrap(waypoint + direction);
            return true;
        }
        return beginPath(level, guard, goal, waypoint, now, speed, route.wall(),
                !route.wall() && (previousIndex < 0 || resuming));
    }

    private void climb(ServerLevel level, Villager guard, long now, float speed) {
        var stairs = route.stairs();
        if (stairs.isEmpty()) {
            // Hand-built wall routes use the actual stair geometry instead of authored stair landings.
            BlockPos deck = route.points().get(nearest(guard.blockPosition()));
            if (standable(level, deck)) beginPath(level, guard, deck, -1, now, speed, false, true);
            return;
        }
        int closest = -1;
        int alternate = -1;
        double best = Double.MAX_VALUE;
        double secondBest = Double.MAX_VALUE;
        BlockPos current = guard.blockPosition();
        for (int i = 0; i < stairs.size(); i += 3) {
            if (!level.hasChunkAt(stairs.get(i))) continue;
            double distance = horizontalDistanceSquared(stairs.get(i), current);
            if (distance < best) {
                alternate = closest;
                secondBest = best;
                closest = i;
                best = distance;
            } else if (distance < secondBest) {
                alternate = i;
                secondBest = distance;
            }
        }
        if (!climbFrom(level, guard, closest, now, speed)) climbFrom(level, guard, alternate, now, speed);
    }

    private boolean climbFrom(ServerLevel level, Villager guard, int start, long now, float speed) {
        if (start < 0) return false;
        BlockPos current = guard.blockPosition();
        for (int i = start; i < start + 3; i++) {
            BlockPos point = route.stairs().get(i);
            if (point.getY() + 1 < current.getY() || near(guard, point) || !standable(level, point)) continue;
            if (beginPath(level, guard, point, -1, now, speed, false, true)) return true;
        }
        return false;
    }

    private boolean beginPath(ServerLevel level, Villager guard, BlockPos goal, int waypoint, long now,
                              float speed, boolean wall, boolean allowPartial) {
        var navigation = GuardCombat.navigation(guard);
        var candidate = navigation.createPath(goal, 0);
        if (candidate == null || candidate.getNodeCount() == 0) return false;
        BlockPos end = candidate.getNodePos(candidate.getNodeCount() - 1);
        boolean complete = candidate.canReach();
        if (!complete && (!allowPartial || guard.blockPosition().distSqr(goal) < PARTIAL_JOIN_DISTANCE * PARTIAL_JOIN_DISTANCE
                || end.distSqr(goal) + 16 >= guard.blockPosition().distSqr(goal))) return false;

        if (!validPath(level, guard, candidate, wall, 0)) return false;
        if (guard.isSleeping()) guard.stopSleeping();
        guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (!navigation.moveTo(candidate, speed)) return false;
        path = navigation.getPath();
        destination = complete ? goal : end;
        destinationIndex = complete ? waypoint : -1;
        lastPosition = guard.position();
        lastProgress = now;
        return true;
    }

    private boolean validPath(ServerLevel level, Villager guard, Path candidate, boolean wall, int next) {
        int previousY = guard.blockPosition().getY();
        int chunkX = Integer.MAX_VALUE;
        int chunkZ = Integer.MAX_VALUE;
        var position = new BlockPos.MutableBlockPos();
        for (int i = next; i < candidate.getNodeCount(); i++) {
            var node = candidate.getNode(i);
            position.set(node.x, node.y, node.z);
            int nextChunkX = node.x >> 4;
            int nextChunkZ = node.z >> 4;
            if (nextChunkX != chunkX || nextChunkZ != chunkZ) {
                if (!level.hasChunkAt(position)) return false;
                chunkX = nextChunkX;
                chunkZ = nextChunkZ;
            }
            if (Math.abs(node.y - previousY) > 1 || wall && !safeDeck(level, position)) return false;
            previousY = node.y;
        }
        return true;
    }

    private static boolean standable(ServerLevel level, BlockPos point) {
        return level.hasChunkAt(point) && clearStandingSpace(level, point);
    }

    private static boolean clearStandingSpace(ServerLevel level, BlockPos point) {
        return level.isInsideBuildHeight(point.above())
                && level.isInsideBuildHeight(point.below()) && level.getFluidState(point).isEmpty()
                && level.getBlockState(point).getCollisionShape(level, point).isEmpty()
                && level.getBlockState(point.above()).getCollisionShape(level, point.above()).isEmpty()
                && !level.getBlockState(point.below()).getCollisionShape(level, point.below()).isEmpty();
    }

    private static boolean near(Villager guard, BlockPos point) {
        return guard.distanceToSqr(point.getX() + 0.5D, point.getY(), point.getZ() + 0.5D) <= ARRIVAL_RADIUS_SQUARED;
    }

    private int wrap(int waypoint) { return Math.floorMod(waypoint, route.points().size()); }

    private int nearest(BlockPos point) {
        int closest = 0;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < route.points().size(); i++) {
            var candidate = route.points().get(i);
            // Street Y is a placeholder, while all deck points already have their exact elevation.
            double squared = horizontalDistanceSquared(candidate, point);
            if (squared < distance) {
                closest = i;
                distance = squared;
            }
        }
        return closest;
    }

    private static double horizontalDistanceSquared(BlockPos first, BlockPos second) {
        double dx = (double) first.getX() - second.getX();
        double dz = (double) first.getZ() - second.getZ();
        return dx * dx + dz * dz;
    }
}
