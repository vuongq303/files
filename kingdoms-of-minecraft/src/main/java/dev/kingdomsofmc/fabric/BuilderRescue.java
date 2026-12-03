package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** One temporary rescue route with a physical ladder and a supported landing. */
final class BuilderRescue {
    static final int MAX_BLOCKS = 512;
    private static final int SEARCH_RADIUS = 4;
    private static final int MAX_COLUMNS = 16;
    private static final int MAX_PATHS = 5;
    private static final int MAX_CLIMB = 96;
    private static final int STALL = 65;
    private static final int STROKE_TICKS = 5;
    private static final int RETRY = 48;
    private static final int CLEANUP_DELAY = 100;
    private static final int CLEANUP_BATCH = 4;
    private static final String CLIMB = "rescue_climb";
    private static final String PLACE = "rescue_place";
    private static final String EXIT = "rescue_exit";
    private static final Comparator<BlockPos> TOP_FIRST =
            Comparator.<BlockPos>comparingInt(pos -> pos.getY()).reversed();
    private static final Direction[] NEIGHBORS = Direction.values();

    private static Block rescueLadder;
    private static Block rescueSupport;

    private enum Phase { APPROACH, PLACE, CLIMB, EXIT }

    private record Plan(BlockPos base, Direction facing, BlockPos top, BlockPos exit, Path entry,
                        Set<BlockPos> reserved) {}

    private static final class Route {
        final UUID worker;
        final Plan plan;
        final long started;
        Phase phase = Phase.APPROACH;
        WalkTarget walk;
        BlockPos stroke;
        int installed;
        long strikeAt;
        long progressed;
        Vec3 position;

        Route(Villager worker, Plan plan, long now) {
            this.worker = worker.getUUID();
            this.plan = plan;
            started = now;
            progressed = now;
            position = worker.position();
        }
    }

    private Route route;
    private BlockPos rejected;
    private Direction rejectedFacing;
    private BlockPos lastExit;
    private long retryAt;
    private long cleanupAt;
    private long nextCleanup;

    private static class TemporaryLadder extends LadderBlock {
        TemporaryLadder(Properties properties) {
            super(properties);
        }
    }

    static void register() {
        var ladderKey = ResourceKey.create(Registries.BLOCK,
                Identifier.fromNamespaceAndPath("kingdomsofmc", "builder_rescue_ladder"));
        rescueLadder = Registry.register(BuiltInRegistries.BLOCK, ladderKey, new TemporaryLadder(
                BlockBehaviour.Properties.ofFullCopy(Blocks.LADDER).setId(ladderKey).noLootTable()));
        var supportKey = ResourceKey.create(Registries.BLOCK,
                Identifier.fromNamespaceAndPath("kingdomsofmc", "builder_rescue_support"));
        rescueSupport = Registry.register(BuiltInRegistries.BLOCK, supportKey, new Block(
                BlockBehaviour.Properties.ofFullCopy(Blocks.COBBLESTONE).setId(supportKey).noLootTable()
                        .pushReaction(PushReaction.IMMOVEABLE)));
    }

    static boolean isLadder(BlockState state) {
        return state.is(Blocks.LADDER) || state.getBlock() == rescueLadder;
    }

    static boolean isTemporary(BlockState state) {
        return state.getBlock() == rescueLadder || state.getBlock() == rescueSupport;
    }

    boolean active() {
        return route != null;
    }

    boolean controls(Villager worker) {
        return route != null && route.worker.equals(worker.getUUID());
    }

    BlockPos exit() {
        return route == null ? lastExit : route.plan.exit();
    }

    Set<BlockPos> protectedPositions() {
        return route == null ? Set.of() : route.plan.reserved();
    }

    boolean tryReach(ServerLevel level, Villager worker, BlockPos work, Set<BlockPos> owned,
                     Predicate<BlockPos> permitted, long now, Runnable changed) {
        return tryReach(level, worker, work, owned, ignored -> true, permitted, now, changed);
    }

