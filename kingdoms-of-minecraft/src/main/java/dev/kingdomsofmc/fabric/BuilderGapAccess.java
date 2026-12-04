package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Connects solid footing to work across water or open space with temporary, supported deck steps. */
final class BuilderGapAccess {
    private static final int MAX_APPROACH = 10;
    private static final int MAX_GAP = 12;
    private static final int SHORE_PATHS = 3;
    private static final int RETRY_TICKS = 32;
    private static final int STALL_TICKS = 72;
    private static final int PLACE_TICKS = 5;
    private static final double SPEED = .16D;
    private static final double ARRIVAL = .19D;

    private record Span(BlockPos anchor, List<BlockPos> floors, Set<BlockPos> reserved) {}
    private record Choice(Span span, BlockPos work, int rank, int deck, double advance, double remaining) {
        private static final Comparator<Choice> ORDER = Comparator.comparingInt(Choice::rank).reversed()
                .thenComparingInt(choice -> choice.rank == 3 ? choice.deck : 0)
                .thenComparingDouble(Choice::remaining).thenComparingInt(Choice::deck)
                .thenComparing(Comparator.comparingDouble(Choice::advance).reversed());
    }

    private Villager worker;
    private Span span;
    private BlockPos destination;
    private int index;
    private long nextSurvey;
    private long lastProgress;
    private long impactAt;
    private double bestDistance;
    private Path shorePath;
    private WalkTarget shoreOrder;
    private int shoreNode;

    boolean start(ServerLevel level, Villager actor, BlockPos work, Set<BlockPos> owned,
                  Predicate<BlockPos> permitted, long now) {
        return start(level, actor, List.of(work), owned, permitted, now) != null;
    }

    BlockPos start(ServerLevel level, Villager actor, List<BlockPos> targets, Set<BlockPos> owned,
                   Predicate<BlockPos> permitted, long now) {
        return start(level, actor, targets, owned, Set.of(), permitted, now);
    }

