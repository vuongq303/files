package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Crosses a short, level gap without changing the construction plan or filling the space below it. */
final class BuilderGapAccess {
    private static final int MAX_APPROACH = 2;
    private static final int MAX_GAP = 12;
    private static final int RETRY_TICKS = 32;
    private static final int STALL_TICKS = 72;
    private static final int PLACE_TICKS = 5;
    private static final double SPEED = .16D;
    private static final double ARRIVAL = .19D;

    private record Span(BlockPos anchor, List<BlockPos> floors, Set<BlockPos> reserved) {
        BlockPos landing() { return floors.getLast(); }
    }

    private Villager worker;
    private Span span;
    private BlockPos destination;
    private int index;
    private long nextSurvey;
    private long lastProgress;
    private long impactAt;
    private double bestDistance;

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
        if (Math.abs(actor.getY() - stand.getY()) > .12D || !permanentFloor(level, anchor)) return null;

        Span best = null;
        BlockPos aim = null;
        double bestAdvance = 1D;
        double bestRemainder = Double.POSITIVE_INFINITY;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            Span candidate = survey(level, actor, anchor, direction, owned, shared, permitted);
            if (candidate == null) continue;
            for (BlockPos target : targets) {
                double remaining = horizontalDistance(candidate.landing(), target);
                double advance = horizontalDistance(stand, target) - remaining;
                if (advance <= 1D || advance < bestAdvance
                        || advance == bestAdvance && remaining >= bestRemainder) continue;
                best = candidate;
                aim = target;
                bestAdvance = advance;
                bestRemainder = remaining;
            }
        }
        if (best == null) return null;
        worker = actor;
        span = best;
        destination = aim;
        index = 0;
        impactAt = 0;
        lastProgress = now;
        bestDistance = Double.POSITIVE_INFINITY;
        return aim;
    }

    private static Span survey(ServerLevel level, Villager actor, BlockPos anchor, Direction direction,
                               Set<BlockPos> owned, Set<BlockPos> shared, Predicate<BlockPos> permitted) {
        var floors = new ArrayList<BlockPos>();
        int unsupported = 0;
        for (int i = 1; i <= MAX_APPROACH + MAX_GAP + 1; i++) {
            BlockPos floor = anchor.relative(direction, i);
            if (!open(level, actor, floor) || BlueprintConstruction.occupied(level, standingBody(actor, floor), actor)) return null;
            floors.add(floor);
            if (permanentFloor(level, floor)) {
                if (unsupported == 0) {
                    if (i > MAX_APPROACH) return null;
                    continue;
                }
                return new Span(anchor, List.copyOf(floors), Set.copyOf(floors));
            }
            if (++unsupported > MAX_GAP || !scaffoldFloor(level, owned, shared, floor)
                    && (!permitted.test(floor) || !level.getBlockState(floor).isAir())) return null;
        }
        return null;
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

        BlockPos floor = span.floors().get(index);
        BlockPos location = actor.blockPosition();
        if ((!location.equals(previousFloor().above()) && !location.equals(floor.above()))
                || Math.abs(actor.getY() - floor.getY() - 1D) > .2D || !open(level, actor, floor)) {
            return abort(now);
        }
        if (permanentFloor(level, floor) || scaffoldFloor(level, owned, shared, floor)) {
            walk(level, actor, floor, now);
            return span != null;
        }

        if (!permitted.test(floor) || !level.getBlockState(floor).isAir()
                || owned.size() >= BuilderScaffoldAccess.MAX_BLOCKS) {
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
                && level.setBlock(floor, BuilderScaffolding.state(), Block.UPDATE_ALL)) {
            impactAt = 0;
            owned.add(floor);
            markDirty.run();
            lastProgress = now;
            ProfessionActions.playBuildImpact(actor, ProfessionActions.Action.BUILD_PLACE, floor, Items.SCAFFOLDING);
            var sound = BuilderScaffolding.state().getSoundType();
            level.playSound(null, floor, sound.getPlaceSound(), SoundSource.BLOCKS,
                    (sound.getVolume() + 1F) / 2F, sound.getPitch() * .8F);
        }
        return true;
    }

    private boolean abort(long now) {
        nextSurvey = now + RETRY_TICKS;
        stop();
        return false;
    }

    private void walk(ServerLevel level, Villager actor, BlockPos floor, long now) {
        if (impactAt != 0) ProfessionActions.stop(actor);
        impactAt = 0;
        BuilderFocus.clear(actor);
        Vec3 target = Vec3.atBottomCenterOf(floor.above());
        Vec3 delta = target.subtract(actor.position());
        double distance = delta.horizontalDistance();
        if (actor.onGround() && actor.blockPosition().equals(floor.above()) && distance <= ARRIVAL) {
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
        if (!actor.onGround()) {
            stopHorizontal(actor);
            return;
        }
        double ratio = Math.min(1D, SPEED / distance);
        Vec3 step = new Vec3(delta.x * ratio, 0D, delta.z * ratio);
        AABB body = actor.getBoundingBox();
        AABB swept = body.minmax(body.move(step));
        if (level.noBlockCollision(actor, swept) && level.noBorderCollision(actor, swept)
                && !BlueprintConstruction.occupied(level, swept, actor)) {
            actor.setDeltaMovement(step.x, actor.getDeltaMovement().y, step.z);
        } else stopHorizontal(actor);
    }

    private BlockPos previousFloor() {
        return index == 0 ? span.anchor() : span.floors().get(index - 1);
    }

    private boolean supportedSoFar(ServerLevel level, Set<BlockPos> owned, Set<BlockPos> shared) {
        if (!permanentFloor(level, span.anchor()) || !permanentFloor(level, span.landing())) return false;
        for (int i = 0; i < index; i++) {
            BlockPos floor = span.floors().get(i);
            if (!permanentFloor(level, floor) && !scaffoldFloor(level, owned, shared, floor)) return false;
        }
        return true;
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
            stopHorizontal(worker);
            BuilderFocus.clear(worker);
            if (impactAt != 0) ProfessionActions.stop(worker);
        }
        worker = null;
        span = null;
        destination = null;
        impactAt = 0;
    }
}