    boolean tryReach(ServerLevel level, Villager worker, BlockPos work, Set<BlockPos> owned,
                     Predicate<BlockPos> freeColumn, Predicate<BlockPos> permitted, long now, Runnable changed) {
        if (route != null) return controls(worker);
        if (now < retryAt || !available(level, worker)
                || !worker.onGround() && !isLadder(level.getBlockState(worker.blockPosition()))) return false;
        Plan plan = findPlan(level, worker, work, freeColumn, permitted);
        if (plan == null) {
            rejected = null;
            retryAt = now + RETRY + Math.floorMod(worker.getUUID().hashCode(), 9);
            return false;
        }
        route = new Route(worker, plan, now);
        lastExit = null;
        tickMotion(level, worker, owned, permitted, now, changed);
        return controls(worker);
    }

    void tickMotion(ServerLevel level, Villager worker, Set<BlockPos> owned,
                    Predicate<BlockPos> permitted, long now, Runnable changed) {
        Route task = route;
        if (task == null || !controls(worker)) return;
        if (!available(level, worker) || now - task.started >= 240 + MAX_CLIMB * 30L) {
            fail(worker, now);
            return;
        }
        if (worker.position().distanceToSqr(task.position) > 0.045D) updateProgress(task, worker, now);
        if (now - task.progressed >= STALL || !isExit(level, worker, task.plan.exit())) {
            fail(worker, now);
            return;
        }
        if (task.phase == Phase.APPROACH && !reachBase(worker, task)) return;
        if (task.phase == Phase.EXIT || task.installed > task.plan.top().getY() - task.plan.base().getY()) {
            climbToExit(level, worker, task);
            return;
        }
        BlockPos rung = task.plan.base().above(task.installed);
        Direction facing = task.plan.facing();
        BlockPos backing = rung.relative(facing.getOpposite());
        BlockState state = level.getBlockState(rung);
        if (isLadder(state) && state.getValue(LadderBlock.FACING) == facing && supports(level, backing, facing)) {
            task.installed++;
            updateProgress(task, worker, now);
            return;
        }
        boolean needsBacking = !supports(level, backing, facing);
        BlockPos target = needsBacking ? backing : rung;
        if (!canReserve(level, target, permitted) || owned.size() >= MAX_BLOCKS
                || needsBacking && !supports(level, backing.below(), Direction.UP)) {
            fail(worker, now);
            return;
        }
        BlockState block = needsBacking ? rescueSupport.defaultBlockState()
                : rescueLadder.defaultBlockState().setValue(LadderBlock.FACING, facing);
        if (!canInstall(level, worker, target, block, needsBacking)) {
            climbToRung(level, worker, task, Math.max(0, task.installed - 1));
            return;
        }
        task.phase = Phase.PLACE;
        holdOnLadder(level, worker, task.plan);
        Item prop = needsBacking ? Items.COBBLESTONE : Items.LADDER;
        BuilderFocus.lookAt(worker, target);
        if (!target.equals(task.stroke)) {
            task.stroke = target;
            task.strikeAt = now + STROKE_TICKS;
            ProfessionActions.playBuildStroke(worker, ProfessionActions.Action.BUILD_PLACE, STROKE_TICKS, target, prop);
            return;
        }
        if (now < task.strikeAt || !BuilderFocus.facing(worker, target)) return;
        if (!level.setBlock(target, block, Block.UPDATE_ALL)) {
            fail(worker, now);
            return;
        }
        owned.add(target.immutable());
        changed.run();
        task.stroke = null;
        updateProgress(task, worker, now);
        ProfessionActions.playBuildImpact(worker, ProfessionActions.Action.BUILD_PLACE, target, prop);
        var sound = block.getSoundType();
        level.playSound(null, target, sound.getPlaceSound(), SoundSource.BLOCKS,
                (sound.getVolume() + 1F) / 2F, sound.getPitch() * .8F);
    }

    private static boolean available(ServerLevel level, Villager worker) {
        return worker.level() == level && worker.isAlive() && !worker.isSleeping() && !worker.isPassenger()
                && level.isPositionEntityTicking(worker.blockPosition());
    }