    BlockPos start(ServerLevel level, Villager actor, List<BlockPos> targets, Set<BlockPos> owned,
                   Set<BlockPos> shared, Predicate<BlockPos> permitted, long now) {
        if (span != null) return controls(actor) ? destination : null;
        if (targets.isEmpty() || now < nextSurvey || actor.isPassenger() || actor.isSleeping() || !actor.onGround()) return null;
        nextSurvey = now + RETRY_TICKS;
        BlockPos stand = actor.blockPosition();
        BlockPos anchor = stand.below();
        if (Math.abs(actor.getY() - stand.getY()) > .12D || !supported(level, owned, shared, anchor)) return null;

        Choice best = null;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            Choice candidate = survey(level, actor, anchor, direction, targets, owned, shared, permitted);
            if (better(candidate, best)) best = candidate;
        }
        if (best == null && permanentFloor(level, anchor)) {
            best = approachShore(level, actor, anchor, targets, owned, shared, permitted);
        }
        if (best == null) return null;
        worker = actor;
        span = best.span();
        destination = best.work();
        index = 0;
        impactAt = 0;
        lastProgress = now;
        bestDistance = Double.POSITIVE_INFINITY;
        return destination;
    }

    private static Choice survey(ServerLevel level, Villager actor, BlockPos anchor, Direction direction,
                                 List<BlockPos> targets, Set<BlockPos> owned, Set<BlockPos> shared,
                                 Predicate<BlockPos> permitted) {
        var floors = new ArrayList<BlockPos>();
        boolean crossing = scaffoldFloor(level, owned, shared, anchor);
        int deck = 0;
        int newDeck = 0;
        int bestLength = 0;
        Choice best = null;
        for (int i = 1; i <= MAX_APPROACH + MAX_GAP + 1; i++) {
            BlockPos floor = anchor.relative(direction, i);
            if (!open(level, actor, floor)) break;
            boolean land = permanentFloor(level, floor);
            if (!land) {
                boolean placed = scaffoldFloor(level, owned, shared, floor);
                if (++deck > MAX_GAP || !placed && (!permitted.test(floor)
                        || BuilderScaffolding.placementState(level.getBlockState(floor)) == null)) break;
                crossing = true;
                if (!placed) newDeck++;
            } else if (!crossing && i > MAX_APPROACH) break;
            floors.add(floor);
            if (!crossing) continue;
            var footing = Vec3.atBottomCenterOf(floor.above());
            var eye = footing.add(0D, actor.getEyeHeight(), 0D);
            for (BlockPos target : targets) {
                double remaining = horizontalDistance(floor, target);
                double advance = horizontalDistance(anchor, target) - remaining;
                if (advance < .55D) continue;
                boolean reachable = target.distToCenterSqr(eye) <= BlueprintConstruction.WORK_REACH_SQUARED
                        && !standingBody(actor, floor).intersects(new AABB(target));
                // A deck at the wrong elevation should give way to the vertical access planner.
                double rise = target.getY() + .5D - eye.y;
                if (!reachable && !land && rise * rise > BlueprintConstruction.WORK_REACH_SQUARED) continue;
                int rank = reachable ? 3 : land ? 2 : 1;
                Choice candidate = new Choice(null, target, rank, newDeck, advance, remaining);
                if (better(candidate, best)) {
                    best = candidate;
                    bestLength = floors.size();
                }
            }
            if (land) break;
        }
        if (best == null) return null;
        var route = List.copyOf(floors.subList(0, bestLength));
        var reserved = new HashSet<>(route);
        reserved.add(anchor);
        var span = new Span(anchor, route, Set.copyOf(reserved));
        return new Choice(span, best.work(), best.rank(), best.deck(), best.advance(), best.remaining());
    }

    private static boolean better(Choice candidate, Choice best) {
        return candidate != null && (best == null || Choice.ORDER.compare(candidate, best) < 0);
    }

    private Choice approachShore(ServerLevel level, Villager actor, BlockPos start, List<BlockPos> targets,
                                 Set<BlockPos> owned, Set<BlockPos> shared, Predicate<BlockPos> permitted) {
        var choices = new ArrayList<Choice>();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            for (int distance : new int[]{2, 4, 6, 8}) {
                var row = start.relative(direction, distance);
                for (int side = -2; side <= 2; side += 2) {
                    var candidate = row.relative(direction.getClockWise(), side);
                    for (int height = -2; height <= 2; height++) {
                        var anchor = candidate.above(height);
                        var deck = anchor.relative(direction);
                        if (!open(level, actor, deck) || permanentFloor(level, deck)
                                || !permanentFloor(level, anchor) || !open(level, actor, anchor)) continue;
                        Choice choice = survey(level, actor, anchor, direction, targets, owned, shared, permitted);
                        if (choice != null) choices.add(choice);
                    }
                }
            }
        }
        choices.sort(Choice.ORDER.thenComparingDouble(choice -> choice.span().anchor().distToCenterSqr(actor.position())));
        for (Choice choice : choices.stream().limit(SHORE_PATHS).toList()) {
            Path path = actor.getNavigation().createPath(choice.span().anchor().above(), 0);
            if (!safeShorePath(level, actor, path)) continue;
            shorePath = path;
            return choice;
        }
        return null;
    }

    private static boolean safeShorePath(ServerLevel level, Villager actor, Path path) {
        if (path == null || !path.canReach() || !BlueprintConstruction.safeWalkingPath(actor, path)) return false;
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            var node = path.getNodePos(index);
            if (!level.hasChunkAt(node) || !level.getFluidState(node).isEmpty()) return false;
        }
        return true;
    }

    /** Advances by a physical step on a placed block, or by a placement from the last supported step. */
    boolean tick(ServerLevel level, Villager actor, Set<BlockPos> owned, Predicate<BlockPos> permitted,
                 long now, Runnable markDirty) {
        return tick(level, actor, owned, Set.of(), permitted, now, markDirty);
    }

    boolean tick(ServerLevel level, Villager actor, Set<BlockPos> owned, Set<BlockPos> shared,
                 Predicate<BlockPos> permitted, long now, Runnable markDirty) {
        if (!controls(actor)) return false;
        if (!actor.isAlive() || actor.level() != level || actor.isPassenger() || actor.isSleeping()
                || now - lastProgress >= STALL_TICKS || !supportedSoFar(level, owned, shared)) {
            return abort(now);
        }
        if (shorePath != null && !takeShorePath(level, actor, now)) return span != null;

        BlockPos floor = span.floors().get(index);
        BlockPos location = actor.blockPosition();
        if ((!location.equals(previousFloor().above()) && !location.equals(floor.above()))
                || Math.abs(actor.getY() - floor.getY() - 1D) > .2D || !open(level, actor, floor)) {
            return abort(now);
        }
        if (supported(level, owned, shared, floor)) {
            walk(level, actor, floor, owned, shared, now);
            return span != null;
        }

        var platform = BuilderScaffolding.placementState(level.getBlockState(floor));
        if (!permitted.test(floor) || platform == null || owned.size() >= BuilderScaffoldAccess.MAX_BLOCKS) {
            return abort(now);
        }
        if (!actor.onGround() || !location.equals(previousFloor().above())
                || !BlueprintConstruction.canWorkAt(actor, floor)) return true;
        // Wait for living occupants rather than placing underneath them.
        if (BlueprintConstruction.occupied(level, new AABB(floor), actor)) return true;
        BuilderFocus.lookAt(actor, floor);
        if (impactAt == 0) {
            impactAt = now + PLACE_TICKS;
            ProfessionActions.playBuildStroke(actor, ProfessionActions.Action.BUILD_PLACE, PLACE_TICKS, floor, Items.SCAFFOLDING);
        } else if (now >= impactAt && BuilderFocus.facing(actor, floor)
                && level.setBlock(floor, platform, Block.UPDATE_ALL)) {
            impactAt = 0;
            owned.add(floor);
            markDirty.run();
            lastProgress = now;
            ProfessionActions.playBuildImpact(actor, ProfessionActions.Action.BUILD_PLACE, floor, Items.SCAFFOLDING);
            var sound = platform.getSoundType();
            level.playSound(null, floor, sound.getPlaceSound(), SoundSource.BLOCKS,
                    (sound.getVolume() + 1F) / 2F, sound.getPitch() * .8F);
        }
        return true;
    }

    private boolean takeShorePath(ServerLevel level, Villager actor, long now) {
        var stand = span.anchor().above();
        if (actor.blockPosition().equals(stand) && actor.onGround()
                && Math.abs(actor.getY() - stand.getY()) <= .12D) {
            clearShorePath();
            return true;
        }
        if (!open(level, actor, span.anchor()) || actor.isInWater()) return abort(now);
        if (shoreOrder == null) {
            shoreOrder = new WalkTarget(stand, .75F, 0);
            actor.getBrain().setMemory(MemoryModuleType.WALK_TARGET, shoreOrder);
            actor.getNavigation().moveTo(shorePath, .75D);
        }
        Path active = actor.getNavigation().getPath();
        if (active == null || active.isDone() || actor.getNavigation().isStuck()) return abort(now);
        if (active != shorePath) {
            if (!safeShorePath(level, actor, active)) return abort(now);
            shorePath = active;
            shoreNode = 0;
        }
        if (active.getNextNodeIndex() > shoreNode) {
            shoreNode = active.getNextNodeIndex();
            lastProgress = now;
        }
        return false;
    }

    private boolean abort(long now) {
        nextSurvey = now + RETRY_TICKS;
        stop();
        return false;
    }

    private void walk(ServerLevel level, Villager actor, BlockPos floor, Set<BlockPos> owned, Set<BlockPos> shared, long now) {
        if (impactAt != 0) ProfessionActions.stop(actor);
        impactAt = 0;
        BuilderFocus.clear(actor);
        Vec3 target = Vec3.atBottomCenterOf(floor.above());
        Vec3 delta = target.subtract(actor.position());
        double distance = delta.horizontalDistance();
        if (actor.onGround() && actor.blockPosition().equals(floor.above()) && distance <= ARRIVAL) {
            BuilderMotion.release(actor);
            stopHorizontal(actor);
            if (++index == span.floors().size()) {
                stop();
                return;
            }
            lastProgress = now;
            bestDistance = Double.POSITIVE_INFINITY;
            return;
        }
        if (distance + .06D < bestDistance) {
            lastProgress = now;
            bestDistance = distance;
        }
        double ratio = Math.min(1D, SPEED / distance);
        Vec3 step = new Vec3(delta.x * ratio, 0D, delta.z * ratio);
        AABB body = actor.getBoundingBox();
        AABB swept = body.minmax(body.move(step));
        boolean blocked = !level.noBlockCollision(actor, swept) || !level.noBorderCollision(actor, swept)
                || level.hasEntities(EntityTypeTest.forClass(LivingEntity.class), swept, other -> other != actor && other.isAlive()
                        && !other.isSpectator() && (!other.getBoundingBox().intersects(body)
                        || other.position().distanceToSqr(actor.position().add(step)) < other.distanceToSqr(actor)));
        var rung = scaffoldFloor(level, owned, shared, previousFloor()) ? previousFloor() : floor;
        if (scaffoldFloor(level, owned, shared, rung)) {
            BuilderMotion.move(actor, blocked ? actor.position() : target, rung, "crossing temporary deck");
        } else if (actor.onGround() && !blocked) actor.setDeltaMovement(step.x, actor.getDeltaMovement().y, step.z);
        else stopHorizontal(actor);
    }

    private BlockPos previousFloor() {
        return index == 0 ? span.anchor() : span.floors().get(index - 1);
    }

    private boolean supportedSoFar(ServerLevel level, Set<BlockPos> owned, Set<BlockPos> shared) {
        if (!supported(level, owned, shared, span.anchor())) return false;
        for (int i = 0; i < index; i++) {
            if (!supported(level, owned, shared, span.floors().get(i))) return false;
        }
        return true;
    }

    private static boolean supported(ServerLevel level, Set<BlockPos> owned, Set<BlockPos> shared, BlockPos floor) {
        return permanentFloor(level, floor) || scaffoldFloor(level, owned, shared, floor);
    }

    private static boolean open(ServerLevel level, Villager worker, BlockPos floor) {
        BlockPos stand = floor.above();
        if (!level.hasChunkAt(floor) || !level.isInsideBuildHeight(floor) || !level.isInsideBuildHeight(stand.above())
                || !level.getWorldBorder().isWithinBounds(stand) || !level.getFluidState(stand).isEmpty()
                || !level.getFluidState(stand.above()).isEmpty()) return false;
        AABB body = standingBody(worker, floor);
        return level.noBlockCollision(worker, body) && level.noBorderCollision(worker, body);
    }

    private static AABB standingBody(Villager worker, BlockPos floor) {
        return worker.getBoundingBox().move(Vec3.atBottomCenterOf(floor.above()).subtract(worker.position()));
    }

    private static boolean permanentFloor(ServerLevel level, BlockPos floor) {
        if (!level.hasChunkAt(floor)) return false;
        var state = level.getBlockState(floor);
        return !BuilderScaffolding.isScaffold(state) && !BuilderRescue.isTemporary(state)
                && state.isFaceSturdy(level, floor, Direction.UP);
    }

    private static boolean scaffoldFloor(ServerLevel level, Set<BlockPos> owned, Set<BlockPos> shared, BlockPos floor) {
        return (owned.contains(floor) || shared.contains(floor)) && level.hasChunkAt(floor)
                && BuilderScaffolding.isScaffold(level.getBlockState(floor));
    }

    private static double horizontalDistance(BlockPos first, BlockPos second) {
        return Math.hypot(first.getX() - second.getX(), first.getZ() - second.getZ());
    }

    private static void stopHorizontal(Villager actor) {
        actor.setDeltaMovement(0D, actor.getDeltaMovement().y, 0D);
    }

    boolean controls(Villager actor) {
        return span != null && worker == actor;
    }

    Set<BlockPos> protectedPositions() {
        return span == null ? Set.of() : span.reserved();
    }

    void stop() {
        if (worker != null) {
            clearShorePath();
            BuilderMotion.release(worker);
            stopHorizontal(worker);
            BuilderFocus.clear(worker);
            if (impactAt != 0) ProfessionActions.stop(worker);
        }
        worker = null;
        span = null;
        destination = null;
        impactAt = 0;
    }

    private void clearShorePath() {
        if (shoreOrder != null
                && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == shoreOrder) {
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            worker.getNavigation().stop();
        }
        shorePath = null;
        shoreOrder = null;
        shoreNode = 0;
    }
}