    private boolean reachBase(Villager worker, Route task) {
        BlockPos base = task.plan.base();
        Direction facing = task.plan.facing();
        Vec3 center = Vec3.atBottomCenterOf(base);
        Vec3 entry = center.add(facing.getStepX() * .10D, 0, facing.getStepZ() * .10D);
        Vec3 gap = entry.subtract(worker.position());
        if (gap.horizontalDistanceSqr() <= .0064D && Math.abs(gap.y) <= .26D
                || worker.blockPosition().equals(base) && isLadder(worker.level().getBlockState(base))) {
            stopWalk(worker, task);
            if (worker.onGround()) worker.setDeltaMovement(Vec3.ZERO);
            task.phase = Phase.PLACE;
            return true;
        }
        if (worker.onGround() && worker.blockPosition().equals(base)) {
            stopWalk(worker, task);
            worker.getMoveControl().setWantedPosition(entry.x, entry.y, entry.z, .50D);
            return false;
        }
        if (task.walk == null && task.plan.entry() != null) {
            task.walk = new WalkTarget(base, .75F, 0);
            worker.getNavigation().moveTo(task.plan.entry(), .75D);
            worker.getBrain().setMemory(MemoryModuleType.WALK_TARGET, task.walk);
        }
        return false;
    }

    private void climbToExit(ServerLevel level, Villager worker, Route task) {
        BlockPos top = task.plan.top();
        BlockPos exit = task.plan.exit();
        if (worker.blockPosition().equals(exit) && Vec3.atBottomCenterOf(exit).distanceToSqr(worker.position()) < .04D) {
            lastExit = exit;
            worker.setDeltaMovement(Vec3.ZERO);
            stop(worker);
            return;
        }
        if (!isLadder(level.getBlockState(top))) {
            fail(worker, level.getGameTime());
            return;
        }
        if (worker.getY() >= exit.getY() - .10D && worker.blockPosition().getY() >= top.getY() - 1
                || task.phase == Phase.EXIT) {
            task.phase = Phase.EXIT;
            clearAiming(worker, task);
            advance(level, worker, Vec3.atBottomCenterOf(exit), top, EXIT);
        } else {
            climbToRung(level, worker, task, top.getY() - task.plan.base().getY());
        }
    }

    private static void climbToRung(ServerLevel level, Villager worker, Route task, int index) {
        BlockPos base = task.plan.base();
        int height = Math.clamp(worker.blockPosition().getY() - base.getY(), 0, index);
        BlockPos current = base.above(height);
        if (!isLadder(level.getBlockState(current))) {
            if (height > 0 && isLadder(level.getBlockState(current.below()))) {
                repairRung(worker, task, height, current.below());
            }
            return;
        }
        int oneStep = height == index && index == task.plan.top().getY() - base.getY()
                ? task.plan.exit().getY() - base.getY() : Math.min(index, height + 1);
        if (oneStep <= task.plan.top().getY() - base.getY() && !isLadder(level.getBlockState(base.above(oneStep)))) {
            repairRung(worker, task, oneStep, current);
            return;
        }
        Vec3 goal = Vec3.atBottomCenterOf(base.above(oneStep));
        clearAiming(worker, task);
        task.phase = Phase.CLIMB;
        advance(level, worker, goal, current, CLIMB);
    }

    private static void repairRung(Villager worker, Route task, int height, BlockPos support) {
        clearAiming(worker, task);
        task.installed = Math.min(task.installed, height);
        task.phase = Phase.PLACE;
        BuilderMotion.move(worker, worker.position(), support, PLACE);
    }

    private static void advance(ServerLevel level, Villager worker, Vec3 goal, BlockPos support, String phase) {
        Vec3 here = worker.position();
        Vec3 step = BuilderMotion.boundedStep(goal.subtract(here));
        AABB body = worker.getBoundingBox();
        AABB next = body.move(step);
        Vec3 nextPosition = here.add(step);
        boolean occupied = step.lengthSqr() > 1.0E-6D && level.hasEntities(EntityTypeTest.forClass(LivingEntity.class), next,
                other -> other != worker && other.isAlive() && !other.isSpectator()
                        && (!other.getBoundingBox().intersects(body)
                        || other.position().distanceToSqr(nextPosition) < other.position().distanceToSqr(here)));
        BuilderMotion.move(worker, occupied ? here : goal, support, phase);
    }

    private static void holdOnLadder(ServerLevel level, Villager worker, Plan plan) {
        BlockPos current = new BlockPos(plan.base().getX(), worker.blockPosition().getY(), plan.base().getZ());
        Vec3 center = new Vec3(current.getX() + .5D, worker.getY(), current.getZ() + .5D);
        if (center.distanceToSqr(worker.position()) >= .64D) return;
        if (isLadder(level.getBlockState(current))) BuilderMotion.move(worker, center, current, PLACE);
        else if (worker.getY() - current.getY() <= .12D && isLadder(level.getBlockState(current.below()))) {
            BuilderMotion.move(worker, center, current.below(), PLACE);
        }
    }

    private static boolean canInstall(ServerLevel level, Villager worker, BlockPos pos, BlockState block, boolean solid) {
        if (pos.distToCenterSqr(worker.getEyePosition()) > 9D || !worker.onGround() && !supportedOnLadder(level, worker)) return false;
        AABB volume = new AABB(pos);
        if (!solid) {
            var shape = block.getCollisionShape(level, pos);
            if (!shape.isEmpty() && shape.bounds().move(pos.getX(), pos.getY(), pos.getZ())
                    .intersects(worker.getBoundingBox())) return false;
        }
        if (BlueprintConstruction.occupied(level, volume, solid ? null : worker)) return false;
        var hit = level.clip(new ClipContext(worker.getEyePosition(), Vec3.atCenterOf(pos), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, worker));
        return hit.getType() == HitResult.Type.MISS || pos.equals(hit.getBlockPos());
    }

    private static boolean supportedOnLadder(ServerLevel level, Villager worker) {
        BlockPos feet = worker.blockPosition();
        return isLadder(level.getBlockState(feet)) || BuilderMotion.controlling(worker)
                && worker.getY() - feet.getY() <= .12D && isLadder(level.getBlockState(feet.below()));
    }

    private static void updateProgress(Route task, Villager worker, long now) {
        task.position = worker.position();
        task.progressed = now;
    }

    private void fail(Villager worker, long now) {
        rejected = route.plan.base();
        rejectedFacing = route.plan.facing();
        lastExit = null;
        retryAt = now + RETRY + Math.floorMod(worker.getUUID().hashCode(), 11);
        cleanupAt = now + CLEANUP_DELAY;
        stop(worker);
    }

    void stop(Villager worker) {
        if (controls(worker)) {
            stopWalk(worker, route);
            clearAiming(worker, route);
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            if (worker.getNavigation().isInProgress()) worker.getNavigation().stop();
            BuilderMotion.release(worker);
            cleanupAt = Math.max(cleanupAt, worker.level().getGameTime() + CLEANUP_DELAY);
        }
        stop();
    }

    void stop() {
        route = null;
    }

    private static void stopWalk(Villager worker, Route task) {
        if (task.walk != null && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == task.walk) {
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            worker.getNavigation().stop();
        }
        task.walk = null;
    }

    private static void clearAiming(Villager worker, Route task) {
        if (task.stroke != null) ProfessionActions.stop(worker);
        task.stroke = null;
        BuilderFocus.clear(worker);
    }

    private Plan findPlan(ServerLevel level, Villager worker, BlockPos work, Predicate<BlockPos> freeColumn,
                          Predicate<BlockPos> permitted) {
        var candidates = new ArrayList<BlockPos>();
        BlockPos from = worker.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(from.offset(-SEARCH_RADIUS, -1, -SEARCH_RADIUS),
                from.offset(SEARCH_RADIUS, 1, SEARCH_RADIUS))) {
            if (freeColumn.test(pos) && isEntry(level, worker, pos)) candidates.add(pos.immutable());
        }
        candidates.sort(Comparator.<BlockPos>comparingInt(pos -> isLadder(level.getBlockState(pos)) ? 0 : 1)
                .thenComparingDouble(pos -> pos.distToCenterSqr(worker.position())));
        int pathQueries = 0;
        Plan fallback = null;
        for (BlockPos base : candidates.stream().limit(MAX_COLUMNS).toList()) {
            Path entry = null;
            if (!base.equals(from)) {
                if (++pathQueries > MAX_PATHS) break;
                entry = worker.getNavigation().createPath(base, 0);
                if (entry == null || !entry.canReach()) continue;
            }
            Plan best = null;
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                if (facing == rejectedFacing && base.equals(rejected)) continue;
                Plan choice = traceColumn(level, worker, work, freeColumn, permitted, base, facing, entry);
                if (choice != null && betterExit(choice, best, work)) best = choice;
            }
            if (best == null) continue;
            if (best.exit().getY() >= work.getY() - 1) return best;
            if (betterExit(best, fallback, work)) fallback = best;
        }
        return fallback;
    }

    private static Plan traceColumn(ServerLevel level, Villager worker, BlockPos work, Predicate<BlockPos> freeColumn,
                                    Predicate<BlockPos> permitted, BlockPos base, Direction facing, Path entry) {
        var reserved = new HashSet<BlockPos>();
        int minimumRise = isLadder(level.getBlockState(worker.blockPosition())) ? 1 : 3;
        int minimumExit = worker.blockPosition().getY() + minimumRise;
        Plan best = null;
        for (int rise = 0; rise < MAX_CLIMB; rise++) {
            BlockPos rung = base.above(rise);
            BlockPos backing = rung.relative(facing.getOpposite());
            if (!loaded(level, rung) || !loaded(level, backing) || !freeColumn.test(rung)
                    || !level.getFluidState(rung).isEmpty()) break;
            BlockState rungState = level.getBlockState(rung);
            boolean reusable = isLadder(rungState) && rungState.getValue(LadderBlock.FACING) == facing;
            if (!reusable && !canReserve(level, rung, permitted)) break;
            boolean backed = supports(level, backing, facing);
            if (!backed && (!canReserve(level, backing, permitted)
                    || !reserved.contains(backing.below()) && !supports(level, backing.below(), Direction.UP))) break;
            reserved.add(rung);
            if (!backed) reserved.add(backing);
            BlockPos top = rung.above();
            if (top.getY() < minimumExit || !freeColumn.test(top)
                    || !isPassable(level, top) || !isPassable(level, top.above())) continue;
            BlockPos exit = bestExit(level, worker, top, work, freeColumn);
            if (exit != null) {
                var route = new HashSet<>(reserved);
                route.add(top);
                route.add(exit);
                Plan choice = new Plan(base, facing, rung, exit, entry, Set.copyOf(route));
                if (betterExit(choice, best, work)) best = choice;
                if (top.getY() >= work.getY() - 1) break;
            }
        }
        return best;
    }

    private static boolean betterExit(Plan candidate, Plan current, BlockPos work) {
        if (current == null) return true;
        int candidateHeight = Math.abs(work.getY() - candidate.exit().getY());
        int currentHeight = Math.abs(work.getY() - current.exit().getY());
        return candidateHeight < currentHeight || candidateHeight == currentHeight
                && candidate.exit().distSqr(work) < current.exit().distSqr(work);
    }

    private static BlockPos bestExit(ServerLevel level, Villager worker, BlockPos top, BlockPos work,
                                     Predicate<BlockPos> freeColumn) {
        BlockPos best = null;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos pos = top.relative(side);
            if (freeColumn.test(pos) && isExit(level, worker, pos)
                    && (best == null || pos.distSqr(work) < best.distSqr(work))) best = pos;
        }
        return best;
    }

    private static boolean isEntry(ServerLevel level, Villager worker, BlockPos pos) {
        return loaded(level, pos) && (pos.equals(worker.blockPosition()) || !isLadder(level.getBlockState(pos)))
                && isPassable(level, pos) && isPassable(level, pos.above())
                && (isLadder(level.getBlockState(pos)) || supports(level, pos.below(), Direction.UP));
    }

    private static boolean isExit(ServerLevel level, Villager worker, BlockPos pos) {
        if (!isPassable(level, pos) || !isPassable(level, pos.above()) || !loaded(level, pos.below())) return false;
        BlockState floor = level.getBlockState(pos.below());
        if (isTemporary(floor) || BuilderScaffolding.isScaffold(floor)
                || !floor.is(BlockTags.STAIRS) && !supports(level, pos.below(), Direction.UP)) return false;
        return level.noBorderCollision(worker, worker.getBoundingBox().move(Vec3.atBottomCenterOf(pos).subtract(worker.position())));
    }

    private static boolean isPassable(ServerLevel level, BlockPos pos) {
        if (!loaded(level, pos) || !level.getFluidState(pos).isEmpty()) return false;
        BlockState state = level.getBlockState(pos);
        return state.isAir() || isLadder(state);
    }

    private static boolean supports(ServerLevel level, BlockPos pos, Direction face) {
        return loaded(level, pos) && level.getBlockState(pos).isFaceSturdy(level, pos, face);
    }

    private static boolean canReserve(ServerLevel level, BlockPos pos, Predicate<BlockPos> permitted) {
        return loaded(level, pos) && level.getBlockState(pos).isAir() && permitted.test(pos);
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.isInsideBuildHeight(pos) && level.isPositionEntityTicking(pos) && level.getWorldBorder().isWithinBounds(pos);
    }

    int cleanup(ServerLevel level, Set<BlockPos> owned, long now) {
        return cleanup(level, owned, now, Set.of());
    }

    int cleanup(ServerLevel level, Set<BlockPos> owned, long now, Set<BlockPos> externalReservations) {
        if (route != null || owned.isEmpty() || now < cleanupAt || now < nextCleanup) return 0;
        nextCleanup = now + 12;
        int before = owned.size();
        owned.removeIf(pos -> loaded(level, pos) && !isTemporary(level.getBlockState(pos)));
        var unvisited = new HashSet<>(owned);
        while (!unvisited.isEmpty()) {
            Set<BlockPos> component = component(unvisited);
            if (component.stream().anyMatch(pos -> !loaded(level, pos) || externalReservations.contains(pos))
                    || occupied(level, component)) continue;
            var top = component.stream().sorted(TOP_FIRST.thenComparingInt(pos -> isLadder(level.getBlockState(pos)) ? 0 : 1))
                    .limit(CLEANUP_BATCH).toList();
            for (BlockPos pos : top) {
                // Other structures may have used an adjacent cell after the rescue started.
                if (level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS)) {
                    owned.remove(pos);
                }
            }
            return before - owned.size();
        }
        return before - owned.size();
    }

    private static Set<BlockPos> component(Set<BlockPos> unvisited) {
        var result = new HashSet<BlockPos>();
        var pending = new ArrayDeque<BlockPos>();
        BlockPos start = unvisited.iterator().next();
        unvisited.remove(start);
        pending.add(start);
        while (!pending.isEmpty()) {
            BlockPos pos = pending.removeFirst();
            result.add(pos);
            for (Direction direction : NEIGHBORS) {
                BlockPos next = pos.relative(direction);
                if (unvisited.remove(next)) pending.add(next);
            }
        }
        return result;
    }

    private static boolean occupied(ServerLevel level, Set<BlockPos> component) {
        AABB bounds = null;
        for (BlockPos pos : component) {
            AABB cell = new AABB(pos);
            bounds = bounds == null ? cell : bounds.minmax(cell);
        }
        return level.hasEntities(EntityTypeTest.forClass(LivingEntity.class), bounds.inflate(.15D, 1.9D, .15D),
                actor -> actor.isAlive() && !actor.isSpectator() && BuilderScaffoldCleanup.dependsOnScaffold(actor, component));
    }
}
